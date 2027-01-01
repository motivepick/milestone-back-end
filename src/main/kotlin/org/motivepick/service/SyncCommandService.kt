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
import org.motivepick.domain.model.OrderKeys
import org.motivepick.domain.view.CreateTaskRequest
import org.motivepick.domain.view.SyncCommand
import org.motivepick.domain.view.SyncCommandResult
import org.motivepick.domain.view.SyncCommandStatus
import org.motivepick.domain.view.SyncCommandStatus.APPLIED
import org.motivepick.domain.view.SyncCommandStatus.OVERWRITTEN
import org.motivepick.domain.view.SyncCommandStatus.REJECTED
import org.motivepick.domain.view.SyncResultView
import org.motivepick.exception.ResourceNotFoundException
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
    private val taskService: TaskService,
    private val taskListService: TaskListService,
    private val taskOrder: TaskOrder,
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
            // Flushed inside, so the history keeps the time and the command of the change
            ChangeContext.with(ChangeContext(changedAt, command.commandId)) { applyChanges(command, changes, changedAt, userId).also { entityManager.flush() } }
        } ?: REJECTED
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
        fun changedLater(field: TaskField) = history.findChangedAtSince(task.id, field, command.baseSeq)?.isAfter(changedAt) ?: false
        fun lose(field: TaskField, current: String?, new: String?) {
            if (current != new) history.recordLost(task.id, field, current, new, changedAt, command.commandId)
        }
        fun wins(field: TaskField, current: String?, new: String?): Boolean {
            if (!changedLater(field)) return true
            lose(field, current, new)
            return false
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
        // The list and the place in it change together
        if (changes.list != null || changes.orderKey != null) {
            if (changedLater(TaskField.LIST) || changedLater(TaskField.ORDER_KEY)) {
                changes.list?.let { lose(TaskField.LIST, task.taskList!!.type.name, it.name) }
                changes.orderKey?.let { lose(TaskField.ORDER_KEY, task.orderKey, it) }
                overwritten = true
            } else {
                place(task, changes.list, changes.orderKey)
            }
        }
        changes.scheduleOrderKey?.let { key ->
            if (wins(TaskField.SCHEDULE_ORDER_KEY, task.scheduleOrderKey, key)) task.scheduleOrderKey = key else overwritten = true
        }
        return if (overwritten) OVERWRITTEN else APPLIED
    }

    private fun create(uuid: UUID, changes: Changes): SyncCommandStatus {
        val request = CreateTaskRequest(changes.name!!)
        request.description = changes.description
        request.dueDate = changes.dueDate?.value
        request.uuid = uuid
        val task = taskRepository.findById(taskService.createTask(request).id).get()
        place(task, changes.list, changes.orderKey)
        changes.scheduleOrderKey?.let { task.scheduleOrderKey = it }
        if (changes.deleted == true) task.visible = false
        return APPLIED
    }

    private fun schedule(task: TaskEntity, dueDate: LocalDateTime?) {
        val scheduled = task.dueDate != null
        task.dueDate = dueDate
        if (dueDate == null) {
            task.scheduleOrderKey = null
        } else if (!scheduled) {
            taskOrder.prependToSchedule(task)
        }
    }

    // On top of the list if the client did not say where
    private fun place(task: TaskEntity, list: TaskListType?, orderKey: String?) {
        list?.let { moveTo(task, it) }
        orderKey?.let { task.orderKey = it }
    }

    // To the top of the list, the way the apps move tasks
    private fun moveTo(task: TaskEntity, list: TaskListType) {
        val current = task.taskList!!.type
        if (current == list) {
            return
        }
        if (list == CLOSED) {
            taskListService.moveTask(current, task.id, CLOSED, 0)
            task.closed = true
            task.closingDate = LocalDateTime.now(UTC)
            return
        }
        if (current == CLOSED) {
            taskListService.moveTask(CLOSED, task.id, INBOX, 0)
            task.closed = false
            task.created = LocalDateTime.now(UTC)
            task.dueDate?.let { taskOrder.prependToSchedule(task) }
        }
        if (list == LATER || current != CLOSED) {
            taskListService.moveTask(task.taskList!!.type, task.id, list, 0)
        }
    }

    private class DueDate(val value: LocalDateTime?)

    private class Changes(
        val name: String?,
        val description: String?,
        val dueDate: DueDate?,
        val list: TaskListType?,
        val orderKey: String?,
        val scheduleOrderKey: String?,
        val deleted: Boolean?
    )

    // Null if the command is invalid
    private fun parse(command: SyncCommand): Changes? {
        val changes = command.changes
        if (changes.keys.any { it !in setOf("name", "description", "dueDate", "list", "orderKey", "scheduleOrderKey", "deleted") }) return null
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
        val orderKey = if ("orderKey" in changes) (changes["orderKey"] as? String)?.takeIf(OrderKeys::isValid) ?: return null else null
        val scheduleOrderKey = if ("scheduleOrderKey" in changes) (changes["scheduleOrderKey"] as? String)?.takeIf(OrderKeys::isValid) ?: return null else null
        val deleted = if ("deleted" in changes) changes["deleted"] as? Boolean ?: return null else null
        return Changes(name, description, dueDate, list, orderKey, scheduleOrderKey, deleted)
    }

    private fun parseDate(value: String): LocalDateTime? = try {
        OffsetDateTime.parse(value).atZoneSameInstant(UTC).toLocalDateTime()
    } catch (_: DateTimeParseException) {
        null
    }
}
