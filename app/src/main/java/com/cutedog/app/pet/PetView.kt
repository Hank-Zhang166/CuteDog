package com.cutedog.app.pet

import android.content.Context
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.graphics.*
import android.os.PowerManager
import android.os.SystemClock
import android.view.*
import java.lang.ref.WeakReference
import java.time.LocalTime
import kotlin.math.*
import com.cutedog.app.pet.animation.FrameClipPlayer
import com.cutedog.app.pet.animation.ClipHeading
import com.cutedog.app.pet.animation.ClipPlaybackFrame
import com.cutedog.app.pet.animation.AuthoredTravelAccumulator
import com.cutedog.app.pet.animation.FrameScheduleGate
import com.cutedog.app.pet.animation.OverlayTravelPolicy
import com.cutedog.app.pet.behavior.PetBrain
import com.cutedog.app.pet.behavior.PetContext
import com.cutedog.app.pet.behavior.GrowthStore
import com.cutedog.app.pet.PetPress.Drag

/** Cached frame renderer and touch target for the floating dog. */
class PetView(context: Context) : View(context) {
    private val settings = PetSettings(context)
    private val audio = PetAudio(context.applicationContext)
    private val brain = PetBrain()
    private val growth = GrowthStore(context.applicationContext)
    private val hasRigAssets = context.assets.list("pet3d")?.contains("manifest.json") == true
    private var rigPlayer: FrameClipPlayer? = null
    internal val pivotFrames get() = rigPlayer?.pivotFrames.orEmpty()
    internal var pivotPose: ClipPlaybackFrame? = null
        set(value) {
            if (field !== value) { field = value; invalidate() }
        }
    internal val edgeFace get() = rigPlayer?.edgeFace
    internal val hopFrame: Float? get() = rigFrame?.takeIf { it.clipId == "hop" && it.bitmap != null }?.let {
        it.frameIndex + (rigPlayer?.progress ?: 0f)
    }
    internal fun prepareLeap() {
        if (hopFrame?.let { it < 8f } == true) return
        brain.interact("hop", PetBrain.InteractionSource.USER)?.let {
            if (rigPlayer?.request(it) == false) brain.requestRejected(it)
        }
        resume()
    }
    private var rigFrame: ClipPlaybackFrame? = null
    private var interactionAge = 0f
    private val authoredTravel = AuthoredTravelAccumulator()
    private var authoredTravelAllowed = false
    private var desiredHeading = 0
    private var touchActive = false
    private var stoppingForSpace = false
    private var tickCount = 0L
    private var drawCount = 0L
    private var actualFrameChanges = 0L
    private var observedFrame: Pair<String?, Int>? = null
    private var lastDecisionFrame: Pair<String?, Int>? = null
    private val diagnosticId = java.util.UUID.randomUUID().toString()
    private val memoryCallbacks = object : ComponentCallbacks2 {
        override fun onConfigurationChanged(newConfig: Configuration) = Unit
        override fun onLowMemory() { rigPlayer?.trimMemory() }
        override fun onTrimMemory(level: Int) {
            if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) rigPlayer?.trimMemory()
        }
    }
    val usesAuthoredFrames: Boolean get() = hasRigAssets
    /** Legacy preview only. Authored animation never derives a speed from an action name. */
    val locomotionSpeed: Float get() = if (hasRigAssets) 0f else abs(behavior.velocity)
    val authoredTravelRequested: Boolean get() = rigPlayer?.let { player ->
        val target = player.requestedClip ?: return@let false
        val canonical = player.manifest?.canonicalClipId(target)
        canonical !in STATIONARY_PROP_ACTIONS && player.manifest?.travelReady(target) == true
    } ?: false
    val authoredTravelInProgress: Boolean get() = rigPlayer?.let {
        (it.hasReservedTravelSequence || it.manifest?.travelReady(it.currentClip) == true) && it.canonicalClipId !in STATIONARY_PROP_ACTIONS
    } ?: false
    val authoredStoppingDistancePixels: Float? get() = rigPlayer?.stoppingTravelFraction?.let { (it * min(width, height) * spatialDepth).toFloat() }
    val authoredPlanningMarginPixels: Float get() = ((rigPlayer?.maximumStepFraction ?: 0.0) * min(width, height) * spatialDepth * 3).toFloat()
    val authoredActualHeading: Int get() = rigPlayer?.let { player ->
        player.manifest?.clips?.get(player.currentClip)?.let { if (it.heading == it.exitHeading) it.heading?.sign ?: 0 else 0 }
    } ?: 0
    val authoredDesiredHeading: Int get() = desiredHeading
    val authoredGestureTravel: Boolean get() = rigPlayer?.requestedClip?.let { id ->
        val player = rigPlayer ?: return@let false
        val family = player.manifest?.canonicalClipId(id)
        family in MOVING_GESTURES && player.manifest?.travelReady(id) == true
    } ?: false
    private val hostAllowsTravel: Boolean get() = authoredTravelAllowed && !touchActive && running && isShown && power.isInteractive && !settings.reducedMotion
    private val canAuthoredTravel: Boolean get() = hostAllowsTravel && authoredTravelInProgress && rigPlayer?.canTravel == true
    val behavior = PetBehavior()
    internal var onDrag: ((Drag, Float, Float) -> Unit)? = null
    val isBeingTouched: Boolean get() = press != null
    var onPetTouch: (() -> Unit)? = null
    var onLiftChanged: ((Float) -> Unit)? = null
    var extraLiftPx = 0f
        private set(value) {
            if (field == value) return
            field = value
            onLiftChanged?.invoke(value)
        }
    var onAuthoredFrameCommitted: ((Int, Long) -> Unit)? = null
    var onAuthoredStepAllowed: ((Float, Long) -> Boolean)? = null
    var onAuthoredEntryAllowed: ((Float) -> Boolean)? = null
    private var authoredStepSequence = 0L
    var movementDirection = 0f
    var spatialDepth = 1f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(23, 66, 45, 29) }
    private val authoredShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, 1f, Color.argb(24, 46, 44, 39), Color.TRANSPARENT, Shader.TileMode.CLAMP)
    }
    private val source = Rect()
    private val dest = RectF()
    private val atlas by lazy { cachedAtlas.get() ?: context.assets.open("pet/samoyed.png").use {
        BitmapFactory.decodeStream(it).also { b -> cachedAtlas = WeakReference(b) }
    } }
    private val walk by lazy { runCatching { context.assets.open("pet/walk.png").use { BitmapFactory.decodeStream(it) } }.getOrNull() }
    private var lastFrame = 0L
    private var lastAuthoredFrameNanos = 0L
    private var deferredBrainSeconds = 0f
    private val frameLifecycle = FrameScheduleGate()
    private val running: Boolean get() = frameLifecycle.running
    private var press: PetPress? = null
    internal val talk = HoldToTalk(this)
    private val holdFeedback = Runnable {
        val contact = press ?: return@Runnable
        if (!contact.stroking && contact.canDrag && !settings.locked && isShown && settings.haptics)
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
    var onInteractionMenu: (() -> Boolean)? = null
    private var secondTap = false
    private val pointerGaze = PointerGaze()
    private val coat = CoatRig()
    private val padEdge = Path()
    private var smoothDrawing = false
    private var drawnFrame: ClipPlaybackFrame? = null
    private var drawnWithMesh = false
    private var pressedPart: PetPart? = null
    private var pendingPart: PetPart? = null
    private var lastTouchPart: PetPart? = null
    private var downCount = 0
    private var previousDownPart: PetPart? = null
    private var lastDownPart: PetPart? = null
    private var lastDownUsedEdge = false
    private var lastTap = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f
    private val singleTap = Runnable {
        lastTap = 0
        rigPlayer?.finishPreparation()
        pendingPart?.let(::clickPart)
        pendingPart = null
    }
    private val doubleTapSlop = ViewConfiguration.get(context).scaledDoubleTapSlop
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val power = context.getSystemService(PowerManager::class.java)
    private val frameClock = Choreographer.getInstance()
    private var authoredTick: Choreographer.FrameCallback? = null
    private val tick = Runnable { advanceFrame(SystemClock.uptimeMillis(), null) }
    private fun wakeForContact() {
        // Reuse the registered callback; do not leave a second scheduler running.
        authoredTick?.let {
            frameClock.removeFrameCallback(it)
            frameClock.postFrameCallback(it)
        }
    }
    private val approveAuthoredTravel: (Double) -> Boolean = { fraction ->
        // The app's in-place animation preview has no moving system window. Overlay playback
        // requires permission for the complete measured step before either frame or window advances.
        onDrag == null || (hostAllowsTravel && authoredTravelInProgress && onAuthoredStepAllowed?.invoke((fraction * min(width, height) * spatialDepth).toFloat(), authoredStepSequence) == true)
    }
    private val approveAuthoredEntry: (Int, Double) -> Boolean = { heading, fraction ->
        onDrag == null || (hostAllowsTravel && onAuthoredEntryAllowed?.invoke(
            (heading * fraction * min(width, height) * spatialDepth).toFloat()) == true)
    }
    private fun advanceFrame(now: Long, frameTimeNanos: Long?) {
        if (!running || !isShown || !power.isInteractive) { pause(); return }
        val scheduleToken = frameLifecycle.token()
        tickCount++
        var needsInvalidate = !hasRigAssets
        behavior.quiet = settings.activity == "quiet" || LocalTime.now().hour in 0..7 || LocalTime.now().hour >= 22
        behavior.active = settings.activity == "lively"
        behavior.reducedMotion = settings.reducedMotion
        val seconds = if (frameTimeNanos != null) {
            if (lastAuthoredFrameNanos == 0L) 0.0 else ((frameTimeNanos - lastAuthoredFrameNanos) / 1_000_000_000.0).coerceIn(0.0, .25)
        } else if (lastFrame == 0L) 0.0 else ((now - lastFrame) / 1000.0).coerceIn(0.0, .25)
        val delta = seconds.toFloat()
        val wasResponding = coat.responding
        coat.update(now / 1000.0)
        if (wasResponding) needsInvalidate = true
        if (pointerGaze.step(delta)) needsInvalidate = true
        if (hasRigAssets) {
            val player = rigPlayer
            if (player != null) {
                authoredStepSequence++
                player.naturalTiming = !settings.reducedMotion
                val frame = player.tick(if (pivotPose == null) seconds else 0.0, approveAuthoredTravel, approveAuthoredEntry)
                frame.rejectedTravelTarget?.let(brain::requestRejected)
                if (frame.error != rigFrame?.error) needsInvalidate = true
                rigFrame = frame
                val clip = player.manifest?.clips?.get(frame.clipId)
                smoothDrawing = clip != null && frame.bitmap != null && !frame.loading && !frame.travelBlocked &&
                    frame.error == null && !settings.reducedMotion && !settings.lowPower && !power.isPowerSaveMode &&
                    (clip.variantOf ?: clip.id) !in CoatRig.idleClips && coat.canAnimate(clip)
                // Move the window only with a decoded pose. A stalled decoder
                // must not advance the arc or snap a suspended puppy to the floor.
                if (isBeingTouched || settings.reducedMotion || frame.error != null) extraLiftPx = 0f
                else if (clip != null && frame.bitmap != null && !frame.loading && !frame.travelBlocked) {
                    val f = frame.frameIndex + if (smoothDrawing) player.progress else 0f
                    extraLiftPx = StrideMotion.windowLift(clip.variantOf ?: clip.id, f) *
                        (min(width, height) * spatialDepth / 512f)
                }
                if (smoothDrawing) needsInvalidate = true
                val frameKey = frame.clipId to frame.frameIndex
                if (frame.bitmap != null && frameKey != observedFrame) {
                    actualFrameChanges++; observedFrame = frameKey; needsInvalidate = true
                }
                interactionAge += delta
                deferredBrainSeconds += delta
                val travel = player.authoredTravelDeltaFraction
                val stepHeading = if (travel > 0.0) 1 else if (travel < 0.0) -1 else player.travelHeading
                authoredTravel.record(travel, min(width, height).toDouble() * spatialDepth,
                    stepHeading, onDrag != null && hostAllowsTravel && (travel != 0.0 || canAuthoredTravel), now)
                if (travel != 0.0 && onDrag != null && hostAllowsTravel) onAuthoredFrameCommitted?.invoke(stepHeading, authoredStepSequence)
                if (!frameLifecycle.isCurrent(scheduleToken)) { if (needsInvalidate) invalidate(); return }
                if (stoppingForSpace && player.canonicalClipId == "stand") stoppingForSpace = false
                // Waiting checks only touch the ready-frame cache; no battery query/behavior
                // selection and no redundant drawing at every vsync while a decoder is busy.
                if (!frame.loading && !frame.travelBlocked && frame.bitmap != null && frame.error == null && !stoppingForSpace &&
                    (frameKey != lastDecisionFrame || deferredBrainSeconds >= .1f)) {
                    lastDecisionFrame = frameKey
                    val battery = context.getSystemService(android.os.BatteryManager::class.java)
                    val quiet = settings.activity == "quiet" || LocalTime.now().hour in 0..7 || LocalTime.now().hour >= 22
                    val situation = PetContext(LocalTime.now().hour, quiet || settings.reducedMotion, settings.activity,
                        battery.isCharging, power.isPowerSaveMode || settings.lowPower, !settings.soundEnabled, interactionAge)
                    val available = player.manifest?.requestableClipIds ?: emptySet()
                    brain.update(deferredBrainSeconds, player.canonicalClipId ?: "stand", available, situation)?.let {
                        if (!player.request(it)) brain.requestRejected(it)
                    }
                    deferredBrainSeconds = 0f
                }
                if (stoppingForSpace) deferredBrainSeconds = 0f
            }
        } else if (lastFrame != 0L) {
            var elapsed = delta
            while (elapsed > 0f) {
                val step = min(elapsed, .05f)
                behavior.update(step)
                elapsed -= step
            }
        }
        // Window translation above and bitmap invalidation share this main-thread animation phase.
        if (needsInvalidate) invalidate()
        if (frameLifecycle.isCurrent(scheduleToken)) {
            lastFrame = now
            if (frameTimeNanos != null) lastAuthoredFrameNanos = frameTimeNanos
            if (hasRigAssets) {
                // Choreographer's timestamp and System.nanoTime share the monotonic timebase.
                // Account for work already spent in this callback instead of drifting each deadline.
                val elapsedSinceVsync = frameTimeNanos?.let { (System.nanoTime() - it).coerceAtLeast(0L) } ?: 0L
                val next = rigPlayer?.nextFrameDelayMillis(elapsedSinceVsync) ?: 250L
                // A real contact wakes even a stationary dog immediately. Leave sleeping,
                // power-limited and decoding views on their existing sample deadlines.
                val delay = if (coat.responding || pointerGaze.active || smoothDrawing)
                    min(next, (10L - elapsedSinceVsync / 1_000_000L).coerceAtLeast(0L)) else next
                authoredTick?.let { frameClock.postFrameCallbackDelayed(it, delay) }
            }
            else postDelayed(tick, if (settings.reducedMotion || power.isPowerSaveMode || settings.lowPower) 100L
                else if (behavior.state == PetBehavior.State.SLEEP) 83L else 33L)
        }
    }
    init {
        contentDescription = "${settings.name}，轻触互动，双击打开互动菜单，长按说话"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        isClickable = true
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }
    fun interact(intent: String) {
        growth.recordInteraction()
        react(intent, PetBrain.InteractionSource.USER)
    }
    fun react(intent: String) = react(intent, PetBrain.InteractionSource.MODEL)
    fun remind() = react("wave", PetBrain.InteractionSource.REMINDER)
    private fun react(intent: String, source: PetBrain.InteractionSource) {
        stoppingForSpace = false
        interactionAge = 0f
        if (hasRigAssets) {
            val command = when (intent) {
                "pet" -> "head"
                "toy" -> "ball"
                // The menu must work even with locked position or no run-up.
                "jump" -> "hop"
                else -> intent
            }
            brain.interact(command, source)?.let { if (rigPlayer?.request(it) == false) brain.requestRejected(it) }
        } else behavior.react(when (intent) {
            "nuzzle", "body", "touch_body" -> "cuddle"; "touch_head" -> "pet"; "touch_tail" -> "happy"; else -> intent
        })
        audio.play(when (intent) {
            "jump", "toy", "ball" -> "ball"
            "pet", "cuddle", "touch_body", "touch_head" -> "breath"
            else -> "paw"
        })
        resume()
    }
    fun setAuthoredTravelAllowed(allowed: Boolean) {
        authoredTravelAllowed = allowed
        if (!allowed) authoredTravel.clear()
    }
    fun requestAuthoredHeading(sign: Int): Boolean {
        if (!canPlanAuthoredHeading(sign)) return false
        val accepted = rigPlayer?.requestHeading(sign) == true
        if (accepted) desiredHeading = sign
        return accepted
    }
    fun canPlanAuthoredHeading(sign: Int): Boolean = rigPlayer?.let { player ->
        player.manifest?.let { manifest ->
            OverlayTravelPolicy.canPlanHeading(manifest, player.currentClip, player.requestedClip, sign)
        }
    } == true
    fun stopAuthoredTravel(): Boolean {
        val accepted = rigPlayer?.requestStop() == true
        if (accepted) {
            brain.pendingTarget?.let(brain::requestRejected)
            stoppingForSpace = true
        }
        return accepted
    }
    /** Called once by the successful-frame callback, before this frame is invalidated. */
    fun consumeAuthoredTravelPixels(sign: Int): Float = authoredTravel.consume(sign,
        hostAllowsTravel, SystemClock.uptimeMillis())
    fun pause() {
        cancelContact()
        pointerGaze.reset()
        coat.cancel()
        frameLifecycle.pause(); touchActive = false; authoredTravel.clear(); authoredTravelAllowed = false
        extraLiftPx = 0f
        removeCallbacks(tick); authoredTick?.let(frameClock::removeFrameCallback); authoredTick = null; removeCallbacks(singleTap); lastTap = 0; secondTap = false
        pendingPart = null; pressedPart = null
        rigPlayer?.setActive(false); lastFrame = 0; lastAuthoredFrameNanos = 0; deferredBrainSeconds = 0f
    }
    fun resume() {
        if (isAttachedToWindow && visibility == VISIBLE && power.isInteractive) {
            if (!frameLifecycle.resume()) {
                // Preserve legacy immediate feedback; authored callbacks keep their single deadline.
                if (!hasRigAssets) { removeCallbacks(tick); post(tick) }
                return
            }
            rigPlayer?.setActive(true); removeCallbacks(tick); authoredTick?.let(frameClock::removeFrameCallback)
            if (hasRigAssets) {
                val registeredEpoch = frameLifecycle.token()
                // One object per real resume, not per frame. A stale callback already extracted
                // by Choreographer still carries its old epoch and cannot enter the restarted loop.
                val callback = Choreographer.FrameCallback { frameTimeNanos ->
                    if (frameLifecycle.isCurrent(registeredEpoch)) advanceFrame(SystemClock.uptimeMillis(), frameTimeNanos)
                }
                authoredTick = callback; frameClock.postFrameCallback(callback)
            } else post(tick)
        }
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        context.applicationContext.registerComponentCallbacks(memoryCallbacks)
        attachedViews.removeAll { it.get() == null || it.get() === this }
        attachedViews.add(WeakReference(this))
        if (hasRigAssets && rigPlayer == null) rigPlayer = FrameClipPlayer(context, forDocking = onDrag != null).also { player ->
            if (desiredHeading != 0) player.requestHeading(desiredHeading)
            brain.pendingTarget?.let(player::request)
        }
        resume()
    }
    override fun onDetachedFromWindow() {
        pause(); audio.release(); drawnFrame = null; rigPlayer?.close(); rigPlayer = null; rigFrame = null; observedFrame = null
        context.applicationContext.unregisterComponentCallbacks(memoryCallbacks)
        attachedViews.removeAll { it.get() == null || it.get() === this }
        super.onDetachedFromWindow()
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) resume() else pause()
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawCount++
        if (hasRigAssets) {
            val frame = pivotPose ?: rigFrame
            val pixels = frame?.bitmap
            drawnFrame = frame
            drawnWithMesh = false
            if (pixels != null) {
                val side = min(width, height).toFloat() * spatialDepth
                source.set(0, 0, pixels.width, pixels.height)
                dest.set((width - side) / 2, height - side, (width + side) / 2, height.toFloat())
                val player = rigPlayer
                val clip = player?.manifest?.clips?.get(frame.clipId)
                val regions = player?.regions
                if (clip != null && regions != null && !settings.reducedMotion && coat.canAnimate(clip)) {
                    pointerGaze.position(dest.left, dest.top, side, clip.heading == ClipHeading.RIGHT,
                        project = coat.projectGaze(clip))
                    coat.pose(pointerGaze, regions, player.motion, clip, frame.frameIndex,
                        if (smoothDrawing && pivotPose == null) player.progress else 0f, side)
                    drawnWithMesh = true
                }
                // The whole-dog reference's planted paws meet the floor at y=428.
                val lift = if (drawnWithMesh) coat.shadowLift else 0f
                val elevation = if (onLiftChanged != null) extraLiftPx else 0f
                val visibility = ((side * (72f / 512f) - elevation) / (side * (19f / 512f)).coerceAtLeast(1f))
                    .coerceIn(0f, 1f)
                authoredShadow.alpha = (255 * (1f - .56f * lift) * visibility).roundToInt()
                canvas.save()
                canvas.translate(dest.left + side * (260f / 512f), dest.top + side * (428f / 512f) + elevation)
                canvas.scale(side * ((202f - 20f * lift) / 512f), side * ((9f + 4f * lift) / 512f))
                canvas.drawCircle(0f, 0f, 1f, authoredShadow)
                canvas.restore()
                paint.alpha = 255
                if (drawnWithMesh) {
                    val near = coat.nearMesh
                    val far = coat.farMesh
                    val crossing = coat.crossing
                    if (near == null || far == null || crossing == null) drawSurface(canvas, pixels, pointerGaze.vertices)
                    else {
                        canvas.save()
                        canvas.clipPath(padOutline(crossing.overlap, far))
                        drawSurface(canvas, pixels, far)
                        canvas.restore()
                        canvas.save()
                        canvas.clipOutPath(padOutline(crossing.gap, near))
                        drawSurface(canvas, pixels, near)
                        canvas.restore()
                    }
                } else canvas.drawBitmap(pixels, source, dest, paint)
            } else if (frame?.error != null) {
                paint.alpha = 255; paint.color = Color.rgb(77, 85, 75)
                paint.textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics)
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText("角色资源未能加载，请检查安装包", width / 2f, height / 2f, paint)
                contentDescription = "角色资源未能加载，请重新安装完整版本"
                paint.textAlign = Paint.Align.LEFT
            }
            return
        }
        val side = min(width, height).toFloat() * .91f
        val breath = if (settings.reducedMotion) 1f else 1f + sin(behavior.clock * 2.2f) * .007f
        val offset = if (onDrag == null && !settings.reducedMotion) (behavior.position - .5f) * width * .12f else 0f
        val x = width / 2f + offset
        val floor = height * .94f
        canvas.drawOval(x - side * .29f, floor - side * .035f, x + side * .29f, floor + side * .015f, shadow)
        canvas.save()
        canvas.translate(x, floor - behavior.jump * side * .4f)
        val direction = if (movementDirection != 0f) movementDirection else behavior.velocity
        val facing = if (direction > .001f) -1f else 1f
        canvas.scale(facing * behavior.depth * spatialDepth, breath * behavior.depth * spatialDepth)
        val bob = if (settings.reducedMotion) 0f else abs(sin(behavior.clock * 7f)) * min(abs(behavior.velocity) * 20, 1f) * side * .012f
        dest.set(-side / 2, -side - bob, side / 2, -bob)
        val mix = behavior.blend.let { it * it * (3 - 2 * it) }
        if (mix < 1f) drawPose(canvas, behavior.previous.pose, 1 - mix)
        drawPose(canvas, behavior.state.pose, mix)
        canvas.restore()
    }
    private fun drawSurface(canvas: Canvas, pixels: Bitmap, mesh: FloatArray) {
        canvas.drawBitmapMesh(pixels, pointerGaze.divisions, pointerGaze.divisions, mesh, 0, null, 0, paint)
    }

    private fun padOutline(edge: FloatArray, mesh: FloatArray): Path {
        padEdge.rewind()
        for (i in edge.indices step 2) {
            val x = if (coat.facingRight) 512f - edge[i] else edge[i]
            val px = pointerGaze.screenAt(x, edge[i+1], 0, mesh)
            val py = pointerGaze.screenAt(x, edge[i+1], 1, mesh)
            if (i == 0) padEdge.moveTo(px, py) else padEdge.lineTo(px, py)
        }
        padEdge.close()
        return padEdge
    }

    private fun drawPose(canvas: Canvas, pose: Int, alpha: Float) {
        paint.alpha = (255 * alpha).toInt().coerceIn(0, 255)
        val moving = pose == 1 && walk != null && abs(behavior.velocity) > .005f
        if (moving) {
            val bitmap = walk!!
            val frame = ((behavior.clock * (6 + abs(behavior.velocity) * 45)).toInt() % 4)
            val w = bitmap.width / 4
            source.set(frame * w, 0, (frame + 1) * w, bitmap.height)
            canvas.drawBitmap(bitmap, source, dest, paint)
        } else {
            val cellW = atlas.width / 3; val cellH = atlas.height / 2
            source.set(pose % 3 * cellW, pose / 3 * cellH, (pose % 3 + 1) * cellW, (pose / 3 + 1) * cellH)
            canvas.drawBitmap(atlas, source, dest, paint)
        }
    }
    internal fun cancelContact() {
        val contact = press ?: return
        press = null
        talk.finish(false)
        removeCallbacks(holdFeedback)
        secondTap = false
        pressedPart = null
        pointerGaze.release()
        coat.release(SystemClock.uptimeMillis() / 1000.0)
        touchActive = false
        authoredTravel.clear()
        if (contact.dragging) onDrag?.invoke(Drag.CANCEL, 0f, 0f)
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelContact()
                val gap = event.eventTime - lastTap
                val nearPreviousTap = lastTap != 0L && gap in 0..ViewConfiguration.getDoubleTapTimeout().toLong()
                val tapDistance = hypot(event.rawX - lastTapX, event.rawY - lastTapY)
                // A moving paw or tail can leave the original fingertip between the two taps.
                val hit = partAt(event.x, event.y)
                downCount++
                previousDownPart = lastDownPart
                lastDownPart = hit
                lastDownUsedEdge = hit == null && pendingPart != null && nearPreviousTap && tapDistance <= slop
                pressedPart = hit ?: pendingPart?.takeIf { lastDownUsedEdge } ?: return false
                touchActive = true; authoredTravel.clear()
                val contact = PetPress(event.rawX, event.rawY, event.eventTime, settings.dragHoldMs,
                    slop, settings.pettingEnabled, onDrag != null && !settings.locked)
                press = contact
                talk.arm(contact)
                onPetTouch?.invoke()
                if (contact.canDrag) {
                    onDrag?.invoke(Drag.PRESS, 0f, 0f)
                    requestUnbufferedDispatch(event)
                    if (settings.haptics) postDelayed(holdFeedback,
                        (contact.deadline - SystemClock.uptimeMillis()).coerceAtLeast(0))
                }
                secondTap = nearPreviousTap && tapDistance <= doubleTapSlop
                if (lastTap != 0L) {
                    removeCallbacks(singleTap)
                    if (secondTap) {
                        rigPlayer?.finishPreparation()
                        lastTap = 0; pendingPart = null
                    } else singleTap.run()
                }
                if (!secondTap && hasRigAssets && !settings.reducedMotion) {
                    val (u, v) = surfacePoint(event.x, event.y)
                    coat.press(requireNotNull(hit), u, v, event.eventTime / 1000.0)
                    wakeForContact()
                } else coat.cancel()
                brain.setAttentionTarget((event.x / max(1, width)).coerceIn(0f, 1f), (event.y / max(1, height)).coerceIn(0f, 1f))
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val contact = press ?: return true
                val wasStroking = contact.stroking
                val wasDragging = contact.dragging
                contact.sample(event.rawX, event.rawY, event.eventTime)
                talk.moved(contact)
                if (contact.dragging) {
                    if (!wasDragging) {
                        coat.release(event.eventTime / 1000.0)
                        pointerGaze.release()
                    }
                    onDrag?.invoke(Drag.MOVE, contact.dx, contact.dy)
                    return true
                }
                if (contact.stroking && !wasStroking) {
                    removeCallbacks(holdFeedback)
                    pressedPart?.let { if (it == PetPart.PAW) countPawContact() else interact(it.strokeIntent) }
                    if (settings.haptics) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                if (contact.stroking && hypot(contact.dx, contact.dy) >= slop * 3f) {
                    val side = min(width, height).toFloat().coerceAtLeast(1f) * spatialDepth
                    val u = (event.x - (width - side) / 2f) / side
                    val v = (event.y - (height - side)) / side
                    brain.setAttentionTarget(u, v)
                    // The gaze follows the stroke without replacing the paw or tail action with stand.
                    if (!settings.reducedMotion && (pressedPart == PetPart.HEAD || pressedPart == PetPart.BODY))
                        pointerGaze.target(u, v)
                }
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                // Never let a second finger take over the original finger's anchor.
                val touched = press != null
                cancelContact()
                if (touched) onPetTouch?.invoke()
                return true
            }
            MotionEvent.ACTION_UP -> {
                val contact = press ?: return true
                press = null
                onPetTouch?.invoke()
                removeCallbacks(holdFeedback)
                contact.sample(event.rawX, event.rawY, event.eventTime)
                talk.moved(contact)
                pointerGaze.release()
                coat.release(event.eventTime / 1000.0)
                touchActive = false; authoredTravel.clear()
                if (hasRigAssets) wakeForContact()
                talk.finish(true)
                if (contact.dragging) onDrag?.invoke(Drag.DROP, contact.dx, contact.dy)
                else if (contact.isTap(event.eventTime)) {
                    if (secondTap) onInteractionMenu?.invoke()
                    else {
                        lastTap = event.eventTime
                        pendingPart = pressedPart
                        lastTapX = contact.x; lastTapY = contact.y
                        if (!settings.reducedMotion && pendingPart != PetPart.PAW) rigPlayer?.prepareTouch()
                        postDelayed(singleTap, ViewConfiguration.getDoubleTapTimeout().toLong())
                    }
                }
                secondTap = false; pressedPart = null
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }
    private fun surfacePoint(x: Float, y: Float): Pair<Float, Float> {
        val side = dest.width()
        val near = coat.nearMesh
        val far = coat.farMesh
        val crossing = coat.crossing
        if (drawnWithMesh && near != null && far != null && crossing != null) {
            val uv = pointerGaze.sourceAt(x, y, dest.left, dest.top, side, near)
            if (!PawMotion.behind(crossing.gap, (if (coat.facingRight) 1f - uv.first else uv.first) * 512f, uv.second * 512f)) return uv
            return pointerGaze.sourceAt(x, y, dest.left, dest.top, side, far)
        }
        return if (drawnWithMesh) pointerGaze.sourceAt(x, y, dest.left, dest.top, side)
            else ((x - dest.left) / side) to ((y - dest.top) / side)
    }

    internal fun hitsCoat(x: Float, y: Float): Boolean = partAt(x, y) != null

    internal fun followProp(x: Float, y: Float) {
        if (settings.reducedMotion || dest.isEmpty) return
        val right = rigPlayer?.manifest?.clips?.get(drawnFrame?.clipId)?.heading == ClipHeading.RIGHT
        pointerGaze.follow((x - dest.left) / dest.width() - if (right) .52f else 0f, (y - dest.top) / dest.height())
        wakeForContact()
    }

    internal fun biteProp(ball: Boolean) {
        if (settings.reducedMotion) return
        coat.bite(SystemClock.uptimeMillis() / 1000.0, ball)
        wakeForContact()
    }

    internal fun releaseProp() {
        coat.stopBite()
        pointerGaze.release()
        wakeForContact()
    }

    /** Project the current lip anchor through the same mesh as the visible artwork. */
    internal fun muzzle(out: PointF): Boolean {
        val frame = drawnFrame ?: return false
        val player = rigPlayer ?: return false
        val clip = player.manifest?.clips?.get(frame.clipId) ?: return false
        val head = player.regions?.bounds(clip.id, frame.frameIndex, PetPart.HEAD) ?: return false
        if (dest.isEmpty || frame.bitmap == null) return false
        val turning = clip.heading != clip.exitHeading
        val right = (clip.heading == ClipHeading.RIGHT) xor (turning && frame.frameIndex * 2 > clip.frames.size)
        val frontal = when (clip.id) {
            "wave" -> frame.frameIndex in 22..43
            "turn", "turn_to_left" -> frame.frameIndex in 20..36
            else -> false
        }
        val across = if (frontal) .44f else .16f
        val x = head.left + (head.right - head.left) * if (right) 1f - across else across
        val y = head.top + (head.bottom - head.top) * .64f
        if (drawnWithMesh) out.set(pointerGaze.screenAt(x, y, 0), pointerGaze.screenAt(x, y, 1))
        else out.set(dest.left + dest.width() * x / 512f, dest.top + dest.height() * y / 512f)
        return true
    }

    private fun partAt(x: Float, y: Float): PetPart? {
        if (!hasRigAssets) return PetPart.BODY
        val frame = drawnFrame ?: return null
        val pixels = frame.bitmap ?: return null
        if (!dest.contains(x, y)) return null
        val (u, v) = surfacePoint(x, y)
        if (u !in 0f..<1f || v !in 0f..<1f) return null
        val pixel = pixels.getPixel((u * pixels.width).toInt(), (v * pixels.height).toInt())
        if (Color.alpha(pixel) < 65) return null
        return rigPlayer?.regions?.onCoat(frame.clipId, frame.frameIndex, u, v)
    }

    private fun clickPart(part: PetPart): Boolean {
        super.performClick()
        lastTouchPart = part
        if (part == PetPart.PAW) countPawContact() else interact(part.tapIntent(settings.tapAction))
        return true
    }

    // The paw is already responding to the finger through CoatRig. Do not cut away
    // to a wave, standing pose or the user's generic body tap action on release.
    private fun countPawContact() {
        interactionAge = 0f
        growth.recordInteraction()
    }

    override fun performClick(): Boolean = clickPart(PetPart.BODY)
    /** Rendering counters, touch-region identifiers and the painted canvas position for device QA. */
    fun diagnosticSnapshot(): org.json.JSONObject {
        val cache = rigPlayer?.cacheStats()
        val origin = IntArray(2).also(::getLocationOnScreen)
        return org.json.JSONObject().apply {
            put("viewId", diagnosticId); put("scope", if (onDrag != null) "overlay" else "activity")
            put("renderMode", if (hasRigAssets) "authored_frames" else "legacy")
            put("running", running && isShown && power.isInteractive); put("visible", isShown)
            put("tickCount", tickCount); put("drawCount", drawCount)
            put("actualFrameChanges", if (hasRigAssets) actualFrameChanges else org.json.JSONObject.NULL)
            put("clipId", rigFrame?.clipId ?: org.json.JSONObject.NULL)
            put("lastTouchPart", lastTouchPart?.name ?: org.json.JSONObject.NULL)
            put("pawResponses", coat.pawResponses)
            put("lastPawX", coat.lastPawX.toDouble())
            put("touchDownCount", downCount)
            put("previousDownPart", previousDownPart?.name ?: org.json.JSONObject.NULL)
            put("lastDownPart", lastDownPart?.name ?: org.json.JSONObject.NULL)
            put("lastDownUsedEdge", lastDownUsedEdge)
            put("displayedFrameIndex", drawnFrame?.frameIndex ?: -1)
            put("displayedClip", drawnFrame?.clipId ?: org.json.JSONObject.NULL)
            put("canvasScreenLeft", (origin[0] + dest.left).toDouble())
            put("canvasScreenTop", (origin[1] + dest.top).toDouble())
            put("canvasLocalLeft", dest.left.toDouble())
            put("canvasLocalTop", dest.top.toDouble())
            put("canvasSide", dest.width().toDouble())
            put("spatialDepth", spatialDepth.toDouble())
            put("canonicalClipId", rigPlayer?.canonicalClipId ?: org.json.JSONObject.NULL)
            put("canTravel", canAuthoredTravel); put("travelHeading", if (canAuthoredTravel) rigPlayer?.travelHeading ?: 0 else 0)
            put("clipFps", if (hasRigAssets) rigPlayer?.requiredTickRate ?: 0 else 0)
            put("loading", rigFrame?.loading ?: false)
            put("travelBlocked", rigFrame?.travelBlocked ?: false)
            put("travelBlockedReason", rigFrame?.travelBlockedReason ?: org.json.JSONObject.NULL)
            put("cacheBytes", cache?.allocatedBytes ?: 0L); put("cacheEntries", cache?.cachedFrames ?: 0)
            put("decodedFrames", cache?.decodedFrames ?: 0L); put("reusedBuffers", cache?.reusedBuffers ?: 0L)
            put("pendingFrames", cache?.pendingFrames ?: 0); put("activeDecoder", cache?.activeDecoder ?: false)
            put("uptimeMs", SystemClock.uptimeMillis())
        }
    }
    companion object {
        private val MOVING_GESTURES = setOf("backstep", "chase", "jump", "land", "rebound", "slide_correct")
        private val STATIONARY_PROP_ACTIONS = setOf("play_ball", "treat")
        private var cachedAtlas = WeakReference<Bitmap>(null)
        private val attachedViews = mutableListOf<WeakReference<PetView>>()
        fun diagnosticSnapshots() = org.json.JSONArray().apply {
            attachedViews.mapNotNull { it.get() }.forEach { put(it.diagnosticSnapshot()) }
        }
    }
}
