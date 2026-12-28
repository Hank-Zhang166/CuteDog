package com.cutedog.app.life

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class TripBookTest {
    private val day = LocalDate.of(2028, 2, 29)
    private val stop = TripStop(trip = "厦门", date = day, place = "沙坡尾")

    @Test fun reviewUsesOnlyMissingDefaultsAndKeepsVoiceDetailsEditable() {
        val draft = TripDraft("  沙坡尾  ", start = LocalTime.of(8, 30, 45),
            transport = "  地铁 + 步行 ", notes = " 看日出 ")
        val result = draft.asStop(stop.trip, day).validated()
        assertEquals(stop.copy(start = LocalTime.of(8, 30), transport = "地铁 + 步行", notes = "看日出"), result)
        val explicit = draft.copy(trip = "周末", date = day.plusDays(1)).asStop(stop.trip, day)
        assertEquals("周末", explicit.trip)
        assertEquals(LocalDate.of(2028, 3, 1), explicit.date)
        assertEquals("trip", TripQuery(day).page)
        assertEquals(0L, explicit.id)
    }

    @Test fun unknownTimesAndOvernightTransitAreDistinct() {
        assertEquals("时间待定", stop.validated().timeText)
        assertEquals("00:00", stop.copy(start = LocalTime.MIN).validated().timeText)
        val overnight = stop.copy(start = LocalTime.of(23, 55), end = LocalTime.of(1, 20)).validated()
        assertTrue(overnight.crossesMidnight)
        assertEquals("23:55 – 次日 01:20", overnight.timeText)
    }

    @Test fun invalidEditsAreRejectedBeforeWriting() {
        listOf(stop.copy(trip = "  "), stop.copy(place = ""), stop.copy(end = LocalTime.NOON),
            stop.copy(start = LocalTime.NOON, end = LocalTime.NOON.plusSeconds(45)),
            stop.copy(photos = listOf("one", "one")),
            stop.copy(photos = List(TripStop.MAX_PHOTOS + 1) { it.toString() })
        ).forEach { edit ->
            assertTrue(runCatching { edit.validated() }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test fun landingChoosesTodayThenNextPlannedDayThenMostRecent() {
        val future = stop.copy(date = day.plusDays(4))
        val route = listOf(stop, future)
        assertNull(emptyList<TripStop>().nearestTo(day))
        assertEquals(stop, route.nearestTo(day))
        assertEquals(future, route.nearestTo(day.plusDays(1)))
        assertEquals(future, route.nearestTo(day.plusDays(6)))
    }

    @Test fun nextStopOpensTheTimedRouteEvenAfterTodayIsOver() {
        val now = day.atTime(20, 10).atZone(ZoneId.of("Asia/Shanghai"))
        val today = stop.copy(start = LocalTime.of(19, 30))
        val tentative = stop.copy(date = day.plusDays(1))
        val next = stop.copy(trip = "周末", date = day.plusDays(2), start = LocalTime.of(9, 30))
        assertEquals(next, listOf(today, tentative, next).nextScheduledStop(now))
        assertNull(listOf(today, tentative).nextScheduledStop(now))
    }

    @Test fun rangeIncludesEmptyDaysAndTheNearestArchiveHasAPredictableOrder() {
        val prior = TripPlan("冬天", day.minusDays(10), day.minusDays(9))
        val active = TripPlan("厦门", day.minusDays(1), day.plusDays(1))
        val future = TripPlan("西双版纳", day.plusDays(3), day.plusDays(5))
        val archives = listOf(future, prior, active)
        assertEquals(3, active.dayCount)
        assertEquals(1, active.dayIndex(day))
        assertEquals(0, active.dayIndex(prior.start))
        assertEquals(2, active.dayIndex(future.end))
        assertEquals(active, archives.nearestPlan(day))
        assertEquals(future, archives.nearestPlan(day.plusDays(2)))
        assertEquals(future, archives.nearestPlan(day.plusDays(20)))
        assertNull(emptyList<TripPlan>().nearestPlan(day))
        assertTrue(runCatching { TripPlan("无效", day, day.minusDays(1)) }.isFailure)
    }

    @Test fun categoriesAndChildrenKeepOnlyUserEnteredStopsInOrder() {
        assertEquals(TripKind.FOOD, TripDraft("海边咖啡店").asStop("厦门", day).category)
        assertEquals(TripKind.STAY, TripKind.suggest("回酒店"))
        assertEquals(TripKind.TRANSIT, TripKind.suggest("高铁去机场"))
        val sites = stop.copy(subplaces = listOf(" 雨林世界 ", "", "多肉植物区"))
        assertEquals(listOf("雨林世界", "多肉植物区"), sites.validated().subplaces)
        assertTrue(runCatching { sites.copy(category = TripKind.STAY).validated() }.isFailure)
        assertTrue(runCatching { sites.copy(subplaces = List(51) { "站点" }).validated() }.isFailure)
        assertTrue(stop.validated().subplaces.isEmpty())
    }
}
