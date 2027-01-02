package org.motivepick.service

import io.jsonwebtoken.JwtException
import org.motivepick.config.CookieFactory
import org.motivepick.config.Oauth2Config
import org.motivepick.config.ServerConfig
import org.motivepick.domain.entity.LoginStateEntity
import org.motivepick.repository.LoginStateRepository
import org.motivepick.security.AbstractOauth2Client
import org.springframework.security.authentication.AuthenticationServiceException
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.util.UriComponentsBuilder
import java.util.*
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.motivepick.security.JwtTokenService

internal abstract class AbstractOauth2LoginService<T>(
    private val config: Oauth2Config,
    private val oauth2Client: AbstractOauth2Client<T>,
    private val serverConfig: ServerConfig,
    private val cookieFactory: CookieFactory,
    private val loginStateRepository: LoginStateRepository,
    private val userService: UserService,
    private val tokenService: JwtTokenService
) : Oauth2LoginService {

    @Transactional
    override fun login(request: HttpServletRequest, response: HttpServletResponse) {
        val uuid = UUID.randomUUID().toString()
        val state = Base64.getEncoder().encodeToString(uuid.toByteArray())
        val mobile = request.getParameter("mobile") != null
        loginStateRepository.save(LoginStateEntity(uuid, mobile))

        val redirectUrl = redirectUri(request) + "/callback"

        val authorizationUri = UriComponentsBuilder.fromUriString(config.userAuthorizationUri)
            .queryParam("client_id", config.clientId)
            .queryParam("redirect_uri", redirectUrl)
            .queryParam("state", state)
            .toUriString()

        response.sendRedirect(authorizationUri)
    }

    @Transactional
    override fun loginCallback(request: HttpServletRequest, response: HttpServletResponse) {
        val locale = request.locale
        val code = request.getParameter("code")
        val stateUuid = String(Base64.getDecoder().decode(request.getParameter("state")))
        val state = loginStateRepository.findByStateUuid(stateUuid)
            .orElseThrow { AuthenticationServiceException("Provided state is incorrect or expired") }

        val redirectUrl = redirectUri(request)
        val oAuth2Profile = oauth2Client.fetchUserProfile(code, redirectUrl)
        val currentAccountId = extractCurrentAccountId(request)
        userService.createUserWithTasksIfNotExists(currentAccountId, oAuth2Profile, locale.language)
        val jwtToken = tokenService.createAccessJwtToken(oAuth2Profile.id)

        if (state.mobile) {
            response.sendRedirect(serverConfig.authenticationSuccessUrlMobile + jwtToken)
        } else {
            response.addCookie(cookieFactory.cookie(jwtToken))
            response.sendRedirect(serverConfig.authenticationSuccessUrlWeb)
        }

        loginStateRepository.deleteByStateUuid(stateUuid)
    }

    // An incorrect token, e.g. signed with an old key, is no one, the user logs in as if there were no token
    private fun extractCurrentAccountId(request: HttpServletRequest): String {
        val token = tokenService.lookupToken(request)
        if (token.isBlank()) return ""
        return try {
            tokenService.extractClaims(token).payload.subject ?: ""
        } catch (e: JwtException) {
            ""
        }
    }

    /**
     * The URI the OAuth provider sends the user back to. It starts with the configured URL and not with the host of the
     * request, because the requests come through the proxy of the Web app, and the providers accept only the registered URIs.
     */
    private fun redirectUri(request: HttpServletRequest): String = serverConfig.oauthRedirectBaseUrl + request.requestURI
}
