package com.cutedog.app.life

import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class DepartureOverviewTest {
    @Test fun packingQuestionUsesTheDayAndStaysLocal() {
        val now = ZonedDateTime.parse("2026-11-30T23:15:00+08:00")
        for (words in listOf("我明天出去玩，还有什么没准备好呀？", "明天出门还有什么没带")) {
            assertEquals(LocalQuestion(QuestionKind.DEPARTURE, now.toLocalDate().plusDays(1)),
                parseVoiceAction(words, now))
            assertNull(VoiceBatch.parse(words, now))
        }
    }

    @Test fun locationCluesAreUniqueUnpackedAndNeverNarrated() {
        val bag = ChoiceGroup("行李", listOf("护照", "水杯", "外套"), setOf("水杯"))
        val items = listOf("护照" to "蓝色袋子", "水杯" to "抽屉", "外套" to "椅子", "外套" to "衣柜")
            .mapIndexed { i, (name, where) -> ItemSpot(i.toString(), name, where, false, 0) }
        val answer = LocalAnswer("出门", "还有两件", "护照和外套").withLocations(bag, items)
        assertEquals("出门\n护照在蓝色袋子。", answer.text)
        assertEquals("还有两件", answer.narration(false))
        assertEquals("护照和外套", answer.narration(true))
    }
}
