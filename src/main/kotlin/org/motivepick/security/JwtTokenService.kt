package org.motivepick.security

import io.jsonwebtoken.Claims
import io.jsonwebtoken.Jws
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.io.Decoders
import io.jsonwebtoken.security.Keys
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.net.URLDecoder.decode
import java.util.*
import javax.crypto.SecretKey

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

    fun createAccessJwtToken(accountId: String): String =
        Jwts.builder()
            .subject(accountId)
            .claim("scopes", listOf("ROLE_USER"))
            .issuer(tokenIssuer)
            .issuedAt(Date())
            .signWith(signingKey, Jwts.SIG.HS512)
            .compact()

    fun extractClaims(token: String): Jws<Claims> = Jwts.parser().verifyWith(signingKey).build().parseSignedClaims(token)

    fun lookupToken(request: HttpServletRequest): String {
        val value = decode(request.cookies?.find { it.name == JWT_TOKEN_COOKIE }?.value ?: "", Charsets.UTF_8)
        return jwtTokenRegex.find(value)?.groups?.get("token")?.value ?: ""
    }
}
