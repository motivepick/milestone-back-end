package org.motivepick.repository

import org.motivepick.domain.entity.UserEntity
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.CrudRepository

interface UserRepository : CrudRepository<UserEntity, Long> {

    fun findByAccountId(accountId: String): UserEntity?

    fun deleteByAccountId(accountId: String)

    // Not a field of UserEntity, otherwise saving a user could write back an older number, see ChangeStamper
    @Query("SELECT CHANGE_SEQ FROM USER_ACCOUNT WHERE ID = :userId", nativeQuery = true)
    fun findChangeSeq(userId: Long): Long

    // The task lists are read and written whole, so the changes of a user's lists must go one after another
    @Query("SELECT ID FROM USER_ACCOUNT WHERE ACCOUNT_ID = :accountId FOR UPDATE", nativeQuery = true)
    fun lockByAccountId(accountId: String): Long?

    @Query("SELECT OLD_TOKENS_REVOKED FROM USER_ACCOUNT WHERE ACCOUNT_ID = :accountId", nativeQuery = true)
    fun findOldTokensRevoked(accountId: String): Boolean?

    @Modifying
    @Query("UPDATE USER_ACCOUNT SET OLD_TOKENS_REVOKED = TRUE WHERE ACCOUNT_ID = :accountId", nativeQuery = true)
    fun revokeOldTokens(accountId: String)
}
