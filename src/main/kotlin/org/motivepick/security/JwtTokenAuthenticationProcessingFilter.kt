package org.motivepick.security

import io.jsonwebtoken.JwtException
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.authentication.AuthenticationServiceException
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.Authentication
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.userdetails.User
import org.springframework.security.web.authentication.AbstractAuthenticationProcessingFilter
import org.springframework.security.web.util.matcher.RequestMatcher

const val JWT_TOKEN_COOKIE = "Authorization"
const val AUTHENTICATION_SCHEME = "Bearer"

class JwtTokenAuthenticationProcessingFilter(matcher: RequestMatcher,
        private val tokenService: JwtTokenService, private val accessTokenService: AccessTokenService) : AbstractAuthenticationProcessingFilter(matcher) {

    override fun attemptAuthentication(request: HttpServletRequest, response: HttpServletResponse): Authentication {
        val token = tokenService.lookupToken(request)
        return if (token.isBlank()) {
            throw BadCredentialsException("There is no JWT token in the request")
        } else {
            val accessToken = try {
                accessTokenService.authenticate(token)
            } catch (e: JwtException) {
                throw AuthenticationServiceException("Incorrect JWT token", e)
            }
            val authorities = listOf(SimpleGrantedAuthority("ROLE_USER"))
            val user = User
                .builder()
                .username(accessToken.accountId)
                .password("")
                .authorities(authorities)
                .build()
            // The ID of the token, so that the user sees which of the logins is this device
            UsernamePasswordAuthenticationToken(user, null, authorities).also { it.details = accessToken.tokenId }
        }
    }

    override fun successfulAuthentication(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain,
            authResult: Authentication) {
        val context = SecurityContextHolder.createEmptyContext()
        context.authentication = authResult
        SecurityContextHolder.setContext(context)
        chain.doFilter(request, response)
    }
}
