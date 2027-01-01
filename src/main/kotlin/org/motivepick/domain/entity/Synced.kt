package org.motivepick.domain.entity

/**
 * A row the clients keep a copy of. Each change of it is numbered by ChangeStamper, so the clients can ask for what
 * changed since the number they know.
 */
interface Synced {
    val user: UserEntity
    var changedSeq: Long
}
