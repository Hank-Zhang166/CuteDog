package com.cutedog.app.life

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class ChoiceBookTest {
    private val work = ChoiceGroup("上班", listOf("工牌", "手机"))
    private val trip = ChoiceGroup("旅行", listOf("手机", "充电器"))
    private val menu = ChoiceGroup("正餐", listOf("锅贴", "意面", "水饺", "鱼汤"))

    @Test fun checkmarksSurviveEditingAndStayInTheirOwnList() {
        val first = ChoiceBook(listOf(work, trip))
        val edited = work.toggle("手机").edit("手机", "手机和耳机")
        val book = first.update(edited)
        val reloaded = ChoiceBook.decode(book.encode())
        assertEquals(book, reloaded)
        assertEquals(setOf("手机和耳机"), reloaded.current!!.packed)
        assertTrue(reloaded.copy(selected = "旅行").current!!.packed.isEmpty())
        assertEquals(work.items, edited.edit("手机和耳机", "手机").items)
        assertEquals(emptySet<String>(), edited.edit("手机和耳机", null).packed)
        assertTrue(edited.toggle("手机和耳机").packed.isEmpty())
    }

    @Test fun canRestartFromZeroListsWithoutRestoringTheExamples() {
        val book = ChoiceBook(listOf(work)).removeCurrent()
        val empty = ChoiceBook.decode(book.encode())
        assertNull(empty.current)
        val ski = empty.create("周末滑雪")
        val group = ski.current!!.edit(null, "护目镜").copy(name = "滑雪")
        val renamed = ski.update(group)
        assertEquals("滑雪", renamed.selected)
        assertEquals(renamed, ChoiceBook.decode(renamed.encode()))
        assertEquals(listOf("护目镜"), renamed.current!!.items)
    }

    @Test fun duplicatesCannotCollapseDistinctMarks() {
        assertThrows(IllegalArgumentException::class.java) { work.edit("手机", "工牌") }
        assertThrows(IllegalArgumentException::class.java) { ChoiceBook(listOf(work)).create("上班") }
    }

    @Test fun mealRoundsUseEachEntryOnceAndAvoidAdjacentRepeatsEvenAfterReopening() {
        val random = Random(123)
        var current = menu
        val results = List(48) {
            current = ChoiceBook.decode(ChoiceBook(listOf(current.draw(random))).encode()).current!!
            current.draws.last()
        }
        assertTrue(results.zipWithNext().all { (a, b) -> a != b })
        results.chunked(menu.items.size).forEach { assertEquals(menu.items.toSet(), it.toSet()) }
    }

    @Test fun changingASmallMenuCannotLeaveMissingOrUnpickableEntries() {
        val single = ChoiceGroup("早餐").edit(null, "煎饼").draw()
        assertEquals(single, single.draw())
        val renamed = single.edit("煎饼", "煎饼果子")
        assertEquals(listOf("煎饼果子"), renamed.draws)
        assertEquals("小笼包", renamed.edit(null, "小笼包").draw().draws.last())
        assertEquals(ChoiceGroup("早餐"), renamed.edit("煎饼果子", null).draw())
    }
}
