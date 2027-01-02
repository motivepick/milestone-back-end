package org.motivepick.security

import io.jsonwebtoken.Claims
import io.jsonwebtoken.Jws
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.MalformedJwtException
import io.jsonwebtoken.io.Decoders
import io.jsonwebtoken.security.Keys
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.net.URLDecoder.decode
import java.time.Duration
import java.time.Instant
import java.util.*
import javax.crypto.SecretKey

private const val LOGIN_CODE_AUDIENCE = "cli-login"
private val LOGIN_CODE_LIFETIME = Duration.ofMinutes(1)

@Component
class JwtTokenService(
    @Value("\${jwt.token.issuer}")
    private val tokenIssuer: String,

    @Value("\${jwt.token.signing.key}")
    private val tokenSigningKey: String
) {
    private val jwtTokenRegex = "$AUTHENTICATION_SCHEME\\s+(?<token>.*)".toRegex()

    // Lazy, so that the tests of the other methods need no key. A key shorter than 512 bits fails here
    private val signingKey: SecretKey by lazy { Keys.hmacShaKeyFor(Decoders.BASE64.decode(tokenSigningKey)) }

    /** Use [AccessTokenService.issue], so that the token can be revoked. */
    fun createAccessJwtToken(accountId: String, tokenId: String): String =
        Jwts.builder()
            .subject(accountId)
            .id(tokenId)
            .claim("scopes", listOf("ROLE_USER"))
            .issuer(tokenIssuer)
            .issuedAt(Date())
            .signWith(signingKey, Jwts.SIG.HS512)
            .compact()

    fun extractClaims(token: String): Jws<Claims> =
        Jwts.parser().verifyWith(signingKey).build().parseSignedClaims(token).also {
            if (!it.payload.audience.isNullOrEmpty()) throw MalformedJwtException("Not an access token")
        }

    /** Goes to a command line tool in the URL, so it lives a minute and is good only to get the token with. */
    fun createLoginCode(accountId: String): String {
        val now = Instant.now()
        return Jwts.builder()
            .subject(accountId)
            .audience().add(LOGIN_CODE_AUDIENCE).and()
            .issuer(tokenIssuer)
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plus(LOGIN_CODE_LIFETIME)))
            .signWith(signingKey, Jwts.SIG.HS512)
            .compact()
    }

    fun accountIdOfLoginCode(code: String): String =
        Jwts.parser().verifyWith(signingKey).requireAudience(LOGIN_CODE_AUDIENCE).build().parseSignedClaims(code).payload.subject

    fun lookupToken(request: HttpServletRequest): String {
        val value = decode(request.cookies?.find { it.name == JWT_TOKEN_COOKIE }?.value ?: "", Charsets.UTF_8)
        return jwtTokenRegex.find(value)?.groups?.get("token")?.value ?: ""
    }
}
