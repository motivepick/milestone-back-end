package org.motivepick.web

import org.motivepick.domain.view.SyncView
import org.motivepick.service.SyncService
import org.springframework.http.ResponseEntity
import org.springframework.http.ResponseEntity.ok
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
internal class SyncController(private val syncService: SyncService) {

    @GetMapping("/sync")
    fun sync(@RequestParam("since", defaultValue = "0") since: Long): ResponseEntity<SyncView> =
        ok(syncService.findChangesSince(since))
}
