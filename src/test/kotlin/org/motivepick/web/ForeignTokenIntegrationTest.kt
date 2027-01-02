package org.motivepick.web

import com.github.springtestdbunit.DbUnitTestExecutionListener
import com.github.springtestdbunit.annotation.DatabaseOperation.DELETE_ALL
import com.github.springtestdbunit.annotation.DatabaseSetup
import com.github.springtestdbunit.annotation.DatabaseTearDown
import com.github.springtestdbunit.annotation.DbUnitConfiguration
import jakarta.servlet.http.Cookie
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.notNullValue
import org.junit.jupiter.api.Test
import org.motivepick.extensions.PathExtensions.readTextFromResource
import org.motivepick.repository.UserRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestExecutionListeners
import org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import kotlin.io.path.Path

// The devices keep the tokens signed with the old key after the key changes, the apps must see that they are logged out
@ActiveProfiles("test")
@SpringBootTest
@TestExecutionListeners(listeners = [DbUnitTestExecutionListener::class], mergeMode = MERGE_WITH_DEFAULTS)
@DatabaseSetup("/dbunit/tasks.xml")
@DatabaseTearDown("/dbunit/tasks.xml", type = DELETE_ALL)
@DbUnitConfiguration(databaseConnection = ["dbUnitDatabaseConnection"])
@AutoConfigureMockMvc
class ForeignTokenIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var userRepository: UserRepository

    private val tokenSignedWithOldKey = Cookie("Authorization", Path("token.signed-with-old-key.txt").readTextFromResource())

    @Test
    fun `should respond with 401 to a token signed with another key`() {
        mockMvc
            .perform(get("/user").cookie(tokenSignedWithOldKey))
            .andExpect(status().isUnauthorized())
    }

    @Test
    fun `should log out the owner of a token signed with another key without deleting the user it names`() {
        mockMvc
            .perform(get("/logout").cookie(tokenSignedWithOldKey))
            .andExpect(status().isFound())
            .andExpect(cookie().maxAge("Authorization", 0))

        assertThat(userRepository.findByAccountId("265508a4-2c3b-4d03-8eea-c536ad2e6a72"), notNullValue())
    }
}
