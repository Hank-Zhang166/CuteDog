package com.cutedog.app.ui

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inspector.WindowInspector
import com.cutedog.app.pet.OverlayService
import com.cutedog.app.pet.PetSettings
import com.cutedog.app.pet.behavior.GrowthStore
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.cutedog.app.MainActivity
import com.cutedog.app.data.Reminder
import com.cutedog.app.data.ReminderRepository
import com.cutedog.app.pet.PetView
import com.cutedog.app.pet.PetPart
import com.cutedog.app.pet.PetTouchRegions
import com.cutedog.app.R
import com.cutedog.app.pet.animation.FrameClipPlayer
import com.cutedog.app.reminder.ReminderScheduler
import com.cutedog.app.voice.OverlayVoiceController
import com.cutedog.app.voice.OverlayVoiceTestFixture
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

class ReviewedPetDeviceTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private companion object {
        const val MENU_WINDOW = "CuteDog interaction panel"
        const val OUTSIDE_TOUCH_WINDOW = "CuteDog outside touch"
        const val PEEK_WINDOW = "CuteDog edge peek"
        val windowFrame = Regex("""\b(?:mFrame|frame)=\[(-?\d+),\s*(-?\d+)\]\[(-?\d+),\s*(-?\d+)\]""")
        val overlayType = Regex("""\b(?:ty|type)=(?:0x0*7f6|2038|APPLICATION_OVERLAY)\b""", RegexOption.IGNORE_CASE)
    }

    private fun await(message: String, timeout: Long, condition: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + timeout
        do {
            if (condition()) return
            SystemClock.sleep(16)
        } while (SystemClock.elapsedRealtime() < until)
        fail(message)
    }

    @Test fun installedAppAndLauncherBothReportDesktopAssistantName() {
        val manager = context.packageManager
        val info = manager.getActivityInfo(android.content.ComponentName(context, MainActivity::class.java), 0)
        assertEquals("桌宠小助手", manager.getApplicationLabel(context.applicationInfo).toString())
        assertTrue("Launcher needs its own resource label on upgrade", info.labelRes != 0)
        assertEquals("桌宠小助手", info.loadLabel(manager).toString())
        val launcher = context.getSystemService(android.content.pm.LauncherApps::class.java)
        val entry = launcher.getActivityList(context.packageName, android.os.Process.myUserHandle()).single()
        assertEquals(MainActivity::class.java.name, entry.componentName.className)
        assertEquals("桌宠小助手", entry.label.toString())
    }

    @Test fun finalCareAndBallClipsDecodeThroughTheInstalledPlayer() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val player = FrameClipPlayer(context)
        try {
            // Each tick is a playback sample. The device still performs the real asynchronous
            // AssetManager read, SHA verification and WebP decode before accepting that sample.
            for ((clip, count) in mapOf("wave" to 64, "scratch" to 83, "yawn" to 64, "groom" to 125, "play_ball" to 146)) {
                val seen = sortedSetOf<Int>()
                instrumentation.runOnMainSync { assertTrue(player.request(clip)) }
                await("Did not play all $count frames of $clip; collected indices $seen", 90_000) {
                    instrumentation.runOnMainSync {
                        val frame = player.tick(1.0 / 24)
                        assertNull(frame.error)
                        if (frame.clipId == clip && !frame.loading) {
                            val bitmap = requireNotNull(frame.bitmap)
                            assertEquals(512, bitmap.width)
                            assertEquals(512, bitmap.height)
                            seen += frame.frameIndex
                        }
                    }
                    seen.size == count
                }
                assertEquals((0 until count).toList(), seen.toList())
                Log.i("CuteDogReviewedPet", "$clip: ${seen.size} displayed frames")
            }
        } finally {
            instrumentation.runOnMainSync { player.close() }
        }
    }

    @Test fun largePerformancesPlayEverySourcePoseInOrderFromTheInstalledPack() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val player = FrameClipPlayer(context)
        try {
            await("No initial pose", 20_000) {
                var ready = false
                instrumentation.runOnMainSync {
                    val frame = player.tick(1.0 / 24)
                    assertNull(frame.error)
                    ready = !frame.loading && frame.bitmap != null && frame.clipId == "stand"
                }
                ready
            }
            for (name in listOf("cuddle", "call", "belly_up", "treat", "play_ball")) {
                val track = requireNotNull(com.cutedog.app.pet.animation.PetPerformance.create(name, "stand"))
                instrumentation.runOnMainSync { assertTrue(player.requestPerformance(name)) }
                var next = 0
                await("Performance did not finish: $name", 60_000) {
                    var done = false
                    instrumentation.runOnMainSync {
                        val frame = player.tick(1.0 / 24)
                        val state = player.performance
                        assertNull(frame.error)
                        if (!frame.loading && state.action == name && state.index >= next) {
                            assertEquals(next, state.index)
                            val expected = track.samples[next++]
                            assertEquals(expected.source, frame.clipId)
                            assertEquals(expected.frame, frame.frameIndex)
                            assertEquals(512, requireNotNull(frame.bitmap).width)
                        }
                        done = !state.busy
                    }
                    done
                }
                assertEquals(name, track.samples.size, next)
            }
        } finally {
            instrumentation.runOnMainSync { player.close() }
        }
    }

    private enum class InteractionScene {
        HOME, BODY_PARTS, DOUBLE_TAP_EDGE, DESKTOP_GESTURES, AUTO_PEEK, DESKTOP_DISMISSAL, DESKTOP_MICROPHONE,
        DISPLAY_LAYER, DIRECT_VOICE, VOICE_COMMANDS, VOICE_EDITS, REST_DOCK,
    }

    @Test fun floatingDogHandlesTapMenuAndDueCheckboxWithHomeInForeground() = checkInteraction(InteractionScene.HOME)
    @Test fun floatingDogRespondsToHeadPawAndTail() = checkInteraction(InteractionScene.BODY_PARTS)
    @Test fun aSecondTapJustOutsideThePaintedFurStillOpensTheMenu() = checkInteraction(InteractionScene.DOUBLE_TAP_EDGE)
    @Test fun desktopMenuFeedsTheDogAndHonorsTheDragLock() = checkInteraction(InteractionScene.DESKTOP_GESTURES)
    @Test fun restWithOpenMenuStillDocksInHalfASecondAtTenSeconds() = checkInteraction(InteractionScene.REST_DOCK)
    @Test fun menuKeepsVoiceAndCanDisableIdleDocking() = checkInteraction(InteractionScene.AUTO_PEEK)
    @Test fun desktopMenuClosesOnTheDogAndOnTheLauncher() = checkInteraction(InteractionScene.DESKTOP_DISMISSAL)
    @SdkSuppress(minSdkVersion = 35)
    @Test fun desktopVoiceKeepsLauncherVisibleWhileRecording() = checkInteraction(InteractionScene.DESKTOP_MICROPHONE)
    @SdkSuppress(minSdkVersion = 35)
    @Test fun longPressSpeaksOnBodyAndOnHead() = checkInteraction(InteractionScene.DIRECT_VOICE)
    @SdkSuppress(minSdkVersion = 35)
    @Test fun longPressOpensAllSevenVoiceDrafts() = checkInteraction(InteractionScene.VOICE_COMMANDS)
    @SdkSuppress(minSdkVersion = 35)
    @Test fun voiceBatchEditsStayOnTheLauncherAndSaveOnlyOnConfirmation() = checkInteraction(InteractionScene.VOICE_EDITS)
    @SdkSuppress(minSdkVersion = 35)
    @Test fun overlayFollowsAppsAndPeeksAtScreenEdge() = checkInteraction(InteractionScene.DISPLAY_LAYER)

    private fun checkInteraction(scene: InteractionScene) {
        val scheduler = ReminderScheduler(context)
        if (scene == InteractionScene.HOME) assumeTrue("Host must grant exact alarm access for a bounded delivery time", scheduler.canScheduleExact())
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val flags = automation.serviceInfo.flags
        val pkg = context.packageName
        fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).bufferedReader().use { it.readText() }
        fun windowStates(): List<String> = shell("dumpsys window windows").split(Regex("(?m)^  Window #\\d+"))
        fun namedMenuWindow(title: String = MENU_WINDOW): String? = windowStates().firstOrNull {
            it.lineSequence().firstOrNull()?.contains(title) == true
        }
        fun frameOf(state: String): Rect? = windowFrame.find(state)?.destructured?.let { (l, t, r, b) ->
            Rect(l.toInt(), t.toInt(), r.toInt(), b.toInt()).takeUnless { it.isEmpty }
        }
        fun foregroundActivity(): String? = shell("dumpsys activity activities").lineSequence()
            .firstOrNull {
                it.contains("ActivityRecord{") && (it.contains("mResumedActivity") || it.contains("topResumedActivity"))
            }
            ?.substringAfter("ActivityRecord{")
            ?.substringBefore('}')
        val originalOp = Regex("SYSTEM_ALERT_WINDOW: (allow|deny|ignore|default|foreground)").find(shell("appops get $pkg SYSTEM_ALERT_WINDOW"))?.groupValues?.get(1) ?: "default"
        val checkLayer = scene == InteractionScene.DISPLAY_LAYER
        val repo = ReminderRepository(context)
        val prefs = context.getSharedPreferences("onboarding", 0)
        val original = if (prefs.contains("completed")) prefs.getBoolean("completed", false) else null
        val settings = PetSettings(context)
        val locked = settings.locked
        val oldPeek = settings.autoPeek
        val originalX = settings.xFraction
        val originalY = settings.yFraction
        val growth = GrowthStore(context)
        val growthPrefs = context.getSharedPreferences("pet_growth", 0)
        val voice = if (scene in setOf(InteractionScene.DESKTOP_MICROPHONE, InteractionScene.DIRECT_VOICE,
            InteractionScene.VOICE_COMMANDS, InteractionScene.VOICE_EDITS)) OverlayVoiceTestFixture(context) else null
        val originalGrowth = listOf("first_met", "last_interaction", "interactions").associateWith {
            if (growthPrefs.contains(it)) growthPrefs.getLong(it, 0) else null
        }
        val title = "Dog checkbox ${UUID.randomUUID()}"
        var id = 0L
        var lastPress = ""
        fun capture(name: String) {
            val args = InstrumentationRegistry.getArguments()
            if (args.getString("cuteDogDisposable") != "true") return
            val phase = args.getString("cuteDogEvidencePhase")
            val folder = if (name.startsWith("failure-") && phase in setOf("granted","denied")) {
                "ui-test-evidence/$phase/overlay"
            } else "overlay-gesture-evidence"
            val directory = java.io.File(context.getExternalFilesDir(null), folder).apply { mkdirs() }
            val bitmap = automation.takeScreenshot() ?: return
            try {
                java.io.File(directory, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            } finally { bitmap.recycle() }
        }
        fun node(ownPackage: Boolean = true, check: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            val queue = ArrayDeque(automation.windows.mapNotNull { it.root })
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                if ((!ownPackage || current.packageName?.toString() == pkg) && current.isVisibleToUser && check(current)) return current
                for (index in 0 until current.childCount) current.getChild(index)?.let(queue::addLast)
            }
            return null
        }
        fun dog() = node { it.contentDescription?.contains("双击打开互动菜单") == true }
        fun label(value: String) = node { it.text?.toString() == value }
        fun sendTouch(kind: Int, down: Long, x: Float, y: Float, sync: Boolean = true) {
            if (kind == MotionEvent.ACTION_DOWN) lastPress = "$x,$y"
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), kind, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { assertTrue(automation.injectInputEvent(event, sync)) } finally { event.recycle() }
        }
        fun tap(x: Float, y: Float) {
            lastPress = "$x,$y"
            // A button can dismiss or replace its own window. Send a real system tap;
            // the caller verifies the resulting UI, database, activity or rendered clip.
            shell("input tap ${x.toInt()} ${y.toInt()}")
        }
        fun bounds(): Rect {
            val rect = Rect()
            await("Floating dog did not expose its on-screen bounds after the window transition", 8000) {
                dog()?.getBoundsInScreen(rect)
                if (!rect.isEmpty) true else {
                    // Launcher and a non-focusable overlay may publish their accessibility
                    // windows at different times. Ask WindowManager for the actual surface.
                    val petWindow = windowStates().firstOrNull {
                        it.contains(pkg) && !it.contains(MENU_WINDOW) && !it.contains(OUTSIDE_TOUCH_WINDOW) && !it.contains(PEEK_WINDOW) &&
                            overlayType.containsMatchIn(it)
                    }
                    petWindow?.let(::frameOf)?.let(rect::set)
                    !rect.isEmpty
                }
            }
            return rect
        }
        fun snapshot(): org.json.JSONObject? {
            var row: org.json.JSONObject? = null
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val views = PetView.diagnosticSnapshots()
                row = (0 until views.length()).map(views::getJSONObject).firstOrNull { it.optString("scope") == "overlay" }
            }
            return row
        }
        fun waitForGrowthDebounce() = await("Previous growth event is still within its two-second debounce", 3500) {
            System.currentTimeMillis() - growthPrefs.getLong("last_interaction", 0) >= 2050
        }
        val touchRegions by lazy { PetTouchRegions(context.resources.openRawResource(R.raw.pet_touch_regions)) }
        fun inputWindowFrame(): Rect? {
            // InputDispatcher exposes the surface origin in the coordinate system
            // UiAutomation injects into, including status bar offsets on older ROMs.
            val dump = shell("dumpsys input")
            for (line in dump.lineSequence()) {
                if (!line.contains(pkg) || line.contains(MENU_WINDOW) || line.contains(OUTSIDE_TOUCH_WINDOW) || line.contains(PEEK_WINDOW) ||
                    !overlayType.containsMatchIn(line) || line.contains("visible=false") ||
                    line.contains("NOT_TOUCHABLE") || line.contains("NOT_VISIBLE") || line.contains("touchableRegion=<empty>")) continue
                frameOf(line)?.let { return it }
            }
            // Some Android builds group InputDispatcher's metadata over multiple lines.
            // WindowManager exposes the same display-pixel frame for a drawn, touchable surface.
            val surface = windowStates()
                .firstOrNull { window ->
                    window.lineSequence().firstOrNull()?.contains(pkg) == true &&
                        !window.contains(MENU_WINDOW) && !window.contains(OUTSIDE_TOUCH_WINDOW) && !window.contains(PEEK_WINDOW) &&
                        overlayType.containsMatchIn(window) && window.contains("Surface: shown=true") &&
                        window.contains("isVisible=true") && !window.contains("NOT_TOUCHABLE")
                }
            return surface?.let(::frameOf)
        }
        fun screenPoint(current: org.json.JSONObject, u: Float, v: Float): Pair<Float,Float> {
            val side = current.getDouble("canvasSide").toFloat()
            val frame = inputWindowFrame() ?: bounds()
            return (frame.left + current.getDouble("canvasLocalLeft").toFloat() + u * side) to
                (frame.top + current.getDouble("canvasLocalTop").toFloat() + v * side)
        }
        // The centre of the overlay window can be clear sky when the dog lies down. For
        // menu/drag smoke tests press interior coat. The region-specific test uses hand-picked
        // artwork coordinates independently of this table and checks the actually played clip.
        fun bodyPoint(preparedWindow: Rect? = null): Pair<Float,Float> {
            var point: Pair<Float,Float>? = null
            await("No visible painted body target in the floating window", 8000) {
                // Obtain the slow system dump before sampling the pose. A dog settling onto
                // its side can leave a formerly central tap in the air above its back.
                val window = preparedWindow ?: inputWindowFrame() ?: return@await false
                val current = snapshot() ?: return@await false
                val frame = current.optInt("displayedFrameIndex", -1)
                val clip = current.optString("displayedClip")
                val side = current.optDouble("canvasSide", 0.0).toFloat()
                if (side <= 0 || frame < 0 || current.optBoolean("loading")) return@await false
                // Rank body targets by clearance from the silhouette before centre distance.
                // The region map is in artwork coordinates, before breathing and mesh motion.
                fun part(x: Int, y: Int) = touchRegions.at(clip, frame, x / 24f, y / 24f)
                val targets = (5..20).flatMap { y -> (4..20).map { x -> x to y } }
                    .filter { (x,y) -> part(x,y) == PetPart.BODY }
                val (x, y) = targets.maxByOrNull { (x,y) ->
                    val clearance = (1..4).takeWhile { r ->
                        (-r..r).all { i ->
                            part(x+i, y-r) != null && part(x+i, y+r) != null &&
                                part(x-r, y+i) != null && part(x+r, y+i) != null
                        }
                    }.size
                    256 * clearance - (x-12)*(x-12) - (y-12)*(y-12)
                } ?: return@await false
                point = (window.left + current.getDouble("canvasLocalLeft").toFloat() + x * side / 24f) to
                    (window.top + current.getDouble("canvasLocalTop").toFloat() + y * side / 24f)
                true
            }
            return requireNotNull(point)
        }
        fun dragVertically(checkTracking: Boolean = false) {
            val box = bounds()
            val (x,y) = bodyPoint()
            val dy = if (y > context.resources.displayMetrics.heightPixels / 2f) -box.height() * .45f else box.height() * .45f
            val down = SystemClock.uptimeMillis()
            sendTouch(MotionEvent.ACTION_DOWN, down, x, y)
            SystemClock.sleep(settings.dragHoldMs + 24L)
            for (i in 1..5) {
                val offset = dy * i / 6f
                sendTouch(MotionEvent.ACTION_MOVE, down, x, y + offset)
                if (checkTracking && (i == 1 || i == 5)) {
                    await("Window did not match finger displacement $offset before release", 1500) {
                        kotlin.math.abs(bounds().top - box.top - offset) <= 3f
                    }
                }
            }
            sendTouch(MotionEvent.ACTION_UP, down, x, y + dy)
            if (checkTracking) await("UP did not apply the final displacement", 1500) {
                kotlin.math.abs(bounds().top - box.top - dy) <= 3f
            }
        }
        fun waitForClip(clip: String) {
            await("The installed floating player did not display $clip", 30_000) {
                var visible = false
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    val rows = PetView.diagnosticSnapshots()
                    visible = (0 until rows.length()).map(rows::getJSONObject).any {
                        it.optString("scope") == "overlay" && it.optString("canonicalClipId") == clip && !it.optBoolean("loading")
                    }
                }
                visible
            }
        }
        fun awaitDogInput(): Rect {
            var usableSince = 0L
            var previousFrame: Rect? = null
            var woke = false
            val mayWake = scene == InteractionScene.DESKTOP_DISMISSAL || scene == InteractionScene.DESKTOP_MICROPHONE
            await("Dog window did not receive touch ownership after the menu closed", 9000) {
                val frame = inputWindowFrame()
                // A slow Home transition can outlast the ten-second idle period.
                // Wake the real head once, then wait for the whole body to settle.
                if (frame == null && !woke && mayWake) {
                    namedMenuWindow(PEEK_WINDOW)?.let(::frameOf)?.let { head ->
                        tap(head.exactCenterX(), head.exactCenterY())
                        woke = true
                    }
                }
                val now = SystemClock.uptimeMillis()
                if (frame == null) usableSince = 0L
                else if (frame != previousFrame || usableSince == 0L) usableSince = now
                previousFrame = frame
                usableSince != 0L && now - usableSince >= 700
            }
            return requireNotNull(previousFrame)
        }
        fun touchDog(twice: Boolean, preparedWindow: Rect? = null) {
            if (preparedWindow == null) awaitDogInput()
            // Dispatch each physical event to Android. UiAutomation's shell command API
            // does not provide an interactive shell for a compound "tap; sleep; tap".
            val (x,y) = bodyPoint(preparedWindow)
            repeat(if (twice) 2 else 1) { step ->
                val down = SystemClock.uptimeMillis()
                sendTouch(MotionEvent.ACTION_DOWN, down, x, y, sync = false)
                SystemClock.sleep(28)
                sendTouch(MotionEvent.ACTION_UP, down, x, y, sync = false)
                if (twice && step == 0) SystemClock.sleep(68)
            }
        }
        fun menuInputFrame(): Rect? {
            val input = shell("dumpsys input").lineSequence()
                .firstNotNullOfOrNull {
                    if (it.contains(MENU_WINDOW) && overlayType.containsMatchIn(it) &&
                        !it.contains("visible=false") && !it.contains("NOT_VISIBLE") && !it.contains("NOT_TOUCHABLE")) frameOf(it)
                    else null
                }
            if (input != null) return input
            return namedMenuWindow()?.takeIf { overlayType.containsMatchIn(it) && it.contains("Surface: shown=true") }
                ?.let(::frameOf)
        }
        fun menuBounds(text: String? = null): Rect {
            val rect = Rect()
            await("Visible overlay menu control was not laid out: ${text ?: "panel"}", 8000) {
                val frame = menuInputFrame() ?: return@await false
                if (text == null) {
                    rect.set(frame)
                } else {
                    val button = label(text) ?: return@await false
                    button.getBoundsInScreen(rect)
                    // Align the accessibility root with the actual input frame. In particular,
                    // API 26 can report an extra status bar offset in View screen coordinates.
                    button.window?.root?.let { root ->
                        val reported = Rect().also(root::getBoundsInScreen)
                        if (reported.width() == frame.width() && reported.height() == frame.height()) {
                            rect.offset(frame.left - reported.left, frame.top - reported.top)
                        }
                    }
                    if (!rect.intersect(frame)) return@await false
                }
                !rect.isEmpty
            }
            return rect
        }
        fun awaitMenuInput() {
            menuBounds("投球")
        }
        fun choose(text: String, inPetMenu: Boolean = true) {
            val rect = if (inPetMenu) menuBounds(text) else Rect().also { bounds ->
                await("Visible control was not available: $text", 6000) {
                    label(text)?.getBoundsInScreen(bounds)
                    !bounds.isEmpty
                }
            }
            tap(rect.exactCenterX(), rect.exactCenterY())
        }
        fun waitForCatch() {
            await("The single-tap ball sequence never caught a ball in flight", 6500) {
                snapshot()?.let { it.optString("performance") == "play_ball" && it.optBoolean("ballCaught") } == true
            }
            capture("ball-caught")
        }
        fun timing(): org.json.JSONObject? {
            val json = shell("dumpsys activity service $pkg/com.cutedog.app.pet.OverlayService").lineSequence()
                .firstOrNull { it.contains("CUTEDOG_METRICS_JSON:") } ?: return null
            return org.json.JSONObject(json.substringAfter("CUTEDOG_METRICS_JSON:"))
        }
        fun tapOutsideMenu(verticalTargets: List<Float> = listOf(.52f, .64f, .38f, .22f, .82f)) {
            val menu = menuBounds()
            val dog = bounds()
            val display = context.resources.displayMetrics
            // The app's Home page can be underneath the menu as well as Launcher. Its
            // cards leave much narrower open spaces. Sample the actual gaps in a single
            // accessibility snapshot rather than guessing a few fixed x coordinates.
            val width = display.widthPixels
            val height = display.heightPixels
            val blocked = mutableListOf(menu, dog)
            node(ownPackage = false) { control ->
                if (control.isClickable) {
                    val area = Rect().also(control::getBoundsInScreen)
                    if (!area.isEmpty && area.width().toLong() * area.height() < width.toLong() * height / 2)
                        blocked.add(area)
                }
                false
            }
            val verticalRange = verticalTargets.min()..verticalTargets.max()
            val rows = verticalTargets + (10..90).map { it / 100f }.filter { it in verticalRange }
            val margin = (display.density * 2).toInt()
            val point = rows.asSequence().flatMap { y ->
                (6..94 step 2).asSequence().map { x -> width * x / 100f to y * height }
            }.firstOrNull { (x,y) ->
                blocked.none { box ->
                    x >= box.left - margin && x <= box.right + margin &&
                        y >= box.top - margin && y <= box.bottom + margin
                }
            }
            requireNotNull(point) { "No unobstructed launcher point outside $menu and $dog" }
            tap(point.first, point.second)
        }
        fun assertBoundedOverlay(foreground: String): Rect {
            val panel = menuBounds()
            val dogPanel = bounds()
            val display = context.resources.displayMetrics
            val state = requireNotNull(namedMenuWindow()) { "Missing named interaction overlay" }
            assertTrue("The menu must have TYPE_APPLICATION_OVERLAY", overlayType.containsMatchIn(state))
            assertNotNull("Missing separate outside-touch receiver", namedMenuWindow(OUTSIDE_TOUCH_WINDOW))
            assertEquals("Opening the menu changed the resumed activity", foreground, foregroundActivity())
            assertTrue("Menu $panel occupied a full screen", panel.height() < display.heightPixels * .70f)
            assertFalse("Menu $panel covers the dog $dogPanel", Rect.intersects(panel, dogPanel))
            return panel
        }
        fun verifyDisplayLayer() {
            fun peekBox() = namedMenuWindow(PEEK_WINDOW)?.let(::frameOf)
            fun awaitFull() {
                await("Dog must be above the foreground app", 8000) { dog() != null && inputWindowFrame() != null && peekBox() == null }
            }
            fun jumpOut() {
                val box = requireNotNull(peekBox())
                tap(box.exactCenterX(), box.exactCenterY())
                awaitFull()
                assertNull("Waking the dog should not open the menu", namedMenuWindow())
            }
            awaitFull()
            shell("am start -W -a android.intent.action.DIAL")
            await("Dialer did not resume", 10_000) { foregroundActivity()?.contains("dialer", true) == true }
            awaitFull()
            val original = bounds()
            touchDog(false)
            val start = SystemClock.uptimeMillis()
            await("No head after inactivity", 13_000) { peekBox() != null && dog() == null }
            assertTrue("Docked before ten seconds", SystemClock.uptimeMillis() - start >= 9600L)
            assertTrue("Hidden body still intercepts touches", requireNotNull(peekBox()).width() < original.width())
            val density = context.resources.displayMetrics.density
            val headWidth = requireNotNull(peekBox()).width()
            val originalSide = (original.width() * .51f).coerceIn(54 * density, 90 * density)
            assertTrue("The smaller head needs an accessible target", headWidth + 1 >= 48 * density)
            if (originalSide * .707f >= 48 * density) {
                assertEquals(.5f, headWidth * headWidth / (originalSide * originalSide), .02f)
            }
            capture("edge-peek")
            jumpOut()
            assertTrue(foregroundActivity()?.contains("dialer", true) == true)
            shell("input keyevent KEYCODE_HOME")
            await("Home did not resume", 10_000) { foregroundActivity()?.contains("launcher", true) == true }
            awaitFull()
            settings.locked = false
            SystemClock.sleep(1600)
            awaitDogInput()
            val (x, y) = bodyPoint()
            val down = SystemClock.uptimeMillis()
            sendTouch(MotionEvent.ACTION_DOWN, down, x, y)
            SystemClock.sleep(settings.dragHoldMs + 30L)
            val pushedAt = SystemClock.uptimeMillis()
            try {
                // One overshooting MOVE must be sufficient, even if UP follows immediately.
                sendTouch(MotionEvent.ACTION_MOVE, down, 2f, y)
            } finally {
                // WindowManager cancels the captured stream when the original body window disappears.
                // Queue the physical release without waiting for a removed input target to consume it.
                sendTouch(MotionEvent.ACTION_UP, down, 1f, y, sync = false)
            }
            await("Release must leave only the head visible", 2000) { peekBox()?.left == 0 && dog() == null }
            val pushed = requireNotNull(timing()).getLong("dockStart")
            assertTrue("An outward push must not wait for a hold ($pushedAt -> $pushed)", pushed - pushedAt in 0..245L)
            val head = requireNotNull(peekBox())
            val sx = head.exactCenterX()
            val sy = head.exactCenterY()
            val shift = if (sy > context.resources.displayMetrics.heightPixels / 2) -90f else 90f
            val hold = SystemClock.uptimeMillis()
            sendTouch(MotionEvent.ACTION_DOWN, hold, sx, sy)
            SystemClock.sleep(230)
            sendTouch(MotionEvent.ACTION_MOVE, hold, sx, sy + shift)
            sendTouch(MotionEvent.ACTION_UP, hold, sx, sy + shift)
            await("Docked head did not follow a 230 ms hold", 3000) {
                peekBox()?.let { kotlin.math.abs(it.exactCenterY() - sy - shift) < 4f } == true && dog() == null
            }
            jumpOut()
            settings.locked = true
            SystemClock.sleep(1500)
        }
        fun assertFirstMenuPage(panel: Rect) {
            val config = context.resources.configuration
            if (config.orientation != Configuration.ORIENTATION_PORTRAIT || config.fontScale > 1f) return
            val expected = setOf("投球", "喂食", "摸摸", "抱抱", "站起来", "摇尾巴", "跳高高", "翻肚皮", "呼唤", "陪我休息",
                "按住说话")
            assertNull(label("聊聊天"))
            // Inspect one accessibility snapshot before the first tap. menuBounds(text) clips
            // partially visible buttons and would accept a sliver of the last row.
            val buttons = mutableMapOf<String, Rect>()
            node { button ->
                val text = button.text?.toString() ?: return@node false
                if (text in expected && button.isEnabled && button.isClickable) {
                    buttons[text] = Rect().also(button::getBoundsInScreen)
                }
                buttons.keys == expected
            }
            assertEquals("Missing initial menu controls in $panel: ${expected - buttons.keys}", expected, buttons.keys)
            val minimum = (48f * context.resources.displayMetrics.density).toInt()
            for ((label, rect) in buttons) {
                assertTrue("$label is clipped or too small: $rect in $panel",
                    panel.contains(rect) && rect.height() >= minimum && rect.width() >= minimum)
                assertFalse("$label overlaps another menu control: $buttons",
                    buttons.any { (other, bounds) -> other != label && Rect.intersects(rect, bounds) })
            }
        }
        fun screenshotForPixelComparison(): Bitmap {
            val screenshot = requireNotNull(automation.takeScreenshot())
            if (screenshot.config != Bitmap.Config.HARDWARE) return screenshot
            return try { requireNotNull(screenshot.copy(Bitmap.Config.ARGB_8888, false)) }
            finally { screenshot.recycle() }
        }
        // Wait for both overlay surfaces to leave and for input to return BEFORE sampling.
        // Home may already be resumed while the wallpaper, dock or previous panel is animating.
        fun stableLauncher(launcher: String): Pair<Bitmap,Rect> {
            await("Launcher not exposed after closing both menu windows", 8000) {
                windowStates().none {
                    val name = it.lineSequence().firstOrNull().orEmpty()
                    name.contains(MENU_WINDOW) || name.contains(OUTSIDE_TOUCH_WINDOW)
                } && foregroundActivity() == launcher
            }
            var body = awaitDogInput()
            val deadline = SystemClock.uptimeMillis() + 5000L
            do {
                val mask = Rect(body).apply { inset(-24, -24) }
                val reference = screenshotForPixelComparison()
                var ready = false
                try {
                    // Compare the full sequence to one fixed reference. Two consecutive
                    // captures of one stalled compositor frame do not establish stability.
                    val start = SystemClock.uptimeMillis()
                    var matches = 0
                    while (SystemClock.uptimeMillis() < deadline) {
                        SystemClock.sleep(160)
                        val current = screenshotForPixelComparison()
                        var changed = 0
                        try {
                            assertEquals(reference.width, current.width)
                            assertEquals(reference.height, current.height)
                            for (yg in 2..17) for (xg in 1..19) {
                                val x = current.width * xg / 20
                                val y = current.height * yg / 20
                                if (!mask.contains(x,y) && reference.getPixel(x,y) != current.getPixel(x,y)) changed++
                            }
                        } finally { current.recycle() }
                        if (snapshot()?.optBoolean("visible") != true) {
                            body = awaitDogInput()
                            break
                        }
                        if (changed > 3) break
                        matches++
                        if (matches >= 3 && SystemClock.uptimeMillis() - start >= 640) {
                            if (inputWindowFrame() != body) {
                                body = awaitDogInput()
                                break
                            }
                            ready = true
                            return reference to body
                        }
                    }
                } finally { if (!ready) reference.recycle() }
            } while (SystemClock.uptimeMillis() < deadline)
            throw AssertionError("Launcher did not settle before opening the menu")
        }
        fun assertLauncherPixelsUnchanged(before: Bitmap, menu: Rect, dogBefore: Rect) {
            val after = screenshotForPixelComparison()
            try {
                assertEquals(before.width, after.width)
                assertEquals(before.height, after.height)
                val dog = Rect(dogBefore).apply { union(bounds()); inset(-24, -24) }
                val panel = Rect(menu).apply { inset(-16, -16) }
                var samples = 0
                var changed = 0
                for (yg in 2..17) for (xg in 1..19) {
                    val x = after.width * xg / 20
                    val y = after.height * yg / 20
                    if (dog.contains(x, y) || panel.contains(x, y)) continue
                    val earlier = before.getPixel(x, y)
                    val later = after.getPixel(x, y)
                    val delta = maxOf(
                        kotlin.math.abs(Color.red(earlier) - Color.red(later)),
                        kotlin.math.abs(Color.green(earlier) - Color.green(later)),
                        kotlin.math.abs(Color.blue(earlier) - Color.blue(later)),
                    )
                    samples++
                    if (delta > 24) changed++
                }
                assertTrue("Too little of Launcher remained outside the panel: $samples samples", samples >= 80)
                assertTrue("Background outside the panel changed at $changed of $samples points", changed <= samples / 10)
            } finally { after.recycle() }
        }
        try {
            automation.serviceInfo = automation.serviceInfo.apply { this.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS }
            shell("appops set $pkg SYSTEM_ALERT_WINDOW allow")
            prefs.edit().putBoolean("completed", true).commit()
            settings.locked = true
            settings.autoPeek = scene !in setOf(InteractionScene.VOICE_COMMANDS, InteractionScene.VOICE_EDITS)
            if (voice != null) {
                voice.install()
                OverlayVoiceController.clientForDeviceTest = voice.client
            }
            ActivityScenario.launch(MainActivity::class.java).use { activity ->
                if (voice != null) {
                    await("CuteDog must be visible before preparing its foreground microphone", 8000) {
                        var focused = false
                        activity.onActivity { focused = it.window.decorView.isShown && it.hasWindowFocus() }
                        focused
                    }
                }
                activity.onActivity {
                    assertTrue(descendants(it.window.decorView).none { view -> view is PetView })
                    if (voice != null) OverlayService.startFromActivity(it) else OverlayService.start(it)
                }
                if (checkLayer) verifyDisplayLayer()
                await("Floating dog did not attach to WindowManager", 20_000) { dog() != null }
                if (voice != null) await("Visible CuteDog activity did not prepare desktop microphone", 8000) {
                    var ready = false
                    activity.onActivity { ready = OverlayService.voiceReady }
                    ready
                }
                if (scene == InteractionScene.DOUBLE_TAP_EDGE) {
                    awaitDogInput()
                    await("Standing artwork has not been drawn", 20_000) {
                        snapshot()?.let { it.optString("displayedClip") == "stand" && it.optDouble("canvasSide") > 0 && !it.optBoolean("loading") } == true
                    }
                    val current = requireNotNull(snapshot())
                    val initial = growth.snapshot().interactions
                    // The source edge at y=145 is x=103..105 before the runtime head tilt.
                    // Straddle that edge with room for the bob during input dispatch. Use a
                    // single InputDispatcher observation so a frame boundary cannot split it.
                    val cheek = screenPoint(current,117/512f,145/512f)
                    val outside = (cheek.first - 24f * current.getDouble("canvasSide").toFloat() / 512f) to cheek.second
                    assertTrue("The second press must be within the real device touch slop",
                        kotlin.math.hypot(cheek.first-outside.first,cheek.second-outside.second) <= ViewConfiguration.get(context).scaledTouchSlop)
                    for ((index,point) in listOf(cheek,outside).withIndex()) {
                        val (x,y) = point
                        val down = SystemClock.uptimeMillis()
                        sendTouch(MotionEvent.ACTION_DOWN,down,x,y,false)
                        SystemClock.sleep(28)
                        sendTouch(MotionEvent.ACTION_UP,down,x,y,false)
                        if (index == 0) SystemClock.sleep(68)
                    }
                    await("Both system presses must reach the floating window; cheek=$cheek, outside=$outside",2500) {
                        (snapshot()?.optInt("touchDownCount") ?: 0) == current.getInt("touchDownCount") + 2
                    }
                    val presses = requireNotNull(snapshot())
                    assertEquals("First press must land on the drawn cheek", "HEAD", presses.optString("previousDownPart"))
                    assertTrue("Second press must land outside the drawn fur", presses.isNull("lastDownPart"))
                    assertTrue("The second press must use the edge tolerance", presses.getBoolean("lastDownUsedEdge"))
                    tapOutsideMenu()
                    await("Outside tap did not close the menu", 5_000) { namedMenuWindow() == null }
                    assertEquals("Opening a menu must not also pet the dog",initial,growth.snapshot().interactions)
                    return@use
                }
                if (scene == InteractionScene.BODY_PARTS) {
                    val initial = growth.snapshot().interactions
                    val cases = listOf(Triple("HEAD", .27f to .31f, "pet_head"),
                        Triple("BODY", 262/512f to 260/512f,
                            if (settings.tapAction == "wave") "wave" else "cuddle"),
                        Triple("PAW", .37f to .77f, "lift"), Triple("TAIL", .68f to .30f, "tail_wag"))
                    for ((index, testCase) in cases.withIndex()) {
                        waitForGrowthDebounce()
                        if (index != 0) {
                            OverlayService.stop(context)
                            await("Previous floating view did not close", 8000) { snapshot() == null }
                            activity.onActivity { OverlayService.start(it) }
                        }
                        awaitDogInput()
                        fun tapCanvas(u: Float, v: Float) {
                            var target: Pair<Float,Float>? = null
                            await("Standing artwork has not been drawn", 20_000) {
                                val drawn = snapshot() ?: return@await false
                                if (drawn.optString("displayedClip") != "stand" || drawn.optBoolean("loading") ||
                                    drawn.optInt("displayedFrameIndex", -1) < 0 || drawn.optDouble("canvasSide", 0.0) <= 0) {
                                    return@await false
                                }
                                target = screenPoint(drawn, u, v)
                                true
                            }
                            val (x,y) = requireNotNull(target)
                            tap(x,y)
                        }
                        if (index == 0) {
                            tapCanvas(.05f, .05f)
                            SystemClock.sleep(550)
                            assertEquals("Clear padding must not trigger a pet reaction", initial, growth.snapshot().interactions)
                        }
                        val (part, point, motion) = testCase
                        tapCanvas(point.first, point.second)
                        await("System tap did not hit $part", 5000) { snapshot()?.optString("lastTouchPart") == part }
                        if (part == "PAW") {
                            val state = requireNotNull(snapshot())
                            assertTrue(state.optInt("pawResponses") > 0)
                            assertTrue(kotlin.math.abs(state.getDouble("lastPawX") / 512.0 - point.first) < .1)
                            assertNotEquals("wave", state.optString("displayedClip"))
                        } else waitForClip(motion)
                        assertEquals("Each single press must count once", initial + index + 1, growth.snapshot().interactions)
                        assertNull("Petting opened a menu", label("投球"))
                        capture("touch-${part.lowercase()}-$motion")
                    }
                    return@use
                }
                SystemClock.sleep(2100)
                if (scene == InteractionScene.HOME) {
                    val initial = growth.snapshot().interactions
                    waitForGrowthDebounce()
                    touchDog(false)
                    await("Single tap did not pet the dog", 5_000) { growth.snapshot().interactions == initial + 1 }
                    assertNull(label("投球"))
                    SystemClock.sleep(2100)
                    val underlying = requireNotNull(foregroundActivity())
                    touchDog(true)
                    await("Double tap did not open the native menu", 10_000) { label("投球") != null }
                    assertBoundedOverlay(underlying)
                    capture("menu-above-home")
                    assertEquals("Opening the menu must not also pet or cuddle", initial + 1, growth.snapshot().interactions)
                    choose("投球")
                    waitForCatch()
                    await("Ball selection did not dispatch", 5_000) { growth.snapshot().interactions == initial + 2 }
                    choose("站起来")
                    waitForClip("wave")
                    val grounded = bounds().top
                    choose("跳高高")
                    waitForClip("hop")
                    await("Jump did not lift the dog above its resting position", 4500) {
                        snapshot()?.let { it.optDouble("canvasScreenTop") < grounded - 12 } == true
                    }
                    waitForClip("stand")
                    assertNotNull("The menu should stay visible after selection", label("投球"))
                    tapOutsideMenu()
                    await("Outside tap did not remove both menu windows", 5_000) {
                        namedMenuWindow() == null && namedMenuWindow(OUTSIDE_TOUCH_WINDOW) == null
                    }
                    awaitDogInput()
                    await("The dog did not regain its accessible open-menu action", 8000) {
                        val dogNode = dog() ?: return@await false
                        val action = dogNode.actionList.firstOrNull { it.label?.toString() == "打开互动菜单" }
                            ?: return@await false
                        dogNode.performAction(action.id)
                    }
                    await("Accessible menu did not appear", 5_000) { label("喂食") != null }
                    val due = System.currentTimeMillis() + 1800
                    id = repo.save(Reminder(title = title, dueAt = due))
                    scheduler.schedule(requireNotNull(repo.get(id)))
                    await("Due checkbox was not shown by floating dog above home", 25_000) {
                        node { it.isCheckable && it.text?.toString() == title } != null
                    }
                    await("Reminder must supersede both menu windows", 5_000) {
                        namedMenuWindow() == null && namedMenuWindow(OUTSIDE_TOUCH_WINDOW) == null
                    }
                    capture("due-checkbox-above-home")
                    choose(title, inPetMenu = false)
                    await("Checkbox did not persist completion", 8000) { repo.get(id)?.completed == true }
                    await("Completed reminder remains visible", 8000) { label(title) == null }
                    assertTrue(repo.deliveryHistory().any { it.reminderId == id && it.token == ReminderScheduler.normalToken(due) })
                    return@use
                }
                if (!checkLayer) shell("input keyevent KEYCODE_HOME")
                // A touchable overlay can own accessibility focus while Home is resumed.
                // Check the actual activity below it, as the layer and microphone tests do.
                await("Launcher did not resume below the dog", 10_000) {
                    foregroundActivity()?.contains("launcher", ignoreCase = true) == true
                }
                automation.waitForIdle(250, 5000)
                val launcher = requireNotNull(foregroundActivity())
                assertTrue("Expected Launcher beneath the overlay: $launcher", launcher.contains("launcher", ignoreCase = true))
                if (voice != null && scene != InteractionScene.DESKTOP_MICROPHONE) {
                    fun speak(x: Float, y: Float, head: Boolean) {
                        val frames = voice.frames.get()
                        val commits = voice.commits.get()
                        val down = SystemClock.uptimeMillis()
                        sendTouch(MotionEvent.ACTION_DOWN, down, x, y)
                        try {
                            SystemClock.sleep(760)
                            assertEquals("Recording before the one-second deadline", frames, voice.frames.get())
                            await("No live microphone indicator or audio on head=$head", 6000) {
                                namedMenuWindow("CuteDog voice recording") != null &&
                                    voice.frames.get() >= frames + 6 && voice.hasRecording(true)
                            }
                            assertEquals(launcher, foregroundActivity())
                            assertEquals(commits, voice.commits.get())
                            assertNull(namedMenuWindow())
                            if (!voice.demoCommand) capture(if (head) "voice-on-head" else "voice-on-body")
                        } finally {
                            sendTouch(MotionEvent.ACTION_UP, down, x, y, false)
                        }
                        await("Did not send voice on release", 7000) {
                            voice.commits.get() == commits + 1 && !voice.hasRecording() &&
                                namedMenuWindow("CuteDog voice recording") == null
                        }
                    }
                    if (scene == InteractionScene.VOICE_EDITS) {
                        assumeTrue(InstrumentationRegistry.getArguments().getString("cuteDogDisposable") == "true")
                        val choices = context.getSharedPreferences("daily_choices", 0)
                        val before = repo.list()
                        val oldBags = choices.getString("bags", null)
                        val oldMenus = choices.getString("menus", null)
                        val testTitle = "去拿快递"
                        assumeTrue(before.none { it.title == testTitle })
                        voice.demoCommand = true
                        fun review() = namedMenuWindow("CuteDog voice review")?.let(::frameOf)
                        fun follow(command: String) {
                            voice.command = command
                            val button = Rect()
                            await("No follow-up button", 5000) {
                                label("按住修改")?.getBoundsInScreen(button)
                                !button.isEmpty
                            }
                            val prior = voice.frames.get()
                            val down = SystemClock.uptimeMillis()
                            sendTouch(MotionEvent.ACTION_DOWN, down, button.exactCenterX(), button.exactCenterY())
                            try {
                                await("Card did not record", 5000) { voice.frames.get() >= prior + 7 && voice.hasRecording(true) }
                                assertEquals(launcher, foregroundActivity())
                            } finally {
                                sendTouch(MotionEvent.ACTION_UP, down, button.exactCenterX(), button.exactCenterY(), false)
                            }
                        }
                        try {
                            choices.edit().remove("bags").remove("menus").commit()
                            voice.command = "明天下午三点提醒我去拿快递，顺便把雨衣加入旅行清单，再把牛肉面加入正餐"
                            val (x, y) = bodyPoint(awaitDogInput())
                            speak(x, y, false)
                            await("No three-item card", 8000) { label("确认 3 条") != null && review() != null }
                            assertEquals(launcher, foregroundActivity())
                            val frame = requireNotNull(review())
                            val metrics = context.resources.displayMetrics
                            assertTrue(frame.width() < metrics.widthPixels && frame.height() < metrics.heightPixels)
                            assertNull(namedMenuWindow(OUTSIDE_TOUCH_WINDOW))
                            capture("desktop-batch")
                            voice.command = "把第一条改成四点半"
                            speak(x, y, false)
                            await("Correction missing", 5000) { node { it.text?.contains("16:30") == true } != null }
                            follow("删掉第三条")
                            await("Drop one draft", 5000) { label("确认 2 条") != null }
                            assertEquals(before, repo.list())
                            assertFalse(choices.contains("bags") || choices.contains("menus"))
                            capture("desktop-batch-edited")
                            follow("确认保存")
                            await("Batch not committed", 9000) { review() == null && repo.list().any { it.title == testTitle } }
                            val row = repo.list().single { it.title == testTitle }
                            val due = java.time.LocalDate.now().plusDays(1).atTime(16, 30).atZone(java.time.ZoneId.systemDefault())
                            assertEquals(due.toInstant().toEpochMilli(), row.dueAt)
                            val book = com.cutedog.app.life.ChoiceBook.decode(requireNotNull(choices.getString("bags", null)))
                            assertEquals(1, book.groups.single { it.name == "旅行" }.items.count { it == "雨衣" })
                            assertFalse(choices.contains("menus"))
                            assertEquals(launcher, foregroundActivity())
                        } finally {
                            repo.list().filter { it.title == testTitle }.forEach {
                                repo.delete(it.id)
                                scheduler.cancel(it.id)
                            }
                            choices.edit().putString("bags", oldBags).putString("menus", oldMenus).commit()
                        }
                        return@use
                    }
                    if (scene == InteractionScene.VOICE_COMMANDS) {
                        val drafts = listOf(
                            "明晚五点开会，明天九点提醒我" to "确认语音备忘录",
                            "记录今天经期开始，有点腰酸" to "确认经期记录",
                            "记一下妈妈的生日是六月八号" to "确认纪念日",
                            "记一下护照放在衣柜第二层" to "确认物品位置",
                            "把雨衣加入旅行清单" to "添加物品",
                            "把牛肉面加入正餐" to "添加美食",
                            "记个行程，明天下午两点到三点半，坐地铁去植物园，备注西门入园" to "确认语音行程"
                        )
                        voice.demoCommand = true
                        for ((command, heading) in drafts) {
                            voice.command = command
                            val (x, y) = bodyPoint(awaitDogInput())
                            speak(x, y, false)
                            await("Missing voice draft: $heading", 10_000) {
                                label(heading) != null && namedMenuWindow() == null
                            }
                            assertEquals(launcher, foregroundActivity())
                            assertNotNull(namedMenuWindow("CuteDog voice review"))
                            choose("取消", inPetMenu = false)
                            await("Could not dismiss $heading", 7000) { label(heading) == null }
                            await("Did not stay on desktop after $heading", 8000) {
                                foregroundActivity() == launcher && label(heading) == null
                            }
                        }
                        assertEquals(drafts.map { it.first }, voice.recordedCommands())
                        return@use
                    }
                    val (x, y) = bodyPoint()
                    speak(x, y, false)
                    await("Direct voice turn was not saved", 6000) { voice.hasSavedTurn() }
                    await("Missing auto peek after voice playback", 15000) { namedMenuWindow(PEEK_WINDOW) != null }
                    SystemClock.sleep(530)
                    val head = requireNotNull(namedMenuWindow(PEEK_WINDOW)?.let(::frameOf))
                    speak(head.exactCenterX(), head.exactCenterY(), true)
                    assertNotNull(namedMenuWindow(PEEK_WINDOW))
                    return@use
                }
                if (voice != null) {
                    val (baseline, dogBefore) = stableLauncher(launcher)
                    try {
                        touchDog(true, dogBefore)
                        val panel = assertBoundedOverlay(launcher)
                        assertLauncherPixelsUnchanged(baseline, panel, dogBefore)
                        val mic = menuBounds("按住说话")
                        val down = SystemClock.uptimeMillis()
                        val x = mic.exactCenterX()
                        val y = mic.exactCenterY()
                        sendTouch(MotionEvent.ACTION_DOWN, down, x, y, sync = false)
                        try {
                            await("Real unsilenced microphone did not deliver audio to the local fixture", 8000) {
                                voice.frames.get() >= 8 && voice.hasRecording(unsilenced = true)
                            }
                            assertEquals("Recording must leave Launcher in the foreground", launcher, foregroundActivity())
                            assertEquals("A held microphone must not send yet", 0, voice.commits.get())
                            assertLauncherPixelsUnchanged(baseline, panel, dogBefore)
                            capture("desktop-microphone-hold")
                        } finally { sendTouch(MotionEvent.ACTION_UP, down, x, y, sync = false) }
                        await("Released microphone did not save both messages or stop capturing", 8000) {
                            voice.commits.get() == 1 && voice.hasSavedTurn() &&
                                !voice.hasRecording() && label(voice.answer) != null
                        }
                        assertEquals("Reply playback must leave Launcher in the foreground", launcher, foregroundActivity())
                        assertEquals("Releasing microphone must keep the same menu", panel, menuBounds())
                        assertLauncherPixelsUnchanged(baseline, panel, dogBefore)
                        capture("desktop-microphone-reply")
                    } finally { baseline.recycle() }
                    tapOutsideMenu()
                    await("Outside tap did not close menu after voice reply", 5000) { namedMenuWindow() == null }
                    voice.demoCommand = true
                    val before = repo.list()
                    touchDog(true)
                    awaitMenuInput()
                    val mic = menuBounds("按住说话")
                    val pressed = SystemClock.uptimeMillis()
                    val startFrames = voice.frames.get()
                    sendTouch(MotionEvent.ACTION_DOWN, pressed, mic.exactCenterX(), mic.exactCenterY(), false)
                    try {
                        await("Microphone did not restart", 8000) { voice.frames.get() >= startFrames + 8 }
                        assertEquals(launcher, foregroundActivity())
                    } finally {
                        sendTouch(MotionEvent.ACTION_UP, pressed, mic.exactCenterX(), mic.exactCenterY(), false)
                    }
                    await("Voice command did not open the memo review", 10000) {
                        label("确认语音备忘录") != null && namedMenuWindow() == null &&
                            namedMenuWindow(OUTSIDE_TOUCH_WINDOW) == null
                    }
                    assertTrue(voice.hasOneCommand())
                    assertEquals(launcher, foregroundActivity())
                    assertEquals(before, repo.list())
                    choose("取消", inPetMenu = false)
                    await("Cancelled memo should disappear", 5000) { namedMenuWindow("CuteDog voice review") == null }
                    assertEquals(before, repo.list())
                    return@use
                }
                if (scene == InteractionScene.DESKTOP_GESTURES) {
                    val lockedBounds = bounds()
                    dragVertically()
                    assertEquals("Position lock must block dragging", lockedBounds, bounds())
                    assertNull(label("投球"))
                    touchDog(true)
                    await("Double tap on launcher did not open menu", 8_000) { label("喂食") != null }
                    assertFirstMenuPage(assertBoundedOverlay(launcher))
                    capture("menu-above-launcher")
                    choose("喂食")
                    await("Feeding never reached the joyful finish", 8200) {
                        snapshot()?.let { it.optString("performance") == "treat" &&
                            it.optString("displayedClip") in setOf("hop", "happy", "excited") } == true
                    }
                    capture("snack-joy")
                    assertTrue("Feeding must leave the ball action available",
                        label("投球")?.let { it.isEnabled && it.isClickable } == true)
                    choose("投球")
                    waitForCatch()
                    assertNotNull("The menu should accept a second action without reopening", label("喂食"))
                    tapOutsideMenu()
                    await("Outside tap did not release the desktop after both actions", 5000) {
                        namedMenuWindow() == null && namedMenuWindow(OUTSIDE_TOUCH_WINDOW) == null
                    }
                    settings.locked = false
                    SystemClock.sleep(400)
                    val unlockedTop = bounds().top
                    dragVertically(checkTracking = true)
                    await("Long press and movement did not move the unlocked dog", 4000) {
                        kotlin.math.abs(bounds().top - unlockedTop) >= 24
                    }
                    assertNull("Dragging opened the interaction menu", label("投球"))
                    settings.locked = true
                    SystemClock.sleep(400)
                    return@use
                }
                if (checkLayer) return@use
                if (scene == InteractionScene.REST_DOCK) {
                    touchDog(true)
                    awaitMenuInput()
                    choose("陪我休息")
                    val released = SystemClock.uptimeMillis()
                    await("The dog did not lie down", 8700) {
                        snapshot()?.optString("displayedClip") in setOf("lie", "lie_idle", "side_lie", "side_lie_idle",
                            "fall_asleep", "sleep", "curl", "curl_idle")
                    }
                    assertNotNull("Do not close the panel on selecting rest", namedMenuWindow())
                    capture("rest-before-dock")
                    await("Resting with the panel open must still dock", 11000) { namedMenuWindow(PEEK_WINDOW) != null }
                    await("The head must finish emerging", 2500) { (timing()?.optLong("dockEnd") ?: 0) > released }
                    val result = requireNotNull(timing())
                    val start = result.getLong("dockStart")
                    val end = result.getLong("dockEnd")
                    val due = result.getLong("idleDeadline")
                    assertTrue("Scheduled for $due after touch $released", due - released in 9650L..10250L)
                    assertTrue("Actual launch $start, due $due", start - due in 0L..200L)
                    assertTrue("Peek took ${end-start} ms", end - start in 0L..500L)
                    assertNull("Idle panel still intercepts outside touches", namedMenuWindow(OUTSIDE_TOUCH_WINDOW))
                    android.util.Log.i("CuteDogDock", "rest idle=${start - released} jump=${end-start} total=${end-released}")
                    capture("rest-after-dock")
                    return@use
                }
                if (scene == InteractionScene.AUTO_PEEK) {
                    touchDog(true)
                    awaitMenuInput()
                    assertNull(label("聊聊天"))
                    assertNotNull(label("按住说话"))
                    val idle = node { it.contentDescription == "无操作 10 秒后自动贴边" && it.isCheckable }
                    assertTrue(requireNotNull(idle).isChecked)
                    assertTrue(idle.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    await("Switch did not persist", 3000) { !PetSettings(context).autoPeek }
                    assertNotNull(namedMenuWindow())
                    tapOutsideMenu()
                    await("Menu did not close", 5000) { namedMenuWindow() == null }
                    val left = bounds().left
                    repeat(11) {
                        SystemClock.sleep(1000)
                        assertNull(namedMenuWindow(PEEK_WINDOW))
                        assertEquals("Autonomous movement changed position", left, bounds().left)
                    }
                    touchDog(true)
                    awaitMenuInput()
                    val off = requireNotNull(node { it.contentDescription == "无操作 10 秒后自动贴边" && it.isCheckable })
                    assertFalse(off.isChecked)
                    assertTrue(off.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    await("Switch did not re-enable", 3000) { settings.autoPeek }
                    tapOutsideMenu()
                    return@use
                }
                val petOutside = awaitDogInput()
                touchDog(true, petOutside)
                await("Menu missing before touching the dog outside the card", 8000) { label("投球") != null }
                awaitMenuInput()
                tap(petOutside.exactCenterX(), petOutside.exactCenterY())
                await("The floating dog intercepted the menu's outside tap", 5000) { namedMenuWindow() == null }
                val (baseline, dogBefore) = stableLauncher(launcher)
                try {
                    touchDog(true, dogBefore)
                    awaitMenuInput()
                    val panel = assertBoundedOverlay(launcher)
                    assertLauncherPixelsUnchanged(baseline, panel, dogBefore)
                    capture("menu-does-not-cover-launcher")
                } finally { baseline.recycle() }
                tapOutsideMenu(listOf(.24f, .32f, .40f))
                await("Tapping the upper desktop did not dismiss the menu", 7000) {
                    namedMenuWindow() == null && namedMenuWindow(OUTSIDE_TOUCH_WINDOW) == null &&
                        foregroundActivity() == launcher
                }
                touchDog(true)
                assertBoundedOverlay(launcher)
                tapOutsideMenu(listOf(.64f, .73f, .82f))
                await("Tapping the lower desktop did not dismiss the reopened menu", 7000) {
                    namedMenuWindow() == null && namedMenuWindow(OUTSIDE_TOUCH_WINDOW) == null &&
                        foregroundActivity() == launcher
                }
                capture("outside-touch-restores-launcher")
            }
        } catch (failure: AssertionError) {
            capture("failure-${scene.name.lowercase()}")
            val focused = shell("dumpsys window windows").lineSequence().filter { "mCurrentFocus=" in it }.firstOrNull()
            throw AssertionError("${failure.message}; last system press $lastPress, $focused, pet ${snapshot()}", failure)
        } finally {
            OverlayService.stop(context)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            if (voice != null) {
                OverlayVoiceController.clientForDeviceTest = null
                voice.close()
            }
            if (id != 0L) { repo.delete(id); scheduler.cancel(id) }
            settings.autoPeek = oldPeek
            settings.locked = locked
            settings.xFraction = originalX
            settings.yFraction = originalY
            val growthEdit = growthPrefs.edit()
            originalGrowth.forEach { (key, value) -> if (value == null) growthEdit.remove(key) else growthEdit.putLong(key, value) }
            growthEdit.commit()
            automation.serviceInfo = automation.serviceInfo.apply { this.flags = flags }
            shell("appops set $pkg SYSTEM_ALERT_WINDOW $originalOp")
            val edit = prefs.edit()
            if (original == null) edit.remove("completed") else edit.putBoolean("completed", original)
            edit.commit()
        }
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }
}
