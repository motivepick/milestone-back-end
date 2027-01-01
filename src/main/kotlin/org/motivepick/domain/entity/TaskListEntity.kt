package org.motivepick.domain.entity

import jakarta.persistence.*
import jakarta.persistence.EnumType.STRING
import jakarta.persistence.FetchType.LAZY

// The order of the tasks is in their keys, see TaskEntity.orderKey
@Entity(name = "TASK_LIST")
@EntityListeners(ChangeStamper::class)
class TaskListEntity(
        @ManyToOne(fetch = LAZY)
        @JoinColumn(name = "USER_ID", nullable = false)
        override var user: UserEntity,

        @Column(name = "TASK_LIST_TYPE", nullable = false)
        @Enumerated(STRING)
        var type: TaskListType) : AbstractEntity(), Synced {

    constructor() : this(UserEntity(), TaskListType.INBOX)

    @Column(nullable = false)
    override var changedSeq: Long = 0
}
