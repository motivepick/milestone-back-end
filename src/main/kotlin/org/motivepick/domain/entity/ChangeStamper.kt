package org.motivepick.domain.entity

import jakarta.persistence.PrePersist
import jakarta.persistence.PreUpdate
import org.motivepick.domain.model.ChangesCommitted
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

/**
 * Gives every changed row the number of the change. All the changes of one transaction get one number, the next one of
 * the user. Taking it locks the user's row till the commit, so the changes of a user are committed in the order of
 * their numbers, and a client that has seen the changes up to some number never gets a smaller one later. After the
 * commit, tells the user's open clients the number, see SyncEvents.
 */
@Component
class ChangeStamper(private val jdbc: JdbcTemplate, private val events: ApplicationEventPublisher) {

    @PrePersist
    @PreUpdate
    fun stamp(row: Synced) {
        row.changedSeq = seqOfTransaction(row.user.id)
    }

    private fun seqOfTransaction(userId: Long): Long {
        @Suppress("UNCHECKED_CAST")
        val seqs = TransactionSynchronizationManager.getResource(this) as MutableMap<Long, Long>? ?: bindSeqs()
        return seqs.getOrPut(userId) {
            jdbc.update("UPDATE USER_ACCOUNT SET CHANGE_SEQ = CHANGE_SEQ + 1 WHERE ID = ?", userId)
            jdbc.queryForObject("SELECT CHANGE_SEQ FROM USER_ACCOUNT WHERE ID = ?", Long::class.java, userId)!!
        }
    }

    private fun bindSeqs(): MutableMap<Long, Long> {
        val seqs = HashMap<Long, Long>()
        TransactionSynchronizationManager.bindResource(this, seqs)
        TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
            override fun afterCommit() {
                seqs.forEach { (userId, seq) -> events.publishEvent(ChangesCommitted(userId, seq)) }
            }

            override fun afterCompletion(status: Int) {
                TransactionSynchronizationManager.unbindResourceIfPossible(this@ChangeStamper)
            }
        })
        return seqs
    }
}
