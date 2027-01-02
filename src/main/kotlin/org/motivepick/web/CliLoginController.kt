package org.motivepick.web

import io.jsonwebtoken.JwtException
import org.motivepick.security.JwtTokenService
import org.springframework.http.HttpStatus.UNAUTHORIZED
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** A command line tool, e.g. the MCP server, changes the code from the login (see `cli` in the login) for the token. */
@RestController
internal class CliLoginController(private val tokenService: JwtTokenService) {

    @PostMapping("/cli/token")
    fun token(@RequestParam code: String): ResponseEntity<Map<String, String>> =
        try {
            ResponseEntity.ok(mapOf("token" to tokenService.createAccessJwtToken(tokenService.accountIdOfLoginCode(code))))
        } catch (e: JwtException) {
            ResponseEntity.status(UNAUTHORIZED).build()
        }
}
