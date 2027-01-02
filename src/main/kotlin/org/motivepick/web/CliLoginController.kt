package org.motivepick.web

import io.jsonwebtoken.JwtException
import jakarta.servlet.http.HttpServletRequest
import org.motivepick.domain.entity.TokenClient.CLI
import org.motivepick.security.AccessTokenService
import org.motivepick.security.JwtTokenService
import org.springframework.http.HttpStatus.UNAUTHORIZED
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** A command line tool, e.g. the MCP server, changes the code from the login (see `cli` in the login) for the token. */
@RestController
internal class CliLoginController(private val tokenService: JwtTokenService, private val accessTokenService: AccessTokenService) {

    @PostMapping("/cli/token")
    fun token(@RequestParam code: String, request: HttpServletRequest): ResponseEntity<Map<String, String>> =
        try {
            val accountId = tokenService.accountIdOfLoginCode(code)
            ResponseEntity.ok(mapOf("token" to accessTokenService.issue(accountId, CLI, request.getHeader("User-Agent"))))
        } catch (e: JwtException) {
            ResponseEntity.status(UNAUTHORIZED).build()
        }
}
