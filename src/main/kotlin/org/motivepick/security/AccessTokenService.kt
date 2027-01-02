package org.motivepick.security

import io.jsonwebtoken.JwtException
import org.motivepick.domain.entity.AccessTokenEntity
import org.motivepick.domain.entity.TokenClient
import org.motivepick.repository.AccessTokenRepository
import org.motivepick.repository.UserRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.*

private const val DEVICE_LIMIT = 255

// Often enough to tell a device in use from a forgotten one, rarely enough that reading the tasks does not write every time
private val LAST_USED_PRECISION = Duration.ofHours(1)

class RevokedTokenException : JwtException("The token is revoked")

/** [tokenId] is null for the tokens from before the logins were kept, see [AccessTokenEntity]. */
data class AccessToken(val accountId: String, val tokenId: String?)

@Service
class AccessTokenService(
    private val jwtTokenService: JwtTokenService,
    private val accessTokenRepository: AccessTokenRepository,
    private val userRepository: UserRepository
) {

    @Transactional
    fun issue(accountId: String, client: TokenClient, device: String?): String {
        val user = userRepository.findByAccountId(accountId) ?: throw IllegalStateException("No user $accountId to log in")
        val tokenId = UUID.randomUUID().toString()
        accessTokenRepository.save(AccessTokenEntity(user, tokenId, client, device?.take(DEVICE_LIMIT)))
        return jwtTokenService.createAccessJwtToken(accountId, tokenId)
    }

    /** The token if it is signed by us and not revoked, otherwise a [JwtException], which leaves the transaction of the caller be. */
    @Transactional(noRollbackFor = [JwtException::class])
    fun authenticate(token: String): AccessToken {
        val claims = jwtTokenService.extractClaims(token).payload
        val accountId = claims.subject
        val tokenId = claims.id
        if (tokenId == null) {
            if (userRepository.findOldTokensRevoked(accountId) == true) throw RevokedTokenException()
        } else {
            val login = accessTokenRepository.findByTokenId(tokenId)
            if (login == null || login.user.accountId != accountId) throw RevokedTokenException()
            val now = LocalDateTime.now(ZoneOffset.UTC)
            if (login.lastUsed < now - LAST_USED_PRECISION) login.lastUsed = now
        }
        return AccessToken(accountId, tokenId)
    }

    @Transactional
    fun revoke(accountId: String, tokenId: String): Boolean = accessTokenRepository.deleteByAccountIdAndTokenId(accountId, tokenId) > 0

    /** Including the tokens from before the logins were kept, so a token without an ID logs out too. */
    @Transactional
    fun revokeAllBut(accountId: String, keptTokenId: String?) {
        accessTokenRepository.deleteAllButOne(accountId, keptTokenId ?: "")
        userRepository.revokeOldTokens(accountId)
    }

    @Transactional(readOnly = true)
    fun findAll(accountId: String): List<AccessTokenEntity> = accessTokenRepository.findAllByUserAccountIdOrderByLastUsedDesc(accountId)
}
