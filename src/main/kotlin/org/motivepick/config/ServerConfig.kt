package org.motivepick.config

import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Configuration

@Configuration
class ServerConfig(

    @Value("\${oauth.redirect.base.url}")
    val oauthRedirectBaseUrl: String,

    @Value("\${authentication.success.url.web}")
    val authenticationSuccessUrlWeb: String,

    @Value("\${authentication.success.url.mobile}")
    val authenticationSuccessUrlMobile: String,

    @Value("\${logout.success.url}")
    val logoutSuccessUrl: String,

    @Value("\${cookie.domain}")
    val cookieDomain: String,

    @Value("\${cookie.secure}")
    val cookieSecure: Boolean
)
