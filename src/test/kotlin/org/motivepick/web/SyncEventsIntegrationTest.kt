package org.motivepick.web

import com.github.springtestdbunit.DbUnitTestExecutionListener
import com.github.springtestdbunit.annotation.DatabaseOperation.DELETE_ALL
import com.github.springtestdbunit.annotation.DatabaseSetup
import com.github.springtestdbunit.annotation.DatabaseTearDown
import com.github.springtestdbunit.annotation.DbUnitConfiguration
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.notNullValue
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Test
import org.motivepick.domain.entity.TokenClient.WEB
import org.motivepick.security.AccessTokenService
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestExecutionListeners
import org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.time.Duration
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit.SECONDS

// Over real HTTP, since the events go through the asynchronous request handling and after the commit
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = RANDOM_PORT)
@TestExecutionListeners(listeners = [DbUnitTestExecutionListener::class], mergeMode = MERGE_WITH_DEFAULTS)
@DatabaseSetup("/dbunit/tasks.xml")
@DatabaseTearDown("/dbunit/tasks.xml", type = DELETE_ALL)
@DbUnitConfiguration(databaseConnection = ["dbUnitDatabaseConnection"])
class SyncEventsIntegrationTest {

    companion object {
        // More than the connections in the pool
        private const val CLIENTS = 12
    }

    @LocalServerPort
    private var port = 0

    @Autowired
    private lateinit var accessTokenService: AccessTokenService

    private val http = HttpClient.newHttpClient()

    @Test
    fun `should send the number of the last change on connect and after each change of the user only`() {
        val data = LinkedBlockingQueue<String>()
        val stream = http.sendAsync(request("1234567890", "/sync/events").GET().build(), BodyHandlers.ofLines())
            .thenAccept { response -> response.body().filter { it.startsWith("data:") }.forEach { data.put(it.removePrefix("data:").trim()) } }

        assertThat(data.poll(10, SECONDS), equalTo("""{"seq":5}"""))

        rename("aae47dd3-32f1-415d-8bd8-4dc1086a6d10", 1004)
        rename("1234567890", 1002)
        assertThat(data.poll(10, SECONDS), equalTo("""{"seq":6}"""))
        assertThat(data.poll(1, SECONDS), nullValue())
        stream.cancel(true)
    }

    @Test
    fun `should not keep a database connection for each open client`() {
        val connected = LinkedBlockingQueue<String>()
        val streams = (1..CLIENTS).map {
            http.sendAsync(request("1234567890", "/sync/events").GET().build(), BodyHandlers.ofLines())
                .thenAccept { response -> response.body().filter { it.startsWith("data:") }.forEach { connected.put(it) } }
        }
        repeat(CLIENTS) { assertThat(connected.poll(10, SECONDS), notNullValue()) }

        val response = http.send(request("1234567890", "/tasks/1002").timeout(Duration.ofSeconds(5)).GET().build(), BodyHandlers.discarding())

        assertThat(response.statusCode(), equalTo(200))
        streams.forEach { it.cancel(true) }
    }

    private fun rename(accountId: String, taskId: Long) {
        val request = request(accountId, "/tasks/$taskId").header("Content-Type", "application/json").PUT(BodyPublishers.ofString("""{"name":"Renamed"}""")).build()
        assertThat(http.send(request, BodyHandlers.discarding()).statusCode(), equalTo(200))
    }

    private fun request(accountId: String, path: String): HttpRequest.Builder {
        val cookie = URLEncoder.encode("Bearer ${accessTokenService.issue(accountId, WEB, null)}", Charsets.UTF_8)
        return HttpRequest.newBuilder(URI("http://localhost:$port$path")).header("Cookie", "Authorization=$cookie")
    }
}
