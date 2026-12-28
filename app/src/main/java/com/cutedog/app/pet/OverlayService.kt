package com.cutedog.app.pet

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.*
import android.provider.Settings
import android.view.*
import com.cutedog.app.MainActivity
import com.cutedog.app.voice.OverlayVoiceController
import com.cutedog.app.pet.PetPress.Drag
import com.cutedog.app.reminder.DogReminder
import com.cutedog.app.reminder.completeFromDog
import com.cutedog.app.reminder.dogReminders
import com.cutedog.app.reminder.clock
import com.cutedog.app.voice.doubao.DoubaoSettings
import kotlinx.coroutines.*
import kotlin.math.*

/** Owns the small pet, reminder and interaction windows drawn above other apps. */
class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var pet: PetView
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var prefs: PetSettings
    private val main = Handler(Looper.getMainLooper())
    private val bubbleScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var attached = false
    private var hidden = false
    private var menu: PetMenuView? = null
    private var menuOutsideTouch: View? = null
    private var microphoneReady = false
    private val menuOpen get() = menu != null
    private var bubble: PetBubbleView? = null
    private var bubbleTimeout: Runnable? = null
    private var screenWidth = 0
    private var screenHeight = 0
    private var insetTop = 0
    private var insetBottom = 0
    private var insetLeft = 0
    private var insetRight = 0
    private var legacyInsets: List<Int>? = null
    private var dragging = false
    private var dragOrigin = PetSpace.Point(0f, 0f)
    private var spaceArea = PetSpace.Box(0f, 0f, 1f, 1f)
    private var obstacles = emptyList<PetSpace.Box>()
    private var position = PetSpace.Point(0f, 0f)
    private var spaceAvailable = true
    private val overlayPermissionListener = AppOpsManager.OnOpChangedListener { op, packageName ->
        if (packageName == this.packageName) main.post {
            if (op == AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW && !Settings.canDrawOverlays(this)) stopSelf()
        }
    }
    private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "x", "y" -> Unit
            PetSettings.AUTO_PEEK -> main.post { armIdle() }
            else -> main.post { configure(); if (attached) safelyUpdate() }
        }
    }
    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF, Intent.ACTION_USER_PRESENT, Intent.ACTION_SCREEN_ON -> reconcileVisibleState()
                Intent.ACTION_TIME_CHANGED -> reconcileVisibleState()
                PetEvents.MODEL_ACTION -> if (available) {
                    PetEvents.action(intent)?.let { leaveEdge(); armIdle(); pet.react(it) }
                }
            }
        }
    }
    private val desk by lazy {
        DesktopReview(this, bubbleScope,
            usable = { available && dogReminders.display.value == null && !PetInteractionMenu.chatVisible.value },
            viewport = { Rect(insetLeft, insetTop, screenWidth - insetRight, screenHeight - insetBottom) },
            anchor = {
                val dog = peek ?: pet
                val pos = IntArray(2).also(dog::getLocationOnScreen)
                Rect(pos[0], pos[1], pos[0] + dog.width, pos[1] + dog.height)
            },
            onOpen = { dismissInteractionMenu() },
            onTouch = { armIdle() },
            onHold = { action ->
                talkToDog(action)
                voiceBadge != null
            }
        )
    }
    private var voiceBadge: VoiceBadge? = null
    private var directTurn = false
    private var voiceController: OverlayVoiceController? = null
    private val submitAtLimit = Runnable { talkToDog(HoldToTalk.Action.SUBMIT) }

    private fun removeBadge() {
        main.removeCallbacks(submitAtLimit)
        voiceBadge?.let { runCatching { wm.removeViewImmediate(it) } }
        voiceBadge = null
        desk.listening(false)
    }

    private fun stopDirectVoice() {
        removeBadge()
        voiceController?.cancel()
        directTurn = false
    }

    private fun talkToDog(action: HoldToTalk.Action) {
        when (action) {
            HoldToTalk.Action.START -> {
                if (!available || dragging || tucking || menuOpen || bubble != null) return
                stopDirectVoice()
                val controller = voiceController ?: OverlayVoiceController(this,
                    onStatus = { status ->
                        // Do not echo a transcript or a private reply on top of other apps.
                        if (status.startsWith("请在桌宠") || status.startsWith("没听清") ||
                            status.startsWith("麦克风") || status.startsWith("暂时打不开") ||
                            status.startsWith("豆包语音") || status.startsWith("连接豆包"))
                            android.widget.Toast.makeText(this, status, android.widget.Toast.LENGTH_SHORT).show()
                    },
                    voiceReady = { microphoneReady }, desktop = desk, onTurnEnd = {
                        removeBadge()
                        directTurn = false
                    }).also { voiceController = it }
                if (!controller.start()) return
                directTurn = true
                main.removeCallbacks(parkOnIdle)
                val source = peek ?: pet
                val origin = IntArray(2).also(source::getLocationOnScreen)
                val size = (48 * resources.displayMetrics.density).roundToInt()
                val left = (origin[0] + (source.width - size) / 2)
                    .coerceIn(insetLeft, max(insetLeft, screenWidth - insetRight - size))
                val above = origin[1] - size + if (peek == null) source.height / 9 else 0
                val top = if (above >= insetTop) above else min(screenHeight - insetBottom - size, origin[1] + source.height)
                val badge = VoiceBadge(this, prefs.reducedMotion || prefs.lowPower)
                val layout = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply {
                    setTitle("CuteDog voice recording")
                    gravity = Gravity.TOP or Gravity.LEFT
                    x = left
                    y = top
                    if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
                }
                try {
                    wm.addView(badge, layout)
                    voiceBadge = badge
                    desk.listening(true)
                    main.postDelayed(submitAtLimit, 30_000L)
                    if (prefs.haptics) source.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                } catch (_: RuntimeException) {
                    // Never record invisibly when the indicator could not be attached.
                    stopDirectVoice()
                    armIdle()
                }
            }
            HoldToTalk.Action.SUBMIT -> if (voiceBadge != null) {
                removeBadge()
                voiceController?.submit()
                armIdle()
            }
            HoldToTalk.Action.CANCEL -> {
                stopDirectVoice()
                armIdle()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = PetSettings(this); wm = getSystemService(WindowManager::class.java)
        pet = PetView(this)
        pet.onLiftChanged = ::lift
        pet.onPetTouch = {
            if (returning || tucking) restoreBody()
            armIdle()
        }
        pet.onInteractionMenu = ::showInteractionMenu
        androidx.core.view.ViewCompat.addAccessibilityAction(pet, "打开互动菜单") { _, _ -> showInteractionMenu() }
        pet.talk.listener = ::talkToDog
        pet.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT < 30) {
                val cutout = if (Build.VERSION.SDK_INT >= 28) insets.displayCutout?.let {
                    listOf(it.safeInsetLeft, it.safeInsetTop, it.safeInsetRight, it.safeInsetBottom)
                } else null
                @Suppress("DEPRECATION") val measured = listOf(
                    max(max(insets.stableInsetLeft, insets.systemWindowInsetLeft), cutout?.get(0) ?: 0),
                    max(max(insets.stableInsetTop, insets.systemWindowInsetTop), cutout?.get(1) ?: 0),
                    max(max(insets.stableInsetRight, insets.systemWindowInsetRight), cutout?.get(2) ?: 0),
                    max(max(insets.stableInsetBottom, insets.systemWindowInsetBottom), cutout?.get(3) ?: 0),
                )
                if (measured != legacyInsets) { legacyInsets = measured; main.post { if (attached) { configure(); safelyUpdate() } } }
            }
            insets
        }
        params = WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            // Finger tracking and edge snapping already provide the complete path.
            if (Build.VERSION.SDK_INT >= 34) setCanPlayMoveAnimation(false)
        }
        configure()
        bubbleScope.launch {
            PetInteractionMenu.chatVisible.collect { visible ->
                armIdle()
                val visibility = if (visible) View.INVISIBLE else View.VISIBLE
                menu?.let {
                    if (visible) it.stopVoice()
                    it.visibility = visibility
                }
                menuOutsideTouch?.visibility = visibility
            }
        }
        bubbleScope.launch {
            dogReminders.display.collect { updateReminder(it) }
        }
        pet.onDrag = ::dragPet
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(PetEvents.MODEL_ACTION)
        }
        androidx.core.content.ContextCompat.registerReceiver(this, events, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        getSharedPreferences("pet", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(settingsListener)
        getSystemService(AppOpsManager::class.java).apply {
            startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, overlayPermissionListener)
        }
    }
    private fun dragPet(phase: Drag, dx: Float, dy: Float) {
        if (peek != null || tucking) return
        if (phase == Drag.PRESS) {
            push.start(position)
            armIdle()
            dragOrigin = position
            return
        }
        if (phase != Drag.CANCEL && attached && spaceAvailable && !prefs.locked) {
            if (!dragging) {
                dragging = true
                pet.setAuthoredTravelAllowed(false)
                dismissBubble()
            }
            // Use the full screen displacement even on the first MOVE and on UP.
            // WindowManager batches traversal itself. Do not enqueue a second frame.
            val target = PetSpace.Point(dragOrigin.x + dx, dragOrigin.y + dy)
            position = PetSpace.dragTo(position, target, spaceArea, obstacles)
            val left = (position.x - params.width / 2f).roundToInt()
            val top = (position.y - params.height / 2f).roundToInt()
            if (left != params.x || top != params.y) {
                params.x = left
                params.y = top
                safelyUpdate()
            }
            val rim = push.sample(position, target, spaceArea)
            if (rim != null && canRest) {
                tuck(rim)
                return
            }
            if (phase == Drag.MOVE) return
        }
        resetPush()
        armIdle()
        if (!dragging) return
        dragging = false
        val reminder = dogReminders.display.value
        updateDepth(depthAtPosition())
        savePosition()
        desk.reposition()
        if (reminder != null && attached && pet.isShown) updateReminder(reminder)
    }

    private fun depthAtPosition() = .88f + .2f * (position.y / max(1, screenHeight))
    private fun updateDepth(value: Float) {
        if (pet.usesAuthoredFrames && pet.spatialDepth != value) {
            pet.spatialDepth = value
            pet.invalidate()
        }
    }

    private fun configure(resetPosition: Boolean = false) {
        stopDirectVoice()
        resetPush()
        leaveEdge()
        if (returning || pet.extraLiftPx > 0) restoreBody()
        pet.cancelContact()
        dismissInteractionMenu()
        pet.setAuthoredTravelAllowed(false)
        dismissBubble()
        val xFraction = if (attached && !resetPosition) params.x.toFloat() / max(1, screenWidth - params.width) else prefs.xFraction
        val yFraction = if (attached && !resetPosition) (params.y - insetTop).toFloat() / max(1, screenHeight - insetTop - insetBottom - params.height) else prefs.yFraction
        val density = resources.displayMetrics.density
        if (Build.VERSION.SDK_INT >= 30) {
            val metrics = wm.maximumWindowMetrics
            screenWidth = metrics.bounds.width(); screenHeight = metrics.bounds.height()
            val safe = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            insetTop = safe.top; insetBottom = safe.bottom; insetLeft = safe.left; insetRight = safe.right
        } else {
            @Suppress("DEPRECATION") val display = wm.defaultDisplay
            val m = android.util.DisplayMetrics(); @Suppress("DEPRECATION") display.getRealMetrics(m)
            screenWidth = m.widthPixels; screenHeight = m.heightPixels
            val measured = legacyInsets
            insetLeft = measured?.get(0) ?: 0; insetTop = measured?.get(1) ?: (32 * density).toInt()
            insetRight = measured?.get(2) ?: 0; insetBottom = measured?.get(3) ?: (48 * density).toInt()
        }
        params.width = (prefs.size * density).toInt().coerceAtMost(screenWidth)
        params.height = params.width
        params.alpha = prefs.opacity
        params.x = ((screenWidth - params.width).coerceAtLeast(0) * xFraction.coerceIn(0f, 1f)).toInt()
        params.y = insetTop + ((screenHeight - insetTop - insetBottom - params.height).coerceAtLeast(0) * yFraction.coerceIn(0f, 1f)).toInt()
        val bounds = if (prefs.confinement == "region") prefs.activityRect else android.graphics.RectF(0f, 0f, 1f, 1f)
        val half = params.width / 2f
        spaceArea = PetSpace.Box(max(insetLeft.toFloat(), bounds.left * screenWidth) + half,
            max(insetTop.toFloat(), bounds.top * screenHeight) + half,
            min((screenWidth - insetRight).toFloat(), bounds.right * screenWidth) - half,
            min((screenHeight - insetBottom).toFloat(), bounds.bottom * screenHeight) - half)
        obstacles = prefs.forbiddenRects.map { PetSpace.Box(it.left * screenWidth, it.top * screenHeight, it.right * screenWidth, it.bottom * screenHeight).inflate(half + 2, half + 2) }
        val free = if (spaceArea.right >= spaceArea.left && spaceArea.bottom >= spaceArea.top)
            PetSpace.nearestFree(PetSpace.Point(params.x + half, params.y + half), spaceArea, obstacles) else null
        spaceAvailable = free != null
        free?.let { position = it; params.x = (it.x - half).toInt(); params.y = (it.y - half).toInt() }
        updateDepth(depthAtPosition())
        if (!spaceAvailable) {
            android.widget.Toast.makeText(this, "活动区没有足够空间，请扩大活动区、缩小桌宠或调整禁区。", android.widget.Toast.LENGTH_LONG).show()
        }
        reconcileVisibleState()
        if (attached) { updateReminder(dogReminders.display.value); armIdle(); desk.reposition() }
    }
    private val push = EdgePush()
    private var peek: PeekHeadView? = null
    private var leapTick: Runnable? = null
    private var tucking = false
    private var returning = false
    private val available get() = attached && !hidden && spaceAvailable &&
        getSystemService(PowerManager::class.java).isInteractive && !getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private val canRest get() = available && peek == null && !tucking
    private var menuPressed = false
    private var idleDeadline = 0L
    private var lastDockStart = 0L
    private var lastDockEnd = 0L

    // Only contacts reset the deadline. Resting, an open panel and a long
    // speech reply are all allowed to run across it.
    private val parkOnIdle = object : Runnable {
        override fun run() {
            if (!prefs.autoPeek || !canRest) return
            if (dragging || pet.isBeingTouched || menuPressed || voiceBadge != null) {
                main.postDelayed(this, 100L)
                return
            }
            val rim = Rim.closest(position, spaceArea, obstacles)
            if (rim != null && pet.edgeFace != null) tuck(rim) else main.postDelayed(this, 150L)
        }
    }
    private fun armIdle() {
        main.removeCallbacks(parkOnIdle)
        if (prefs.autoPeek && canRest) {
            idleDeadline = SystemClock.uptimeMillis() + EdgePush.IDLE_MS
            main.postAtTime(parkOnIdle, idleDeadline)
        }
    }
    private fun resetPush() = push.reset()

    // The service owns the location on the ground. A jump never changes that saved position.
    private fun lift(height: Float) {
        if (!attached || !pet.isShown || dragging || returning || tucking || peek != null) return
        val peak = position.copy(y = max(spaceArea.top, position.y - height))
        val clear = PetSpace.valid(peak, spaceArea, obstacles) && PetSpace.clearSegment(position, peak, obstacles)
        val top = ((if (clear && !prefs.reducedMotion) peak.y else position.y) - params.height / 2f).roundToInt()
        if (top != params.y) {
            params.y = top
            safelyUpdate()
        }
    }

    private fun restoreBody() {
        leapTick?.let(pet::removeCallbacks)
        leapTick = null
        pet.rotation = 0f
        pet.pivotPose = null
        tucking = false
        returning = false
        pet.animate().setUpdateListener(null).cancel()
        pet.translationX = 0f
        pet.translationY = 0f
        pet.scaleX = 1f
        pet.scaleY = 1f
        pet.alpha = 1f
        if (attached && spaceAvailable) {
            params.x = (position.x - params.width / 2f).roundToInt()
            params.y = (position.y - params.height / 2f).roundToInt()
            safelyUpdate()
        }
    }

    private fun leaveEdge(jump: Boolean = false) {
        if (returning) restoreBody()
        if (!tucking && peek == null) return
        val rim = peek?.rim
        dragging = false
        pullingOut = false
        peek?.let { view ->
            view.drag = null
            view.animate().cancel()
            view.isClickable = false
            runCatching { wm.removeViewImmediate(view) }
        }
        peek = null
        restoreBody()
        if (available) {
            pet.visibility = View.VISIBLE
            pet.resume()
            desk.reposition()
            if (jump && !prefs.reducedMotion && rim != null) {
                val edge = rim.anchor(position, spaceArea)
                returning = true
                pet.translationX = rim.x * params.width * .88f
                pet.translationY = rim.y * params.height * .88f
                fun glide(t: Float) {
                    params.x = (edge.x + (position.x - edge.x) * t - params.width / 2f).roundToInt()
                    val floor = edge.y + (position.y - edge.y) * t
                    val arc = params.height * .19f * 4f * t * (1f - t)
                    val peak = PetSpace.Point(params.x + params.width / 2f, max(spaceArea.top, floor - arc))
                    val y = if (PetSpace.valid(peak, spaceArea, obstacles) && PetSpace.clearSegment(edge, peak, obstacles))
                        peak.y else floor
                    params.y = (y - params.height / 2f).roundToInt()
                    safelyUpdate()
                }
                glide(0f)
                pet.prepareLeap()
                pet.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setDuration(330).setInterpolator(android.view.animation.DecelerateInterpolator())
                    .setUpdateListener { if (returning) glide(it.animatedFraction) }
                    .withEndAction {
                        returning = false
                        pet.animate().setUpdateListener(null)
                        lift(pet.extraLiftPx)
                    }.start()
            }
            armIdle()
        }
    }

    private var headOrigin = PetSpace.Point(0f, 0f)
    private var pullingOut = false

    private fun moveHead(view: PeekHeadView, win: WindowManager.LayoutParams, phase: Drag, dx: Float, dy: Float) {
        if (peek !== view || !available || prefs.locked) return
        val rim = view.rim
        if (phase == Drag.PRESS) {
            headOrigin = rim.anchor(position, spaceArea)
            pullingOut = false
            return
        }
        if (phase == Drag.CANCEL && !dragging) return
        if (phase != Drag.CANCEL) {
            val previous = if (dragging) position else headOrigin
            dragging = true
            val inward = -(dx * rim.x + dy * rim.y)
            val offset = (params.width - win.width) / 2f
            if (!pullingOut && inward > 26f * resources.displayMetrics.density) {
                // Keep the original window alive to retain the Android pointer stream.
                pullingOut = true
                view.alpha = 0f
                pet.visibility = View.VISIBLE
                pet.resume()
            }
            val target = if (pullingOut) PetSpace.Point(headOrigin.x + dx + offset * rim.x, headOrigin.y + dy + offset * rim.y)
                else rim.anchor(PetSpace.Point(headOrigin.x + dx, headOrigin.y + dy), spaceArea)
            position = PetSpace.dragTo(previous, target, spaceArea, obstacles)
            params.x = (position.x - params.width / 2f).roundToInt()
            params.y = (position.y - params.height / 2f).roundToInt()
            if (pullingOut) safelyUpdate() else {
                win.x = (position.x - win.width / 2f + rim.x * offset).roundToInt()
                win.y = (position.y - win.height / 2f + rim.y * offset).roundToInt()
                try { wm.updateViewLayout(view, win) } catch (_: RuntimeException) { leaveEdge(); return }
            }
        }
        if (phase == Drag.DROP || phase == Drag.CANCEL) {
            dragging = false
            savePosition()
            updateDepth(depthAtPosition())
            if (pullingOut) leaveEdge()
            dogReminders.display.value?.let(::updateReminder)
        }
    }

    private fun tuck(rim: Rim) {
        if (!canRest) return
        val image = pet.edgeFace ?: return armIdle()
        val started = SystemClock.uptimeMillis()
        lastDockStart = started
        lastDockEnd = 0L
        tucking = true
        if (menu?.voiceActive != true) dismissInteractionMenu() else {
            // Preserve an in-flight reply. Its panel should release the screen
            // once playback finishes unless the user already brought the dog back.
            val pendingPanel = menu
            main.postDelayed(object : Runnable {
                override fun run() {
                    if (menu !== pendingPanel || (peek == null && !tucking)) return
                    if (menuPressed || menu?.voiceActive == true) main.postDelayed(this, 350L)
                    else dismissInteractionMenu()
                }
            }, 350L)
        }
        main.removeCallbacks(parkOnIdle)
        resetPush()
        pet.setAuthoredTravelAllowed(false)
        if (dragging) {
            dragging = false
            savePosition()
        }
        pet.cancelContact()
        val anchor = rim.anchor(position, spaceArea)
        val head = PeekSize.forPet(params.width, resources.displayMetrics.density)
        val size = head.target
        val win = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            params.flags, PixelFormat.TRANSLUCENT).apply {
            setTitle("CuteDog edge peek")
            if (Build.VERSION.SDK_INT >= 34) setCanPlayMoveAnimation(false)
            gravity = Gravity.TOP or Gravity.LEFT
            alpha = params.alpha
            x = (anchor.x - size / 2f + rim.x * (params.width - size) / 2f).roundToInt()
            y = (anchor.y - size / 2f + rim.y * (params.height - size) / 2f).roundToInt()
            if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
        }
        fun park() {
            if (!tucking) return
            val view = PeekHeadView(this, image, rim, prefs.name, head.drawing)
            view.talk.listener = ::talkToDog
            view.drag = { phase, dx, dy -> moveHead(view, win, phase, dx, dy) }
            view.setOnClickListener { if (peek === view) leaveEdge(jump = true) }
            // The head uses the same absolute clock as take-off. Slow draws
            // drop stale samples instead of adding time to the animation.
            val reveal = object : Runnable {
                override fun run() {
                    if (peek !== view) return
                    val now = SystemClock.uptimeMillis()
                    val elapsed = now - started
                    val done = prefs.reducedMotion || elapsed >= EdgeLeap.DOCK_MS || dragging
                    val offset = if (done) 0f else 1f - EdgeLeap.reveal(elapsed)
                    view.translationX = rim.x * size * offset
                    view.translationY = rim.y * size * offset
                    view.rotation = rim.x * 7f * offset
                    if (done) lastDockEnd = now else view.postOnAnimation(this)
                }
            }
            if (!prefs.reducedMotion) {
                view.translationX = rim.x * size.toFloat()
                view.translationY = rim.y * size.toFloat()
            }
            try {
                wm.addView(view, win)
            } catch (_: WindowManager.BadTokenException) { leaveEdge(); return }
            catch (_: WindowManager.InvalidDisplayException) { leaveEdge(); return }
            catch (_: SecurityException) { stopSelf(); return }
            peek = view
            desk.reposition()
            pet.visibility = View.GONE
            pet.pause()
            pet.parkedAtRim()
            restoreBody()
            reveal.run()
        }
        if (prefs.reducedMotion) { park(); return }
        // Spring backwards to the right without pivoting or waiting for
        // the acting clip to complete. Prone and seated dogs rise on launch.
        val poses = pet.pivotFrames
        val spring = poses.filter { it.clipId == "hop" }
        val rise = when (pet.dockClip) {
            "sit", "sit_idle" -> poses.filter { it.clipId == "stand_up" }
            "lie", "lie_idle", "side_lie", "side_lie_idle", "sleep", "curl", "curl_idle",
            "fall_asleep", "wake", "belly_up" -> poses.filter { it.clipId == "lie_to_stand" }
            else -> emptyList()
        }
        val side = params.width.toFloat()
        val flight = object : Runnable {
            override fun run() {
                if (!tucking || this !== leapTick) return
                val elapsed = SystemClock.uptimeMillis() - started
                val t = EdgeLeap.flight(elapsed)
                val load = (elapsed.toFloat() / EdgeLeap.LOAD_MS).coerceIn(0f, 1f)
                pet.pivotPose = when {
                    t == 0f && rise.isNotEmpty() -> rise[(load * rise.lastIndex).roundToInt()]
                    spring.isEmpty() -> null
                    t == 0f -> spring[(load * 3).roundToInt()]
                    else -> spring[3 + (t * (spring.lastIndex - 3)).roundToInt()]
                }
                val pose = EdgeLeap.pose(position, anchor, rim, side, t)
                val base = position.copy(x = pose.center.x, y = if (rim.x != 0) anchor.y else
                    position.y + rim.y * min(position.distance(anchor), (position.distance(anchor) + side * 1.03f) * t))
                val limited = spaceArea.clamp(pose.center)
                val center = if (PetSpace.valid(limited, spaceArea, obstacles) &&
                    PetSpace.clearSegment(position, limited, obstacles)) limited else base
                params.x = (center.x - side * .5f).roundToInt()
                params.y = (center.y - side * .5f).roundToInt()
                // Pass through the viewport crop at full size. Do not fade or miniaturise the dog.
                pet.translationX = rim.x * pose.slip
                pet.translationY = rim.y * pose.slip + side * .013f * sin(Math.PI * load).toFloat()
                pet.rotation = pose.pitch
                safelyUpdate()
                if (t < 1f) pet.postOnAnimation(this) else {
                    leapTick = null
                    park()
                }
            }
        }
        leapTick = flight
        pet.postOnAnimation(flight)
    }

    private fun reconcileVisibleState() {
        val visible = available
        dogReminders.setVisible(visible)
        if (!visible) {
            desk.dismiss()
            stopDirectVoice()
            resetPush()
            leaveEdge()
            dismissInteractionMenu()
            pet.visibility = View.GONE
            pet.pause()
            dismissBubble()
            main.removeCallbacks(parkOnIdle)
        } else if (peek == null && !tucking) {
            val showing = pet.visibility == View.VISIBLE
            pet.visibility = View.VISIBLE
            pet.resume()
            if (!showing) {
                if (bubble == null) dogReminders.display.value?.let(::updateReminder)
                armIdle()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) { super.onConfigurationChanged(newConfig); legacyInsets = null; dismissBubble(); configure(); safelyUpdate(); pet.requestApplyInsets() }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == STOP || (action == PREPARE_VOICE && !attached)) { stopSelf(); return START_NOT_STICKY }
        if (action == RESET) { prefs.xFraction = prefs.defaultX; prefs.yFraction = prefs.defaultY; configure(resetPosition = true) }
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "桌宠运行状态", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) })
        val open = PendingIntent.getActivity(this, 200, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val toggle = PendingIntent.getService(this, 201, Intent(this, OverlayService::class.java).setAction(TOGGLE), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val close = PendingIntent.getService(this, 202, Intent(this, OverlayService::class.java).setAction(STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun notification(voice: Boolean) = Notification.Builder(this, CHANNEL)
            .setSmallIcon(com.cutedog.app.R.drawable.ic_notification)
            .setContentTitle("${prefs.name}在身边")
            .setContentText(if (voice) "长按小狗或麦克风说话 · 松手发送" else "轻抚互动 · 双击选动作 · 点此通知打开应用")
            .setContentIntent(open).setOngoing(true).setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(null, "显示 / 隐藏", toggle).build())
            .addAction(Notification.Action.Builder(null, "结束陪伴", close).build()).build()
        val wantsVoice = (microphoneReady || action == START_FROM_APP || action == PREPARE_VOICE) && canPrepareVoice(this)
        microphoneReady = wantsVoice && runCatching {
            showForeground(notification(true), microphone = true)
        }.isSuccess
        if (!microphoneReady) showForeground(notification(false), microphone = false)
        hidden = when (action) { HIDE -> true; TOGGLE -> !hidden; PREPARE_VOICE -> hidden; else -> false }
        if (!attached) {
            try { wm.addView(pet, params); attached = true } catch (_: SecurityException) { stopSelf(); return START_NOT_STICKY }
            catch (_: WindowManager.BadTokenException) { stopSelf(); return START_NOT_STICKY }
            catch (_: WindowManager.InvalidDisplayException) { stopSelf(); return START_NOT_STICKY }
        }
        if (action == START_FROM_APP || action == RESET) leaveEdge()
        reconcileVisibleState()
        if (action != PREPARE_VOICE) armIdle()
        activeOverlay = this
        pet.requestApplyInsets()
        return START_NOT_STICKY // The user starts again; no endless restart after revoking permission.
    }

    private fun showForeground(notification: Notification, microphone: Boolean) {
        if (Build.VERSION.SDK_INT >= 29) {
            var type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            if (Build.VERSION.SDK_INT >= 30 && microphone) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            startForeground(200, notification, type)
        } else startForeground(200, notification)
    }
    private fun safelyUpdate() {
        if (!attached) return
        try { wm.updateViewLayout(pet, params) } catch (_: SecurityException) { stopSelf() } catch (_: IllegalArgumentException) { attached = false; stopSelf() }
    }
    private fun savePosition() {
        prefs.xFraction = params.x.toFloat() / max(1, screenWidth - params.width)
        val ground = if (spaceAvailable) position.y - params.height / 2f else params.y.toFloat()
        prefs.yFraction = (ground - insetTop) / max(1, screenHeight - insetTop - insetBottom - params.height)
    }
    private fun showInteractionMenu(): Boolean {
        if (!attached || !pet.isShown || bubble != null || dogReminders.display.value != null) return false
        if (menuOpen) return true
        if (PetInteractionMenu.chatVisible.value) return false
        desk.dismiss()
        stopDirectVoice()
        val origin = IntArray(2).also(pet::getLocationOnScreen)
        val dog = Rect(origin[0], origin[1], origin[0] + pet.width, origin[1] + pet.height)
        val viewport = Rect(insetLeft, insetTop, screenWidth - insetRight, screenHeight - insetBottom)
        val themed = ContextThemeWrapper(this, android.R.style.Theme_Material_Light_NoActionBar)
        val panel = PetMenuView(themed, prefs.name, onAction = ::selectMenuAction,
            voiceReady = { microphoneReady }, desktop = desk)
        panel.onContact = { down ->
            menuPressed = down
            if (!down) armIdle()
        }
        val bounds = panel.place(viewport, dog) ?: return false
        val window = WindowManager.LayoutParams(bounds.width(), bounds.height(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
            setTitle("CuteDog interaction panel")
            gravity = Gravity.TOP or Gravity.LEFT
            x = bounds.left
            y = bounds.top
            if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
        }
        pet.setAuthoredTravelAllowed(false)
        // Some Android skins don't send ACTION_OUTSIDE to application overlays.
        // A separate invisible touch target below the panel receives outside taps.
        val outside = View(themed).apply {
            setBackgroundColor(Color.TRANSPARENT)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) dismissInteractionMenu()
                true
            }
        }
        val outsideWindow = WindowManager.LayoutParams(screenWidth, screenHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, window.flags, PixelFormat.TRANSLUCENT).apply {
            setTitle("CuteDog outside touch")
            gravity = Gravity.TOP or Gravity.LEFT
            if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
        }
        return try {
            wm.addView(outside, outsideWindow)
            menuOutsideTouch = outside
            wm.addView(panel, window)
            menu = panel
            armIdle()
            true
        } catch (_: SecurityException) {
            dismissInteractionMenu()
            false
        } catch (_: WindowManager.BadTokenException) {
            dismissInteractionMenu()
            false
        } catch (_: WindowManager.InvalidDisplayException) {
            dismissInteractionMenu()
            false
        }
    }

    private fun selectMenuAction(action: String) {
        if (!menuOpen || dogReminders.display.value != null) return
        if (peek != null) leaveEdge()
        armIdle()
        pet.interact(action)
    }

    private fun dismissInteractionMenu() {
        menuPressed = false
        val panel = menu
        val outside = menuOutsideTouch
        menu = null
        menuOutsideTouch = null
        if (panel != null) armIdle()
        if (panel != null) {
            panel.onContact = null
            panel.stopVoice()
            runCatching { wm.removeViewImmediate(panel) }
        }
        if (outside != null) runCatching { wm.removeViewImmediate(outside) }
    }

    private fun updateReminder(display: DogReminder?) {
        if (display == null || dragging || !available) {
            dismissBubble()
            return
        }
        desk.dismiss()
        stopDirectVoice()
        dismissInteractionMenu()
        leaveEdge()
        armIdle()
        val task = display
        val view = PetBubbleView(this).apply {
            showReminder(task.title, task.clock())
            onComplete = { completeFromDog(this@OverlayService, task) }
        }
        pet.remind()
        attachBubble(view, display)
    }
    private fun attachBubble(view: PetBubbleView, display: DogReminder) {
        if (!available) return
        dismissBubble()
        val dp = resources.displayMetrics.density
        val margin = (8 * dp).toInt()
        val safe = android.graphics.Rect(insetLeft + margin, insetTop + margin, screenWidth - insetRight - margin, screenHeight - insetBottom - margin)
        if (safe.width() <= 0 || safe.height() <= 0) return
        val petRect = android.graphics.Rect(params.x, params.y, params.x + params.width, params.y + params.height)
        val areas = listOf(
            PetBubbleView.TailEdge.BOTTOM to android.graphics.Rect(safe.left, safe.top, safe.right, min(safe.bottom, petRect.top)),
            PetBubbleView.TailEdge.TOP to android.graphics.Rect(safe.left, max(safe.top, petRect.bottom), safe.right, safe.bottom),
            PetBubbleView.TailEdge.RIGHT to android.graphics.Rect(safe.left, safe.top, min(safe.right, petRect.left), safe.bottom),
            PetBubbleView.TailEdge.LEFT to android.graphics.Rect(max(safe.left, petRect.right), safe.top, safe.right, safe.bottom),
        )
        val chosen = areas.filter { it.second.width() >= 120 * dp && it.second.height() >= 100 * dp }
            .maxByOrNull { min(it.second.width().toFloat(), 272 * dp) * min(it.second.height().toFloat(), 400 * dp) }
            ?: (PetBubbleView.TailEdge.BOTTOM to safe)
        val edge = chosen.first; val area = chosen.second
        view.setTail(edge)
        val size = view.measureForBounds(area.width(), area.height())
        val centeredX = (petRect.centerX() - size.width / 2).coerceIn(area.left, max(area.left, area.right - size.width))
        val centeredY = (petRect.centerY() - size.height / 2).coerceIn(area.top, max(area.top, area.bottom - size.height))
        val x = when (edge) { PetBubbleView.TailEdge.RIGHT -> area.right - size.width; PetBubbleView.TailEdge.LEFT -> area.left; else -> centeredX }
        val y = when (edge) { PetBubbleView.TailEdge.BOTTOM -> area.bottom - size.height; PetBubbleView.TailEdge.TOP -> area.top; else -> centeredY }
        view.setTail(edge, if (edge == PetBubbleView.TailEdge.BOTTOM || edge == PetBubbleView.TailEdge.TOP) (petRect.centerX() - x).toFloat() else (petRect.centerY() - y).toFloat())
        val window = WindowManager.LayoutParams(size.width, size.height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT; this.x = x; this.y = y
        }
        try {
            wm.addView(view, window); bubble = view
            if (!prefs.reducedMotion) { view.alpha = 0f; view.animate().alpha(1f).setDuration(180).start() }
            val timeout = Runnable { if (bubble === view) dogReminders.timeout(display) }
            bubbleTimeout = timeout
            main.postDelayed(timeout, view.recommendedTimeout())
        } catch (_: SecurityException) { stopSelf() }
          catch (_: WindowManager.BadTokenException) { stopSelf() }
          catch (_: WindowManager.InvalidDisplayException) { stopSelf() }
    }
    private fun dismissBubble(animated: Boolean = false) {
        bubbleTimeout?.let(main::removeCallbacks); bubbleTimeout = null
        val view = bubble ?: return
        view.animate().cancel()
        if (animated && !prefs.reducedMotion && view.isAttachedToWindow)
            view.animate().alpha(0f).setDuration(130).withEndAction { if (bubble === view) bubble = null; runCatching { wm.removeView(view) } }.start()
        else { bubble = null; runCatching { wm.removeView(view) } }
    }
    override fun onDestroy() {
        if (activeOverlay === this) activeOverlay = null
        desk.dismiss()
        bubbleScope.cancel()
        stopDirectVoice()
        voiceController?.close()
        voiceController = null
        hidden = true
        leaveEdge()
        dogReminders.setVisible(false)
        dismissInteractionMenu()
        main.removeCallbacksAndMessages(null); dismissBubble(); pet.pause()
        if (attached) { savePosition(); runCatching { wm.removeView(pet) }; attached = false }
        unregisterReceiver(events)
        getSharedPreferences("pet", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(settingsListener)
        getSystemService(AppOpsManager::class.java).stopWatchingMode(overlayPermissionListener)
        super.onDestroy()
    }
    override fun dump(fd: java.io.FileDescriptor?, writer: java.io.PrintWriter, args: Array<out String>?) {
        super.dump(fd, writer, args)
        if (::pet.isInitialized) writer.println("CUTEDOG_METRICS_JSON:${pet.diagnosticSnapshot()
            .put("edgePeek", peek?.rim?.name.orEmpty())
            .put("idleDeadline", idleDeadline)
            .put("dockStart", lastDockStart)
            .put("dockEnd", lastDockEnd)}")
    }
    override fun onBind(intent: Intent?): IBinder? = null
    companion object {
        private var activeOverlay: OverlayService? = null
        internal fun dismissMenuForReview() {
            activeOverlay?.let {
                it.desk.dismiss()
                it.dismissInteractionMenu()
            }
        }
        internal val voiceReady get() = activeOverlay?.microphoneReady == true
        private const val START_FROM_APP = "pet.start_from_app"
        private const val PREPARE_VOICE = "pet.prepare_voice"
        private const val CHANNEL = "pet_status"
        private const val STOP = "pet.stop"; private const val HIDE = "pet.hide"; private const val TOGGLE = "pet.toggle"; private const val RESET = "pet.reset"
        fun start(context: Context) { context.startForegroundService(Intent(context, OverlayService::class.java)) }
        internal fun startFromActivity(context: Context) {
            context.startForegroundService(Intent(context, OverlayService::class.java).setAction(START_FROM_APP))
        }
        internal fun prepareVoiceIfRunning(context: Context) {
            if (activeOverlay == null || voiceReady || !canPrepareVoice(context)) return
            runCatching { context.startService(Intent(context, OverlayService::class.java).setAction(PREPARE_VOICE)) }
        }
        private fun canPrepareVoice(context: Context): Boolean =
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
                DoubaoSettings(context).microphoneUploadAccepted
        fun stop(context: Context) { val request = Intent(context, OverlayService::class.java); context.stopService(request) }
        fun hide(context: Context) { context.startService(Intent(context, OverlayService::class.java).setAction(HIDE)) }
        fun show(context: Context) = start(context)
        fun resetPosition(context: Context) { val p = PetSettings(context); p.xFraction = p.defaultX; p.yFraction = p.defaultY; if (Settings.canDrawOverlays(context)) context.startForegroundService(Intent(context, OverlayService::class.java).setAction(RESET)) }
    }
}
