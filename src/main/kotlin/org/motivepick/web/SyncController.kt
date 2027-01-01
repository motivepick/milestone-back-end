package org.motivepick.web

import org.motivepick.domain.view.SyncRequest
import org.motivepick.domain.view.SyncResultView
import org.motivepick.domain.view.SyncView
import org.motivepick.service.SyncCommandService
import org.motivepick.service.SyncEvents
import org.motivepick.service.SyncService
import org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE
import org.springframework.http.ResponseEntity
import org.springframework.http.ResponseEntity.ok
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter

@RestController
internal class SyncController(
    private val syncService: SyncService,
    private val syncCommandService: SyncCommandService,
    private val syncEvents: SyncEvents
) {

    @GetMapping("/sync")
    fun sync(@RequestParam("since", defaultValue = "0") since: Long): ResponseEntity<SyncView> =
        ok(syncService.findChangesSince(since))

    // The number of the user's last change now and after each commit, so the client knows when to pull
    @GetMapping("/sync/events", produces = [TEXT_EVENT_STREAM_VALUE])
    fun events(): SseEmitter {
        val userId = syncService.findCurrentUserId()
        return syncEvents.subscribe(userId) { syncService.findChangeSeq(userId) }
    }

    // The changes a client made, maybe offline. Then the client pulls the changes since the number it knew.
    @PostMapping("/sync")
    fun apply(@RequestBody request: SyncRequest): ResponseEntity<SyncResultView> =
        ok(syncCommandService.apply(request.commands))
}
