package org.motivepick.repository

import org.motivepick.domain.entity.TaskEntity
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.CrudRepository
import org.springframework.data.repository.PagingAndSortingRepository
import java.util.*

interface TaskRepository : CrudRepository<TaskEntity, Long>, PagingAndSortingRepository<TaskEntity, Long> {

    @EntityGraph(attributePaths = ["taskList"])
    fun findByIdAndVisibleTrue(id: Long): Optional<TaskEntity>

    fun findByUuid(uuid: UUID): TaskEntity?

    fun findAllByUserAccountId(userId: String): List<TaskEntity>

    fun findAllByUserAccountIdAndClosedFalseAndDueDateNotNullAndVisibleTrueOrderByDueDateAsc(userId: String): List<TaskEntity>

    // The keys of the tasks made at the same time on two devices may be equal, the ID orders them then
    @Query(
        "SELECT t FROM TASK t WHERE t.taskList.id = :listId AND t.visible = true ORDER BY t.orderKey ASC NULLS FIRST, t.id ASC",
        countQuery = "SELECT COUNT(t) FROM TASK t WHERE t.taskList.id = :listId AND t.visible = true"
    )
    fun findInOrder(listId: Long, pageable: Pageable): Page<TaskEntity>

    @Query(
        "SELECT t FROM TASK t WHERE t.user.id = :userId AND t.visible = true AND t.dueDate IS NOT NULL AND t.taskList.type = org.motivepick.domain.entity.TaskListType.INBOX " +
            "ORDER BY t.scheduleOrderKey ASC NULLS FIRST, t.id ASC"
    )
    fun findScheduleInOrder(userId: Long, pageable: Pageable): List<TaskEntity>

    fun deleteByUserAccountId(userId: String)

    fun findAllByUserIdAndVisibleTrue(userId: Long): List<TaskEntity>

    fun findAllByUserIdAndChangedSeqGreaterThan(userId: Long, changedSeq: Long): List<TaskEntity>
}
