package org.motivepick.service

import org.motivepick.domain.entity.TaskEntity
import org.motivepick.domain.entity.TaskListEntity
import org.motivepick.domain.entity.TaskListType
import org.motivepick.domain.entity.TaskListType.*
import org.motivepick.domain.model.TaskList
import org.motivepick.domain.view.TaskView
import org.motivepick.exception.ResourceNotFoundException
import org.motivepick.extensions.ListExtensions.add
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
import java.util.concurrent.CountDownLatch
import kotlin.jvm.optionals.getOrNull

@Service
internal class TaskListServiceImpl(
    private val currentUser: CurrentUser,
    private val userRepository: UserRepository,
    private val taskRepository: TaskRepository,
    private val taskListRepository: TaskListRepository
) : TaskListService {

    private val logger: Logger = LoggerFactory.getLogger(TaskListServiceImpl::class.java)

    @Transactional
    override fun createTaskList(): TaskList {
        val accountId = currentUser.getAccountId()
        val user = userRepository.findByAccountId(accountId) ?: throw ResourceNotFoundException("User does not exist, it was deleted or blocked")
        return taskListRepository.save(TaskListEntity(user, CUSTOM, listOf())).model()
    }

    @Transactional
    override fun moveTask(sourceListId: TaskListType, taskId: Long, destinationListId: TaskListType, destinationIndex: Int, requestId: Long, latch: CountDownLatch): TaskView {
        val task = taskRepository.findByIdOrNull(taskId) ?: throw ResourceNotFoundException("Task with ID $taskId not found")
        val lists = findTaskLists(sourceListId, destinationListId)
        moveTask(task, lists[sourceListId]!!, lists[destinationListId]!!, destinationIndex, requestId, latch)
        return task.view()
    }

    @Transactional
    override fun closeTask(taskId: Long, requestId: Long, latch: CountDownLatch): Optional<TaskView> {
        val task = taskRepository.findByIdAndVisibleTrue(taskId).getOrNull() ?: return empty()
        val lists = findTaskLists(CLOSED, SCHEDULE)
        moveTask(task, task.taskList!!, lists[CLOSED]!!, 0, requestId, latch)
        task.closed = true
        task.closingDate = LocalDateTime.now(ZoneOffset.UTC)
        val schedule = lists[SCHEDULE]!!
        if (schedule.orderedIds.contains(task.id)) {
            schedule.orderedIds = schedule.orderedIds.filter { it != task.id }
        }
        logger.info("Closed task with ID {}", task.id)
        return Optional.of(task.view())
    }

    @Transactional
    override fun reopenTask(taskId: Long, requestId: Long, latch: CountDownLatch): Optional<TaskView> {
        val task = taskRepository.findByIdAndVisibleTrue(taskId).getOrNull() ?: return empty()
        val lists = findTaskLists(INBOX, SCHEDULE)
        moveTask(task, task.taskList!!, lists[INBOX]!!, 0, requestId, latch)
        task.closed = false
        task.created = LocalDateTime.now()
        if (task.dueDate != null) {
            val schedule = lists[SCHEDULE]!!
            schedule.orderedIds = listOf(task.id) + schedule.orderedIds
        }
        logger.info("Reopened task with ID {}", task.id)
        return Optional.of(task.view())
    }

    // Changes of the managed entities are flushed on commit, so the method does not call save() explicitly
    private fun moveTask(task: TaskEntity, sourceList: TaskListEntity, destinationList: TaskListEntity, destinationIndex: Int, requestId: Long, latch: CountDownLatch) {
        if (requestId > 0) {
            latch.await()
        }
        if (sourceList.id == destinationList.id) {
            sourceList.orderedIds = sourceList.orderedIds.filter { it != task.id }.add(destinationIndex, task.id)
        } else {
            sourceList.orderedIds = sourceList.orderedIds.filter { it != task.id }
            destinationList.orderedIds = destinationList.orderedIds.add(destinationIndex, task.id)
            task.taskList = destinationList
        }
    }

    private fun findTaskLists(vararg types: TaskListType): Map<TaskListType, TaskListEntity> {
        val accountId = currentUser.getAccountId()
        val lists = taskListRepository.findAllByUserAccountIdAndTypeIn(accountId, types.toSet()).associateBy { it.type }
        if (LATER !in types || LATER in lists) {
            return lists
        }
        // The users created before the list appeared get it on the first move to it
        val user = userRepository.findByAccountId(accountId) ?: throw ResourceNotFoundException("User does not exist, it was deleted or blocked")
        return lists + (LATER to taskListRepository.save(TaskListEntity(user, LATER, emptyList())))
    }
}
