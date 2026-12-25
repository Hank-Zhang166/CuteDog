package com.cutedog.app.life

import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class MemoVoiceTest {
    private val now = ZonedDateTime.parse("2026-11-15T10:00+08:00[Asia/Shanghai]")
    private fun parse(text: String) = parseMemoVoice(text, now)
    private fun time(days: Long, hour: Int, minute: Int = 0) =
        now.plusDays(days).withHour(hour).withMinute(minute).toInstant().toEpochMilli()

    @Test fun separateAlarmAndMeetingTimesSurviveTranscriptionVariants() {
        val expected = MemoVoice("11月16日 17:00 开会", time(1, 9), time(1, 17))
        listOf(
            "明天九点提醒我要在明晚5点开会",
            "明天九点提醒我，我要在明晚五点开会",
            "明天 9:00，提醒我，要在明晚 5 点开会。",
            "明早九点提醒我下午五点开会！",
            "明天上午9点提醒我明天17：00开会"
        ).forEach { assertEquals(it, expected, parse(it)) }
    }

    @Test fun singleTimeWorksOnEitherSideOfTheVerb() {
        val expected = MemoVoice("接妈妈", time(1, 15, 30))
        assertEquals(expected, parse("明天下午三点半提醒我接妈妈"))
        assertEquals(expected, parse("提醒我在明天下午三点三十分接妈妈"))
        assertEquals(expected, parse("明天提醒我下午3点30接妈妈"))
        assertEquals(expected, parse("记个备忘录：下周一 15:30 接妈妈。"))
        assertEquals(time(1, 9), parse("明天九点钟的时候提醒我打车")?.dueAt)
        assertEquals(MemoVoice("两人一起散步", time(1, 12)), parse("明天中午十二点提醒我两人一起散步"))
    }

    @Test fun absoluteAndRelativeDates() {
        assertEquals(time(2, 18, 15), parse("后天傍晚六点一刻提醒我遛狗")?.dueAt)
        assertEquals(time(2, 18, 45), parse("十一月十七号晚上六点三刻提醒我交作业")?.dueAt)
        assertEquals(time(2, 8, 5), parse("2026-11-17 08:05 提醒我打车")?.dueAt)
        assertEquals(time(2, 8, 5), parse("二〇二六年十一月十七日早上八点零五分提醒我打车")?.dueAt)
        assertEquals(time(0, 10, 30), parse("半小时后提醒我喝水")?.dueAt)
        assertEquals(time(0, 10, 15), parse("提醒我十五分钟后喝水")?.dueAt)
    }

    @Test fun neverGuessAClockTimeOrMoveAnExpiredAlarm() {
        listOf("今天九点提醒我开会", "明天提醒我开会", "明天晚上提醒我开会", "提醒我开会",
            "明天25点提醒我开会", "2027-02-30 15:30提醒我开会", "提醒我明天九点七十分开会"
        ).forEach {
            val draft = requireNotNull(parse(it))
            assertNull(it, draft.dueAt)
            assertTrue(it, draft.needsTime)
            assertTrue(it, "开会" in draft.title)
        }
        assertEquals(MemoVoice("买牛奶", null), parse("新增一条待办，买牛奶"))
    }

    @Test fun ignoreCasualSpeechAndNegations() {
        listOf("你觉得明天几点开会好", "不用提醒我吃饭", "妈妈提醒我散步", "“明天九点提醒我去上课”",
            "明天九点不要提醒我开会", "你会提醒我吗？", "提醒我的人是谁", "提醒我这件事了吗").forEach { assertNull(it, parse(it)) }
    }
}
