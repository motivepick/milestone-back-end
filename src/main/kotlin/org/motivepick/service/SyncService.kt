package org.motivepick.service

import org.motivepick.domain.entity.TaskEntity
import org.motivepick.domain.entity.TaskListEntity
import org.motivepick.domain.view.SyncView
import org.motivepick.domain.view.SyncedTaskListView
import org.motivepick.domain.view.SyncedTaskView
import org.motivepick.exception.ResourceNotFoundException
import org.motivepick.repository.TaskListRepository
import org.motivepick.repository.TaskRepository
import org.motivepick.repository.UserRepository
import org.motivepick.security.CurrentUser
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation.REPEATABLE_READ
import org.springframework.transaction.annotation.Transactional
import java.time.ZoneOffset.UTC

@Service
class SyncService(
    private val currentUser: CurrentUser,
    private val userRepository: UserRepository,
    private val taskRepository: TaskRepository,
    private val taskListRepository: TaskListRepository
) {

    // One snapshot of the database, so the number and the changes match
    @Transactional(readOnly = true, isolation = REPEATABLE_READ)
    fun findChangesSince(since: Long): SyncView {
        val user = userRepository.findByAccountId(currentUser.getAccountId()) ?: throw ResourceNotFoundException("User does not exist, it was deleted or blocked")
        val seq = userRepository.findChangeSeq(user.id)
        // A client that knows a number from the future, e.g. after the database was restored, starts over
        val full = since <= 0 || since > seq
        val tasks = if (full) taskRepository.findAllByUserIdAndVisibleTrue(user.id) else taskRepository.findAllByUserIdAndChangedSeqGreaterThan(user.id, since)
        val lists = if (full) taskListRepository.findAllByUserId(user.id) else taskListRepository.findAllByUserIdAndChangedSeqGreaterThan(user.id, since)
        return SyncView(seq, full, tasks.map { it.synced() }, lists.map { it.synced() })
    }

    @Transactional(readOnly = true)
    fun findCurrentUserId(): Long =
        userRepository.findByAccountId(currentUser.getAccountId())?.id ?: throw ResourceNotFoundException("User does not exist, it was deleted or blocked")

    @Transactional(readOnly = true)
    fun findChangeSeq(userId: Long): Long = userRepository.findChangeSeq(userId)

    private fun TaskEntity.synced() = SyncedTaskView(
        id,
        uuid,
        name,
        description ?: "",
        created.atOffset(UTC),
        dueDate?.atOffset(UTC),
        closed,
        closingDate?.atOffset(UTC),
        taskList?.id,
        orderKey,
        scheduleOrderKey,
        !visible
    )

    private fun TaskListEntity.synced() = SyncedTaskListView(id, type)
}
