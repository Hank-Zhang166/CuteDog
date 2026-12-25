package com.cutedog.app.life

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DateVoiceTest {
    private val today = LocalDate.of(2026, 1, 1)
    private val now = today.atStartOfDay(ZoneId.of("Asia/Shanghai"))

    @Test fun currentUtteranceOpensTheCorrectDateEditor() {
        assertEquals(CycleVoice(today, false, "有点腰酸"),
            parseVoiceAction("糯米，帮我记录一下今天经期开始了，有点腰酸。", now))
        assertEquals(AnniversaryVoice(LocalDate.of(2026, 6, 8), DateKind.BIRTHDAY, "妈妈的生日"),
            parseVoiceAction("帮我记一下妈妈的生日是六月八号。", now))
        assertEquals(AnniversaryVoice(LocalDate.of(2024, 5, 20), DateKind.COUPLE, "在一起的纪念日"),
            parseVoiceAction("把 2024 年 5 月 20 日记为在一起的纪念日", now))
    }

    @Test fun endingACyclePreservesTheExistingStartAndNotesWithoutChangingTheOriginal() {
        val existing = CycleRecord(today.minusDays(4), feeling = "有点累")
        val command = parseDateVoice("记录昨天经期结束了很轻松", today) as CycleVoice
        val draft = command.draft(existing, today)
        assertEquals(existing.copy(end = today.minusDays(1), feeling = "有点累、很轻松"), draft)
        assertNull(existing.end)
        assertEquals(CycleVoice(today, true, ""), parseDateVoice("结束经期", today))
        assertEquals(CycleVoice(today, true, ""), parseDateVoice("记录经期结束", today))
    }

    @Test fun backdatedStartsRemainOngoingAndHandleYearRollover() {
        val command = parseDateVoice("昨天我来月经了", today) as CycleVoice
        val draft = command.draft(null, today)
        assertEquals(LocalDate.of(2025, 12, 31), draft.start)
        assertNull(draft.end)
        assertEquals(CycleVoice(today, false, ""), parseDateVoice("大姨妈来了", today))
        assertEquals(CycleVoice(today, false, ""), parseDateVoice("记录一下我今天来姨妈了", today))
        assertEquals(CycleVoice(today, false, ""), parseDateVoice("记下今天是经期第一天", today))
    }

    @Test fun spokenChineseAndNumericDatesMatch() {
        val trip = AnniversaryVoice(LocalDate.of(2024, 12, 31), DateKind.ANNIVERSARY, "旅行纪念日")
        assertEquals(trip, parseDateVoice("记住二〇二四年十二月三十一日是旅行纪念日", today))
        assertEquals(trip, parseDateVoice("新增旅行纪念日2024-12-31", today))
        assertEquals(trip, parseDateVoice("把前年12月31号设为旅行纪念日", today))
        assertEquals(LocalDate.of(2024, 2, 29), (parseDateVoice("记录她的生日2024/2/29", today) as AnniversaryVoice).day)
    }

    @Test fun invalidDatesRequireAPickerInsteadOfSilentlyUsingToday() {
        assertNull((parseDateVoice("记录她的生日2025年2月29日", today) as AnniversaryVoice).day)
        assertNull((parseDateVoice("记个纪念日", today) as AnniversaryVoice).day)
        assertNull((parseDateVoice("记录二月三十日经期开始", today) as CycleVoice).day)
        assertNull(spokenNumber("十几"))
        assertNull(spokenNumber("十十"))
    }

    @Test fun routineConversationAndOtherActionsAreNotDateEdits() {
        listOf("大姨妈来了怎么办", "经期结束了吗", "你记得妈妈的生日吗", "今天是我们的纪念日",
            "记住生日礼物放在抽屉里", "提醒我明天买生日蛋糕", "记一下昨天还是今天经期开始"
        ).forEach { assertNull(it, parseDateVoice(it, today)) }
    }
}
