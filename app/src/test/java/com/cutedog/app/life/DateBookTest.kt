package com.cutedog.app.life

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DateBookTest {
    private val today = LocalDate.of(2026, 12, 13)
    private val now = today.atTime(9, 0)
    private val previous = CycleRecord(today.minusDays(6), today.minusDays(2))
    private val active = CycleRecord(today)
    private val birthday = DateMark(today.minusYears(21), DateKind.BIRTHDAY, remind = true)

    @Test fun inclusiveDatesSupportSameDayStartAndEnd() {
        assertTrue(previous.includes(today.minusDays(2)))
        assertFalse(previous.includes(today))
        assertEquals(5L, previous.days(today))
        assertEquals(1L, active.days(today))
        assertEquals(1L, active.copy(end = today).days(today))
        assertNull(active.copy(end = today).error(today, listOf(active, previous)))
    }

    @Test fun correctionsDoNotOverlapAnotherRecordOrExtendIntoTheFuture() {
        val records = listOf(previous, active)
        assertNull(previous.copy(start = today.minusDays(4)).error(today, records))
        assertNotNull(previous.copy(end = today).error(today, records))
        assertNotNull(active.copy(start = previous.start.minusDays(1)).error(today, records))
        assertNotNull(CycleRecord(today.minusDays(1)).error(today, records))
        assertNotNull(CycleRecord(today.plusDays(1)).error(today, records))
        assertNotNull(active.copy(end = today.minusDays(1)).error(today, records))
        assertNotNull(active.copy(end = today.plusDays(1)).error(today, records))
    }

    @Test fun firstDayCountsAsOneAndUpcomingDatesDoNotOccurBeforeTheirStartYear() {
        assertEquals(1L, DateMark(today).togetherDays(today))
        assertEquals(0L, birthday.countdown(today))
        assertEquals(1L, birthday.countdown(today.minusDays(1)))
        assertEquals(today.plusYears(1), birthday.next(today.plusDays(1)))
        assertEquals(today.plusYears(3), DateMark(today.plusYears(3)).next(today))
    }

    @Test fun leapBirthdayFallsBackOnlyInYearsWithoutFeb29() {
        val leap = DateMark(LocalDate.of(2024, 2, 29))
        assertEquals(LocalDate.of(2027, 2, 28), leap.next(today))
        assertEquals(LocalDate.of(2028, 2, 29), leap.next(LocalDate.of(2027, 3, 1)))
    }

    @Test fun remindersRunOnlyForEnabledDatesAndOngoingRecords() {
        val silent = datePlan(now, listOf(previous), listOf(birthday.copy(remind = false)))
        assertFalse(silent.cycle)
        assertFalse(silent.anniversary)
        assertNull(silent.next)
        val day = datePlan(now, listOf(active), listOf(birthday))
        assertTrue(day.cycle && day.anniversary && !day.quiet)
        assertEquals(today.plusDays(1), day.next)
        assertEquals(today.plusYears(1), datePlan(now, listOf(active.copy(end = today)), listOf(birthday)).next)
        val morning = datePlan(now.minusMinutes(1), listOf(active), listOf(birthday))
        assertTrue(morning.quiet)
        assertEquals(today, morning.next)
        assertTrue(datePlan(now.withHour(21), listOf(active), listOf(birthday)).quiet)
    }
}
