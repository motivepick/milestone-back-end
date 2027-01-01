package org.motivepick.domain.entity

import java.time.LocalDateTime
import java.time.ZoneOffset
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EntityListeners
import jakarta.persistence.FetchType.LAZY
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne

@Entity(name = "TASK")
@EntityListeners(ChangeStamper::class)
class TaskEntity(
        @ManyToOne(fetch = LAZY)
        @JoinColumn(name = "USER_ID", nullable = false)
        override var user: UserEntity,

        @Column(nullable = false)
        var name: String) : AbstractEntity(), Synced {
    constructor() : this(UserEntity(), "")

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

    @Column(nullable = false)
    override var changedSeq: Long = 0
}
