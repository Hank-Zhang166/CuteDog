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

    @Test fun curatedChoicesAreDistinctAndFitTheEditors() {
        val meals = mealIdeas.flatMap { it.items }
        assertEquals(162, meals.distinct().size)
        assertEquals(listOf(48, 66, 48), mealIdeas.map { it.items.size })
        assertEquals(12, packingIdeas.groups.size)
        listOf(ChoiceBook(mealIdeas), packingIdeas).forEach { book ->
            assertTrue(book.suggestions(book).isEmpty())
            assertEquals(book, ChoiceBook.decode(book.encode()))
            assertTrue(book.groups.all { it.name.length <= 12 && it.items.all { value -> value.length <= 36 } })
        }
    }

    @Test fun onlyEnabledDishesCanBeDrawnAndSearchCanReachBothSections() {
        val book = loadMenu(null, "早餐")
        val catalogue = ChoiceBook(mealIdeas)
        val inactive = book.suggestions(catalogue)
        assertEquals(listOf(6, 6, 6), book.groups.map { it.items.size })
        assertEquals(144, inactive.sumOf { it.items.size })
        val start = book.current!!
        val name = "香菇烧卖"
        assertEquals(listOf(ChoiceHit("早餐", name, inactive = true)), book.find(" 烧卖 ", inactive))
        assertTrue(ChoiceHit("正餐", "宜宾燃面", inactive = true) in book.find("燃面", inactive))
        assertEquals(book.find(""), book.find("", inactive))
        val drawn = book.update(start.items.fold(start) { choices, _ -> choices.draw() })
        assertEquals(start.items.toSet(), drawn.current!!.draws.toSet())
        val enabled = loadMenu(drawn.include("早餐", listOf(name)).encode(), "夜宵")
        assertEquals(drawn.current!!.draws, enabled.current!!.draws)
        assertEquals(listOf(ChoiceHit("早餐", name)), enabled.find("烧卖", enabled.suggestions(catalogue)))
        assertEquals(name, enabled.current!!.draw().draws.last())
        val disabled = enabled.update(enabled.current!!.draw().edit(name, null))
        assertEquals(drawn, disabled)
        assertEquals(enabled, disabled.include("早餐", listOf(name)))
    }

    @Test fun savedMealsRetainAllSelectionsHistoryAndCustomRowsAcrossCatalogueUpdates() {
        val previous = ChoiceBook(mealIdeas.map { it.copy(items = it.items.dropLast(6)) }, "正餐")
        val edited = previous.update(previous.current!!.edit(null, "楼下的便当").draw())
        val restored = loadMenu(edited.encode(), "夜宵")
        assertEquals(edited, restored)
        assertEquals(previous, loadMenu(previous.encode(), "夜宵"))
        assertEquals(listOf(6, 6, 6), restored.suggestions(ChoiceBook(mealIdeas)).map { it.items.size })
    }

    @Test fun emptyMealsStayEmptyUntilAnExplicitActivation() {
        val empty = loadMenu(ChoiceBook(listOf(ChoiceGroup("正餐"))).encode(), "夜宵")
        assertEquals("正餐", empty.selected)
        assertTrue(empty.groups.all { it.items.isEmpty() })
        assertEquals(mealIdeas, empty.suggestions(ChoiceBook(mealIdeas)))
        assertEquals("宜宾燃面", empty.include("正餐", listOf("宜宾燃面")).current!!.draw().draws.single())
        val none = loadMenu(ChoiceBook(emptyList()).encode(), "夜宵")
        assertEquals(ChoiceGroup("夜宵"), none.current)
    }

    @Test fun samplesAreOptInAndNeverReplacePreviousEditsMarksOrMealHistory() {
        val existing = ChoiceBook(listOf(work.toggle("手机"), trip.edit("充电器", null)), "旅行")
        val options = existing.suggestions(packingIdeas)
        assertFalse("手机" in options.single { it.name == "旅行" }.items)
        assertTrue("充电器" in options.single { it.name == "旅行" }.items)
        val next = existing.include("旅行", listOf("耳机", "耳机")).include("露营", listOf("帐篷"))
        assertEquals("旅行", next.selected)
        assertEquals(listOf("手机", "耳机"), next.current!!.items)
        assertEquals(work.toggle("手机"), next.groups.first())
        assertEquals(next, next.include("旅行", listOf("耳机", "手机")))
        assertEquals(listOf("手机"), existing.current!!.items)
        val drawn = ChoiceBook(listOf(menu.draw()))
        assertEquals(drawn.current!!.draws, drawn.include("正餐", listOf("麻辣香锅")).current!!.draws)
        assertEquals("露营", ChoiceBook(emptyList()).include("露营", listOf("帐篷")).selected)
    }

    @Test fun finderReportsAllMatchingGroupsAndExactRowTargets() {
        val bags = ChoiceBook(listOf(work, trip))
        assertEquals(listOf(ChoiceHit("上班"), ChoiceHit("旅行")), bags.find(" "))
        assertEquals(listOf(ChoiceHit("旅行")), bags.find("旅"))
        assertEquals(listOf(ChoiceHit("上班", "手机"), ChoiceHit("旅行", "手机")), bags.find("手机"))
        assertTrue(bags.find("不存在").isEmpty())
        assertTrue(ChoiceHit("正餐", "番茄牛腩饭") in ChoiceBook(mealIdeas).find(" 牛腩 "))
    }
}
