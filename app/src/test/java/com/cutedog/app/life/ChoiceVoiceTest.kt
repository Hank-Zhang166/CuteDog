package com.cutedog.app.life

import org.junit.Assert.*
import org.junit.Test

class ChoiceVoiceTest {
    private val work = ChoiceGroup("上班", listOf("工牌"), setOf("工牌"))
    private val trip = ChoiceGroup("旅行", listOf("充电器", "雨伞"), setOf("雨伞"))
    private val bags = ChoiceBook(listOf(work, trip))
    private fun parse(text: String) = parseVoiceAction(text) as ChoiceVoice
    private fun review(text: String): ChoiceReview {
        val voice = parse(text)
        return voice.review(bags, voice.target(bags, ""), voice.items)
    }

    @Test fun selectsTheRequestedBagAndPreparesOnlyMissingItems() {
        assertEquals(ChoiceVoice(ChoiceOp.OPEN, "上班"), parse("打开上班清单"))
        val add = ChoiceVoice(ChoiceOp.ADD, "旅行", "护照")
        assertEquals(add, parse("糯米，把护照加入旅行清单。"))
        assertEquals(add, parse("给旅行清单加上护照"))
        assertEquals("护照、雨衣", parse("把护照和雨衣加入旅行清单").items)
        val proposed = review("给旅行清单，加上充电器、护照，雨衣、护照").next!!
        assertEquals(listOf("护照", "雨衣", "充电器", "雨伞"), proposed.current!!.items)
        assertEquals(setOf("雨伞"), proposed.current!!.packed)
        assertEquals(work, bags.current)
        assertNull(review("给旅行清单加上充电器").next)
        assertNull(add.review(bags, "旅行", "字".repeat(37)).next)
    }

    @Test fun missingGroupsDoNotFallBackToTheActiveList() {
        assertNull(review("打开健身清单").next)
        assertNull(review("重置健身清单").next)
        assertNull(review("勾选健身清单里的工牌").next)
        assertNull(review("创建旅行清单").next)
        assertEquals(ChoiceGroup("露营"), review("新建一张露营清单").next!!.current)
        val proposed = review("把帐篷加入露营清单").next!!
        assertEquals(ChoiceGroup("露营", listOf("帐篷")), proposed.current)
        assertEquals(bags.groups, proposed.groups.drop(1))
    }

    @Test fun checkingIsIdempotentAndResetPreservesItems() {
        val checked = review("勾选旅行清单里的充电器").next!!
        assertEquals(trip.items.toSet(), checked.current!!.packed)
        assertEquals(work, checked.groups.first())
        assertNull(review("把旅行清单里的雨伞勾上").next)
        assertNull(review("勾选旅行清单里的充电器、帐篷").next)
        val reset = review("重置旅行清单").next!!
        assertEquals(trip.copy(packed = emptySet()), reset.current)
        assertEquals(reset, review("取消勾选旅行清单里的雨伞").next)
        assertEquals(work, reset.groups.first())
    }

    @Test fun mealCommandsPickTheSpokenMealOrUseTheCurrentTimeSlot() {
        val meals = ChoiceBook(listOf(ChoiceGroup("早餐"), ChoiceGroup("正餐"), ChoiceGroup("夜宵")))
        assertEquals("早餐", parse("帮我抽个早餐").group)
        assertEquals("正餐", parse("今天中午吃什么").group)
        assertEquals("正餐", parse("晚饭吃啥").group)
        val draw = parse("今天吃什么？")
        assertEquals(ChoiceOp.DRAW, draw.op)
        assertEquals("夜宵", draw.target(meals, "夜宵"))
        val add = parse("把牛肉面加入正餐")
        assertEquals(ChoiceVoice(ChoiceOp.ADD, "正餐", "牛肉面", "food"), add)
        assertEquals(add, parse("给午餐菜单加入牛肉面"))
        val proposed = add.review(meals, add.group, "牛肉面、烤鸭").next!!
        assertEquals(ChoiceGroup("正餐", listOf("牛肉面", "烤鸭")), proposed.current)
        assertEquals("早餐", meals.selected)
    }

    @Test fun ordinaryQuestionsDoNotChangeThePage() {
        listOf("你觉得今天吃什么好", "你喜欢吃早餐吗", "早餐加牛奶挺好喝", "我昨天把面包加入早餐",
            "我在想怎么安排旅行清单", "不要重置旅行清单", "例如把护照加入旅行清单").forEach {
            assertNull(it, parseVoiceAction(it))
        }
    }
}
