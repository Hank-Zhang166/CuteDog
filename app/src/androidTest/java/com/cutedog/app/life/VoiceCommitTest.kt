package com.cutedog.app.life

import android.app.PendingIntent
import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.cutedog.app.data.ReminderRepository
import com.cutedog.app.reminder.ReminderScheduler
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Exercises the actual private stores and AlarmManager. Never run against a personal library. */
class VoiceCommitTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val choices = app.getSharedPreferences("daily_choices", Context.MODE_PRIVATE)
    private val dates = DateBook(app)
    private val items = ItemStore.get(app)
    private val trips = TripStore.get(app)
    private val repo = ReminderRepository(app)
    private val now = ZonedDateTime.now()
    private val today = now.toLocalDate()
    private val tomorrow = today.plusDays(1)
    private val alarm = tomorrow.atTime(8, 0).atZone(now.zone).toInstant().toEpochMilli()

    private fun isolated(block: suspend () -> Unit) = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cuteDogDisposable") == "true")
        assumeTrue("Requires empty daily tools on the disposable test device",
            trips.plans().isEmpty() && trips.list().isEmpty() && items.list().isEmpty() &&
                repo.list().isEmpty() && dates.marks.isEmpty() && dates.cycles.isEmpty() &&
                !dates.gentleReminder && choices.all.isEmpty())
        try { block() }
        finally {
            repo.list().forEach { repo.delete(it.id); ReminderScheduler(app).cancel(it.id) }
            trips.plans().forEach { trips.deleteTrip(it.name) }
            items.list().forEach { items.delete(it.id) }
            dates.cycles = emptyList()
            dates.marks = emptyList()
            choices.edit().remove("bags").remove("menus").apply()
        }
    }

    private fun book(key: String) = ChoiceBook.decode(requireNotNull(choices.getString(key, null)))

    @Test fun unrelatedDatesCannotSilentlyExtendExistingPlans() = isolated {
        val plan = TripPlan("重庆之行", tomorrow, tomorrow.plusDays(2))
        trips.savePlan(null, plan)
        val outside = TripDraft("植物园", tomorrow.plusDays(7))
        val unresolved = VoiceCommit.resolve(app, listOf(outside)).single() as TripDraft
        assertTrue(unresolved.trip.isEmpty())
        for (stop in listOf(unresolved, outside.copy(trip = plan.name))) {
            val result = VoiceCommit.apply(app, listOf(ItemVoice("钥匙", "背包"), stop))
            assertEquals(result.message, 0, result.saved)
            assertTrue(items.list().isEmpty() && trips.list().isEmpty())
            assertEquals(plan, trips.plans().single())
        }
        val rows = listOf(TripDraft("火锅店", trip = plan.name), TripDraft("地铁站"),
            TripDraft("博物馆", tomorrow.plusDays(1)))
        assertEquals(3, VoiceCommit.apply(app, rows).saved)
        assertTrue(trips.list().all { it.trip == plan.name && it.date in plan.start..plan.end })
        assertEquals(tomorrow, trips.list().first { it.place == "火锅店" }.date)
    }

    @Test fun journeyCreatesLinkedPackingAndAnActualAlarmOnlyOnce() = isolated {
        val input = requireNotNull(VoiceBatch.parse(
            "明天我要去重庆玩三天，早上八点出发，提醒我带身份证、充电宝和雨伞", now))
        val drafts = VoiceCommit.resolve(app, input.actions)
        assertEquals(4, drafts.size)
        assertTrue(trips.plans().isEmpty() && choices.all.isEmpty() && repo.list().isEmpty())
        val first = VoiceCommit.apply(app, drafts)
        assertEquals(first.message, 4, first.saved)
        assertTrue(first.remaining.isEmpty())
        assertEquals(0, VoiceCommit.apply(app, drafts).saved)
        assertEquals(TripPlan("重庆之行", tomorrow, tomorrow.plusDays(2)), trips.plans().single())
        val stop = trips.list().single()
        assertEquals("重庆之行", stop.trip)
        assertEquals(LocalTime.of(8, 0), stop.start)
        assertEquals(TripKind.TRANSIT, stop.category)
        val group = book("bags").groups.single { it.name == tripListName(stop.trip) }
        assertEquals(setOf("身份证", "充电宝", "雨伞"), group.items.toSet())
        val row = repo.list().single()
        assertEquals(alarm, row.dueAt)
        assertNotNull(PendingIntent.getBroadcast(app, 0,
            ReminderScheduler.intent(app, row.id, ReminderScheduler.ACTION_FIRE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE))
    }

    @Test fun repeatedConfirmationCannotDuplicateSevenToolEntries() = isolated {
        val drafts = listOf(
            MemoVoice("出发", alarm),
            CycleVoice(today, false, "腰酸"),
            AnniversaryVoice(tomorrow, DateKind.BIRTHDAY, "妈妈的生日"),
            ItemVoice("护照", "抽屉"),
            ChoiceVoice(ChoiceOp.ADD, "行李", "护照、雨衣"),
            ChoiceVoice(ChoiceOp.ADD, "正餐", "沙茶面馆", "food"),
            // Deliberately mention the stop before the plan.
            TripDraft("沙茶面馆", tomorrow, LocalTime.NOON, trip = "厦门之行"),
            TripPlanDraft("厦门之行", tomorrow, tomorrow)
        )
        val results = kotlinx.coroutines.coroutineScope {
            awaitAll(async { VoiceCommit.apply(app, drafts) }, async { VoiceCommit.apply(app, drafts) })
        }
        assertEquals(listOf(0, 8), results.map { it.saved }.sorted())
        assertTrue(results.all { it.remaining.isEmpty() })
        assertEquals("出发", repo.list().single().title)
        assertEquals("腰酸", dates.cycles.single().feeling)
        assertFalse(dates.gentleReminder)
        assertEquals("妈妈的生日", dates.marks.single().title)
        assertFalse(dates.marks.single().remind)
        assertEquals("抽屉", items.list().single().place)
        assertEquals(listOf("护照", "雨衣"), book("bags").current?.items)
        assertEquals(1, book("menus").current?.items?.count { it == "沙茶面馆" })
        assertEquals("厦门之行", trips.list().single().trip)
        assertEquals("沙茶面馆", trips.list().single().place)
    }

    @Test fun lateInvalidActionDoesNotLeakAnyEarlierWrite() = isolated {
        val prefix = listOf(ItemVoice("护照", "包里"), ChoiceVoice(ChoiceOp.ADD, "行李", "护照"),
            TripPlanDraft("厦门之行", tomorrow, tomorrow))
        dates.cycles = listOf(CycleRecord(today.minusDays(2)))
        val invalid = listOf(
            MemoVoice("开会", null), MemoVoice("取快递", 1L),
            CycleVoice(today, false, ""), CycleVoice(today.plusDays(1), true, ""),
            TripDraft("旅馆", tomorrow, trip = "不存在的旅行"),
            TripDraft("遗漏地点", tomorrow.plusDays(1), trip = "厦门之行"),
            ChoiceVoice(ChoiceOp.CHECK, "行李", "还没加入的物品"),
            AnniversaryVoice(null, DateKind.BIRTHDAY, "妈妈的生日"), OpenPage("memo")
        )
        for (action in invalid) {
            val drafts = prefix + action
            val result = VoiceCommit.apply(app, drafts)
            assertEquals(result.message, 0, result.saved)
            assertEquals(drafts, result.remaining)
            assertTrue(trips.plans().isEmpty() && items.list().isEmpty() && choices.all.isEmpty())
            assertTrue(repo.list().isEmpty() && dates.marks.isEmpty())
            assertNull(dates.cycles.single().end)
        }
    }

    @Test fun editsPreserveEarlierDataAndTheReviewedListTarget() = isolated {
        val cycle = CycleRecord(today.minusDays(1), feeling = "乏力")
        dates.cycles = listOf(cycle)
        val menu = ChoiceGroup("正餐", listOf("鱼丸"), draws = listOf("鱼丸"))
        val bags = ChoiceBook(listOf(ChoiceGroup("旅行", listOf("护照")), ChoiceGroup("上班")))
        choices.edit().putString("menus", ChoiceBook(listOf(menu)).encode()).putString("bags", bags.encode()).apply()
        items.save("existing", "护照", "书包", keepPhoto = false, draft = null)
        val actions = VoiceCommit.resolve(app, listOf(
            ChoiceVoice(ChoiceOp.CHECK, "", "护照"), ChoiceVoice(ChoiceOp.ADD, "正餐", "米粉", "food"),
            CycleVoice(today, true, "腰酸"), ItemVoice("护照", "背包")))
        choices.edit().putString("bags", bags.copy(selected = "上班").encode()).apply()
        assertEquals(4, VoiceCommit.apply(app, actions).saved)
        assertEquals(setOf("护照"), book("bags").groups.first { it.name == "旅行" }.packed)
        assertEquals(listOf("鱼丸"), book("menus").current?.draws)
        assertEquals(cycle.copy(end = today, feeling = "乏力、腰酸"), dates.cycles.single())
        assertEquals("existing", items.list().single().id)
        assertEquals("背包", items.list().single().place)
    }
}
