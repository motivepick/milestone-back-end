package org.motivepick.web

import com.github.springtestdbunit.DbUnitTestExecutionListener
import com.github.springtestdbunit.annotation.DatabaseOperation.DELETE_ALL
import com.github.springtestdbunit.annotation.DatabaseSetup
import com.github.springtestdbunit.annotation.DatabaseTearDown
import com.github.springtestdbunit.annotation.DbUnitConfiguration
import jakarta.transaction.Transactional
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.equalTo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.motivepick.domain.view.FeedbackRequest
import org.motivepick.repository.TaskRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.domain.Pageable
import org.springframework.http.HttpStatus
import org.springframework.security.test.context.support.WithMockUser
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestExecutionListeners
import org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS
import org.springframework.web.server.ResponseStatusException

@ActiveProfiles("test")
@SpringBootTest
@Transactional
@TestExecutionListeners(
    listeners = [DbUnitTestExecutionListener::class],
    mergeMode = MERGE_WITH_DEFAULTS
)
@WithMockUser("265508a4-2c3b-4d03-8eea-c536ad2e6a72")
@DatabaseSetup("/dbunit/tasks.xml")
@DatabaseTearDown("/dbunit/tasks.xml", type = DELETE_ALL)
@DbUnitConfiguration(databaseConnection = ["dbUnitDatabaseConnection"])
class FeedbackControllerIntegrationTest {

    companion object {
        private const val RECIPIENT_INBOX_ID = 1002L
    }

    @Autowired
    private lateinit var controller: FeedbackController

    @Autowired
    private lateinit var taskRepository: TaskRepository

    @Test
    fun `should put the feedback of a guest on top of the inbox of the recipient`() {
        val response = controller.send(FeedbackRequest(" The search is slow\non my phone ", " guest@example.com "))

        assertThat(response.statusCode, equalTo(HttpStatus.NO_CONTENT))
        val task = taskRepository.findInOrder(RECIPIENT_INBOX_ID, Pageable.ofSize(1)).content.first()
        assertThat(task.user.accountId, equalTo("1234567890"))
        assertThat(task.name, equalTo("Feedback: The search is slow"))
        assertThat(
            task.description,
            equalTo("The search is slow\non my phone\n\nFrom guest@example.com, a guest, account 265508a4-2c3b-4d03-8eea-c536ad2e6a72")
        )
    }

    @Test
    fun `should reject empty feedback`() {
        val error = assertThrows<ResponseStatusException> { controller.send(FeedbackRequest(" \n ")) }
        assertThat(error.statusCode, equalTo(HttpStatus.BAD_REQUEST))
    }
}
