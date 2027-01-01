package org.motivepick.web

import com.github.springtestdbunit.DbUnitTestExecutionListener
import com.github.springtestdbunit.annotation.DatabaseOperation.DELETE_ALL
import com.github.springtestdbunit.annotation.DatabaseSetup
import com.github.springtestdbunit.annotation.DatabaseTearDown
import com.github.springtestdbunit.annotation.DbUnitConfiguration
import jakarta.servlet.http.Cookie
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.matchesPattern
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestExecutionListeners
import org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.net.URI
import java.net.URLEncoder

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@TestExecutionListeners(listeners = [DbUnitTestExecutionListener::class], mergeMode = MERGE_WITH_DEFAULTS)
@DatabaseSetup("/dbunit/tasks.xml")
@DatabaseTearDown("/dbunit/tasks.xml", type = DELETE_ALL)
@DbUnitConfiguration(databaseConnection = ["dbUnitDatabaseConnection"])
class TemporaryAccountControllerIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Test
    fun `should pass the token to the mobile app in the query, where its case is kept`() {
        val location = mockMvc.perform(get("/temporary/login").param("mobile", ""))
            .andExpect(status().isFound)
            .andReturn().response.redirectedUrl!!

        assertThat(location, matchesPattern("motive://login\\?token=[\\w-]+\\.[\\w-]+\\.[\\w-]+"))
        val token = URI(location).query.removePrefix("token=")
        mockMvc.perform(get("/user").cookie(Cookie("Authorization", URLEncoder.encode("Bearer $token", Charsets.UTF_8))))
            .andExpect(status().isOk)
    }
}
