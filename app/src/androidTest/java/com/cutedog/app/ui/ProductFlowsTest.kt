package com.cutedog.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.cutedog.app.MainActivity
import com.cutedog.app.chat.ChatRepository
import com.cutedog.app.data.ReminderRepository
import com.cutedog.app.life.ChoiceBook
import com.cutedog.app.life.DateBook
import com.cutedog.app.life.DateKind
import com.cutedog.app.life.ItemStore
import com.cutedog.app.life.TripKind
import com.cutedog.app.life.TripPlan
import com.cutedog.app.life.TripStore
import com.cutedog.app.life.TripStop
import com.cutedog.app.life.VoiceReview
import com.cutedog.app.life.parseVoiceAction
import com.cutedog.app.reminder.ReminderScheduler
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import java.util.UUID
import java.io.File
import java.io.FileOutputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Drives real Compose controls and SQLite persistence without clearing existing user data.
 * Each test uses a random fixture prefix; cleanup only removes its own reminder/memory IDs.
 * API 33+ notification permission must be supplied/restored by the disposable-device host.
 */
class ProductFlowsTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val prefix = "UI-${UUID.randomUUID().toString().take(8)}-"
    private fun fixture(value: String) = prefix + value
    private fun reminders() = ReminderRepository(context).list().filter { it.title.startsWith(prefix) }
    private fun memories() = ChatRepository(context).memories().filter { it.text.startsWith(prefix) }
    private val compose = createAndroidComposeRule<MainActivity>()
    private var hadIntroduction = false
    private var introductionValue = false
    private var evidenceReminderId: Long? = null
    private val isolate = object : ExternalResource() {
        override fun before() {
            assumeTrue("Provision POST_NOTIFICATIONS on the disposable test emulator; tests do not alter device permissions.", Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
            val prefs = context.getSharedPreferences("onboarding", 0)
            hadIntroduction = prefs.contains("completed"); introductionValue = prefs.getBoolean("completed", false)
            prefs.edit().putBoolean("completed", true).commit()
        }
        override fun after() {
            val repository = ReminderRepository(context)
            reminders().forEach { repository.delete(it.id); ReminderScheduler(context).cancel(it.id) }
            val chat = ChatRepository(context)
            memories().forEach { chat.deleteMemory(it.id) }
            val edit = context.getSharedPreferences("onboarding", 0).edit()
            if (hadIntroduction) edit.putBoolean("completed", introductionValue) else edit.remove("completed")
            edit.commit()
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(isolate).around(compose)

    @Test fun threeTabsExposeTheirRealScreensAndSevenHomeTools() {
        compose.onNodeWithTag("nav_0").performClick()
        compose.onNodeWithTag("home_screen").assertIsDisplayed()
        compose.onNodeWithTag("nav_3").assertIsDisplayed()
        compose.onNodeWithText("一日一暖").assertDoesNotExist()
        compose.onNodeWithTag("daily_favorite").assertDoesNotExist()
        compose.onNodeWithTag("home_focus").assertExists()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("私密记录", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithText("照顾好自己", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("日常").assertDoesNotExist()
        for (section in LifeSection.entries.filterNot { it == LifeSection.TRIP }) {
            compose.onNodeWithTag("life_" + section.key).performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("hint_" + section.key, useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithTag("quick_" + section.key).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag("life_trip").assertIsDisplayed().performClick()
        compose.onNodeWithTag("page_trip").assertIsDisplayed()
        compose.onNodeWithTag("nav_0").performClick()
        compose.onNodeWithTag("life_memo").performClick()
        compose.onNodeWithTag("reminders_screen").assertIsDisplayed()
        compose.onNodeWithTag("nav_2").performClick()
        compose.onNodeWithTag("chat_input").assertIsDisplayed()
        compose.onNodeWithTag("nav_3").performClick()
        compose.onNodeWithTag("pet_settings_screen").assertIsDisplayed()
        compose.onNodeWithTag("pet_microphone").assertIsDisplayed()
        compose.onNodeWithTag("pet_regions").assertDoesNotExist()
        compose.onNodeWithTag("settings_look").performScrollTo().performClick()
        compose.onNodeWithTag("pet_regions").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings_back").performClick()
        compose.onNodeWithTag("pet_regions").assertDoesNotExist()
        compose.onNodeWithTag("settings_access").performScrollTo().performClick()
        compose.onNodeWithText("精确闹钟").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings_back").performClick()
        compose.onNodeWithTag("settings_data").performScrollTo().assertIsDisplayed()
    }

    @Test fun photoIsReadableAfterTheCameraFileAndDraftAreGone() {
        val store = ItemStore.get(context)
        val id = UUID.randomUUID().toString()
        val camera = store.cameraUri(id)
        var draft: String? = null
        try {
            val original = android.graphics.BitmapFactory.decodeResource(context.resources, com.cutedog.app.R.drawable.life_icons)
            try {
                requireNotNull(context.contentResolver.openOutputStream(camera)).use {
                    assertTrue(original.compress(android.graphics.Bitmap.CompressFormat.JPEG, 96, it))
                }
            } finally { original.recycle() }
            draft = store.prepare(camera)
            store.discardCamera(id)
            store.save(id, prefix, "书桌", false, draft)
            store.discardDraft(draft)
            store.save(id, prefix, "抽屉", true, null)
            val preview = requireNotNull(store.photo(id, null, 192))
            assertTrue(preview.width in 1..192 && preview.height in 1..192)
            preview.recycle()
            store.save(id, prefix, "抽屉", false, null)
            assertNull(store.photo(id, null, 192))
        } finally {
            store.discardDraft(draft)
            store.discardCamera(id)
            store.delete(id)
        }
    }

    @Test fun homeExpandsOnlyTheNearestTripAndTravelHasItsOwnTab() {
        val store = TripStore.get(context)
        assumeTrue("Use an empty travel library", store.plans().isEmpty())
        val day = java.time.LocalDate.now().plusDays(1)
        val nearer = "厦门之行"
        val later = "西双版纳之行"
        compose.onNodeWithTag("nav_3").performClick()
        try {
            store.save(TripStop(trip = later, date = day.plusDays(15), place = "野象谷"))
            val id = store.save(TripStop(trip = nearer, date = day, place = "厦门园林植物园",
                start = java.time.LocalTime.of(9, 0), end = java.time.LocalTime.of(11, 30),
                transport = "地铁 1 号线", subplaces = listOf("雨林世界", "多肉植物区")))
            compose.onNodeWithTag("nav_0").performClick()
            compose.waitUntil(8_000) { compose.onAllNodesWithTag("home_trip").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("trip_details").assertDoesNotExist()
            compose.onNodeWithTag("home_trip").performScrollTo().performClick()
            compose.onNodeWithTag("trip_details").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("雨林世界 → 多肉植物区").assertIsDisplayed()
            compose.onNodeWithText("野象谷").assertDoesNotExist()
            compose.onNodeWithText("09:00").assertExists()
            compose.onNodeWithText("11:30").assertExists()
            compose.onNodeWithTag("home_trip").performScrollTo().performClick()
            compose.onNodeWithTag("trip_details").assertDoesNotExist()
            compose.onNodeWithTag("life_trip").performClick()
            compose.onNodeWithTag("page_trip").assertIsDisplayed()
            compose.waitUntil(8_000) { compose.onAllNodesWithTag("trip_stop_$id").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("trip_stop_$id").performScrollTo().assertIsDisplayed()
        } finally {
            store.deleteTrip(nearer)
            store.deleteTrip(later)
        }
    }

    @Test fun shortcutsOpenOnHomeAndMealDrawIsSavedOnlyOnce() {
        val choices = context.getSharedPreferences("daily_choices", 0)
        val dates = DateBook(context)
        val store = ItemStore.get(context)
        assumeTrue("Use an empty daily library", dates.cycles.isEmpty() && dates.marks.isEmpty() &&
            choices.all.isEmpty() && store.list().isEmpty())
        fun launch(key: String) {
            compose.onNodeWithTag("quick_$key").performScrollTo().performClick()
            compose.onNodeWithTag("home_screen").assertExists()
            compose.onNodeWithTag("page_$key").assertDoesNotExist()
        }
        try {
            for (key in listOf("memo", "cycle", "anniversary", "items", "checklist")) {
                launch(key)
                compose.waitUntil(8_000) { compose.onAllNodesWithText("取消").fetchSemanticsNodes().isNotEmpty() }
                cancelReview()
            }
            assertTrue(dates.cycles.isEmpty() && dates.marks.isEmpty() && store.list().isEmpty())
            assertFalse(choices.contains("bags"))
            launch("food")
            compose.waitUntil(5_000) { choices.contains("menus") }
            val before = requireNotNull(choices.getString("menus", null))
            val menu = com.cutedog.app.life.ChoiceBook.decode(before)
            val pick = requireNotNull(menu.current).draws.single()
            compose.onNodeWithText("今天吃$pick！", substring = true).assertIsDisplayed()
            compose.onNodeWithText("知道啦").performClick()
            compose.onNodeWithTag("home_screen").assertIsDisplayed()
            assertEquals(before, choices.getString("menus", null))
        } finally {
            choices.edit().remove("menus").apply()
        }
    }

    @Test fun dailyToolsKeepTheirRecordsAcrossNavigation() {
        val dates = DateBook(context)
        val choices = context.getSharedPreferences("daily_choices", 0)
        val store = ItemStore.get(context)
        assumeTrue("Use an empty daily library", dates.cycles.isEmpty() && dates.marks.isEmpty() &&
            !dates.gentleReminder && choices.all.isEmpty() && store.list().isEmpty())
        val name = fixture("钥匙")
        fun open(key: String) {
            compose.onNodeWithTag("nav_0").performClick()
            compose.onNodeWithTag("life_$key").performScrollTo().performClick()
            compose.onNodeWithTag("page_$key").assertIsDisplayed()
        }
        fun tap(label: String) = compose.onNodeWithText(label).performClick()
        try {
            open("cycle")
            tap("今天开始")
            compose.onNodeWithText("经期第 1 天").assertExists()
            tap("今天结束")
            assertNotNull(dates.cycles.single().end)
            compose.onNodeWithTag("life_back").performClick()
            compose.onNodeWithTag("home_tools").assertIsDisplayed()
            open("anniversary")
            tap("＋ 记一个日子")
            compose.onAllNodes(hasSetTextAction())[0].performTextInput(prefix)
            compose.onAllNodes(hasSetTextAction())[1].performTextInput(fixture("信"))
            tap("保存")
            compose.onNodeWithText(fixture("信")).assertExists()
            open("items")
            compose.waitUntil(5000) { compose.onAllNodesWithTag("item_add").fetchSemanticsNodes().isNotEmpty() }
            val button = compose.onNodeWithTag("item_add").assertHeightIsAtLeast(56.dp)
                .assertWidthIsAtLeast(232.dp).fetchSemanticsNode().boundsInRoot
            val page = compose.onNodeWithTag("page_items").fetchSemanticsNode().boundsInRoot
            assertEquals(page.center.x, button.center.x, 2f)
            tap("记位置")
            compose.onNodeWithText("物品").performTextInput(name)
            compose.onNodeWithText("放在哪里").performTextInput("蓝色抽屉")
            tap("保存位置")
            compose.waitUntil(5000) { store.list().any { it.name == name } }
            open("checklist")
            tap("手机")
            tap("一键重置")
            tap("撤销重置")
            open("food")
            tap("让糯米抽一个")
            compose.waitUntil(5000) { compose.onAllNodesWithText("换一个").fetchSemanticsNodes().isNotEmpty() }
            open("items")
            compose.waitUntil(5000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().size == 1 }
            open("anniversary")
            compose.onNodeWithText(fixture("信")).assertExists()
            open("cycle")
            compose.onNodeWithText("今天已结束").assertExists()
        } finally {
            dates.cycles = emptyList()
            dates.marks = emptyList()
            choices.edit().remove("menus").remove("bags").apply()
            store.list().filter { it.name == name }.forEach { store.delete(it.id) }
        }
    }

    private fun speak(text: String, expected: String) {
        val action = requireNotNull(parseVoiceAction(text))
        compose.activityRule.scenario.onActivity { assertTrue(VoiceReview.open(it, action)) }
        compose.waitUntil(8000) { compose.onAllNodesWithText(expected).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun spokenMemoKeepsBothTimesUntilExplicitSave() {
        val repository = ReminderRepository(context)
        val before = repository.list()
        speak("明天九点提醒我要在明晚5点开会", "确认语音备忘录")
        compose.onNodeWithTag("reminder_title").assertTextContains("17:00 开会", substring = true)
        compose.onNodeWithTag("reminder_time").assertTextContains("09:00", substring = true)
        assertEquals(before, repository.list())
        compose.onNodeWithText("取消").performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithTag("reminder_save").fetchSemanticsNodes().isEmpty() }
        assertEquals(before, repository.list())
        speak("明晚五点开会，明天九点提醒我", "确认语音备忘录")
        compose.onNodeWithTag("reminder_title").assertTextContains("17:00 开会", substring = true)
        compose.onNodeWithTag("reminder_time").assertTextContains("09:00", substring = true)
        compose.onNodeWithTag("reminder_title").performTextReplacement(fixture("17:00 开会"))
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("reminder_title").assertTextContains(fixture("17:00 开会"))
        compose.onNodeWithTag("reminder_save").performClick()
        compose.waitUntil(5000) { reminders().size == 1 }
        val alarm = java.time.LocalDate.now().plusDays(1).atTime(9, 0).atZone(java.time.ZoneId.systemDefault())
        assertEquals(alarm.toInstant().toEpochMilli(), reminders().single().dueAt)
        assertEquals(fixture("17:00 开会"), reminders().single().title)
    }

    @Test fun reopeningCompanionStartsAtTheLatestMessageEvenAfterReadingHistory() {
        val repo = ChatRepository(context)
        val ids = mutableListOf<Long>()
        try {
            repeat(22) { i -> ids += repo.add(if (i % 2 == 0) "user" else "assistant", fixture("聊天记录 $i")).id }
            repeat(2) {
                compose.onNodeWithTag("nav_2").performClick()
                compose.waitUntil(5000) { compose.onAllNodesWithTag("chat_message_${ids.last()}").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("chat_message_${ids.last()}").assertIsDisplayed()
                compose.onNodeWithTag("chat_message_${ids.first()}").assertDoesNotExist()
                val newest = compose.onNodeWithTag("chat_message_${ids.last()}").fetchSemanticsNode().boundsInRoot
                val previous = compose.onNodeWithTag("chat_message_${ids[20]}").fetchSemanticsNode().boundsInRoot
                assertTrue("Newest reply should appear below the question", newest.top >= previous.bottom)
                compose.onNodeWithTag("chat_messages").performScrollToIndex(21)
                compose.onNodeWithTag("chat_message_${ids.first()}").assertIsDisplayed()
                compose.onNodeWithTag("nav_0").performClick()
            }
        } finally {
            ids.forEach { repo.deleteMessage(it) }
        }
    }

    @Test fun dateAndMinuteWheelsRespectLeapYearsAndCancel() {
        speak("明早九点提醒我带钥匙", "确认语音备忘录")
        fun select(wheel: String, value: Int) {
            compose.onNodeWithTag("wheel_$wheel").performSemanticsAction(SemanticsActions.SetProgress) { it(value.toFloat()) }
            compose.waitForIdle()
        }
        compose.onNodeWithTag("reminder_time").performScrollTo().performClick()
        select("hour", 18)
        compose.onNodeWithTag("wheel_cancel").performClick()
        compose.onNodeWithTag("reminder_time").assertTextContains("09:00", substring = true).performClick()
        select("year", 2032)
        select("month", 2)
        select("day", 29)
        select("hour", 16)
        select("minute", 37)
        select("year", 2033)
        compose.onNodeWithTag("wheel_day").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "28 日"))
        compose.onNodeWithTag("wheel_confirm").assertIsEnabled().performClick()
        compose.onNodeWithTag("reminder_time").assertTextContains("16:37", substring = true)
        compose.onNodeWithText("取消").performClick()
    }

    @Test fun mealPresetCanBeEnabledInPlaceAndDisabledAfterReopening() {
        val choices = context.getSharedPreferences("daily_choices", 0)
        assumeTrue("Use a fresh menu", !choices.contains("menus"))
        val dish = "香菇烧卖"
        fun tapDish(tag: String) {
            compose.onNodeWithTag("meal_list").performScrollToNode(hasTestTag(tag))
            compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().performClick()
        }
        try {
            compose.onNodeWithTag("life_food").performScrollTo().performClick()
            compose.onNodeWithText("早餐").performClick()
            compose.onNodeWithText("补充菜品").assertDoesNotExist()
            tapDish("meal_enable_$dish")
            compose.onNodeWithTag("life_back").performClick()
            compose.onNodeWithTag("life_food").performScrollTo().performClick()
            tapDish("meal_disable_$dish")
            compose.onNodeWithTag("meal_list").performScrollToNode(hasTestTag("meal_enable_$dish"))
            compose.onNodeWithTag("meal_enable_$dish").assertIsDisplayed()
        } finally {
            choices.edit().remove("menus").apply()
        }
    }

    private fun cancelReview() {
        // A dialog window may still be sliding even after the control has stable local
        // bounds. Exercise the actual visible cancel action and verify the sheet closes.
        val button = compose.onNodeWithText("取消")
        // A slow frame can make two consecutive samples coincide before the sheet
        // finishes entering. Advance the Compose animation before measuring stability.
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        var lastTop = Float.NaN
        var stationarySince = 0L
        compose.waitUntil(5000) {
            val top = button.fetchSemanticsNode().boundsInWindow.top
            val now = android.os.SystemClock.uptimeMillis()
            if (!button.isDisplayed() || top != lastTop) stationarySince = now
            lastTop = top
            now - stationarySince >= 100
        }
        button.assertIsDisplayed().assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick) {
            assertTrue("Cancel was not handled", it())
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText("取消").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun builtInSamplesStayOutOfTheUsersRecords() {
        val dates = DateBook(context)
        val store = ItemStore.get(context)
        val repo = ReminderRepository(context)
        assumeTrue("Requires unused examples", dates.marks.isEmpty() && store.list().isEmpty() && repo.list().isEmpty())
        fun open(page: String) {
            compose.onNodeWithTag("nav_0").performClick()
            compose.onNodeWithTag("life_$page").performScrollTo().performClick()
        }
        open("memo")
        compose.onNodeWithTag("memo_example_0").performClick()
        compose.onNodeWithTag("reminder_title").assertTextContains("起身喝水")
        cancelReview()
        open("items")
        compose.waitUntil(5000) { compose.onAllNodesWithTag("items_example_0").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("items_example_0").performClick()
        compose.onNodeWithText("套用位置示例").assertExists()
        cancelReview()
        open("anniversary")
        compose.onNodeWithText("在一起的第一天").performClick()
        compose.onNodeWithText("保存").performClick()
        compose.onNodeWithText("请选择日期").assertExists()
        cancelReview()
        assertTrue(dates.marks.isEmpty() && store.list().isEmpty() && repo.list().isEmpty())
    }

    @Test fun dailyVoiceEditsRequireReviewAndCanBeCancelled() {
        val dates = DateBook(context)
        val choices = context.getSharedPreferences("daily_choices", 0)
        val store = ItemStore.get(context)
        assumeTrue("Use an empty daily library", dates.cycles.isEmpty() && dates.marks.isEmpty() &&
            choices.all.isEmpty() && store.list().isEmpty())
        try {
            speak("记录今天经期开始，有点腰酸", "确认经期记录")
            compose.onNodeWithText("有点腰酸").assertExists()
            cancelReview()
            assertTrue(dates.cycles.isEmpty())
            speak("记一下妈妈的生日是六月八号", "确认纪念日")
            compose.onNodeWithText("妈妈的生日").assertExists()
            cancelReview()
            assertTrue(dates.marks.isEmpty())
            speak("记一下护照放在衣柜第二层", "确认物品位置")
            compose.onNodeWithText("衣柜第二层").assertExists()
            cancelReview()
            assertTrue(store.list().isEmpty())
            speak("把雨伞加入旅行清单", "确认保存")
            compose.onNodeWithText("物品名称").assertTextContains("雨伞")
            cancelReview()
            speak("把牛肉面加入正餐", "确认保存")
            compose.onNodeWithText("菜名或店名").assertTextContains("牛肉面")
            cancelReview()
            assertTrue(choices.all.isEmpty())
            speak("抽个早餐", "换一个")
            assertTrue(choices.contains("menus"))
        } finally {
            choices.edit().remove("menus").apply()
        }
    }

    @Test fun acceptedVoiceDraftsPersistAllSevenTools() {
        val dates = DateBook(context)
        val items = ItemStore.get(context)
        val trips = TripStore.get(context)
        val choices = context.getSharedPreferences("daily_choices", 0)
        val repo = ReminderRepository(context)
        assumeTrue("Use an empty daily library on the disposable emulator",
            dates.cycles.isEmpty() && dates.marks.isEmpty() && !dates.gentleReminder &&
                items.list().isEmpty() && choices.all.isEmpty() && trips.plans().isEmpty() &&
                trips.list().isEmpty() && repo.list().isEmpty())
        val today = java.time.LocalDate.now()
        val tomorrow = today.plusDays(1)
        val alarm = tomorrow.atTime(9, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val checks = linkedMapOf<String, () -> Boolean>()
        fun containsOnce(key: String, group: String, value: String): Boolean {
            val book = ChoiceBook.decode(choices.getString(key, null) ?: return false)
            return book.groups.singleOrNull { it.name == group }?.items?.count { it == value } == 1
        }
        fun accept(text: String, title: String, button: SemanticsMatcher, saved: () -> Boolean) {
            speak(text, title)
            compose.mainClock.advanceTimeBy(500)
            compose.waitForIdle()
            assertFalse("Saved before confirmation: $text", saved())
            compose.onNode(button).assertIsDisplayed().assertIsEnabled()
                .performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
            compose.waitUntil(10_000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isEmpty() }
            assertTrue("Incorrect or missing record: $text", saved())
            checks[text] = saved
        }
        try {
            accept("明晚五点开会，明天九点提醒我", "确认语音备忘录", hasTestTag("reminder_save")) {
                repo.list().singleOrNull()?.let { it.dueAt == alarm && "17:00 开会" in it.title } == true
            }
            accept("记录今天经期开始，有点腰酸", "确认经期记录", hasText("保存")) {
                DateBook(context).cycles.singleOrNull()?.let {
                    it.start == today && it.end == null && it.feeling == "有点腰酸"
                } == true
            }
            accept("记一下妈妈的生日是六月八号", "确认纪念日", hasText("保存")) {
                DateBook(context).marks.singleOrNull()?.let {
                    it.title == "妈妈的生日" && it.kind == DateKind.BIRTHDAY &&
                        it.date.monthValue == 6 && it.date.dayOfMonth == 8
                } == true
            }
            accept("记一下护照放在衣柜第二层", "确认物品位置", hasText("保存位置")) {
                items.list().singleOrNull()?.let { it.name == "护照" && it.place == "衣柜第二层" } == true
            }
            accept("把雨衣加入旅行清单", "确认保存", hasText("确认保存")) {
                containsOnce("bags", "旅行", "雨衣")
            }
            accept("把牛肉面加入正餐", "确认保存", hasText("确认保存")) {
                containsOnce("menus", "正餐", "牛肉面")
            }
            accept("记个行程，明天下午两点到三点半，坐地铁去植物园，备注西门入园", "确认语音行程", hasTestTag("trip_save")) {
                trips.list().singleOrNull()?.let {
                    it.date == tomorrow && it.place == "植物园" && it.transport == "坐地铁" &&
                        it.start == java.time.LocalTime.of(14, 0) && it.end == java.time.LocalTime.of(15, 30) &&
                        it.notes == "西门入园" && trips.plans().any { plan -> plan.name == it.trip && tomorrow in plan.start..plan.end }
                } == true
            }
            compose.activityRule.scenario.recreate()
            compose.waitForIdle()
            checks.forEach { (text, saved) -> assertTrue("Record changed after recreation: $text", saved()) }
        } finally {
            repo.list().filter { it.dueAt == alarm && "17:00 开会" in it.title }.forEach {
                repo.delete(it.id)
                ReminderScheduler(context).cancel(it.id)
            }
            dates.cycles = dates.cycles.filterNot { it.start == today && it.feeling == "有点腰酸" }
            dates.marks = dates.marks.filterNot { it.title == "妈妈的生日" }
            items.list().filter { it.name == "护照" && it.place == "衣柜第二层" }.forEach { items.delete(it.id) }
            choices.edit().remove("bags").remove("menus").apply()
            trips.list().filter { it.place == "植物园" && it.notes == "西门入园" }.forEach { trips.deleteTrip(it.trip) }
        }
    }

    @Test fun spokenTripPlanThenLunchStayInTheNamedArchive() {
        val store = TripStore.get(context)
        assumeTrue("Use an empty travel library", store.plans().isEmpty() && store.list().isEmpty())
        val start = java.time.LocalDate.of(java.time.LocalDate.now().year, 5, 1)
        val plan = TripPlan("厦门之行", start, start.plusDays(2))
        fun confirm(tag: String) {
            compose.mainClock.advanceTimeBy(500)
            compose.waitForIdle()
            compose.onNodeWithTag(tag).assertIsDisplayed().assertIsEnabled()
                .performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
            compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }
        }
        try {
            speak("新建旅行计划，叫厦门之行，五月一号到三号", "确认语音旅行")
            compose.onNodeWithTag("trip_plan_name").assertTextContains(plan.name)
            assertTrue(store.plans().isEmpty() && store.list().isEmpty())
            confirm("trip_plan_save")
            assertEquals(listOf(plan), store.plans())

            speak("给厦门之行添加一站，五月二号中午十二点，午餐，沙茶面馆", "确认语音行程")
            compose.onNodeWithTag("trip_name").assertTextContains(plan.name)
            compose.onNodeWithTag("trip_place").assertTextContains("沙茶面馆")
            compose.onNodeWithTag("trip_kind_FOOD").assertIsSelected()
            assertTrue(store.list().isEmpty())
            confirm("trip_save")
            assertEquals(listOf(plan), store.plans())
            val lunch = store.list().single()
            assertEquals(plan.name, lunch.trip)
            assertEquals(start.plusDays(1), lunch.date)
            assertEquals(java.time.LocalTime.NOON, lunch.start)
            assertEquals(TripKind.FOOD, lunch.category)
            assertEquals("沙茶面馆", lunch.place)
        } finally {
            store.deleteTrip(plan.name)
        }
    }

    @Test fun createSearchCompleteUndoAndDeleteReminder() = captureReminderFailure {
        createReminder("给老师发邮件")
        val repository = ReminderRepository(context)
        val id = reminders().single().id
        evidenceReminderId = id
        compose.onNodeWithTag("reminder_search").performTextInput(prefix)
        compose.waitForIdle()
        compose.onNodeWithTag("reminder_search").assertTextContains(prefix)
        compose.onNodeWithTag("reminder_search").performImeAction()
        // Search requests keyboard hiding and focus clearing in the real UI. Observe
        // the resulting semantics instead of racing the API26 IME/layout update.
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("reminder_search") and
                SemanticsMatcher.expectValue(SemanticsProperties.Focused, false))
                .fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithTag("reminder_search").assertIsNotFocused()
        compose.onNodeWithTag("reminders_list").performScrollToNode(hasTestTag("reminder_complete_$id"))
        compose.onNodeWithTag("reminder_$id").assertExists()
        compose.onNodeWithTag("reminder_complete_$id").assertIsDisplayed().performClick()
        compose.waitUntil(5000) { repository.get(id)?.completed == true }
        compose.onNodeWithTag("reminders_list").performScrollToNode(hasTestTag("reminder_filter_4"))
        compose.onNodeWithTag("reminder_filter_4").performClick()
        compose.onNodeWithTag("reminders_list").performScrollToNode(hasTestTag("reminder_complete_$id"))
        compose.onNodeWithTag("reminder_complete_$id").assertIsDisplayed().performClick()
        compose.waitUntil(5000) { repository.get(id)?.completed == false }
        compose.onNodeWithTag("reminders_list").performScrollToNode(hasTestTag("reminder_filter_0"))
        compose.onNodeWithTag("reminder_filter_0").performClick()
        compose.onNodeWithTag("reminders_list").performScrollToNode(hasTestTag("reminder_$id"))
        compose.onNodeWithTag("reminder_$id").performClick()
        compose.onNodeWithText("删除这件事项").performScrollTo().performClick()
        compose.onNodeWithText("删除", useUnmergedTree = true).performClick()
        compose.waitUntil(5000) { repository.get(id) == null }
    }

    @Test fun recreationPreservesEditingIdentityAndDraft() {
        createReminder("旋转前的事项")
        val repository = ReminderRepository(context)
        val id = reminders().single().id
        compose.onNodeWithTag("reminders_list").performScrollToNode(hasTestTag("reminder_$id"))
        compose.onNodeWithTag("reminder_$id").performClick()
        compose.onNodeWithTag("reminder_title").performTextReplacement(fixture("旋转后的事项"))
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("reminder_title").assertTextContains(fixture("旋转后的事项"))
        compose.onNodeWithTag("reminder_save").performClick()
        compose.waitUntil(5000) { repository.get(id)?.title == fixture("旋转后的事项") }
        assertEquals(1, reminders().size)
        assertEquals(id, reminders().single().id)
    }

    @Test fun recreationDuringNewSaveDoesNotInsertTwice() {
        compose.onNodeWithTag("nav_0").performClick()
        compose.onNodeWithTag("life_memo").performClick()
        compose.onNodeWithTag("reminder_new").performClick()
        compose.onNodeWithTag("reminder_title").performTextInput(fixture("只保存一次"))
        compose.onNodeWithTag("reminder_save").performClick()
        compose.activityRule.scenario.recreate()
        compose.waitUntil(5000) { reminders().size == 1 }
        compose.waitForIdle()
        compose.onNodeWithTag("reminder_save").assertDoesNotExist()
        assertEquals(fixture("只保存一次"), reminders().single().title)
    }

    @Test fun createReadEditAndDeleteExplicitMemory() {
        compose.onNodeWithTag("nav_2").performClick()
        compose.onNodeWithTag("chat_memories").performClick()
        compose.onNodeWithTag("memory_input").performTextInput(fixture("我正在学习日语"))
        compose.onNodeWithTag("memory_save").performClick()
        val repository = ChatRepository(context)
        compose.waitUntil(5000) { memories().size == 1 }
        val id = memories().single().id
        compose.onNodeWithTag("memory_list").performScrollToNode(hasText(fixture("我正在学习日语")))
        compose.onNodeWithText(fixture("我正在学习日语")).assertExists()
        compose.onNodeWithTag("memory_edit_$id").performClick()
        compose.onNodeWithTag("memory_input").performTextReplacement(fixture("我正在准备日语考试"))
        compose.onNodeWithTag("memory_save").performClick()
        compose.waitUntil(5000) { memories().single().text == fixture("我正在准备日语考试") }
        compose.onNodeWithTag("memory_list").performScrollToNode(hasTestTag("memory_delete_$id"))
        compose.onNodeWithTag("memory_delete_$id").performClick()
        compose.waitUntil(5000) { memories().isEmpty() }
        assertTrue(memories().isEmpty())
    }

    @Test fun largeTextAndLandscapeKeepNavigationAndControlsReachable() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).bufferedReader().use { it.readText().trim() }
        val oldScale = shell("settings get system font_scale")
        var oldOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        compose.activityRule.scenario.onActivity { oldOrientation = it.requestedOrientation }
        try {
            shell("settings put system font_scale 1.5")
            compose.waitUntil(10000) { compose.activity.resources.configuration.fontScale >= 1.45f }
            compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
            compose.onNodeWithTag("nav_0").performClick()
            compose.onNodeWithTag("life_memo").performClick()
            compose.onNodeWithTag("reminder_new").assertIsDisplayed().performClick()
            compose.onNodeWithTag("reminder_title").performTextInput(fixture("大字与横屏可编辑"))
            compose.onNodeWithTag("reminder_save").assertIsDisplayed().performClick()
            compose.waitUntil(5000) { reminders().any { it.title == fixture("大字与横屏可编辑") } }
            compose.onNodeWithTag("nav_3").performClick()
            compose.onNodeWithTag("settings_feedback").performScrollTo().performClick()
            compose.onNodeWithTag("pet_gestures").performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("nav_2").performClick()
            compose.onNodeWithTag("chat_memories").performClick()
            compose.onNodeWithTag("memory_list").performScrollToNode(hasTestTag("memory_input"))
            compose.onNodeWithTag("memory_input").assertIsDisplayed().performTextInput(fixture("大字横屏记忆"))
            compose.onNodeWithTag("memory_list").performScrollToNode(hasTestTag("memory_save"))
            compose.onNodeWithTag("memory_save").assertIsDisplayed().performClick()
            compose.waitUntil(5000) { memories().any { it.text == fixture("大字横屏记忆") } }
            compose.onNodeWithText("关闭").performClick()
            compose.onNodeWithTag("nav_0").performClick()
            compose.onNodeWithTag("life_memo").performClick()
            compose.onNodeWithTag("reminders_list").performScrollToNode(hasTestTag("reminder_delivery"))
            compose.onNodeWithTag("reminder_delivery").performScrollTo().performClick()
            compose.onNodeWithTag("delivery_list").performScrollToNode(hasTestTag("delivery_retry"))
            compose.onNodeWithTag("delivery_retry").assertIsDisplayed()

        } finally {
            if (oldScale.toFloatOrNull() != null) shell("settings put system font_scale $oldScale") else shell("settings delete system font_scale")
            compose.activityRule.scenario.onActivity { it.requestedOrientation = oldOrientation }
        }
    }

    private fun createReminder(label: String) {
        val title = fixture(label)
        compose.onNodeWithTag("nav_0").performClick()
        compose.onNodeWithTag("life_memo").performClick()
        compose.onNodeWithTag("reminder_new").performClick()
        compose.onNodeWithTag("reminder_title").performTextInput(title)
        compose.onNodeWithTag("reminder_save").performClick()
        compose.waitUntil(5000) { reminders().any { it.title == title } }
        compose.waitForIdle()
    }

    /** Capture inside the test body, before Compose teardown and the outer fixture cleanup rule. */
    private fun captureReminderFailure(block: () -> Unit) {
        try { block() } catch (failure: Throwable) {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val phase = InstrumentationRegistry.getArguments().getString("cuteDogEvidencePhase")
                ?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]{1,24}")) } ?: "manual"
            val errors = JSONArray()
            val metadata = JSONObject().put("test", "createSearchCompleteUndoAndDeleteReminder")
                .put("api", Build.VERSION.SDK_INT).put("phase", phase).put("fixturePrefix", prefix)
                .put("capturedAtMillis", System.currentTimeMillis()).put("failureType", failure.javaClass.name)
                .put("note", "Failure-only observations before cleanup; successive semantics queries are not one atomic tree snapshot.")
            fun attempt(label: String, capture: () -> Unit) {
                try { capture() } catch (error: Throwable) { errors.put("$label: ${error.javaClass.simpleName}") }
            }
            try {
                val base = requireNotNull(context.getExternalFilesDir(null)) { "External test evidence directory unavailable" }
                val directory = File(base, "ui-test-evidence/$phase/$prefix").apply { check(mkdirs() || isDirectory) }
                // Screenshot first: later tree queries must not cause fixture cleanup before capture.
                attempt("screenshot") {
                    val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                    try { FileOutputStream(File(directory, "screen.png")).use { check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) } }
                    finally { bitmap.recycle() }
                }
                for (unmerged in listOf(false, true)) attempt("semantics-$unmerged") {
                    File(directory, if (unmerged) "semantics-unmerged.txt" else "semantics-merged.txt")
                        .writeText(compose.onRoot(useUnmergedTree = unmerged).printToString(maxDepth = 30))
                    val tags = listOf("reminder_search", "reminders_list") + evidenceReminderId?.let { listOf("reminder_$it", "reminder_complete_$it") }.orEmpty()
                    val observations = JSONArray()
                    for (tag in tags) {
                        val nodes = compose.onAllNodesWithTag(tag, useUnmergedTree = unmerged).fetchSemanticsNodes()
                        observations.put(JSONObject().put("tag", tag).put("count", nodes.size)
                            .put("boundsInRoot", JSONArray(nodes.map { it.boundsInRoot.toString() })))
                    }
                    metadata.put(if (unmerged) "unmergedNodes" else "mergedNodes", observations)
                }
                attempt("activity-window") {
                    compose.runOnUiThread {
                        val activity = compose.activity
                        val decor = activity.window.decorView
                        val visible = android.graphics.Rect().also(decor::getWindowVisibleDisplayFrame)
                        val insets = androidx.core.view.ViewCompat.getRootWindowInsets(decor)
                        metadata.put("activityWindow", JSONObject().put("width", decor.width).put("height", decor.height)
                            .put("visibleFrame", visible.toString()).put("focused", decor.hasWindowFocus())
                            .put("imeVisibleCompat", insets?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) ?: JSONObject.NULL)
                            .put("softInputMode", activity.window.attributes.softInputMode)
                            .put("fontScale", activity.resources.configuration.fontScale)
                            .put("orientation", activity.resources.configuration.orientation))
                    }
                }
                for ((file, command) in listOf("input-method.txt" to "dumpsys -t 5 input_method", "windows.txt" to "dumpsys -t 5 window windows")) attempt(file) {
                    ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).bufferedReader().use {
                        File(directory, file).writeText(it.readText())
                    }
                }
                metadata.put("captureErrors", errors)
                File(directory, "failure.json").writeText(metadata.toString(2))
                android.util.Log.i("CuteDogUiEvidence", "Failure evidence saved: ui-test-evidence/$phase/$prefix")
            } catch (captureFailure: Throwable) {
                // The original business assertion stays the failure, never a diagnostics exception.
                failure.addSuppressed(IllegalStateException("UI failure evidence capture failed: ${captureFailure.javaClass.simpleName}"))
            }
            throw failure
        }
    }
}
