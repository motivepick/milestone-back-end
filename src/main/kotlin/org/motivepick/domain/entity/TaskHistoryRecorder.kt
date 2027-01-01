package org.motivepick.domain.entity

import jakarta.persistence.PostLoad
import jakarta.persistence.PostPersist
import jakarta.persistence.PostUpdate
import jakarta.persistence.PreUpdate
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import java.time.LocalDateTime
import java.util.UUID

/**
 * Keeps every change of a field of a task in TASK_HISTORY, whatever made it: the web, the app, an agent or a sync.
 * Goes after ChangeStamper, so the changes get their number.
 */
@Component
class TaskHistoryRecorder(private val jdbc: JdbcTemplate) {

    @PostLoad
    @PostPersist
    @PostUpdate
    fun remember(task: TaskEntity) {
        task.stored = TaskField.valuesOf(task)
    }

    @PreUpdate
    fun record(task: TaskEntity) {
        val context = ChangeContext.current()
        TaskField.valuesOf(task)
            .filter { (field, value) -> field in task.stored && task.stored[field] != value }
            .forEach { (field, value) -> insert(task.id, field, readable(field, task.stored[field]), readable(field, value), true, task.changedSeq, context.changedAt, context.commandId) }
    }

    // A value that lost to a later change of the same field, kept so that it is not lost. The list is given by its type.
    fun recordLost(taskId: Long, field: TaskField, current: String?, lost: String?, changedAt: LocalDateTime, commandId: UUID) =
        insert(taskId, field, current, lost, false, null, changedAt, commandId)

    // When the field was last changed after the given number of the change, if it was
    fun findChangedAtSince(taskId: Long, field: TaskField, seq: Long): LocalDateTime? = jdbc.query(
        "SELECT MAX(CHANGED_AT) FROM TASK_HISTORY WHERE TASK_ID = ? AND FIELD = ? AND APPLIED AND SEQ > ?",
        { rs, _ -> rs.getObject(1, LocalDateTime::class.java) }, taskId, field.name, seq
    ).firstOrNull()

    private fun insert(taskId: Long, field: TaskField, old: String?, new: String?, applied: Boolean, seq: Long?, changedAt: LocalDateTime, commandId: UUID?) {
        jdbc.update(
            "INSERT INTO TASK_HISTORY (TASK_ID, FIELD, OLD_VALUE, NEW_VALUE, APPLIED, SEQ, CHANGED_AT, COMMAND_ID) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            taskId, field.name, old, new, applied, seq, changedAt, commandId
        )
    }

    // The type of a list says more than its ID
    private fun readable(field: TaskField, value: String?): String? =
        if (field == TaskField.LIST && value != null) jdbc.queryForObject("SELECT TASK_LIST_TYPE FROM TASK_LIST WHERE ID = ?", String::class.java, value.toLong())
        else value
}
