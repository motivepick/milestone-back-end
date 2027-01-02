package org.motivepick.domain.view

import org.motivepick.domain.entity.TokenClient
import java.time.OffsetDateTime

data class SessionView(
    val id: String,
    val client: TokenClient,
    val device: String?,
    val created: OffsetDateTime,
    val lastUsed: OffsetDateTime,
    val current: Boolean
)
