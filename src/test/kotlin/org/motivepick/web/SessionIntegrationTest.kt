package org.motivepick.web

import com.github.springtestdbunit.DbUnitTestExecutionListener
import com.github.springtestdbunit.annotation.DatabaseOperation.DELETE_ALL
import com.github.springtestdbunit.annotation.DatabaseSetup
import com.github.springtestdbunit.annotation.DatabaseTearDown
import com.github.springtestdbunit.annotation.DbUnitConfiguration
import jakarta.servlet.http.Cookie
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsInAnyOrder
import org.junit.jupiter.api.Test
import org.motivepick.domain.entity.TokenClient.CLI
import org.motivepick.domain.entity.TokenClient.WEB
import org.motivepick.extensions.PathExtensions.readTextFromResource
import org.motivepick.security.AccessTokenService
import org.motivepick.security.JwtTokenService
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestExecutionListeners
import org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.net.URLEncoder
import kotlin.io.path.Path

@ActiveProfiles("test")
@SpringBootTest
@TestExecutionListeners(listeners = [DbUnitTestExecutionListener::class], mergeMode = MERGE_WITH_DEFAULTS)
@DatabaseSetup("/dbunit/tasks.xml")
@DatabaseTearDown("/dbunit/tasks.xml", type = DELETE_ALL)
@DbUnitConfiguration(databaseConnection = ["dbUnitDatabaseConnection"])
@AutoConfigureMockMvc
class SessionIntegrationTest {

    companion object {
        private const val ACCOUNT_ID = "aae47dd3-32f1-415d-8bd8-4dc1086a6d10"
    }

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var accessTokenService: AccessTokenService

    @Autowired
    private lateinit var jwtTokenService: JwtTokenService

    // From before the logins were kept, it has no ID
    private val oldToken = Cookie("Authorization", Path("token.aae47dd3-32f1-415d-8bd8-4dc1086a6d10.txt").readTextFromResource())

    @Test
    fun `should list the logins of the user and mark the one of this device`() {
        val laptop = logIn(ACCOUNT_ID, "Safari")
        logIn(ACCOUNT_ID, "MCP", cli = true)
        logIn("1234567890", "Someone else")

        mockMvc.perform(get("/sessions").cookie(laptop))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[*].device", containsInAnyOrder("Safari", "MCP")))
            .andExpect(jsonPath("$[?(@.current == true)].device", contains("Safari")))
    }

    @Test
    fun `should log out another device of the user`() {
        val laptop = logIn(ACCOUNT_ID, "Safari")
        val mcp = logIn(ACCOUNT_ID, "MCP", cli = true)

        mockMvc.perform(delete("/sessions/${idOf(mcp)}").cookie(laptop)).andExpect(status().isNoContent())

        mockMvc.perform(get("/user").cookie(mcp)).andExpect(status().isUnauthorized())
        mockMvc.perform(get("/user").cookie(laptop)).andExpect(status().isOk())
    }

    @Test
    fun `should not log out a device of another user`() {
        val laptop = logIn(ACCOUNT_ID, "Safari")
        val someoneElse = logIn("1234567890", "Someone else")

        mockMvc.perform(delete("/sessions/${idOf(someoneElse)}").cookie(laptop)).andExpect(status().isNotFound())

        mockMvc.perform(get("/user").cookie(someoneElse)).andExpect(status().isOk())
    }

    @Test
    fun `should log out every other device, including the tokens from before the logins were kept`() {
        val laptop = logIn(ACCOUNT_ID, "Safari")
        val mcp = logIn(ACCOUNT_ID, "MCP", cli = true)
        mockMvc.perform(get("/user").cookie(oldToken)).andExpect(status().isOk())

        mockMvc.perform(delete("/sessions").cookie(laptop)).andExpect(status().isNoContent())

        mockMvc.perform(get("/user").cookie(mcp)).andExpect(status().isUnauthorized())
        mockMvc.perform(get("/user").cookie(oldToken)).andExpect(status().isUnauthorized())
        mockMvc.perform(get("/user").cookie(laptop)).andExpect(status().isOk())
    }

    @Test
    fun `should revoke the token of a device that logs out, so a copy of it is of no use`() {
        val laptop = logIn(ACCOUNT_ID, "Safari")

        mockMvc.perform(get("/logout").cookie(laptop)).andExpect(status().isFound())

        mockMvc.perform(get("/user").cookie(laptop)).andExpect(status().isUnauthorized())
    }

    @Test
    fun `should not accept a token whose login belongs to another user`() {
        val someoneElse = logIn("1234567890", "Someone else")
        val token = jwtTokenService.createAccessJwtToken(ACCOUNT_ID, idOf(someoneElse))

        mockMvc.perform(get("/user").cookie(Cookie("Authorization", URLEncoder.encode("Bearer $token", Charsets.UTF_8))))
            .andExpect(status().isUnauthorized())
    }

    private fun logIn(accountId: String, device: String, cli: Boolean = false): Cookie {
        val token = accessTokenService.issue(accountId, if (cli) CLI else WEB, device)
        return Cookie("Authorization", URLEncoder.encode("Bearer $token", Charsets.UTF_8))
    }

    private fun idOf(cookie: Cookie): String =
        jwtTokenService.extractClaims(cookie.value.removePrefix("Bearer+")).payload.id
}
