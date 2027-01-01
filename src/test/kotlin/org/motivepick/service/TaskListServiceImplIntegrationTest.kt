package org.motivepick.service

import com.github.springtestdbunit.DbUnitTestExecutionListener
import com.github.springtestdbunit.annotation.DatabaseOperation.DELETE_ALL
import com.github.springtestdbunit.annotation.DatabaseSetup
import com.github.springtestdbunit.annotation.DatabaseTearDown
import com.github.springtestdbunit.annotation.DbUnitConfiguration
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.motivepick.domain.entity.TaskListType
import org.motivepick.domain.entity.TaskListType.CLOSED
import org.motivepick.domain.entity.TaskListType.INBOX
import org.motivepick.domain.view.CreateTaskRequest
import org.motivepick.repository.TaskListRepository
import org.motivepick.repository.TaskRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.domain.Pageable
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.test.context.support.WithMockUser
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestExecutionListeners
import org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS

// Not transactional: each change is a transaction of its own, like concurrent requests in production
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
class TaskListServiceImplIntegrationTest {

    @Autowired
    private lateinit var taskListRepository: TaskListRepository

    @Autowired
    private lateinit var taskRepository: TaskRepository

    @Autowired
    private lateinit var taskListService: TaskListService

    @Autowired
    private lateinit var taskService: TaskService

    @Autowired
    private lateinit var transactionTemplate: TransactionTemplate

    @Test
    fun `should keep both changes when a task is created while another one is being closed`() {
        val securityContext = SecurityContextHolder.getContext()
        val closed = CountDownLatch(1)
        val closingMayCommit = CountDownLatch(1)
        val closing = CompletableFuture.runAsync {
            SecurityContextHolder.setContext(securityContext)
            transactionTemplate.executeWithoutResult {
                taskListService.closeTask(1002)
                closed.countDown()
                closingMayCommit.await()
            }
        }
        closed.await()
        val creating = CompletableFuture.supplyAsync {
            SecurityContextHolder.setContext(securityContext)
            taskService.createTask(CreateTaskRequest("New task"))
        }
        Thread.sleep(500) // Lets the creation read the lists if nothing stops it
        closingMayCommit.countDown()
        closing.get(10, SECONDS)
        val created = creating.get(10, SECONDS)

        assertThat(orderedIds(INBOX)).containsExactly(created.id)
        assertThat(orderedIds(CLOSED)).containsExactly(1002L, 1003L)
    }

    private fun orderedIds(type: TaskListType) = transactionTemplate.execute {
        taskRepository.findInOrder(taskListRepository.findByUserAccountIdAndType("1234567890", type)!!.id, Pageable.unpaged()).content.map { it.id }
    }!!
}
