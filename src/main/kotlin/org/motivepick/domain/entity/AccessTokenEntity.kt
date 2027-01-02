package org.motivepick.domain.entity

import jakarta.persistence.*
import jakarta.persistence.EnumType.STRING
import jakarta.persistence.FetchType.LAZY
import java.time.LocalDateTime
import java.time.ZoneOffset

enum class TokenClient { WEB, IOS, CLI }

/** A login: the token names it by [tokenId], so that deleting the row logs the device out. */
@Entity(name = "ACCESS_TOKEN")
class AccessTokenEntity(
    @ManyToOne(fetch = LAZY)
    @JoinColumn(name = "USER_ID", nullable = false)
    var user: UserEntity,

    @Column(nullable = false)
    var tokenId: String,

    @Column(nullable = false)
    @Enumerated(STRING)
    var client: TokenClient,

    // The User-Agent of the login, so that the user tells the devices apart
    @Column
    var device: String?
) : AbstractEntity() {

    constructor() : this(UserEntity(), "", TokenClient.WEB, null)

    @Column(nullable = false)
    var created: LocalDateTime = LocalDateTime.now(ZoneOffset.UTC)

    @Column(nullable = false)
    var lastUsed: LocalDateTime = created
}
