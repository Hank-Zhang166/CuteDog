package com.cutedog.app.life

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalTime
import java.time.ZonedDateTime

class VoiceBatchTest {
    private val now = ZonedDateTime.parse("2026-12-31T10:45+08:00[Asia/Shanghai]")
    private val tomorrow = now.toLocalDate().plusDays(1)
    private fun time(hour: Int, minute: Int = 0) =
        tomorrow.atTime(hour, minute).atZone(now.zone).toInstant().toEpochMilli()
    private fun draft(line: String, current: List<VoiceAction> = emptyList()): List<VoiceAction> {
        val proposal = requireNotNull(VoiceBatch.parse(line, now, current)) { line }
        assertEquals("$line $proposal", "review", proposal.command)
        return proposal.actions
    }

    @Test fun allSevenPagesRecognizeTheSameStandaloneAndCombinedUtterances() {
        val sentences = listOf(
            "明晚五点开会，明天九点提醒我", "记录今天经期开始，有点腰酸", "记一下妈妈的生日是六月八号",
            "记一下护照放在衣柜第二层", "把雨衣加入旅行清单", "把牛肉面加入正餐",
            "记个行程，明天下午两点到三点半，坐地铁去植物园，备注西门入园"
        )
        val expected = sentences.map { requireNotNull(parseVoiceAction(it, now)) }
        assertEquals(expected, draft(sentences.joinToString("；")))
        sentences.forEachIndexed { i, text -> assertEquals(expected[i], draft(text).single()) }
    }

    @Test fun orderedChangesOperateOnlyOnTheDraftAndNeedExplicitConfirmation() {
        val before = draft("糯米，明天下午三点提醒我去拿快递，顺便把雨衣加入旅行清单，再把牛肉面加入正餐。")
        assertEquals(listOf("memo", "checklist", "food"), before.map { it.page })
        val edited = draft("把第一条改成四点半", before)
        assertEquals(MemoVoice("去拿快递", time(16, 30)), edited[0])
        assertEquals(time(15), (before[0] as MemoVoice).dueAt)
        val replaced = draft("第二条换成把护照加入旅行清单", edited)
        assertEquals(ChoiceVoice(ChoiceOp.ADD, "旅行", "护照"), replaced[1])
        val less = draft("删掉第２条", replaced)
        val more = draft("再加明晚七点提醒我买菜", less)
        assertEquals(listOf(edited[0], before[2], MemoVoice("买菜", time(19))), more)
        assertEquals(BatchInput(more, "confirm"), VoiceBatch.parse("糯米，全部确认保存吧！", now, more))
        assertEquals(BatchInput(more, "cancel"), VoiceBatch.parse("算了", now, more))
    }

    @Test fun aClockEditRetainsTheEventAndDoesNotTurnAfternoonIntoMorning() {
        val meeting = draft("明天上午九点提醒我明晚五点开会")
        val changed = draft("把提醒时间改成下午四点", meeting)
        val moved = draft("改成四点半", changed)
        val earlier = draft("提前半小时", moved)
        assertEquals(MemoVoice("2027年1月1日 17:00 开会", time(16), time(17)), earlier.single())
        assertEquals(time(4, 30), (draft("改成04:30", earlier).single() as MemoVoice).dueAt)
        assertEquals("clarify", VoiceBatch.parse("改成晚上六点", now, earlier)?.command)
        assertEquals("clarify", VoiceBatch.parse("改成二十五点", now, earlier)?.command)
    }

    @Test fun multipleMemosNeedAnOrdinalAndUnknownClausesNeverBecomeASilentPartialCommit() {
        val rows = draft("明早九点提醒我拿包，明天下午三点提醒我取快递")
        assertEquals(2, rows.size)
        for (bad in listOf("改成四点半", "把第三条改成四点半", "删掉第九条", "保存不是现在", "取消保存吧，还是改一下")) {
            val answer = requireNotNull(VoiceBatch.parse(bad, now, rows))
            assertEquals(bad, "clarify", answer.command)
            assertEquals(rows, answer.actions)
        }
        assertEquals("clarify", VoiceBatch.parse("记住钥匙在包里；下一句听不清", now)?.command)
        assertEquals("clarify", VoiceBatch.parse("记住钥匙在包里；记住钥匙在包里", now)?.command)
        assertEquals("clarify", VoiceBatch.parse((1..9).joinToString("；") { "把牛肉面${it}加入正餐" }, now)?.command)
        assertEquals(MemoVoice("取快递", time(15, 30)), draft("第二条推迟三十分钟", rows)[1])
    }

    @Test fun departureBuildsAnInclusivePlanTransitChecklistAndAlarm() {
        val rows = draft("明天我要去重庆玩三天，早上八点出发，提醒我带身份证、充电宝和雨伞")
        assertEquals(listOf(
            TripPlanDraft("重庆之行", tomorrow, tomorrow.plusDays(2)),
            TripDraft("出发去重庆", tomorrow, LocalTime.of(8, 0), trip = "重庆之行", category = TripKind.TRANSIT),
            ChoiceVoice(ChoiceOp.ADD, "重庆之行", "身份证、充电宝、雨伞"),
            MemoVoice("出发去重庆，带身份证、充电宝和雨伞", time(8), departure = rows[1] as TripDraft)
        ), rows)
        assertEquals(time(7, 30), (draft("第四条提前半小时", rows).last() as MemoVoice).dueAt)
        assertEquals(time(7, 30), (draft("明天去重庆玩3天，8点出发，提前半小时提醒我带护照").last() as MemoVoice).dueAt)
        assertEquals(MemoVoice("出发，带雨伞", time(8)), draft("明天早上八点出发，提醒我带雨伞").single())
    }

    @Test fun journeyAlarmFollowsOnlyItsDepartureAndPreservesExplicitClocks() {
        val rows = draft("明天去重庆玩3天，8点出发，提前半小时提醒我带护照")
        val moved = draft("第一条改到后天", rows + MemoVoice("拿快递", time(7, 30)))
        val later = draft("第二条改成十点", moved)
        val alarm = later[3] as MemoVoice
        assertEquals(time(9, 30) + 86_400_000L, alarm.dueAt)
        assertEquals(time(10) + 86_400_000L, alarm.eventAt)
        assertTrue(alarm.title.startsWith("2027年1月2日 10:00 "))
        assertEquals(time(7, 30), (later[4] as MemoVoice).dueAt)
        val pinned = draft("第四条改成明天晚上七点", later)
        val movedAgain = draft("第二条改成十一点", pinned)
        assertEquals(time(19), (movedAgain[3] as MemoVoice).dueAt)
        assertEquals(time(11) + 86_400_000L, (movedAgain[3] as MemoVoice).eventAt)
        assertEquals("clarify", VoiceBatch.parse("第一条改成明天", now, movedAgain)?.command)

        val normal = draft("明天去重庆玩3天，8点出发，提醒我带护照")
        val relative = draft("第四条提前半小时", normal)
        assertEquals(time(8, 30), (draft("第二条改为九点", relative)[3] as MemoVoice).dueAt)
    }

    @Test fun namedPlanAndStopsKeepTheSameTargetAcrossUtterances() {
        val plan = draft("新建旅行计划，叫厦门之行，明天到后天")
        val next = draft("记个行程，明天中午十二点，午餐，沙茶面馆", plan)
        assertEquals(TripDraft("沙茶面馆", tomorrow, LocalTime.NOON, trip = "厦门之行", category = TripKind.FOOD), next[1])
        val renamed = draft("把第一条改成厦门周末", next)
        assertEquals("厦门周末", (renamed[1] as TripDraft).trip)
        assertEquals(tomorrow.plusDays(1), (draft("第一条改成后天", renamed)[1] as TripDraft).date)
    }

    @Test fun neverHijackQuestionsNormalChatAndNegatedOrders() {
        listOf("确认", "取消", "明天还有什么行程", "打开旅行计划", "我的护照在哪", "今天中午我吃什么嘛？",
            "如果我说，明天九点提醒我开会", "不要提醒我买菜", "糯米你在干嘛呀", "明早九点提醒我，算了").forEach {
            assertNull(it, VoiceBatch.parse(it, now))
        }
        assertEquals(listOf("memo"), draft("明天九点提醒我把护照加入旅行清单").map { it.page })
    }
}
