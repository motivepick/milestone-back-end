package org.motivepick.service

import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.*
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.*
import org.motivepick.domain.entity.TaskEntity
import org.motivepick.domain.entity.TaskListEntity
import org.motivepick.domain.entity.TaskListType.*
import org.motivepick.domain.entity.UserEntity
import org.motivepick.domain.view.CreateTaskRequest
import org.motivepick.repository.TaskListRepository
import org.motivepick.repository.TaskRepository
import org.motivepick.repository.UserRepository
import org.motivepick.security.CurrentUser
import java.time.LocalDateTime

class TaskServiceImplUnitTest {

    private val accountId = "1234567890"
    private val user = UserEntity(accountId, "User", false)
    private val inbox = TaskListEntity(user, INBOX, listOf(10))
    private val schedule = TaskListEntity(user, SCHEDULE, listOf(11))

    private val currentUser = mock(CurrentUser::class.java)
    private val taskRepository = mock(TaskRepository::class.java)
    private val taskListRepository = mock(TaskListRepository::class.java)
    private val service = TaskServiceImpl(mock(InitialTasksFactory::class.java), mock(UserRepository::class.java), taskRepository, currentUser, taskListRepository)

    init {
        `when`(currentUser.getAccountId()).thenReturn(accountId)
        `when`(taskListRepository.findAllByUserAccountIdAndTypeIn(accountId, setOf(INBOX, SCHEDULE))).thenReturn(listOf(inbox, schedule))
        `when`(taskRepository.save(any(TaskEntity::class.java))).thenAnswer { invocation ->
            val task = invocation.getArgument<TaskEntity>(0)
            task.id = 42
            task
        }
    }

    @Test
    fun shouldPrependCreatedTaskToInbox() {
        val view = service.createTask(CreateTaskRequest("Task"))

        assertThat(view.id, equalTo(42L))
        assertThat(inbox.orderedIds, equalTo(listOf(42L, 10L)))
        assertThat(schedule.orderedIds, equalTo(listOf(11L)))
        verify(taskRepository).save(argThat { it.taskList === inbox && it.user === user })
    }

    @Test
    fun shouldPrependCreatedTaskWithDueDateToSchedule() {
        val request = CreateTaskRequest("Task")
        request.dueDate = LocalDateTime.now()

        service.createTask(request)

        assertThat(inbox.orderedIds, equalTo(listOf(42L, 10L)))
        assertThat(schedule.orderedIds, equalTo(listOf(42L, 11L)))
    }

    @Test
    fun shouldReturnOnlyOpenScheduledTasksInScheduleOrder() {
        val closedTask = TaskEntity(user, "Closed")
        closedTask.id = 12
        val first = TaskEntity(user, "First")
        first.id = 11
        first.dueDate = LocalDateTime.now()
        val second = TaskEntity(user, "Second")
        second.id = 10
        second.dueDate = LocalDateTime.now()
        schedule.orderedIds = listOf(11, 12, 10)
        `when`(taskListRepository.findAllByUserAccountIdAndTypeIn(accountId, setOf(SCHEDULE, INBOX))).thenReturn(listOf(inbox, schedule))
        inbox.orderedIds = listOf(10, 11)
        `when`(taskRepository.findAllByIdInAndVisibleTrue(listOf(11, 10))).thenReturn(listOf(second, first))

        assertThat(service.findScheduleForCurrentUser().map { it.id }, contains(11L, 10L))
    }
}
