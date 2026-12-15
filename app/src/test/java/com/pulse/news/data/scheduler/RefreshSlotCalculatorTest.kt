package com.pulse.news.data.scheduler

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime

class RefreshSlotCalculatorTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun calculatorAt(year: Int, month: Int, day: Int, hour: Int, minute: Int): RefreshSlotCalculator {
        val instant = ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant()
        return RefreshSlotCalculator(Clock.fixed(instant, zone))
    }

    @Test
    fun `compensates on resume when last refresh was 08_50 and app opens at 09_15`() {
        val calc = calculatorAt(2026, 12, 10, 9, 15)
        val lastRefresh = ZonedDateTime.of(2026, 12, 10, 8, 50, 0, 0, zone).toInstant().toEpochMilli()
        assertTrue(calc.shouldCompensateOnResume(lastRefresh))
    }

    @Test
    fun `does not re-trigger within same slot window after 09_05 refresh`() {
        val calc = calculatorAt(2026, 12, 10, 11, 59)
        val lastRefresh = ZonedDateTime.of(2026, 12, 10, 9, 5, 0, 0, zone).toInstant().toEpochMilli()
        assertFalse(calc.shouldCompensateOnResume(lastRefresh))
    }

    @Test
    fun `compensates across 12_00 and 19_00 and overnight slots`() {
        val noonCalc = calculatorAt(2026, 12, 10, 12, 1)
        val at1155 = ZonedDateTime.of(2026, 12, 10, 11, 55, 0, 0, zone).toInstant().toEpochMilli()
        assertTrue(noonCalc.shouldCompensateOnResume(at1155))

        val eveningCalc = calculatorAt(2026, 12, 10, 19, 0)
        val at1859 = ZonedDateTime.of(2026, 12, 10, 18, 59, 0, 0, zone).toInstant().toEpochMilli()
        assertTrue(eveningCalc.shouldCompensateOnResume(at1859))

        // Refreshed at 23:30 on Dec 9, opened at 08:30 on Dec 10 -> most recent slot is Dec 9 19:00 -> no trigger
        val earlyMorningCalc = calculatorAt(2026, 12, 10, 8, 30)
        val dec9Late = ZonedDateTime.of(2026, 12, 9, 23, 30, 0, 0, zone).toInstant().toEpochMilli()
        assertFalse(earlyMorningCalc.shouldCompensateOnResume(dec9Late))

        // Refreshed at 18:30 on Dec 9, opened at 00:15 on Dec 10 -> crossed Dec 9 19:00 -> must trigger
        val midnightCalc = calculatorAt(2026, 12, 10, 0, 15)
        val dec9Before19 = ZonedDateTime.of(2026, 12, 9, 18, 30, 0, 0, zone).toInstant().toEpochMilli()
        assertTrue(midnightCalc.shouldCompensateOnResume(dec9Before19))
    }

    @Test
    fun `nextScheduledSlot chains 09_00 to 12_00 to 19_00 to next day 09_00`() {
        val before9 = calculatorAt(2026, 12, 10, 8, 10)
        assertEquals(ZonedDateTime.of(2026, 12, 10, 9, 0, 0, 0, zone), before9.nextScheduledSlot())

        val before12 = calculatorAt(2026, 12, 10, 9, 0)
        assertEquals(ZonedDateTime.of(2026, 12, 10, 12, 0, 0, 0, zone), before12.nextScheduledSlot())

        val before19 = calculatorAt(2026, 12, 10, 15, 30)
        assertEquals(ZonedDateTime.of(2026, 12, 10, 19, 0, 0, 0, zone), before19.nextScheduledSlot())

        val after19 = calculatorAt(2026, 12, 10, 20, 5)
        assertEquals(ZonedDateTime.of(2026, 12, 11, 9, 0, 0, 0, zone), after19.nextScheduledSlot())
    }
}
