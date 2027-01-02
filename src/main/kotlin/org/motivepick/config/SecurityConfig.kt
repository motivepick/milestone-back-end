package org.motivepick.config

import org.motivepick.security.AccessTokenService
import org.motivepick.security.JwtTokenAuthenticationProcessingFilter
import org.motivepick.security.JwtTokenService
import org.motivepick.service.UserService
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy.STATELESS
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import org.springframework.security.web.util.matcher.OrRequestMatcher
import org.springframework.security.web.util.matcher.RequestMatcher

@Configuration
@EnableWebSecurity
internal class SecurityConfig {

    companion object {
        private val ANONYMOUS_URIS = arrayOf(
            "/actuator/health",
            "/oauth2/authorization/github",
            "/oauth2/authorization/github/callback",
            "/temporary/login",
            "/cli/token",
            "/error",
            "/error/**",
            "/swagger-ui/**",
            "/v3/api-docs/**",
            "/favicon.ico"
        )
    }

    @Autowired
    private lateinit var jwtTokenService: JwtTokenService

    @Autowired
    private lateinit var accessTokenService: AccessTokenService

    @Autowired
    private lateinit var userService: UserService

    @Autowired
    private lateinit var cookieFactory: CookieFactory

    @Autowired
    private lateinit var config: ServerConfig

    @Bean
    fun filterChain(http: HttpSecurity): SecurityFilterChain = http
        // No CORS: the Web app passes the requests at its own origin to the back end, so the browser makes no cross-origin ones
        .sessionManagement {
            it.sessionCreationPolicy(STATELESS)
        }
        .authorizeHttpRequests {
            it.requestMatchers(*ANONYMOUS_URIS).permitAll().anyRequest().authenticated()
        }
        .addFilterBefore(jwtTokenAuthenticationProcessingFilter(), UsernamePasswordAuthenticationFilter::class.java)
        .csrf {
            // TODO implement CSRF protection
            it.disable()
        }
        .logout {
            it.addLogoutHandler(CustomLogoutHandler(jwtTokenService, accessTokenService, userService, cookieFactory))
                .logoutSuccessUrl(config.logoutSuccessUrl)
        }
        .build()

    private fun jwtTokenAuthenticationProcessingFilter(): JwtTokenAuthenticationProcessingFilter {
        val anonymousMatcher = OrRequestMatcher(ANONYMOUS_URIS.map { PathPatternRequestMatcher.withDefaults().matcher(it) })
        val requestMatcher = RequestMatcher { !anonymousMatcher.matches(it) }
        return JwtTokenAuthenticationProcessingFilter(requestMatcher, jwtTokenService, accessTokenService)
    }
}
