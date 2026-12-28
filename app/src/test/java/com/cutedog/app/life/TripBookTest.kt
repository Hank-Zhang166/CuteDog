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

    @Test fun voiceCreatesANamedArchiveAndCanUseAShortReturnDate() {
        val now = day.atStartOfDay(ZoneId.of("Asia/Shanghai"))
        assertEquals(TripPlanDraft("厦门之行", LocalDate.of(2028, 5, 1), LocalDate.of(2028, 5, 3)),
            parseVoiceAction("糯米，帮我新建旅行计划，叫厦门之行，五月一号到三号。", now))
        assertEquals(TripPlanDraft("厦门之行", day.plusDays(1), day.plusDays(2)),
            parseVoiceAction("新建旅行计划，叫厦门之行，明天到后天", now))
        assertEquals(TripPlanDraft("西双版纳之行"), parseVoiceAction("创建旅行档案，西双版纳之行", now))
        assertEquals(TripPlanDraft("元旦", LocalDate.of(2028,12,31), LocalDate.of(2029,1,2)),
            parseVoiceAction("新建旅行计划元旦，12月31日到1月2日", now))
        assertTrue(parseVoiceAction("新建行程，明天下午三点去植物园", now) is TripDraft)
    }

    @Test fun voiceTargetsTheSpokenArchiveAndRespectsTheExplicitKind() {
        val now = day.atStartOfDay(ZoneId.of("Asia/Shanghai"))
        val draft = parseVoiceAction("给厦门之行添加一站，明天中午十二点，午餐，海景酒店", now) as TripDraft
        assertEquals("厦门之行", draft.trip)
        assertTrue(draft.missingTarget(draft.trip, listOf("厦门周末")))
        assertFalse(draft.missingTarget("厦门周末", listOf("厦门周末")))
        val stop = draft.asStop("最近的旅行", day)
        assertEquals("厦门之行", stop.trip)
        assertEquals("海景酒店", stop.place)
        assertEquals(TripKind.FOOD, stop.category)
        assertEquals(LocalTime.NOON, stop.start)
        assertEquals(day.plusDays(1), stop.date)
        val stay = parseVoiceAction("给厦门之行加一站，住宿，海边小屋", now) as TripDraft
        assertEquals(TripKind.STAY, stay.category)
        assertEquals("海边小屋", stay.place)
        val generic = parseVoiceAction("给旅行计划加一站，明天去植物园", now) as TripDraft
        assertEquals("", generic.trip)
        assertFalse(generic.missingTarget("", emptyList()))
    }
}
