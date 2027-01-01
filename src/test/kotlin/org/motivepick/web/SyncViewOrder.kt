package org.motivepick.web

import org.motivepick.domain.entity.TaskListType
import org.motivepick.domain.entity.TaskListType.INBOX
import org.motivepick.domain.entity.TaskListType.SCHEDULE
import org.motivepick.domain.view.SyncView
import org.motivepick.domain.view.SyncedTaskView

// The order of a list the way a client makes it from a full sync: by the keys, then by the IDs
internal fun SyncView.ids(type: TaskListType): List<Long> {
    val byKey = { key: (SyncedTaskView) -> String? -> compareBy(nullsFirst(), key).thenBy { it.id } }
    val tasks = tasks.filter { !it.deleted }
    if (type == SCHEDULE) {
        val inbox = lists.first { it.type == INBOX }.id
        return tasks.filter { it.dueDate != null && it.listId == inbox }.sortedWith(byKey { it.scheduleOrderKey }).map { it.id }
    }
    val list = lists.firstOrNull { it.type == type }?.id ?: return emptyList()
    return tasks.filter { it.listId == list }.sortedWith(byKey { it.orderKey }).map { it.id }
}
