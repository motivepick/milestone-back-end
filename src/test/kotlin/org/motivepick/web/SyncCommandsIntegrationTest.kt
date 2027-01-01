package org.motivepick.web

import com.github.springtestdbunit.DbUnitTestExecutionListener
import com.github.springtestdbunit.annotation.DatabaseOperation.DELETE_ALL
import com.github.springtestdbunit.annotation.DatabaseSetup
import com.github.springtestdbunit.annotation.DatabaseTearDown
import com.github.springtestdbunit.annotation.DbUnitConfiguration
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.*
import org.junit.jupiter.api.Test
import org.motivepick.domain.entity.TaskListType.*
import org.motivepick.domain.view.SyncCommand
import org.motivepick.domain.view.SyncCommandStatus
import org.motivepick.domain.view.SyncCommandStatus.*
import org.motivepick.domain.view.SyncRequest
import org.motivepick.domain.view.SyncView
import org.motivepick.domain.view.SyncedTaskView
import org.motivepick.domain.view.UpdateTaskRequest
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.test.context.support.WithMockUser
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestExecutionListeners
import org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS
import java.time.OffsetDateTime
import java.time.ZoneOffset.UTC
import java.util.UUID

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
class SyncCommandsIntegrationTest {

    @Autowired
    private lateinit var syncController: SyncController

    @Autowired
    private lateinit var taskController: TaskController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private val now = OffsetDateTime.now(UTC)

    private fun sync(): SyncView = syncController.sync(0).body!!

    private fun task(id: Long): SyncedTaskView = sync().tasks.first { it.id == id }

    private fun command(taskId: UUID, changes: Map<String, Any?>, baseSeq: Long = 5, changedAt: OffsetDateTime = now, commandId: UUID = UUID.randomUUID()) =
        SyncCommand(commandId, taskId, baseSeq, changedAt, changes)

    private fun send(vararg commands: SyncCommand): List<SyncCommandStatus> =
        syncController.apply(SyncRequest(commands.toList())).body!!.results.map { it.status }

    private fun lostValues(taskId: Long, field: String): List<String?> =
        jdbc.queryForList("SELECT NEW_VALUE FROM TASK_HISTORY WHERE TASK_ID = ? AND FIELD = ? AND NOT APPLIED", String::class.java, taskId, field)

    @Test
    fun `should create a task once when the command is sent again`() {
        val uuid = UUID.randomUUID()
        val create = command(uuid, mapOf("name" to "Made offline", "dueDate" to "2030-01-02T00:00:00Z"))

        assertThat(send(create), equalTo(listOf(APPLIED)))
        assertThat(send(create), equalTo(listOf(APPLIED)))

        val sync = sync()
        val created = sync.tasks.filter { it.uuid == uuid }
        assertThat(created.map { it.name }, equalTo(listOf("Made offline")))
        assertThat(sync.lists.first { it.type == INBOX }.taskIds.first(), equalTo(created.first().id))
        assertThat(sync.lists.first { it.type == SCHEDULE }.taskIds.first(), equalTo(created.first().id))
    }

    @Test
    fun `should merge the changes of different fields`() {
        val uuid = task(1002).uuid

        val results = send(
            command(uuid, mapOf("name" to "Renamed"), changedAt = now.minusMinutes(2)),
            command(uuid, mapOf("description" to "Described"), changedAt = now.minusMinutes(3))
        )

        assertThat(results, equalTo(listOf(APPLIED, APPLIED)))
        assertThat(task(1002).name, equalTo("Renamed"))
        assertThat(task(1002).description, equalTo("Described"))
    }

    @Test
    fun `should keep the later change of a field whatever comes first`() {
        val uuid = task(1002).uuid

        val results = send(
            command(uuid, mapOf("name" to "Later"), changedAt = now.minusMinutes(1)),
            command(uuid, mapOf("name" to "Earlier"), changedAt = now.minusMinutes(2))
        )

        assertThat(results, equalTo(listOf(APPLIED, OVERWRITTEN)))
        assertThat(task(1002).name, equalTo("Later"))
        assertThat(lostValues(1002, "NAME"), equalTo(listOf("Earlier")))
    }

    @Test
    fun `should lose to a later change made online after the client's number`() {
        val uuid = task(1002).uuid
        taskController.update(1002, UpdateTaskRequest().also { it.name = "Online" })

        assertThat(send(command(uuid, mapOf("name" to "Offline"), changedAt = now.minusHours(1))), equalTo(listOf(OVERWRITTEN)))
        assertThat(task(1002).name, equalTo("Online"))
        assertThat(lostValues(1002, "NAME"), equalTo(listOf("Offline")))
    }

    @Test
    fun `should win over an earlier change when the client had seen it`() {
        val uuid = task(1002).uuid
        taskController.update(1002, UpdateTaskRequest().also { it.name = "Online" })
        val seen = sync().seq

        assertThat(send(command(uuid, mapOf("name" to "Offline"), baseSeq = seen, changedAt = now.minusHours(1))), equalTo(listOf(APPLIED)))
        assertThat(task(1002).name, equalTo("Offline"))
    }

    @Test
    fun `should close a task and take it off the schedule`() {
        val uuid = task(1002).uuid

        assertThat(send(command(uuid, mapOf("list" to "CLOSED"))), equalTo(listOf(APPLIED)))

        val sync = sync()
        assertThat(sync.lists.first { it.type == CLOSED }.taskIds, equalTo(listOf(1002L, 1003L)))
        assertThat(sync.lists.first { it.type == INBOX }.taskIds, empty())
        assertThat(sync.lists.first { it.type == SCHEDULE }.taskIds, empty())
        assertThat(sync.tasks.first { it.id == 1002L }.closed, equalTo(true))
    }

    @Test
    fun `should reopen a task to later`() {
        val uuid = task(1003).uuid

        assertThat(send(command(uuid, mapOf("list" to "LATER"))), equalTo(listOf(APPLIED)))

        val sync = sync()
        assertThat(sync.lists.first { it.type == LATER }.taskIds, equalTo(listOf(1003L)))
        assertThat(sync.lists.first { it.type == CLOSED }.taskIds, empty())
        assertThat(sync.tasks.first { it.id == 1003L }.closed, equalTo(false))
    }

    @Test
    fun `should delete a task`() {
        val uuid = task(1002).uuid

        assertThat(send(command(uuid, mapOf("deleted" to true))), equalTo(listOf(APPLIED)))

        assertThat(sync().tasks.map { it.id }, not(hasItem(1002L)))
    }

    @Test
    fun `should reject a command for a task of another user`() {
        val othersTask = jdbc.queryForObject("SELECT UUID FROM TASK WHERE ID = 1004", UUID::class.java)!!

        assertThat(send(command(othersTask, mapOf("name" to "Mine"))), equalTo(listOf(REJECTED)))
        assertThat(jdbc.queryForObject("SELECT NAME FROM TASK WHERE ID = 1004", String::class.java), equalTo("Test task 3"))
    }

    @Test
    fun `should reject a new task without a name`() {
        assertThat(send(command(UUID.randomUUID(), mapOf("description" to "No name"))), equalTo(listOf(REJECTED)))
    }
}
