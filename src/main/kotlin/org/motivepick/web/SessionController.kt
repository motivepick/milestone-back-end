package org.motivepick.web

import org.motivepick.domain.view.SessionView
import org.motivepick.security.AccessTokenService
import org.motivepick.security.CurrentUser
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController
import java.time.ZoneOffset.UTC

/** The devices the user is logged in on, so that a lost phone or a leaked token can be logged out. */
@RestController
internal class SessionController(private val accessTokenService: AccessTokenService, private val currentUser: CurrentUser) {

    @GetMapping("/sessions")
    fun list(): List<SessionView> {
        val current = currentUser.getTokenId()
        return accessTokenService.findAll(currentUser.getAccountId()).map {
            SessionView(it.tokenId, it.client, it.device, it.created.atOffset(UTC), it.lastUsed.atOffset(UTC), it.tokenId == current)
        }
    }

    @DeleteMapping("/sessions/{id}")
    fun logOut(@PathVariable id: String): ResponseEntity<Unit> =
        if (accessTokenService.revoke(currentUser.getAccountId(), id)) ResponseEntity.noContent().build() else ResponseEntity.notFound().build()

    @DeleteMapping("/sessions")
    fun logOutOthers(): ResponseEntity<Unit> {
        accessTokenService.revokeAllBut(currentUser.getAccountId(), currentUser.getTokenId())
        return ResponseEntity.noContent().build()
    }
}
