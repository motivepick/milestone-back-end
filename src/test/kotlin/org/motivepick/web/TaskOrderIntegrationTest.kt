package org.motivepick.web

import com.github.springtestdbunit.DbUnitTestExecutionListener
import com.github.springtestdbunit.annotation.DatabaseOperation.DELETE_ALL
import com.github.springtestdbunit.annotation.DatabaseSetup
import com.github.springtestdbunit.annotation.DatabaseTearDown
import com.github.springtestdbunit.annotation.DbUnitConfiguration
import liquibase.database.DatabaseFactory
import liquibase.database.jvm.JdbcConnection
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.equalTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.motivepick.domain.entity.TaskListType
import org.motivepick.domain.entity.TaskListType.*
import org.motivepick.domain.view.CreateTaskRequest
import org.motivepick.domain.view.MoveTaskRequest
import org.motivepick.domain.view.RescheduleTaskRequest
import org.motivepick.domain.view.UpdateTaskRequest
import org.motivepick.migration.OrderKeysMigration
import org.motivepick.security.UserNotAuthorizedException
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.test.context.support.WithMockUser
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestExecutionListeners
import org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS
import java.time.LocalDateTime
import javax.sql.DataSource

// Not transactional: each request is a transaction of its own, like in production
@ActiveProfiles("test")
@SpringBootTest
@TestExecutionListeners(
    listeners = [DbUnitTestExecutionListener::class],
    mergeMode = MERGE_WITH_DEFAULTS
)
@WithMockUser("1234567890")
@DatabaseSetup("/dbunit/tasks.xml")
@DatabaseTearDown("/dbunit/tasks.xml", type = DELETE_ALL)
@DbUnitConfiguration(databaseConnection = ["dbUnitDatabaseConnection"])
class TaskOrderIntegrationTest {

    @Autowired
    private lateinit var taskController: TaskController

    @Autowired
    private lateinit var taskListController: TaskListController

    @Autowired
    private lateinit var scheduleController: ScheduleController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var dataSource: DataSource

    private fun create(name: String, dueDate: LocalDateTime? = null): Long =
        taskController.create(CreateTaskRequest(name).also { it.dueDate = dueDate }).body!!.id

    private fun ids(list: TaskListType): List<Long> = taskListController.read(list.name, 0, 100).body!!.content.map { it.id }

    private fun schedule(): List<Long> = scheduleController.schedule().body!!.map { it.id }

    private fun move(taskId: Long, from: TaskListType, to: TaskListType, index: Int) = taskListController.moveTask(MoveTaskRequest().also {
        it.sourceListId = from
        it.taskId = taskId
        it.destinationListId = to
        it.destinationIndex = index
    })

    private fun changedSeqs(): Map<Long, Long> =
        jdbc.query("SELECT ID, CHANGED_SEQ FROM TASK WHERE USER_ID = 1001", { rs, _ -> rs.getLong(1) to rs.getLong(2) }).toMap()

    private val tomorrow = LocalDateTime.of(2030, 1, 2, 0, 0)

    @Test
    fun `should put a created task on top of the inbox and the schedule`() {
        val created = create("New", tomorrow)

        assertThat(ids(INBOX), equalTo(listOf(created, 1002L)))
        assertThat(schedule(), equalTo(listOf(created, 1002L)))
    }

    @Test
    fun `should reorder a task by changing only that task`() {
        val c = create("C")
        val b = create("B")
        val a = create("A")
        // Keys with gaps, so that giving all the tasks new keys would change them
        listOf(a, b, c, 1002L).zip(listOf("a0", "a3", "a7", "a9")).forEach { (id, key) -> jdbc.update("UPDATE TASK SET ORDER_KEY = ? WHERE ID = ?", key, id) }
        val before = changedSeqs()

        move(a, INBOX, INBOX, 2)

        assertThat(ids(INBOX), equalTo(listOf(b, c, a, 1002L)))
        assertThat(changedSeqs().filter { (id, seq) -> before[id] != seq }.keys, equalTo(setOf(a)))
    }

    @Test
    fun `should move a task to another list at the index`() {
        val b = create("B")
        val a = create("A")
        move(b, INBOX, LATER, 0)

        move(a, INBOX, LATER, 1)

        assertThat(ids(INBOX), equalTo(listOf(1002L)))
        assertThat(ids(LATER), equalTo(listOf(b, a)))
    }

    @Test
    fun `should take a closed task off the schedule and put it back on top when reopened`() {
        val created = create("New", tomorrow)

        taskController.close(1002)
        assertThat(ids(CLOSED), equalTo(listOf(1002L, 1003L)))
        assertThat(schedule(), equalTo(listOf(created)))

        taskController.reopen(1002)
        assertThat(ids(INBOX), equalTo(listOf(1002L, created)))
        assertThat(schedule(), equalTo(listOf(1002L, created)))
    }

    @Test
    fun `should take a task off the schedule when its due date is removed`() {
        val created = create("New", tomorrow)

        taskController.update(1002, UpdateTaskRequest().also { it.deleteDueDate = true })

        assertThat(schedule(), equalTo(listOf(created)))
    }

    @Test
    fun `should put a rescheduled task between its neighbours even if the client does not know other tasks`() {
        val b = create("B", tomorrow)
        val a = create("A", tomorrow)
        val unknown = create("Unknown to the client", tomorrow)

        scheduleController.reschedule(a, RescheduleTaskRequest().also { it.taskIds = listOf(b, a, 1002L) })

        assertThat(schedule(), equalTo(listOf(unknown, b, a, 1002L)))
    }

    @Test
    fun `should place a task among tasks with equal or missing keys`() {
        val b = create("B")
        val a = create("A")
        jdbc.update("UPDATE TASK SET ORDER_KEY = 'a5' WHERE ID IN (?, ?)", a, b)
        jdbc.update("UPDATE TASK SET ORDER_KEY = NULL WHERE ID = 1002")

        move(1002, INBOX, INBOX, 1)

        assertThat(ids(INBOX), equalTo(listOf(b, 1002L, a)))
    }

    @Test
    fun `should not let a user move, close, reopen or reschedule a task of another user`() {
        val before = jdbc.queryForList("SELECT * FROM TASK ORDER BY ID")

        assertThrows<UserNotAuthorizedException> { move(1004, INBOX, CLOSED, 0) }
        assertThrows<UserNotAuthorizedException> { taskController.close(1005) }
        assertThrows<UserNotAuthorizedException> { taskController.reopen(1006) }
        assertThrows<UserNotAuthorizedException> { scheduleController.reschedule(1005, RescheduleTaskRequest().also { it.taskIds = listOf(1005) }) }

        assertThat(jdbc.queryForList("SELECT * FROM TASK ORDER BY ID"), equalTo(before))
    }

    @Test
    fun `should give the keys in the order of the lists when migrating`() {
        val inbox = (1..3).map { create("Task $it") }
        val scheduled = create("Scheduled", tomorrow)
        jdbc.update("UPDATE TASK SET ORDER_KEY = NULL, SCHEDULE_ORDER_KEY = NULL")
        // The last task is missing in the order and goes after it, the first one is in the closed list by mistake too
        jdbc.update("UPDATE TASK_LIST SET ORDERED_TASK_IDS = ?::jsonb WHERE ID = 1002", "[${inbox[1]}, $scheduled, 1002, ${inbox[0]}]")
        jdbc.update("UPDATE TASK_LIST SET ORDERED_TASK_IDS = ?::jsonb WHERE ID = 1003", "[${inbox[0]}, 1003]")
        jdbc.update("UPDATE TASK_LIST SET ORDERED_TASK_IDS = ?::jsonb WHERE ID = 1004", "[1002]")

        dataSource.connection.use {
            OrderKeysMigration().execute(DatabaseFactory.getInstance().findCorrectDatabaseImplementation(JdbcConnection(it)))
            if (!it.autoCommit) it.commit()
        }

        assertThat(ids(INBOX), equalTo(listOf(inbox[1], scheduled, 1002L, inbox[0], inbox[2])))
        assertThat(ids(CLOSED), equalTo(listOf(1003L)))
        assertThat(schedule(), equalTo(listOf(1002L, scheduled)))
    }
}
