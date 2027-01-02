package org.motivepick.repository

import org.motivepick.domain.entity.AccessTokenEntity
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.CrudRepository

interface AccessTokenRepository : CrudRepository<AccessTokenEntity, Long> {

    @Query("SELECT t FROM ACCESS_TOKEN t JOIN FETCH t.user WHERE t.tokenId = :tokenId")
    fun findByTokenId(tokenId: String): AccessTokenEntity?

    fun findAllByUserAccountIdOrderByLastUsedDesc(accountId: String): List<AccessTokenEntity>

    @Modifying
    @Query(
        "DELETE FROM ACCESS_TOKEN WHERE TOKEN_ID = :tokenId AND USER_ID = (SELECT ID FROM USER_ACCOUNT WHERE ACCOUNT_ID = :accountId)",
        nativeQuery = true
    )
    fun deleteByAccountIdAndTokenId(accountId: String, tokenId: String): Int

    @Modifying
    @Query(
        "DELETE FROM ACCESS_TOKEN WHERE TOKEN_ID <> :keptTokenId AND USER_ID = (SELECT ID FROM USER_ACCOUNT WHERE ACCOUNT_ID = :accountId)",
        nativeQuery = true
    )
    fun deleteAllButOne(accountId: String, keptTokenId: String)
}
