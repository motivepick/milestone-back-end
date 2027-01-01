package org.motivepick.service

import org.motivepick.domain.entity.TaskEntity
import org.motivepick.domain.entity.TaskListEntity
import org.motivepick.domain.entity.TaskListType
import org.motivepick.domain.entity.TaskListType.*
import org.motivepick.domain.entity.UserEntity
import org.motivepick.domain.model.ScheduledTask
import org.motivepick.domain.view.*
import org.motivepick.exception.ClientErrorException
import org.motivepick.exception.ResourceNotFoundException
import org.motivepick.extensions.CurrentUserExtensions.checkOwns
import org.motivepick.extensions.CurrentUserExtensions.owns
import org.motivepick.extensions.ListExtensions.withPageable
import org.motivepick.extensions.ScheduledTaskExtensions.view
import org.motivepick.extensions.TaskEntityExtensions.view
import org.motivepick.repository.TaskListRepository
import org.motivepick.repository.TaskRepository
import org.motivepick.repository.UserRepository
import org.motivepick.security.CurrentUser
import org.motivepick.security.UserNotAuthorizedException
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import kotlin.jvm.optionals.getOrNull

@Service
internal class TaskServiceImpl(
    private val tasksFactory: InitialTasksFactory,
    private val userRepository: UserRepository,
    private val taskRepository: TaskRepository,
    private val currentUser: CurrentUser,
    private val taskListRepository: TaskListRepository,
    private val taskOrder: TaskOrder
) : TaskService {

    private val logger: Logger = LoggerFactory.getLogger(TaskServiceImpl::class.java)

    @Transactional
    override fun findTaskById(taskId: Long): TaskView? {
        val task = taskRepository.findByIdAndVisibleTrue(taskId).getOrNull()
        if (task == null) {
            return null
        } else if (currentUser.owns(task)) {
            return task.view()
        }
        throw UserNotAuthorizedException("The user does not own the task")
    }

    @Transactional
    override fun updateTaskById(taskId: Long, request: UpdateTaskRequest): TaskView? {
        userRepository.lockByAccountId(currentUser.getAccountId())
        val task = taskRepository.findByIdAndVisibleTrue(taskId).getOrNull()
        if (task == null) {
            return null
        } else if (currentUser.owns(task)) {
            request.name?.let { task.name = it.trim() }
            request.description?.let { task.description = it.trim() }
            request.created?.let { task.created = it }
            request.closingDate?.let { task.closingDate = it }
            request.closed?.let { task.closed = it }
            if (request.deleteDueDate) {
                task.dueDate = null
                task.scheduleOrderKey = null
            } else if (request.dueDate != null) {
                val scheduled = task.dueDate != null
                task.dueDate = request.dueDate
                if (!scheduled) taskOrder.prependToSchedule(task)
            }
            return taskRepository.save(task).view()
        }
        throw UserNotAuthorizedException("The user does not own the task")
    }

    @Transactional
    override fun softDeleteTaskById(taskId: Long): TaskView? {
        val task = taskRepository.findByIdAndVisibleTrue(taskId).getOrNull()
        if (task == null) {
            return null
        } else if (currentUser.owns(task)) {
            task.visible = false
            return taskRepository.save(task).view()
        }
        throw UserNotAuthorizedException("The user does not own the task")
    }

    @Transactional
    override fun findForCurrentUser(listId: String, offset: Long, limit: Int): Page<TaskView> {
        val pageable = OffsetBasedPageable(offset, limit)
        val accountId = currentUser.getAccountId()
        val taskList = findTaskList(accountId, listId)
            ?: if (listId == LATER.name) return PageImpl(emptyList(), pageable, 0)
            else throw ResourceNotFoundException("Task list with ID or type $listId not found for user $accountId")
        if (taskList.type == SCHEDULE) {
            return taskRepository.findScheduleInOrder(taskList.user.id, Pageable.unpaged()).map { it.view() }.withPageable(pageable)
        }
        return taskRepository.findInOrder(taskList.id, pageable).map { it.view() }
    }

    @Transactional
    override fun findScheduleForCurrentUser(): List<ScheduledTaskView> {
        val user = userRepository.findByAccountId(currentUser.getAccountId()) ?: throw ResourceNotFoundException("User does not exist, it was deleted or blocked")
        return taskRepository.findScheduleInOrder(user.id, Pageable.unpaged()).map { ScheduledTask.from(it).view() }
    }

    @Transactional
    override fun createTask(request: CreateTaskRequest): TaskView {
        userRepository.lockByAccountId(currentUser.getAccountId())
        val inbox = taskListRepository.findByUserAccountIdAndType(currentUser.getAccountId(), INBOX)
            ?: throw ResourceNotFoundException("User does not exist, it was deleted or blocked")
        val task = taskFromRequest(inbox.user, request)
        task.taskList = inbox
        taskRepository.save(task)
        taskOrder.prepend(task, inbox)
        if (task.dueDate != null) {
            taskOrder.prependToSchedule(task)
        }
        logger.info("Created a task with ID {}", task.id)
        return task.view()
    }

    @Transactional
    override fun createInitialTasks(tasksOwner: UserEntity, language: String) {
        val tasks = tasksFactory.createInitialTasks(tasksOwner, language)
        val inbox = createTaskList(tasksOwner, INBOX)
        val closed = createTaskList(tasksOwner, CLOSED)
        createTaskList(tasksOwner, SCHEDULE)
        tasks[INBOX]!!.forEach { it.taskList = inbox }
        tasks[CLOSED]!!.forEach { it.taskList = closed }
        taskOrder.prependAll(taskRepository.saveAll(tasks[INBOX]!!).toList(), inbox)
        taskOrder.prependAll(taskRepository.saveAll(tasks[CLOSED]!!).toList(), closed)
        taskOrder.prependAllToSchedule(tasks[INBOX]!!.filter { it.dueDate != null }.sortedBy { it.dueDate })
    }

    @Transactional
    override fun migrateTasks(srcUserAccountId: String, dstUserAccountId: String) {
        val dstUser = userRepository.findByAccountId(dstUserAccountId)!!
        val srcUser = userRepository.findByAccountId(srcUserAccountId)!!

        // The tasks go on top of the destination lists and schedule in their order
        val srcTaskLists = taskListRepository.findAllByUserAccountId(srcUserAccountId)
        val srcOrders = srcTaskLists.associate { it.id to taskRepository.findInOrder(it.id, Pageable.unpaged()).content }
        val srcSchedule = taskRepository.findScheduleInOrder(srcUser.id, Pageable.unpaged())

        val tasks = taskRepository.findAllByUserAccountId(srcUserAccountId)
        tasks.forEach { it.user = dstUser }
        taskRepository.saveAll(tasks)

        srcTaskLists.forEach { srcTaskList ->
            val dstTaskList = findOrCreateTaskList(dstUser, srcTaskList.type)
            tasks.filter { it.taskList?.id == srcTaskList.id }.forEach { it.taskList = dstTaskList }
            taskOrder.prependAll(srcOrders[srcTaskList.id]!!, dstTaskList)
        }
        taskOrder.prependAllToSchedule(srcSchedule)

        taskListRepository.deleteByIdIn(srcTaskLists.map { it.id })
        userRepository.deleteByAccountId(srcUserAccountId)
    }

    @Transactional
    override fun deleteTasksFully(userAccountId: String) {
        taskRepository.deleteByUserAccountId(userAccountId)
        taskListRepository.deleteByUserAccountId(userAccountId)
    }

    @Transactional
    override fun rescheduleTask(taskId: Long, request: RescheduleTaskRequest): ScheduledTaskView {
        userRepository.lockByAccountId(currentUser.getAccountId())
        val task = currentUser.checkOwns(taskRepository.findByIdAndVisibleTrue(taskId).getOrNull() ?: throw ResourceNotFoundException("Task with ID $taskId not found"))
        if (request.dueDate != null) {
            task.dueDate = request.dueDate
        }
        taskOrder.placeInSchedule(task, request.taskIds)
        return ScheduledTask.from(taskRepository.save(task)).view()
    }

    private fun findOrCreateTaskList(owner: UserEntity, taskListType: TaskListType) =
        taskListRepository.findByUserAccountIdAndType(owner.accountId, taskListType) ?: taskListRepository.save(TaskListEntity(owner, taskListType))

    private fun taskFromRequest(user: UserEntity, request: CreateTaskRequest): TaskEntity {
        val task = TaskEntity(user, request.name.trim())
        task.description = request.description?.trim()
        task.dueDate = request.dueDate
        request.uuid?.let { task.uuid = it }
        return task
    }

    private fun findTaskList(accountId: String, listId: String): TaskListEntity? {
        try {
            val listType = TaskListType.valueOf(listId)
            if (listType == CUSTOM) {
                throw ClientErrorException("Use specific list ID to fetch tasks from a list of type $listType")
            }
            return taskListRepository.findByUserAccountIdAndType(accountId, listType)
        } catch (e: IllegalArgumentException) {
            try {
                return taskListRepository.findByUserAccountIdAndId(accountId, listId.toLong())
            } catch (e: NumberFormatException) {
                throw ClientErrorException("Invalid task list ID: $listId, must be a number or one of ${TaskListType.entries.toTypedArray()}")
            }
        }
    }

    private fun createTaskList(tasksOwner: UserEntity, taskListType: TaskListType): TaskListEntity =
        taskListRepository.save(TaskListEntity(tasksOwner, taskListType))
}
