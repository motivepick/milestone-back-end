package org.motivepick.domain.view

import org.motivepick.domain.entity.TaskListType
import java.time.OffsetDateTime
import java.util.UUID

/**
 * What changed since the number of the change the client knows. If full, these are all the tasks and lists, and the
 * client replaces what it has. The client asks for the changes since seq next time.
 */
data class SyncView(val seq: Long, val full: Boolean, val tasks: List<SyncedTaskView>, val lists: List<SyncedTaskListView>)

data class SyncedTaskView(
    val id: Long,
    val uuid: UUID,
    val name: String,
    val description: String,
    val created: OffsetDateTime,
    val dueDate: OffsetDateTime?,
    val closed: Boolean,
    val closingDate: OffsetDateTime?,
    val listId: Long?,
    // The task's place in its list and in the schedule, the clients sort by the key and then by the ID
    val orderKey: String?,
    val scheduleOrderKey: String?,
    val deleted: Boolean
)

data class SyncedTaskListView(val id: Long, val type: TaskListType)

/**
 * A change of a task made on a client, maybe offline. Sent again after a lost response, it is not applied twice. The
 * changes has only the fields that changed: name, description, dueDate (null removes it), list (INBOX, LATER or
 * CLOSED), orderKey (the place in the list, on top if the list changes without it), scheduleOrderKey and deleted. A task the back end does not know is created, then the name is required.
 */
data class SyncCommand(
    val commandId: UUID,
    val taskId: UUID,
    // The number of the last change the client had seen when it made this one, see GET /sync
    val baseSeq: Long,
    val changedAt: OffsetDateTime,
    val changes: Map<String, Any?>
)

data class SyncRequest(val commands: List<SyncCommand>)

enum class SyncCommandStatus {
    APPLIED,
    // Some of the fields lost to later changes of the same fields made elsewhere, their values are kept in the history
    OVERWRITTEN,
    // Invalid, e.g. a new task without a name or a task of another user
    REJECTED
}

data class SyncCommandResult(val commandId: UUID, val status: SyncCommandStatus)

// The client pulls the changes since the number it knew next, they include its own
data class SyncResultView(val seq: Long, val results: List<SyncCommandResult>)
