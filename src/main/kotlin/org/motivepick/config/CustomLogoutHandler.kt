package org.motivepick.config

import io.jsonwebtoken.JwtException
import org.motivepick.security.AccessTokenService
import org.motivepick.security.JWT_TOKEN_COOKIE
import org.motivepick.security.JwtTokenService
import org.motivepick.service.UserService
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.security.core.Authentication
import org.springframework.security.web.authentication.logout.LogoutHandler
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse

/**
 * Spring-provided logout handler that suppose to delete cookie does not delete them, so using custom one.
 * Also, the custom logout handler revokes the token and deletes temporary user with tasks on logout.
 */
internal class CustomLogoutHandler(private val tokenService: JwtTokenService, private val accessTokenService: AccessTokenService,
        private val userService: UserService,
        private val cookieFactory: CookieFactory) : LogoutHandler {

    private val logger: Logger = LoggerFactory.getLogger(CustomLogoutHandler::class.java)

    override fun logout(request: HttpServletRequest, response: HttpServletResponse, authentication: Authentication?) {
        try {
            val token = tokenService.lookupToken(request)
            if (token.isBlank()) {
                logger.warn("Cannot delete temporary user since cannot find the JWT token, the user will not be deleted")
            } else {
                val accessToken = accessTokenService.authenticate(token)
                accessToken.tokenId?.let { accessTokenService.revoke(accessToken.accountId, it) }
                userService.deleteTemporaryUserWithTasks(accessToken.accountId)
            }
        } catch (e: JwtException) {
            logger.warn("Cannot delete temporary user since the JWT token is incorrect, the user will not be deleted", e)
        } finally {
            response.addCookie(cookieFactory.cookie(JWT_TOKEN_COOKIE, 0))
        }
    }
}
