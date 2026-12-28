package com.cutedog.app.life

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class LifeLinksTest {
    private val today = LocalDate.of(2028, 2, 27)
    private val now = today.atTime(8, 0).atZone(ZoneId.of("Asia/Shanghai"))
    private val trip = TripPlan("厦门之行", today.plusDays(1), today.plusDays(4))
    private val stop = TripStop(trip = trip.name, date = trip.start, start = LocalTime.of(10, 15),
        place = "鼓浪屿", subplaces = listOf("沙滩"), transport = "坐高铁")

    @Test fun tripSuppliesUseOnlyCurrentDatesAndKeepPackedRowsWhenToppedUp() {
        val name = tripListName(trip.name)
        assertEquals("厦门之行", name)
        val short = trip.copy(end = trip.start)
        val unrelated = listOf(stop.copy(trip = "广州"), stop.copy(date = today))
        assertTrue(short.packingIdeasFor(unrelated).none { it in listOf("泳衣", "眼罩", "睡衣", "洗衣袋") })
        val suggestions = trip.packingIdeasFor(unrelated + stop)
        assertTrue(suggestions.containsAll(listOf("泳衣", "眼罩", "睡衣", "洗衣袋")))
        val original = ChoiceBook(listOf(ChoiceGroup(name, listOf("护照", "手机"), setOf("手机"))))
        val packed = original.include(name, suggestions)
        assertEquals(setOf("手机"), packed.current?.packed)
        assertEquals(listOf("护照", "手机"), packed.current?.items?.take(2))
        assertEquals(packed, packed.include(name, suggestions))
    }

    @Test fun longTripNamesStayDistinctWithinVoiceAndEditorLimits() {
        val common = "厦门之行第一天抵达然后乘船游览"
        val name = tripListName(common + "沿海")
        assertTrue(name.length <= 12)
        assertNotEquals(name, tripListName(common + "小岛"))
    }

    @Test fun scheduledStopsKeepBothTimesAndNeverChooseAPastAlarm() {
        val event = stop.date.atTime(requireNotNull(stop.start)).atZone(now.zone)
        val draft = stop.reminderDraft(now)
        assertTrue(draft.linked && draft.title.contains(stop.place) && draft.title.contains(trip.name))
        assertEquals(event.toInstant().toEpochMilli(), draft.eventAt)
        assertEquals(event.minusMinutes(30).toInstant().toEpochMilli(), draft.dueAt)
        assertEquals(event.minusMinutes(10).toInstant().toEpochMilli(), stop.reminderDraft(event.minusMinutes(18)).dueAt)
        assertNull(stop.reminderDraft(event.plusMinutes(1)).dueAt)
        assertNull(stop.copy(start = null).reminderDraft(now).dueAt)
    }

    @Test fun advanceNoticeAndPrivateCareDoNotExposeLettersOrCycleData() {
        val mark = DateMark(today.plusDays(7), title = "新家纪念日", letter = "秘密寄语")
        val draft = mark.reminderDraft(now)
        assertEquals(now.plusDays(4).withHour(9).toInstant().toEpochMilli(), draft.dueAt)
        assertTrue(mark.title in draft.title && mark.letter !in draft.title)
        val care = careReminderDraft(now.withHour(21))
        assertEquals("今天记得照顾好自己", care.title)
        assertEquals(now.plusDays(1).withHour(9).toInstant().toEpochMilli(), care.dueAt)
        assertNull(care.eventAt)
    }

    @Test fun aMealStartsInTheChosenTripWithoutInventingAnArchive() {
        val meal = mealStop("沙茶面馆", "正餐", trip, today)
        assertEquals(TripKind.FOOD, meal.category)
        assertEquals(trip.name, meal.trip)
        assertEquals(trip.start, meal.date)
        assertEquals(LocalTime.NOON, meal.start)
        assertEquals("", mealStop("沙茶面馆", "早餐", null, today).trip)
    }
}
