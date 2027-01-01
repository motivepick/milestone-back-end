package org.motivepick.domain.entity

import java.time.LocalDateTime
import java.time.ZoneOffset.UTC
import java.util.UUID

/**
 * When the user made the change being saved, and by which command of POST /sync. A change that came over the network
 * right away was made now, a change made offline earlier comes with its time.
 */
data class ChangeContext(val changedAt: LocalDateTime, val commandId: UUID?) {

    companion object {
        private val current = ThreadLocal<ChangeContext>()

        fun current(): ChangeContext = current.get() ?: ChangeContext(LocalDateTime.now(UTC), null)

        fun <T> with(context: ChangeContext, block: () -> T): T {
            val previous = current.get()
            current.set(context)
            try {
                return block()
            } finally {
                if (previous == null) current.remove() else current.set(previous)
            }
        }
    }
}
