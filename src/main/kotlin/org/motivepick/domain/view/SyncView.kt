package org.motivepick.domain.view

import org.motivepick.domain.entity.TaskListType
import java.time.OffsetDateTime

/**
 * What changed since the number of the change the client knows. If full, these are all the tasks and lists, and the
 * client replaces what it has. The client asks for the changes since seq next time.
 */
data class SyncView(val seq: Long, val full: Boolean, val tasks: List<SyncedTaskView>, val lists: List<SyncedTaskListView>)

data class SyncedTaskView(
    val id: Long,
    val name: String,
    val description: String,
    val created: OffsetDateTime,
    val dueDate: OffsetDateTime?,
    val closed: Boolean,
    val closingDate: OffsetDateTime?,
    val listId: Long?,
    val deleted: Boolean
)

data class SyncedTaskListView(val id: Long, val type: TaskListType, val taskIds: List<Long>)
