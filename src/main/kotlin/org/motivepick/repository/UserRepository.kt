package org.motivepick.repository

import org.motivepick.domain.entity.UserEntity
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.CrudRepository

interface UserRepository : CrudRepository<UserEntity, Long> {

    fun findByAccountId(accountId: String): UserEntity?

    fun deleteByAccountId(accountId: String)

    // Not a field of UserEntity, otherwise saving a user could write back an older number, see ChangeStamper
    @Query("SELECT CHANGE_SEQ FROM USER_ACCOUNT WHERE ID = :userId", nativeQuery = true)
    fun findChangeSeq(userId: Long): Long
}
