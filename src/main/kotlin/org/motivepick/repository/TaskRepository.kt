package org.motivepick.repository

import org.motivepick.domain.entity.TaskEntity
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.repository.CrudRepository
import org.springframework.data.repository.PagingAndSortingRepository
import java.util.*

interface TaskRepository : CrudRepository<TaskEntity, Long>, PagingAndSortingRepository<TaskEntity, Long> {

    @EntityGraph(attributePaths = ["taskList"])
    fun findByIdAndVisibleTrue(id: Long): Optional<TaskEntity>

    fun findByUuid(uuid: UUID): TaskEntity?

    fun findAllByUserAccountId(userId: String): List<TaskEntity>

    fun findAllByUserAccountIdAndClosedFalseAndDueDateNotNullAndVisibleTrueOrderByDueDateAsc(userId: String): List<TaskEntity>

    fun findAllByIdInAndVisibleTrue(ids: List<Long>): List<TaskEntity>

    fun deleteByUserAccountId(userId: String)

    fun findAllByUserIdAndVisibleTrue(userId: Long): List<TaskEntity>

    fun findAllByUserIdAndChangedSeqGreaterThan(userId: Long, changedSeq: Long): List<TaskEntity>
}
