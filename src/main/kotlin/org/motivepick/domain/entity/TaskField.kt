package org.motivepick.domain.entity

import java.time.ZoneOffset.UTC

/**
 * The fields of a task the clients change, each on its own: the changes of different fields of a task merge, and of
 * the same field the later one wins, see SyncCommandService. The values are kept in the history as text.
 */
enum class TaskField(val valueOf: (TaskEntity) -> String?) {
    NAME({ it.name }),
    DESCRIPTION({ it.description }),
    DUE_DATE({ it.dueDate?.atOffset(UTC)?.toString() }),
    // The ID of the list, the history gets its type
    LIST({ it.taskList?.id?.toString() }),
    ORDER_KEY({ it.orderKey }),
    SCHEDULE_ORDER_KEY({ it.scheduleOrderKey }),
    DELETED({ (!it.visible).toString() });

    companion object {
        fun valuesOf(task: TaskEntity): Map<TaskField, String?> = entries.associateWith { it.valueOf(task) }
    }
}
