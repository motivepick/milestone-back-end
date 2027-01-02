package org.motivepick.service

import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.contains
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class FeedbackLimitUnitTest {

    private class MovingClock(var now: Instant) : Clock() {
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneId.of("UTC")
        override fun withZone(zone: ZoneId?) = this
    }

    @Test
    fun `should let the feedback through again an hour after the earliest`() {
        val clock = MovingClock(Instant.parse("2027-01-02T10:00:00Z"))
        val limit = FeedbackLimit(2, clock)

        val taken = mutableListOf(limit.tryTake())
        clock.now += Duration.ofMinutes(30)
        taken += listOf(limit.tryTake(), limit.tryTake())
        clock.now += Duration.ofMinutes(30)
        taken += listOf(limit.tryTake(), limit.tryTake())

        assertThat(taken, contains(true, true, false, true, false))
    }
}
