package org.motivepick.service

import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * Anyone can become a guest, so the limit is on all the feedback together: spam then fills no more than a few tasks an
 * hour in the inbox of the recipient.
 */
internal class FeedbackLimit(private val perHour: Int, private val clock: Clock) {

    private val sent = ArrayDeque<Instant>()

    @Synchronized
    fun tryTake(): Boolean {
        val now = clock.instant()
        while (sent.firstOrNull()?.let { it <= now - Duration.ofHours(1) } == true) sent.removeFirst()
        if (sent.size >= perHour) return false
        sent.addLast(now)
        return true
    }
}
