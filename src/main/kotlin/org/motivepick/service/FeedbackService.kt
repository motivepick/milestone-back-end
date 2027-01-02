package org.motivepick.service

import org.motivepick.domain.view.CreateTaskRequest
import org.motivepick.domain.view.FeedbackRequest
import org.motivepick.repository.UserRepository
import org.motivepick.security.CurrentUser
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus.BAD_REQUEST
import org.springframework.http.HttpStatus.TOO_MANY_REQUESTS
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.time.Clock

private const val TEXT_LIMIT = 10000
private const val EMAIL_LIMIT = 320
private const val NAME_LIMIT = 200

/** The feedback goes as a task to the Milestone of the recipient, so that they see it where they look anyway. */
@Service
internal class FeedbackService(
    @Value("\${feedback.recipient.account-id:}") private val recipientAccountId: String,
    @Value("\${feedback.limit-per-hour:20}") limitPerHour: Int,
    private val taskService: TaskService,
    private val userRepository: UserRepository,
    private val currentUser: CurrentUser
) {

    private val logger = LoggerFactory.getLogger(FeedbackService::class.java)

    private val limit = FeedbackLimit(limitPerHour, Clock.systemUTC())

    fun send(request: FeedbackRequest) {
        val text = request.text.trim()
        val email = request.email?.trim()?.ifEmpty { null }
        if (text.isEmpty() || text.length > TEXT_LIMIT || (email?.length ?: 0) > EMAIL_LIMIT) {
            throw ResponseStatusException(BAD_REQUEST, "The feedback must be 1 to $TEXT_LIMIT characters, the email up to $EMAIL_LIMIT")
        }
        if (!limit.tryTake()) throw ResponseStatusException(TOO_MANY_REQUESTS, "Too much feedback this hour")

        val accountId = currentUser.getAccountId()
        val sender = userRepository.findByAccountId(accountId)
        val from = listOfNotNull(email, if (sender?.temporary != false) "a guest" else sender.name, "account $accountId").joinToString(", ")
        val task = CreateTaskRequest("Feedback: " + text.lineSequence().first().take(NAME_LIMIT))
        task.description = "$text\n\nFrom $from"
        if (recipientAccountId.isEmpty()) {
            logger.warn("No recipient of the feedback, it is lost: {}", task.description)
            return
        }
        taskService.createTaskFor(recipientAccountId, task)
    }
}
