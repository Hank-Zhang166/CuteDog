package com.cutedog.app.ui

import com.cutedog.app.data.Reminder
import com.cutedog.app.life.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class HomeOverviewTest {
    private val today = LocalDate.of(2027, 2, 28)
    private val now = today.atTime(0, 15).atZone(ZoneId.of("Asia/Shanghai"))

    @Test fun todayAndPastUseTheLocalDay() {
        val old = Reminder(title = "过期", dueAt = now.minusMinutes(20).toInstant().toEpochMilli())
        val due = old.copy(title = "开会", dueAt = now.plusMinutes(20).toInstant().toEpochMilli())
        assertEquals("1 件已逾期", memoHint(listOf(old, due), now).label)
        assertEquals("今天 1 件", memoHint(listOf(due), now).label)
        assertFalse(memoHint(emptyList(), now).urgent)
    }

    @Test fun nearestDatesKeepLettersPrivateAndCountTies() {
        val leap = DateMark(LocalDate.of(2000, 2, 29), DateKind.BIRTHDAY, "生日", letter = "私密留言")
        val same = DateMark(today, DateKind.ANNIVERSARY, "纪念日")
        val later = DateMark(today.plusDays(4), title = "旅行")
        val hint = anniversaryHint(listOf(later, leap, same), now)
        assertEquals(HomeHint("就是今天", "生日 等 2 个日子", true), hint)
        assertNull(anniversaryHint(listOf(later), now.minusDays(5)).detail)
    }

    @Test fun untouchedExamplesDoNotGeneratePackingAlerts() {
        val group = ChoiceGroup("上班", listOf("钥匙", "工牌"))
        assertFalse(packingHint(null).urgent)
        assertNull(packingHint(group).detail)
        assertEquals(HomeHint("还差 1 样", "上班清单", true), packingHint(group.toggle("钥匙")))
        assertFalse(packingHint(group.copy(packed = group.items.toSet())).urgent)
    }

    @Test fun homeAndTripViewAgreeOverMidnightAndOnUnscheduledStops() {
        val overnight = TripStop(trip = "夜游", date = today.minusDays(1), place = "海边",
            start = LocalTime.of(23, 30), end = LocalTime.of(0, 30))
        val flexible = TripStop(trip = "市区", date = today, place = "公园")
        val planned = flexible.copy(date = today.plusDays(1), start = LocalTime.NOON, place = "博物馆")
        val stops = listOf(overnight, flexible, planned)
        assertEquals(overnight, stops.homeStop(now))
        assertEquals("进行中  ·  海边", travelHint(stops, now).label)
        assertEquals(flexible, stops.homeStop(now.plusMinutes(15)))
        assertEquals("今天 时间待定  ·  公园", travelHint(stops, now.plusMinutes(15)).label)
        assertEquals(planned, stops.homeStop(now.plusDays(1)))
        assertNull(stops.homeStop(now.plusDays(2)))
    }
}
