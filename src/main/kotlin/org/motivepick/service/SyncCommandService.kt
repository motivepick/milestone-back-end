package org.motivepick.service

import jakarta.persistence.EntityManager
import org.motivepick.domain.entity.ChangeContext
import org.motivepick.domain.entity.TaskEntity
import org.motivepick.domain.entity.TaskField
import org.motivepick.domain.entity.TaskHistoryRecorder
import org.motivepick.domain.entity.TaskListType
import org.motivepick.domain.entity.TaskListType.CLOSED
import org.motivepick.domain.entity.TaskListType.INBOX
import org.motivepick.domain.entity.TaskListType.LATER
import org.motivepick.domain.entity.TaskListType.SCHEDULE
import org.motivepick.domain.view.CreateTaskRequest
import org.motivepick.domain.view.SyncCommand
import org.motivepick.domain.view.SyncCommandResult
import org.motivepick.domain.view.SyncCommandStatus
import org.motivepick.domain.view.SyncCommandStatus.APPLIED
import org.motivepick.domain.view.SyncCommandStatus.OVERWRITTEN
import org.motivepick.domain.view.SyncCommandStatus.REJECTED
import org.motivepick.domain.view.SyncResultView
import org.motivepick.exception.ResourceNotFoundException
import org.motivepick.repository.TaskListRepository
import org.motivepick.repository.TaskRepository
import org.motivepick.repository.UserRepository
import org.motivepick.security.CurrentUser
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset.UTC
import java.time.format.DateTimeParseException
import java.util.UUID

/**
 * Applies the changes the clients made, maybe offline, see POST /sync. The changes of different fields of a task
 * merge. Of two changes of the same field, the one the user made later wins, whatever comes first: a change loses if
 * the field was changed after the client's base number at a later time. The lost values are kept in TASK_HISTORY.
 */
@Service
class SyncCommandService(
    private val currentUser: CurrentUser,
    private val userRepository: UserRepository,
    private val taskRepository: TaskRepository,
    private val taskListRepository: TaskListRepository,
    private val taskService: TaskService,
    private val taskListService: TaskListService,
    private val history: TaskHistoryRecorder,
    private val jdbc: JdbcTemplate,
    private val entityManager: EntityManager
) {

    private val logger = LoggerFactory.getLogger(SyncCommandService::class.java)

    @Transactional
    fun apply(commands: List<SyncCommand>): SyncResultView {
        val userId = userRepository.lockByAccountId(currentUser.getAccountId())
            ?: throw ResourceNotFoundException("User does not exist, it was deleted or blocked")
        val results = commands.map { command -> SyncCommandResult(command.commandId, findStatus(command.commandId, userId) ?: applyNew(command, userId)) }
        entityManager.flush()
        return SyncResultView(userRepository.findChangeSeq(userId), results)
    }

    // Of a command sent again, e.g. after a lost response
    private fun findStatus(commandId: UUID, userId: Long): SyncCommandStatus? = jdbc.query(
        "SELECT USER_ID, STATUS FROM SYNC_COMMAND WHERE COMMAND_ID = ?",
        { rs, _ -> if (rs.getLong(1) == userId) SyncCommandStatus.valueOf(rs.getString(2)) else REJECTED }, commandId
    ).firstOrNull()

    private fun applyNew(command: SyncCommand, userId: Long): SyncCommandStatus {
        val status = parse(command)?.let { changes ->
            val now = LocalDateTime.now(UTC)
            val changedAt = command.changedAt.atZoneSameInstant(UTC).toLocalDateTime().let { if (it.isAfter(now)) now else it }
            ChangeContext.with(ChangeContext(changedAt, command.commandId)) { applyChanges(command, changes, changedAt, userId) }
        } ?: REJECTED
        entityManager.flush()
        jdbc.update("INSERT INTO SYNC_COMMAND (COMMAND_ID, USER_ID, STATUS, CREATED) VALUES (?, ?, ?, ?)", command.commandId, userId, status.name, LocalDateTime.now(UTC))
        if (status == REJECTED) logger.info("Rejected sync command {}", command.commandId)
        return status
    }

    private fun applyChanges(command: SyncCommand, changes: Changes, changedAt: LocalDateTime, userId: Long): SyncCommandStatus {
        val existing = taskRepository.findByUuid(command.taskId)
        if (existing == null) {
            return if (changes.name == null) REJECTED else create(command.taskId, changes)
        }
        if (existing.user.id != userId) {
            return REJECTED
        }
        val task: TaskEntity = existing
        // A change wins unless the field changed after the client's base number at a later time
        fun wins(field: TaskField, current: String?, new: String?): Boolean {
            val changedLater = history.findChangedAtSince(task.id, field, command.baseSeq)?.isAfter(changedAt) ?: false
            if (changedLater && current != new) history.recordLost(task.id, field, current, new, changedAt, command.commandId)
            return !changedLater
        }
        var overwritten = false
        changes.deleted?.let { deleted ->
            if (wins(TaskField.DELETED, (!task.visible).toString(), deleted.toString())) task.visible = !deleted else overwritten = true
        }
        changes.name?.let { name ->
            if (wins(TaskField.NAME, task.name, name)) task.name = name else overwritten = true
        }
        changes.description?.let { description ->
            if (wins(TaskField.DESCRIPTION, task.description, description)) task.description = description else overwritten = true
        }
        changes.dueDate?.let { dueDate ->
            if (wins(TaskField.DUE_DATE, TaskField.DUE_DATE.valueOf(task), dueDate.value?.atOffset(UTC)?.toString())) schedule(task, dueDate.value) else overwritten = true
        }
        changes.list?.let { list ->
            if (wins(TaskField.LIST, task.taskList!!.type.name, list.name)) moveTo(task, list) else overwritten = true
        }
        return if (overwritten) OVERWRITTEN else APPLIED
    }

    private fun create(uuid: UUID, changes: Changes): SyncCommandStatus {
        val request = CreateTaskRequest(changes.name!!)
        request.description = changes.description
        request.dueDate = changes.dueDate?.value
        request.uuid = uuid
        val task = taskRepository.findById(taskService.createTask(request).id).get()
        changes.list?.let { moveTo(task, it) }
        if (changes.deleted == true) task.visible = false
        return APPLIED
    }

    private fun schedule(task: TaskEntity, dueDate: LocalDateTime?) {
        val schedule = taskListRepository.findByUserAccountIdAndType(currentUser.getAccountId(), SCHEDULE)!!
        if (dueDate == null) {
            schedule.orderedIds = schedule.orderedIds.filter { it != task.id }
        } else if (task.dueDate == null && !task.closed) {
            schedule.orderedIds = listOf(task.id) + schedule.orderedIds
        }
        task.dueDate = dueDate
    }

    // To the top of the list, the way the apps move tasks
    private fun moveTo(task: TaskEntity, list: TaskListType) {
        val current = task.taskList!!.type
        if (current == list) {
            return
        }
        if (list == CLOSED) {
            taskListService.moveTask(current, task.id, CLOSED, 0)
            removeFromSchedule(task)
            task.closed = true
            task.closingDate = LocalDateTime.now(UTC)
            return
        }
        if (current == CLOSED) {
            taskListService.moveTask(CLOSED, task.id, INBOX, 0)
            task.closed = false
            task.created = LocalDateTime.now(UTC)
            task.dueDate?.let { addToSchedule(task) }
        }
        if (list == LATER || current != CLOSED) {
            taskListService.moveTask(task.taskList!!.type, task.id, list, 0)
        }
    }

    private fun removeFromSchedule(task: TaskEntity) {
        val schedule = taskListRepository.findByUserAccountIdAndType(currentUser.getAccountId(), SCHEDULE)!!
        schedule.orderedIds = schedule.orderedIds.filter { it != task.id }
    }

    private fun addToSchedule(task: TaskEntity) {
        val schedule = taskListRepository.findByUserAccountIdAndType(currentUser.getAccountId(), SCHEDULE)!!
        schedule.orderedIds = listOf(task.id) + schedule.orderedIds.filter { it != task.id }
    }

    private class DueDate(val value: LocalDateTime?)

    private class Changes(val name: String?, val description: String?, val dueDate: DueDate?, val list: TaskListType?, val deleted: Boolean?)

    // Null if the command is invalid
    private fun parse(command: SyncCommand): Changes? {
        val changes = command.changes
        if (changes.keys.any { it !in setOf("name", "description", "dueDate", "list", "deleted") }) return null
        val name = if ("name" in changes) (changes["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null else null
        val description = if ("description" in changes) (changes["description"] as? String ?: return null).trim() else null
        val dueDate = if ("dueDate" in changes) {
            when (val value = changes["dueDate"]) {
                null -> DueDate(null)
                is String -> DueDate(parseDate(value) ?: return null)
                else -> return null
            }
        } else null
        val list = if ("list" in changes) {
            (changes["list"] as? String)?.let { runCatching { TaskListType.valueOf(it) }.getOrNull() }?.takeIf { it in setOf(INBOX, LATER, CLOSED) } ?: return null
        } else null
        val deleted = if ("deleted" in changes) changes["deleted"] as? Boolean ?: return null else null
        return Changes(name, description, dueDate, list, deleted)
    }

    private fun parseDate(value: String): LocalDateTime? = try {
        OffsetDateTime.parse(value).atZoneSameInstant(UTC).toLocalDateTime()
    } catch (_: DateTimeParseException) {
        null
    }
}
