package org.motivepick.domain.model

// The changes of a user with the given number reached the database
data class ChangesCommitted(val userId: Long, val seq: Long)
