package com.cutedog.app.life

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.content.ContentUris
import android.graphics.BitmapFactory
import android.provider.MediaStore
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.width
import androidx.core.app.ActivityOptionsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.cutedog.app.ui.CuteDogTheme
import com.cutedog.app.ui.milkBackground
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

class TripFlowTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext

    @Test fun upgradeBuildsOneRangePerLegacyTripWithoutRewritingItsStops() {
        android.database.sqlite.SQLiteDatabase.create(null).use { database ->
            database.execSQL("CREATE TABLE stop(id INTEGER PRIMARY KEY, trip TEXT,day INTEGER,place TEXT)")
            database.execSQL("INSERT INTO stop VALUES(11,'厦门',22,'沙坡尾'),(12,'厦门',19,'鼓浪屿'),(13,'大理',40,'洱海')")
            TripStore.get(app).onUpgrade(database, 1, 2)
            database.rawQuery("SELECT first_day,last_day FROM plan WHERE name='厦门'", null).use {
                assertTrue(it.moveToFirst())
                assertEquals(19, it.getInt(0))
                assertEquals(22, it.getInt(1))
            }
            database.rawQuery("SELECT place,places FROM stop WHERE id=13", null).use {
                assertTrue(it.moveToFirst())
                assertEquals("洱海", it.getString(0))
                assertEquals("[]", it.getString(1))
            }
        }
    }

    @Test fun chooseRangeSaveAnEmptyArchiveAddSubplacesAndRenameIndependently() {
        assertEquals("true", InstrumentationRegistry.getArguments().getString("cuteDogDisposable"))
        val store = TripStore.get(app)
        val name = "Xiamen-" + UUID.randomUUID().toString().take(6)
        val other = "西双版纳-" + UUID.randomUUID().toString().take(6)
        val day = LocalDate.now().withDayOfMonth(4)
        try {
            store.savePlan(null, TripPlan(other, day, day.plusDays(2)))
            compose.setContent {
                CuteDogTheme {
                    Surface(Modifier.fillMaxSize().safeDrawingPadding()) { TripPage() }
                }
            }
            awaitTag("trip_switch")
            compose.onNodeWithTag("trip_switch").performClick()
            awaitTag("trip_create")
            compose.onNodeWithTag("trip_create").performClick()
            awaitTag("trip_plan_name")
            compose.onNodeWithTag("trip_calendar_$day").performScrollTo().performClick()
            compose.onNodeWithTag("trip_calendar_${day.plusDays(3)}").performScrollTo().performClick()
            capture("calendar")
            compose.onNodeWithTag("trip_plan_name").performScrollTo().performTextInput(name)
            compose.onNodeWithTag("trip_plan_save").assertIsEnabled().performClick()
            compose.waitUntil(10_000) { store.plans().any { it.name == name && it.dayCount == 4 } }
            compose.waitUntil(10_000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
            awaitTag("trip_day_${day.plusDays(3)}")
            compose.onNodeWithTag("trip_day_${day.plusDays(1)}").performClick()
            compose.onNodeWithTag("trip_add").performScrollTo().performClick()
            awaitTag("trip_place")
            compose.onNodeWithTag("trip_place").performTextInput("Park")
            for ((index, label) in listOf("Entrance", "Garden").withIndex()) {
                compose.onNodeWithTag("trip_add_subplace").performScrollTo().performClick()
                compose.onNodeWithTag("trip_sub_$index").performScrollTo().performTextInput(label)
            }
            compose.onNodeWithTag("trip_save").assertIsEnabled().performClick()
            compose.waitUntil(10_000) { store.list().any { it.trip == name } }
            val saved = store.list().single { it.trip == name }
            assertEquals(day.plusDays(1), saved.date)
            assertEquals(TripKind.VISIT, saved.category)
            assertEquals(listOf("Entrance", "Garden"), saved.subplaces)
            awaitTag("trip_stop_${saved.id}")
            capture("visitor")
            assertTrue(runCatching { store.savePlan(name, TripPlan(other, day, day.plusDays(3))) }.isFailure)
            assertTrue(runCatching { store.savePlan(name, TripPlan(name, day, day)) }.isFailure)
            store.savePlan(name, TripPlan("$name-2", day, day.plusDays(4)))
            assertEquals(saved.copy(trip = "$name-2"), store.list().single { it.id == saved.id })
            assertTrue(store.plans().any { it.name == other && it.dayCount == 3 })
        } finally {
            listOf(name, other, "$name-2").forEach(store::deleteTrip)
        }
    }

    @Test fun reviewTimesImportLocalScreenshotsAndReopenItinerary() {
        assertEquals("true", InstrumentationRegistry.getArguments().getString("cuteDogDisposable"))
        val store = TripStore.get(app)
        val camera = ItemStore.get(app)
        val sources = List(2) { UUID.randomUUID().toString() }
        val trip = "厦门 · 海风漫游"
        val start = LocalDate.now().plusDays(1)
        val voice = VoiceReview(TripDraft("厦门园林植物园", start, LocalTime.of(8, 0),
            LocalTime.of(10, 30), "地铁 1 号线 · 步行 10 分钟", "从西门入园，先去雨林世界看晨雾。", trip))
        val lunch = TripStop(trip = trip, date = start, place = "沙坡尾 · 沙茶面",
            start = LocalTime.NOON, end = LocalTime.of(13, 0), transport = "打车", notes = "吃完沿海边散步")
        assertFalse(store.list().any { it.trip == trip })
        try {
            val lunchId = store.save(lunch)
            val nextId = store.save(lunch.copy(date = start.plusDays(1), place = "鼓浪屿", category = TripKind.VISIT, transport = "轮渡",
                start = LocalTime.of(9, 0), end = null, notes = "三丘田码头下船，沿海慢慢走。"))
            store.save(lunch.copy(date = start.plusDays(2), place = "环岛路", category = TripKind.VISIT, transport = "骑行",
                start = LocalTime.of(16, 30), end = LocalTime.of(18, 0), notes = "带上水，傍晚看海。"))
            val photos = sources.mapIndexed { i, name ->
                camera.cameraUri(name).also { uri ->
                    requireNotNull(app.contentResolver.openOutputStream(uri)).use { stream ->
                        val image = routeSketch(i)
                        try { check(image.compress(Bitmap.CompressFormat.JPEG, 96, stream)) }
                        finally { image.recycle() }
                    }
                }
            }
            // Substitute only the external picker, retaining real URI delivery, image decoding and storage.
            val owner = object : ActivityResultRegistryOwner {
                override val activityResultRegistry = object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>,
                        input: I, options: ActivityOptionsCompat?) {
                        val request = contract.createIntent(app, input)
                        assertTrue(request.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false))
                        assertTrue(request.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
                        val data = Intent().apply {
                            clipData = ClipData.newUri(app.contentResolver, "路线", photos.first()).apply {
                                addItem(ClipData.Item(photos.last()))
                            }
                        }
                        dispatchResult(requestCode, Activity.RESULT_OK, data)
                    }
                }
            }
            compose.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                    CuteDogTheme {
                        Surface(Modifier.fillMaxSize().milkBackground().safeDrawingPadding(),
                            color = androidx.compose.ui.graphics.Color.Transparent) {
                            TripPage(voice.action)
                        }
                    }
                }
            }
            awaitTag("trip_place")
            assertEquals(3, store.list().count { it.trip == trip })
            compose.onNodeWithTag("trip_date").performScrollTo().performClick()
            compose.onNodeWithTag("wheel_day").assertExists()
            compose.onNodeWithTag("wheel_cancel").performClick()
            chooseTime("trip_start", "minute", 30)
            chooseTime("trip_end", "hour", 11)
            capture("editor")
            compose.onNodeWithTag("trip_attach").performScrollTo().performClick()
            awaitTag("trip_thumbnail", 2)
            compose.onNodeWithTag("trip_save").performClick()
            compose.waitUntil(10_000) { store.list().any { it.trip == trip && it.photos.size == 2 } }
            val stop = store.list().single { it.trip == trip && it.photos.size == 2 }
            assertEquals(LocalTime.of(8, 30), stop.start)
            assertEquals(LocalTime.of(11, 30), stop.end)
            assertEquals(2200, store.strips(stop.photos.first()).sumOf { it.second })
            assertEquals(3, store.strips(stop.photos.first()).size)
            sources.forEach(camera::discardCamera)
            // Both previews must still decode after the temporary camera files are gone.
            stop.photos.forEach { token ->
                requireNotNull(store.image(token, 0, true)) { "Missing saved thumbnail" }.recycle()
            }
            val stopTag = "trip_stop_${stop.id}"
            awaitTag(stopTag)
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("trip_save").fetchSemanticsNodes().isEmpty()
            }
            compose.onNodeWithTag(stopTag).performScrollTo().assertIsDisplayed()
            // Scope to the saved card, never count previews in the outgoing editor.
            val onCard = hasAnyAncestor(hasTestTag(stopTag))
            val rowWidth = compose.onNode(hasTestTag("trip_photos") and onCard, useUnmergedTree = true)
                .getUnclippedBoundsInRoot().width.value
            for (number in 1..2) {
                val photo = hasContentDescription("截图 $number") and onCard
                compose.onNode(photo, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
                val decoded = hasTestTag("trip_thumbnail") and hasAnyAncestor(photo)
                try {
                    compose.waitUntil(15_000) {
                        compose.onAllNodes(decoded, useUnmergedTree = true).fetchSemanticsNodes().size == 1
                    }
                    val preview = compose.onNode(decoded, useUnmergedTree = true).assertIsDisplayed()
                    val previewWidth = preview.getUnclippedBoundsInRoot().width.value
                    assertEquals("Three thumbnails with two 7dp gaps", (rowWidth - 14f) / 3, previewWidth, 1f)
                } catch (error: AssertionError) {
                    throw AssertionError("Saved photo $number: " +
                        compose.onNodeWithTag(stopTag, useUnmergedTree = true).printToString(), error)
                }
            }
            capture("itinerary")
            val fullHeight = exportFixture("trip-all", singleDay = false)
            val dayHeight = exportFixture("trip-day", singleDay = true)
            val plain = ByteArrayOutputStream()
            runBlocking { renderTripPng(store, store.list().filter { it.trip == trip }, false, plain) }
            val plainBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(plain.toByteArray(), 0, plain.size(), plainBounds)
            // One row, 20 px top spacing, tallest image 800 × 2200 scaled to 268 × 737.
            // A full-size image, cropped image or second vertical row changes this height.
            assertEquals(plainBounds.outHeight + 20 + 737, fullHeight)
            assertTrue("Trip must include both additional days", plainBounds.outHeight > dayHeight + 500)
            assertTrue("The header and both stops must remain in the text-only export", dayHeight > 850)
            compose.onNodeWithContentDescription("截图 1").performClick()
            awaitTag("trip_gallery")
            awaitTag("trip_strip_0")
            compose.onNodeWithText("下一张").performClick()
            compose.onNodeWithText("2 / 2").assertExists()
            compose.onNodeWithText("关闭").performClick()
            compose.onNodeWithTag("trip_day_${start.plusDays(1)}").performClick()
            awaitTag("trip_stop_$nextId")
            compose.onNodeWithTag("trip_day_$start").performClick()
            awaitTag("trip_stop_${stop.id}")
            // The centre of a tall card can be a photo. Tap the place name
            // after changing days so we test the edit hit area, not the gallery.
            compose.onNode(hasText(stop.place) and onCard, useUnmergedTree = true)
                .performScrollTo().assertIsDisplayed().performTouchInput { click(center) }
            awaitTag("trip_save")
            // Reveal the grid above the sticky footer before pressing its remove control.
            compose.mainClock.advanceTimeBy(600)
            compose.waitForIdle()
            compose.onNodeWithTag("trip_attach").performScrollTo().assertIsDisplayed()
            val removeFirst = compose.onNodeWithContentDescription("移除截图 1")
            removeFirst.performScrollTo()
            compose.waitUntil(5_000) { removeFirst.isDisplayed() }
            removeFirst.assertIsDisplayed().assertIsEnabled().performClick()
            compose.waitUntil(10_000) {
                compose.onAllNodesWithContentDescription("移除截图 2").fetchSemanticsNodes().isEmpty()
            }
            compose.onNodeWithContentDescription("移除截图 1").assertExists()
            compose.onNodeWithTag("trip_save").assertIsDisplayed().assertIsEnabled().performClick()
            compose.waitUntil(10_000) { store.list().single { it.id == stop.id }.photos.size == 1 }
            assertTrue(store.strips(stop.photos.first()).isEmpty())
            assertFalse(store.strips(stop.photos.last()).isEmpty())
            // A second stop cannot take ownership of this stop's photo even in a stale edit.
            assertTrue(runCatching { store.save(lunch.copy(id = lunchId, photos = stop.photos.takeLast(1))) }.isFailure)
            assertTrue(store.list().single { it.id == lunchId }.photos.isEmpty())
            store.delete(stop.id)
            assertTrue(store.strips(stop.photos.last()).isEmpty())
        } finally {
            sources.forEach(camera::discardCamera)
            store.deleteTrip(trip)
        }
    }

    private fun exportFixture(name: String, singleDay: Boolean): Int {
        val resolver = app.contentResolver
        val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        fun owned() = resolver.query(images, arrayOf("_id"),
            "relative_path=? AND owner_package_name=? AND mime_type=? AND is_pending=0",
            arrayOf("Pictures/CuteDog/", app.packageName, "image/png"), null)!!.use { c ->
            buildSet { while (c.moveToNext()) add(c.getLong(0)) }
        }
        val before = owned()
        compose.onNodeWithTag("trip_export").performClick()
        if (singleDay) {
            compose.onNodeWithTag("trip_export_day").performClick()
            compose.onNodeWithTag("trip_export_photos").performClick()
        }
        compose.onNodeWithTag("trip_export_save").performClick()
        compose.waitUntil(40_000) { compose.onAllNodesWithTag("trip_export_success", useUnmergedTree = true)
            .fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("分享长图").assertDoesNotExist()
        compose.onNodeWithText("可在系统相册的 CuteDog 相簿中查看。").assertExists()
        compose.onNodeWithTag("trip_export_close").assertIsEnabled().assertTextEquals("完成")
        compose.onNodeWithTag("trip_export_close").performClick()
        val item = ContentUris.withAppendedId(images, (owned() - before).single())
        try {
            val file = File(app.getExternalFilesDir(null), "travel-preview/$name.png")
            resolver.openInputStream(item)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, options)
            assertEquals("image/png", options.outMimeType)
            assertEquals(1080, options.outWidth)
            val scaled = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 4 })
            assertNotNull(scaled)
            if (!singleDay) {
                // Check for the ticket's dark teal body in column two alongside the map.
                val image = requireNotNull(scaled)
                val ticket = (125 until image.height).any { y ->
                    val pixel = image.getPixel(122, y)
                    Color.red(pixel) in 25..47 && Color.green(pixel) in 100..120 && Color.blue(pixel) in 93..113 &&
                        image.getPixel(210, y) == Color.rgb(255, 254, 250)
                }
                assertTrue("Second attachment should be alongside the first", ticket)
            }
            scaled?.recycle()
            return options.outHeight
        } finally { resolver.delete(item, null, null) }
    }

    private fun awaitTag(tag: String, count: Int = 1) {
        compose.waitUntil(15_000) { compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size == count }
    }

    private fun chooseTime(field: String, unit: String, value: Int) {
        compose.onNodeWithTag(field).performScrollTo().performClick()
        compose.onNodeWithTag("wheel_$unit").performSemanticsAction(SemanticsActions.SetProgress) { it(value.toFloat()) }
        compose.waitForIdle()
        compose.onNodeWithTag("wheel_confirm").performClick()
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        val root = File(app.getExternalFilesDir(null), "travel-preview").apply { mkdirs() }
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        try { File(root, "$name.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
        finally { bitmap.recycle() }
    }

    /** Generated map and ticket fixtures never use the device's photo library. */
    private fun routeSketch(i: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(800, if (i == 0) 2200 else 600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(Color.rgb(245, 238, 216))
        paint.color = Color.rgb(166, 203, 151)
        for (n in 0..8) canvas.drawCircle(680f, n * 300f, 258f, paint)
        paint.color = Color.WHITE
        paint.strokeWidth = 40f
        for (n in 0..8) canvas.drawLine(0f, 162f + n * 260, 800f, 42f + n * 260, paint)
        if (i == 0) {
            paint.color = Color.rgb(77, 134, 207)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 23f
            canvas.drawPath(Path().apply {
                moveTo(90f, 530f); lineTo(330f, 498f); lineTo(300f, 264f)
                lineTo(580f, 220f); lineTo(680f, 105f)
            }, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.rgb(222, 93, 66)
            canvas.drawCircle(680f, 105f, 36f, paint)
        } else {
            paint.color = Color.rgb(36, 110, 103)
            canvas.drawRoundRect(70f, 70f, 730f, 530f, 45f, 45f, paint)
            paint.color = Color.WHITE
            paint.textSize = 78f
            canvas.drawText("植物园 · 西门", 148f, 220f, paint)
            paint.textSize = 119f
            canvas.drawText("08 : 30", 191f, 410f, paint)
        }
        return bitmap
    }
}
