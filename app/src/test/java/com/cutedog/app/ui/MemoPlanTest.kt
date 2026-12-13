package com.cutedog.app.ui

import com.cutedog.app.data.Reminder
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class MemoPlanTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val day = LocalDate.of(2026, 12, 13)
    private fun at(hour: Int, offset: Long = 0) = day.plusDays(offset).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private val now = at(15)
    private val items = listOf(
        Reminder(1, "报告", "发给同学", at(17), priority = 3, category = "学习"),
        Reminder(2, "晨跑", dueAt = at(9), completed = true),
        Reminder(3, "买牛奶", dueAt = at(8)),
        Reminder(4, "出门", dueAt = at(8, 1))
    )
    private fun plan(filter: Int = 0, text: String = "", category: String? = null,
                     date: LocalDate? = null, priority: Boolean = false) =
        memoPlan(items, now, filter, text, category, date, priority, zone)
    @Test fun quickInputOnlyCommitsExplicitOrDisplayedTimes() {
        assertEquals("开会", quickMemo("明早9点开会", now, zone)!!.title)
        assertEquals(at(9, 1), quickMemo("明早9点开会", now, zone)!!.dueAt)
        assertEquals(at(20), quickMemo("今晚八点出门", now, zone)!!.dueAt)
        assertEquals(at(16), quickMemo("买苹果", now, zone)!!.dueAt)
        for (s in listOf("","今天上午九点跑步","下周三点集合","20分钟后开会","今晚取快递","明天28:00开会")) {
            assertNull(s, quickMemo(s, now, zone))
        }
    }
    @Test fun shorthandOnlyAffectsTheSelectedTime() {
        val draft = quickMemo("明晚七点准备明早的资料", now, zone)!!
        assertEquals("准备明早的资料", draft.title)
        assertEquals(at(19, 1), draft.dueAt)
        assertNull(quickMemo("今早八点散步", now, zone))
        assertNull(quickMemo("明晚聚餐", now, zone))
        assertNull(quickMemo("明早下午三点散步", now, zone))
    }
    @Test fun filtersDoNotChangeTodayProgress() {
        val p = plan(2, "同学", "学习")
        assertEquals(3, p.total)
        assertEquals(1, p.done)
        assertEquals(listOf(1L), p.visible.map { it.id })
        assertEquals(listOf(2L), plan(4).visible.map { it.id })
        assertEquals(listOf(3L), plan(3).visible.map { it.id })
        assertEquals(listOf(4L), plan(date = day.plusDays(1)).visible.map { it.id })
        assertEquals(listOf(3L,1L), plan(1).visible.map { it.id })
        assertEquals(listOf(1L,3L,4L), plan(priority = true).visible.map { it.id })
    }
}
