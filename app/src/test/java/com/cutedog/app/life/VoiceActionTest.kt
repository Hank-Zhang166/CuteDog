package com.cutedog.app.life

import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class VoiceActionTest {
    private val now = ZonedDateTime.parse("2026-12-31T21:05+08:00[Asia/Shanghai]")
    private fun parse(text: String) = parseVoiceAction(text, now)

    @Test fun handlesReleasedSpeechWithWakeWordsAndTwoDistinctClocks() {
        val memo = parse("糯米，请帮我明天９点提醒我要在明晚5点开会。") as MemoVoice
        val tomorrow = now.plusDays(1).withMinute(0)
        assertEquals(tomorrow.withHour(9).toInstant().toEpochMilli(), memo.dueAt)
        assertEquals(tomorrow.withHour(17).toInstant().toEpochMilli(), memo.eventAt)
        assertTrue(memo.title.endsWith("17:00 开会"))
        assertEquals(memo, parse("糯米，我明天１７：００开会，明早９：００提醒我一下。"))
        assertEquals(memo, parse("请帮我记一下，明天下午5点开会，早上9点提醒我。"))
        assertTrue(parse("明天九点提醒我把护照加入旅行清单") is MemoVoice)
    }

    @Test fun routesEachToolWithoutARequiredWakeWord() {
        assertEquals("memo", parse("明天九点提醒我，明晚五点开会")?.page)
        assertEquals("cycle", parse("记录今天经期开始，有点腰酸")?.page)
        assertEquals("anniversary", parse("记一下妈妈的生日是六月八号")?.page)
        assertEquals("items", parse("记住护照放在衣柜第二层")?.page)
        assertEquals("checklist", parse("把雨伞加入旅行清单")?.page)
        assertEquals("food", parse("把牛肉面加入正餐")?.page)
        assertEquals(ChoiceOp.UNCHECK, (parse("取消勾选旅行清单里的雨伞") as ChoiceVoice).op)
        assertEquals(ChoiceOp.DRAW, (parse("帮我抽个早餐") as ChoiceVoice).op)
        assertEquals(OpenPage("cycle"), parse("打开经期记录"))
        assertEquals(OpenPage("items"), parse("帮我打开东西放哪了"))
    }

    @Test fun itemSpotsCanBeRememberedAndSearched() {
        val place = "衣柜第二层蓝色袋子里"
        listOf("记一下，护照在", "记住我的护照放在", "我把护照放到了", "护照在").forEach {
            assertEquals(it, ItemVoice("护照", place), parse(it + place))
        }
        listOf("护照放哪了？", "糯米，我的护照在哪里", "我把护照放哪儿了", "查一下护照的位置").forEach {
            assertEquals(it, ItemVoice("护照"), parse(it))
        }
    }

    @Test fun ordinarySpeechAndNegationDoNotRedirect() {
        listOf("糯米，听得见吗？", "你在哪里", "我在哪里", "你知道护照在哪吗", "我今天在开会",
            "明天不用提醒我开会", "帮我查一下天气", "如果我说明天九点提醒我开会",
            "怎么记录经期开始", "你觉得今天吃什么好", "别记下明天要开会", "取消提醒",
            "记得妈妈的生日吗", "今天是我们的纪念日", "删除旅行清单", "明早九点提醒我，算了"
        ).forEach { assertNull(it, parse(it)) }
    }
}
