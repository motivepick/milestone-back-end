package org.motivepick.web

import com.github.springtestdbunit.DbUnitTestExecutionListener
import com.github.springtestdbunit.annotation.DatabaseOperation.DELETE_ALL
import com.github.springtestdbunit.annotation.DatabaseSetup
import com.github.springtestdbunit.annotation.DatabaseTearDown
import com.github.springtestdbunit.annotation.DbUnitConfiguration
import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import jakarta.persistence.PersistenceContext
import jakarta.persistence.EntityListeners
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.*
import org.junit.jupiter.api.Test
import org.motivepick.domain.entity.AccessTokenEntity
import org.motivepick.domain.entity.ChangeStamper
import org.motivepick.domain.entity.Synced
import org.motivepick.domain.entity.TaskListType.*
import org.motivepick.domain.view.MoveTaskRequest
import org.motivepick.domain.view.SyncView
import org.motivepick.domain.view.UpdateTaskRequest
import org.motivepick.repository.TaskRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.security.test.context.support.WithMockUser
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestExecutionListeners
import org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.TimeoutException
import kotlin.test.assertFailsWith

// Not transactional: each request is a transaction of its own, like in production, and gets a number of its own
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
class SyncControllerIntegrationTest {

    @Autowired
    private lateinit var syncController: SyncController

    @Autowired
    private lateinit var taskController: TaskController

    @Autowired
    private lateinit var taskListController: TaskListController

    @Autowired
    private lateinit var taskRepository: TaskRepository

    @Autowired
    private lateinit var transactionTemplate: TransactionTemplate

    @Autowired
    private lateinit var entityManagerFactory: EntityManagerFactory

    @PersistenceContext
    private lateinit var entityManager: EntityManager

    private fun sync(since: Long): SyncView = syncController.sync(since).body!!

    private fun rename(id: Long, name: String) = taskController.update(id, UpdateTaskRequest().also { it.name = name })

    @Test
    fun `should return all the tasks and lists of the user the first time`() {
        val sync = sync(0)

        assertThat(sync.full, equalTo(true))
        assertThat(sync.tasks.map { it.id }, containsInAnyOrder(1002L, 1003L))
        assertThat(listOf(INBOX, CLOSED, SCHEDULE).map { it to sync.ids(it) }, contains(INBOX to listOf(1002L), CLOSED to listOf(1003L), SCHEDULE to listOf(1002L)))
        assertThat(sync.tasks.first { it.id == 1002L }.listId, equalTo(1002L))
    }

    @Test
    fun `should return only what changed since the given number`() {
        val full = sync(0)
        val start = full.seq

        rename(1002, "Renamed")
        val renamed = sync(start)
        assertThat(renamed.full, equalTo(false))
        assertThat(renamed.tasks.map { it.id to it.name }, contains(1002L to "Renamed"))
        assertThat(renamed.lists, empty())
        assertThat(renamed.seq, greaterThan(start))

        taskController.close(1002)
        val closed = sync(renamed.seq)
        // Only the task changes: its list and its key put it on top of the closed ones
        assertThat(closed.tasks.map { Triple(it.id, it.closed, it.listId) }, contains(Triple(1002L, true, full.lists.first { it.type == CLOSED }.id)))
        assertThat(closed.tasks.first().orderKey!! < full.tasks.first { it.id == 1003L }.orderKey!!, equalTo(true))
        assertThat(closed.lists, empty())

        assertThat(sync(closed.seq).tasks, empty())
    }

    @Test
    fun `should return a deleted task as deleted, so the client removes it`() {
        val start = sync(0).seq

        taskController.delete(1003)

        assertThat(sync(start).tasks.map { it.id to it.deleted }, contains(1003L to true))
        assertThat(sync(0).tasks.map { it.id }, contains(1002L))
    }

    @Test
    fun `should return a moved task together with a new list`() {
        val start = sync(0).seq

        taskListController.moveTask(MoveTaskRequest().also {
            it.sourceListId = INBOX
            it.taskId = 1002
            it.destinationListId = LATER
            it.destinationIndex = 0
        })

        val moved = sync(start)
        val later = moved.lists.first { it.type == LATER }
        assertThat(moved.tasks.map { it.id to it.listId }, contains(1002L to later.id))
        // The list of later is new to the user
        assertThat(moved.lists.map { it.type }, contains(LATER))
    }

    @Test
    fun `should start over if the client knows a number the server does not`() {
        assertThat(sync(1000).full, equalTo(true))
    }

    @Test
    fun `should not let a change with a smaller number be committed after a change with a bigger one`() {
        val firstChanged = CountDownLatch(1)
        val firstMayCommit = CountDownLatch(1)
        val first = CompletableFuture.runAsync {
            transactionTemplate.executeWithoutResult {
                taskRepository.findById(1002).get().name = "First"
                entityManager.flush()
                firstChanged.countDown()
                firstMayCommit.await()
            }
        }
        firstChanged.await()
        val second = CompletableFuture.runAsync {
            transactionTemplate.executeWithoutResult {
                taskRepository.findById(1003).get().name = "Second"
                entityManager.flush()
            }
        }

        // The second change waits for the first one, otherwise a client could see it, remember its number and never get the first one
        assertFailsWith<TimeoutException> { second.get(1, SECONDS) }
        firstMayCommit.countDown()
        first.get(10, SECONDS)
        second.get(10, SECONDS)

        val seqs = taskRepository.findAllById(listOf(1002, 1003)).associate { it.id to it.changedSeq }
        assertThat(seqs[1003L]!!, greaterThan(seqs[1002L]!!))
    }

    @Test
    fun `should number the changes of every entity of a user, so no change is missed by the clients`() {
        val entitiesOfUsers = entityManagerFactory.metamodel.entities
            .map { it.javaType }
            .filter { type -> entityManagerFactory.metamodel.entity(type).attributes.any { it.name == "user" } }
            // The logins are read from the back end every time, the devices do not keep them
            .filter { it != AccessTokenEntity::class.java }

        assertThat(entitiesOfUsers, not(empty()))
        entitiesOfUsers.forEach {
            assertThat("$it is synced", Synced::class.java.isAssignableFrom(it), equalTo(true))
            assertThat("$it is numbered", it.getAnnotation(EntityListeners::class.java)?.value?.toList(), hasItem(ChangeStamper::class))
        }
    }
}
