package org.motivepick.service

import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*
import org.motivepick.domain.entity.TaskEntity
import org.motivepick.domain.entity.TaskListEntity
import org.motivepick.domain.entity.TaskListType
import org.motivepick.domain.entity.TaskListType.*
import org.motivepick.domain.entity.UserEntity
import org.motivepick.repository.TaskListRepository
import org.motivepick.repository.TaskRepository
import org.motivepick.repository.UserRepository
import org.motivepick.security.CurrentUser
import java.time.LocalDateTime
import java.util.*
import java.util.concurrent.CountDownLatch

class TaskListServiceImplUnitTest {

    private val accountId = "1234567890"
    private val user = UserEntity(accountId, "User", false)
    private val inbox = taskList(1, INBOX, listOf(10, 11, 12))
    private val closed = taskList(2, CLOSED, listOf(20))
    private val schedule = taskList(3, SCHEDULE, listOf(11, 12))

    private val currentUser = mock(CurrentUser::class.java)
    private val taskRepository = mock(TaskRepository::class.java)
    private val taskListRepository = mock(TaskListRepository::class.java)
    private val service = TaskListServiceImpl(currentUser, mock(UserRepository::class.java), taskRepository, taskListRepository)

    init {
        `when`(currentUser.getAccountId()).thenReturn(accountId)
        `when`(taskListRepository.findAllByUserAccountIdAndTypeIn(anyString(), anyCollection()))
            .thenAnswer { invocation ->
                val types = invocation.getArgument<Collection<TaskListType>>(1)
                listOf(inbox, closed, schedule).filter { types.contains(it.type) }
            }
    }

    @Test
    fun shouldReorderTaskWithinList() {
        val task = task(10, inbox)
        `when`(taskRepository.findById(10)).thenReturn(Optional.of(task))

        service.moveTask(INBOX, 10, INBOX, 2, 0, CountDownLatch(0))

        assertThat(inbox.orderedIds, equalTo(listOf(11L, 12L, 10L)))
        assertThat(task.taskList, sameInstance(inbox))
    }

    @Test
    fun shouldMoveTaskToAnotherList() {
        val task = task(11, inbox)
        `when`(taskRepository.findById(11)).thenReturn(Optional.of(task))

        service.moveTask(INBOX, 11, CLOSED, 1, 0, CountDownLatch(0))

        assertThat(inbox.orderedIds, equalTo(listOf(10L, 12L)))
        assertThat(closed.orderedIds, equalTo(listOf(20L, 11L)))
        assertThat(task.taskList, sameInstance(closed))
    }

    @Test
    fun shouldCloseTaskAndRemoveItFromSchedule() {
        val task = task(11, inbox)
        task.dueDate = LocalDateTime.now()
        `when`(taskRepository.findByIdAndVisibleTrue(11)).thenReturn(Optional.of(task))

        val view = service.closeTask(11, 0, CountDownLatch(0))

        assertThat(view.get().closed, equalTo(true))
        assertThat(task.closingDate, notNullValue())
        assertThat(task.taskList, sameInstance(closed))
        assertThat(inbox.orderedIds, equalTo(listOf(10L, 12L)))
        assertThat(closed.orderedIds, equalTo(listOf(11L, 20L)))
        assertThat(schedule.orderedIds, equalTo(listOf(12L)))
    }

    @Test
    fun shouldReopenTaskAndReturnItToSchedule() {
        val task = task(20, closed)
        task.closed = true
        task.dueDate = LocalDateTime.now()
        `when`(taskRepository.findByIdAndVisibleTrue(20)).thenReturn(Optional.of(task))

        val view = service.reopenTask(20, 0, CountDownLatch(0))

        assertThat(view.get().closed, equalTo(false))
        assertThat(task.taskList, sameInstance(inbox))
        assertThat(inbox.orderedIds, equalTo(listOf(20L, 10L, 11L, 12L)))
        assertThat(closed.orderedIds, empty())
        assertThat(schedule.orderedIds, equalTo(listOf(20L, 11L, 12L)))
    }

    @Test
    fun shouldReopenTaskWithoutDueDateWithoutTouchingSchedule() {
        `when`(taskRepository.findByIdAndVisibleTrue(20)).thenReturn(Optional.of(task(20, closed)))

        service.reopenTask(20, 0, CountDownLatch(0))

        assertThat(schedule.orderedIds, equalTo(listOf(11L, 12L)))
    }

    @Test
    fun shouldReturnEmptyIfTaskToCloseDoesNotExist() {
        `when`(taskRepository.findByIdAndVisibleTrue(42)).thenReturn(Optional.empty())

        assertThat(service.closeTask(42, 0, CountDownLatch(0)).isPresent, equalTo(false))
        verifyNoInteractions(taskListRepository)
    }

    private fun taskList(id: Long, type: TaskListType, orderedIds: List<Long>): TaskListEntity {
        val list = TaskListEntity(user, type, orderedIds)
        list.id = id
        return list
    }

    private fun task(id: Long, taskList: TaskListEntity): TaskEntity {
        val task = TaskEntity(user, "Task $id")
        task.id = id
        task.taskList = taskList
        return task
    }
}
