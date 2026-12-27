package com.cutedog.app.life

import com.cutedog.app.data.Reminder
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalTime
import java.time.ZonedDateTime

class VoiceLinksTest {
    private val now = ZonedDateTime.parse("2026-12-31T10:45+08:00[Asia/Shanghai]")
    private val today = now.toLocalDate()
    private val tomorrow = today.plusDays(1)
    private fun parse(line: String) = parseVoiceAction(line, now)

    @Test fun spokenLunchDrawUsesTheActiveMenuAndNoInactiveSuggestion() {
        val voice = parse("今天中午我吃什么嘛？") as ChoiceVoice
        listOf("糯米，今天中午，我吃什么嘛？", "今天中午我吃什么吗？", "我今天中午吃点啥呀", "晚饭我们该吃什么呢",
            "帮我从午餐候选菜单里抽一签").forEach {
            assertEquals(it, voice, parse(it))
        }
        val menu = ChoiceBook(listOf(ChoiceGroup("早餐", listOf("包子")), ChoiceGroup("正餐", listOf("炒米粉", "面条"), draws = listOf("面条"))))
        val (reply, next) = voice.drawMeal(menu, "早餐")
        assertEquals("我帮你在候选菜单里抽了一签，今天吃炒米粉！", reply.text)
        assertEquals(reply.text, reply.speech)
        assertEquals(listOf("面条", "炒米粉"), next?.current?.draws)
        assertEquals(menu.groups.first(), next?.groups?.first())
        assertEquals(ChoiceOp.OPEN, (VoiceReview.fromHistory(voice) as ChoiceVoice).op)
        assertEquals("面条", voice.drawMeal(next!!, "早餐").second!!.current!!.draws.last())
        val empty = voice.drawMeal(ChoiceBook(listOf(ChoiceGroup("正餐"))), "正餐")
        assertNull(empty.second)
        assertTrue(empty.first.speech.contains("还没有启用"))
    }

    @Test fun itineraryFieldsAreProposalsAndQueriesReadTheActualRoute() {
        val draft = parse("记个行程，明天下午两点到三点半，坐地铁去植物园，备注西门入园")
        assertEquals(TripDraft("植物园", tomorrow, LocalTime.of(14, 0), LocalTime.of(15, 30), "坐地铁", "西门入园"), draft)
        assertEquals(TripDraft("中山路", tomorrow, LocalTime.of(18, 0), LocalTime.of(19, 30), "步行"),
            parse("把明天１８：００－１９：３０步行去中山路加入旅行计划"))
        val query = parse("明天有什么行程？") as TripQuery
        assertEquals(tomorrow, query.day)
        assertEquals(query, parse("我的旅行计划里明天有啥安排"))
        assertEquals("Stay Salty咖啡", (parse("记录行程，明天下午四点去Stay Salty咖啡") as TripDraft).place)
        val dateOnly = TripDraft("中山路", today.plusDays(18), LocalTime.of(9, 0), transport = "坐地铁1号线")
        assertEquals(dateOnly, parse("给旅行计划加一条，18号九点坐地铁1号线去中山路"))
        assertEquals(dateOnly, parse("十八号九点坐地铁1号线去中山路，帮我记到旅行计划里"))
        val route = listOf(
            TripStop(trip = "厦门", date = today, place = "酒店", start = LocalTime.of(10, 0)),
            TripStop(trip = "厦门", date = tomorrow, place = "植物园", start = LocalTime.of(14, 0), transport = "地铁",
                notes = "票号123", photos = listOf("秘密路线截图")),
            TripStop(trip = "厦门", date = tomorrow, place = "沙茶面馆", start = LocalTime.of(18, 0))
        )
        val reply = query.answer(route, now)
        assertTrue("植物园" in reply.text && "地铁" in reply.text && "14:00" in reply.text && "沙茶面馆" in reply.text)
        assertFalse("酒店" in reply.text || "票号" in reply.text || "植物园" in reply.narration(false))
        assertEquals("1月1日有2站。第一站，14点去植物园！", reply.narration(true))
        val next = (parse("下一站去哪") as TripQuery).answer(route, now)
        assertEquals("下一站，1月1日14点去植物园！", next.narration(true))
        assertFalse(next.narration(false).contains("植物园"))
        val loose = TripStop(trip = "厦门", date = tomorrow, place = "可选景点")
        assertEquals(next, TripQuery().answer(listOf(loose) + route, now))
        assertTrue(parse("明天九点提醒我确认旅行计划") is MemoVoice)
    }

    @Test fun personalLookupsAreLocalAndExcludeFinishedOrUnrelatedEntries() {
        val pending = parse("明天还有哪些待办？") as LocalQuestion
        val alarm = now.plusDays(1).toInstant().toEpochMilli()
        val result = pending.answerTasks(listOf(
            Reminder(title = "打印文件", details = "保密信息", dueAt = alarm), Reminder(title = "复印资料", dueAt = alarm, completed = true),
            Reminder(title = "寄快递", dueAt = alarm + 60000),
            Reminder(title = "吃早饭", dueAt = now.toInstant().toEpochMilli())
        ), now)
        assertTrue("打印文件" in result.text && "复印资料" !in result.text && "吃早饭" !in result.text)
        assertEquals("1月1日还有2条待办。第一条，10点45分，打印文件。", result.narration(true))
        assertFalse("打印文件" in result.narration(false))
        val packing = parse("旅行清单还有什么没带？") as LocalQuestion
        val book = ChoiceBook(listOf(ChoiceGroup("旅行", listOf("护照", "雨伞"), setOf("雨伞"))))
        val answer = packing.answerPacking(book)
        assertTrue("护照" in answer.text && "雨伞" !in answer.text)
        assertEquals("清单里一共2样东西，还有1样没勾哦。", answer.narration(true))
        assertFalse("护照" in answer.narration(false))
        val couple = parse("我们在一起多少天了") as LocalQuestion
        assertTrue(couple.answerDates(listOf(DateMark(today.minusDays(9))), today).contains("10 天"))
        val birthday = parse("距离妈妈的生日还有几天") as LocalQuestion
        assertTrue(birthday.answerDates(listOf(DateMark(tomorrow, DateKind.BIRTHDAY, "妈妈生日")), today).contains("1 天"))
        assertEquals(QuestionKind.CYCLE, (parse("上次经期是什么时候开始的") as LocalQuestion).kind)
        assertEquals(ItemVoice("护照"), parse("我的护照放哪了"))
    }

    @Test fun noNarrationSettingExposesStoredLocationsOrCycles() {
        val spot = ItemSpot("item", "护照", "衣柜第二层", false, 0L)
        val item = ItemVoice("护照").itemResult(spot)
        assertTrue("衣柜第二层" in item.text)
        val cycle = cycleResult(CycleRecord(today, feeling = "腰酸"))
        assertTrue("12月31日" in cycle.text)
        for (flag in listOf(true, false)) {
            assertFalse("护照" in item.narration(flag) || "衣柜" in item.narration(flag))
            assertFalse("12月" in cycle.narration(flag) || "腰酸" in cycle.narration(flag))
        }
    }

    @Test fun unrelatedAndNegativePhrasesStayInChat() {
        listOf("你中午吃什么", "我昨天中午吃什么", "明天去哪里旅游好", "怎么添加行程", "不用添加行程",
            "旅行清单有什么用", "我想在旅行计划里玩一天", "你喜欢吃什么呀").forEach {
            assertNull(it, parse(it))
        }
    }
}
