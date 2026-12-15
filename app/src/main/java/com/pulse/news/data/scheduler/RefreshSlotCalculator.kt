package com.pulse.news.data.scheduler

import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * Pure time-slot policy for 09:00, 12:00, and 19:00 daily hot news refreshes.
 * Injectable [Clock] makes all boundary transitions deterministically testable.
 */
class RefreshSlotCalculator(
    private val clock: Clock = Clock.systemDefaultZone()
) {

    val dailySlots: List<LocalTime> = listOf(
        LocalTime.of(9, 0),
        LocalTime.of(12, 0),
        LocalTime.of(19, 0)
    )

    fun nowZoned(): ZonedDateTime = ZonedDateTime.now(clock)

    fun nextScheduledSlot(now: ZonedDateTime = nowZoned()): ZonedDateTime {
        val today = now.toLocalDate()
        for (slotTime in dailySlots) {
            val candidate = ZonedDateTime.of(today, slotTime, now.zone)
            if (candidate.isAfter(now)) {
                return candidate
            }
        }
        return ZonedDateTime.of(today.plusDays(1), dailySlots.first(), now.zone)
    }

    fun delayMillisToNextSlot(now: ZonedDateTime = nowZoned()): Long {
        val next = nextScheduledSlot(now)
        return (next.toInstant().toEpochMilli() - now.toInstant().toEpochMilli()).coerceAtLeast(1_000L)
    }

    /**
     * Returns the most recent scheduled refresh instant at or before [now]:
     * today 19:00, today 12:00, today 09:00, or yesterday 19:00 if before 09:00.
     */
    fun mostRecentDueSlot(now: ZonedDateTime = nowZoned()): ZonedDateTime {
        val today = now.toLocalDate()
        for (slotTime in dailySlots.asReversed()) {
            val candidate = ZonedDateTime.of(today, slotTime, now.zone)
            if (!candidate.isAfter(now)) {
                return candidate
            }
        }
        return ZonedDateTime.of(today.minusDays(1), dailySlots.last(), now.zone)
    }

    fun shouldCompensateOnResume(
        lastRefreshMillis: Long,
        now: ZonedDateTime = nowZoned()
    ): Boolean {
        if (lastRefreshMillis <= 0L) return true
        val dueSlotMillis = mostRecentDueSlot(now).toInstant().toEpochMilli()
        return lastRefreshMillis < dueSlotMillis
    }

    fun formatSlotTime(timestampMillis: Long): String {
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(timestampMillis), clock.zone)
        return "%02d:%02d".format(zdt.hour, zdt.minute)
    }
}
