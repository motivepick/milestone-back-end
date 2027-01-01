package org.motivepick.domain.entity

import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EntityListeners
import jakarta.persistence.FetchType.LAZY
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Transient

@Entity(name = "TASK")
@EntityListeners(ChangeStamper::class, TaskHistoryRecorder::class)
class TaskEntity(
        @ManyToOne(fetch = LAZY)
        @JoinColumn(name = "USER_ID", nullable = false)
        override var user: UserEntity,

        @Column(nullable = false)
        var name: String) : AbstractEntity(), Synced {
    constructor() : this(UserEntity(), "")

    // Given by the client that created the task, see POST /sync
    @Column(nullable = false, unique = true, updatable = false)
    var uuid: UUID = UUID.randomUUID()

    var description: String? = null

    @Column(nullable = false)
    var created: LocalDateTime = LocalDateTime.now(ZoneOffset.UTC)

    var dueDate: LocalDateTime? = null
    var closed: Boolean = false

    var closingDate: LocalDateTime? = null

    @Column(nullable = false)
    var visible: Boolean = true

    @ManyToOne(fetch = LAZY)
    @JoinColumn(name = "TASK_LIST_ID")
    var taskList: TaskListEntity? = null

    // The place in the list, see OrderKeys
    @Column(name = "ORDER_KEY", nullable = false)
    var orderKey: String? = null

    // The place in the schedule, which has the open tasks with a due date
    @Column(name = "SCHEDULE_ORDER_KEY")
    var scheduleOrderKey: String? = null

    @Column(nullable = false)
    override var changedSeq: Long = 0

    // The fields as they are in the database, to tell what a change changed, see TaskHistoryRecorder
    @Transient
    internal var stored: Map<TaskField, String?> = emptyMap()
}
