package com.cutedog.app.life

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.cutedog.app.MainActivity
import com.cutedog.app.data.ReminderRepository
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import java.time.LocalDate
import java.util.UUID

/** One isolated flow goes through real screens; no model, key or private user record is required. */
class LifeLinksDeviceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val compose = createAndroidComposeRule<MainActivity>()
    private val onboarding = app.getSharedPreferences("onboarding", 0)
    private val guard = object : ExternalResource() {
        private val intro = onboarding.all["completed"] as? Boolean
        override fun before() {
            assertEquals("true", InstrumentationRegistry.getArguments().getString("cuteDogDisposable"))
            onboarding.edit().putBoolean("completed", true).commit()
        }
        override fun after() {
            val edit = onboarding.edit()
            if (intro == null) edit.remove("completed") else edit.putBoolean("completed", intro)
            edit.commit()
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(compose)

    private fun waitFor(tag: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun click(tag: String, list: String? = null) {
        if (list != null) {
            waitFor(list)
            compose.onNodeWithTag(list).performScrollToNode(hasTestTag(tag))
        }
        waitFor(tag)
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithTag(tag).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick) {
            assertTrue(it())
        }
    }

    private fun open(action: VoiceAction) {
        compose.activityRule.scenario.onActivity { assertTrue(VoiceReview.open(it, action)) }
        waitFor("page_${action.page}")
    }

    @Test fun mealBecomesAStopAndItsChecklistFindsAPackedItemsLocation() {
        val trip = TripStore.get(app)
        val item = ItemStore.get(app)
        val id = UUID.randomUUID().toString()
        val title = "海边" + id.take(6)
        val other = "市区" + id.take(6)
        val tomorrow = LocalDate.now().plusDays(1)
        val prefs = app.getSharedPreferences("daily_choices", 0)
        val bags = prefs.getString("bags", null)
        val menus = prefs.getString("menus", null)
        val dish = "海滨小店"
        val location = "收纳柜 " + id.take(6)
        val old = ChoiceGroup(title, listOf("身份证"), packed = setOf("身份证"))
        val menu = ChoiceBook(listOf(ChoiceGroup("正餐", listOf(dish), draws = listOf(dish)))).encode()
        val before = ChoiceBook(listOf(old)).encode()
        try {
            trip.savePlan(null, TripPlan(title, tomorrow, tomorrow.plusDays(2)))
            trip.savePlan(null, TripPlan(other, tomorrow, tomorrow))
            item.save(id, "身份证", location, false, null)
            prefs.edit().putString("bags", before).putString("menus", menu).commit()
            open(ChoiceVoice(ChoiceOp.OPEN, "正餐", page = "food"))
            click("draw_trip")
            click("meal_plan_$title")
            waitFor("trip_place")
            compose.onNodeWithTag("trip_place").assertTextContains(dish)
            compose.onNodeWithTag("trip_name").assertTextContains(title)
            compose.onNodeWithTag("trip_kind_FOOD").assertIsSelected()
            assertTrue(trip.list().none { it.trip == title })
            click("trip_save")
            compose.waitUntil(10_000) { trip.list().any { it.trip == title } }
            val stop = trip.list().single { it.trip == title }
            assertEquals(tomorrow, stop.date)
            assertEquals(dish, stop.place)
            assertEquals(menu, prefs.getString("menus", null))
            open(TripQuery(tomorrow))
            click("trip_bag")
            waitFor("trip_bag_save")
            assertEquals(before, prefs.getString("bags", null))
            click("trip_bag_save")
            waitFor("page_checklist")
            val packed = ChoiceBook.decode(requireNotNull(prefs.getString("bags", null))).current!!
            assertEquals(title, packed.name)
            assertEquals(old.packed, packed.packed)
            assertTrue("换洗衣物" in packed.items)
            click("bag_location_身份证", "bag_list")
            compose.waitUntil(10_000) { compose.onAllNodesWithText(location).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("page_checklist").assertExists()
            click("bag_details_身份证")
            waitFor("page_items")
            compose.waitUntil(10_000) { compose.onAllNodesWithText(location).fetchSemanticsNodes().isNotEmpty() }

            val repo = ReminderRepository(app)
            val original = repo.list()
            open(TripQuery(tomorrow))
            click("stop_remind_${stop.id}", "trip_timeline")
            waitFor("reminder_title")
            compose.onNodeWithTag("reminder_title").assertTextContains(dish, substring = true)
            compose.onNodeWithTag("reminder_time").assertTextContains("11:30", substring = true)
            assertEquals(original, repo.list())
        } finally {
            item.delete(id)
            trip.deleteTrip(title)
            trip.deleteTrip(other)
            prefs.edit().putString("bags", bags).putString("menus", menus).commit()
        }
    }

    @Test fun anniversaryAndCycleOnlyProposeReminders() {
        val repo = ReminderRepository(app)
        val original = repo.list()
        val dates = DateBook(app)
        val old = dates.marks
        val mark = DateMark(LocalDate.now().plusDays(7), title = "准备纪念日", letter = "私人信件")
        try {
            dates.marks = old + mark
            open(OpenPage("anniversary"))
            click("mark_remind_${mark.id}", "anniversary_list")
            waitFor("reminder_title")
            compose.onNodeWithTag("reminder_title").assertTextContains(mark.title, substring = true)
            compose.mainClock.advanceTimeBy(500)
            compose.onNodeWithText("取消").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick) {
                assertTrue(it())
            }
            compose.waitUntil(8000) { compose.onAllNodesWithTag("reminder_title").fetchSemanticsNodes().isEmpty() }
            open(OpenPage("cycle"))
            click("cycle_remind", "cycle_list")
            waitFor("reminder_title")
            compose.onNodeWithTag("reminder_title").assertTextContains("今天记得照顾好自己")
            assertEquals(original, repo.list())
        } finally { dates.marks = old }
    }
}
