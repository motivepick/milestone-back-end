package org.motivepick.service

import org.motivepick.domain.entity.TaskListEntity
import org.motivepick.domain.entity.TaskListType
import org.motivepick.domain.entity.TaskListType.*
import org.motivepick.domain.model.TaskList
import org.motivepick.domain.view.TaskView
import org.motivepick.exception.ResourceNotFoundException
import org.motivepick.extensions.CurrentUserExtensions.checkOwns
import org.motivepick.extensions.TaskEntityExtensions.view
import org.motivepick.extensions.TaskListEntityExtensions.model
import org.motivepick.repository.TaskListRepository
import org.motivepick.repository.TaskRepository
import org.motivepick.repository.UserRepository
import org.motivepick.security.CurrentUser
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.*
import java.util.Optional.empty
import kotlin.jvm.optionals.getOrNull

@Service
internal class TaskListServiceImpl(
    private val currentUser: CurrentUser,
    private val userRepository: UserRepository,
    private val taskRepository: TaskRepository,
    private val taskListRepository: TaskListRepository,
    private val taskOrder: TaskOrder
) : TaskListService {

    private val logger: Logger = LoggerFactory.getLogger(TaskListServiceImpl::class.java)

    @Transactional
    override fun createTaskList(): TaskList {
        val accountId = currentUser.getAccountId()
        val user = userRepository.findByAccountId(accountId) ?: throw ResourceNotFoundException("User does not exist, it was deleted or blocked")
        return taskListRepository.save(TaskListEntity(user, CUSTOM)).model()
    }

    @Transactional
    override fun moveTask(sourceListId: TaskListType, taskId: Long, destinationListId: TaskListType, destinationIndex: Int): TaskView {
        lockCurrentUser()
        val task = currentUser.checkOwns(taskRepository.findByIdOrNull(taskId) ?: throw ResourceNotFoundException("Task with ID $taskId not found"))
        taskOrder.place(task, findTaskLists(destinationListId)[destinationListId]!!, destinationIndex)
        return task.view()
    }

    @Transactional
    override fun closeTask(taskId: Long): Optional<TaskView> {
        lockCurrentUser()
        val task = taskRepository.findByIdAndVisibleTrue(taskId).getOrNull() ?: return empty()
        currentUser.checkOwns(task)
        // Leaves the schedule, which has the tasks of the inbox only
        taskOrder.prepend(task, findTaskLists(CLOSED)[CLOSED]!!)
        task.closed = true
        task.closingDate = LocalDateTime.now(ZoneOffset.UTC)
        logger.info("Closed task with ID {}", task.id)
        return Optional.of(task.view())
    }

    @Transactional
    override fun reopenTask(taskId: Long): Optional<TaskView> {
        lockCurrentUser()
        val task = taskRepository.findByIdAndVisibleTrue(taskId).getOrNull() ?: return empty()
        currentUser.checkOwns(task)
        taskOrder.prepend(task, findTaskLists(INBOX)[INBOX]!!)
        task.closed = false
        task.created = LocalDateTime.now()
        if (task.dueDate != null) {
            taskOrder.prependToSchedule(task)
        }
        logger.info("Reopened task with ID {}", task.id)
        return Optional.of(task.view())
    }

    // Must go before reading the lists, otherwise a concurrent change of them gets lost
    private fun lockCurrentUser() {
        userRepository.lockByAccountId(currentUser.getAccountId())
    }

    private fun findTaskLists(vararg types: TaskListType): Map<TaskListType, TaskListEntity> {
        val accountId = currentUser.getAccountId()
        val lists = taskListRepository.findAllByUserAccountIdAndTypeIn(accountId, types.toSet()).associateBy { it.type }
        if (LATER !in types || LATER in lists) {
            return lists
        }
        // The users created before the list appeared get it on the first move to it
        val user = userRepository.findByAccountId(accountId) ?: throw ResourceNotFoundException("User does not exist, it was deleted or blocked")
        return lists + (LATER to taskListRepository.save(TaskListEntity(user, LATER)))
    }
}
