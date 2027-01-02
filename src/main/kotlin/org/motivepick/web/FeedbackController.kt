package org.motivepick.web

import org.motivepick.domain.view.FeedbackRequest
import org.motivepick.service.FeedbackService
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
internal class FeedbackController(private val feedbackService: FeedbackService) {

    @PostMapping("/feedback")
    fun send(@RequestBody request: FeedbackRequest): ResponseEntity<Unit> {
        feedbackService.send(request)
        return ResponseEntity.noContent().build()
    }
}
