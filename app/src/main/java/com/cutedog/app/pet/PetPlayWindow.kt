package com.cutedog.app.pet

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import com.cutedog.app.pet.PetPlayRound.Phase
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A small, transparent play area on the dog's side of the menu. No activity or backdrop. */
internal class PetPlayWindow(
    private val context: Context,
    private val wm: WindowManager,
    private val pet: PetView,
    private val onOutside: () -> Unit,
) {
    private var surface: PlaySurface? = null

    fun show(action: String, viewport: Rect, panel: View) {
        close()
        if (!pet.isShown || !panel.isShown) return
        val dog = screenBounds(pet)
        val menu = screenBounds(panel)
        val d = context.resources.displayMetrics.density
        val area = Rect(dog).apply {
            inset(-(155 * d).roundToInt(), -(108 * d).roundToInt())
            if (!intersect(viewport)) return
            when {
                menu.bottom <= dog.top -> top = max(top, menu.bottom)
                menu.top >= dog.bottom -> bottom = min(bottom, menu.top)
                menu.right <= dog.left -> left = max(left, menu.right)
                menu.left >= dog.right -> right = min(right, menu.left)
                // A previous jump may still be landing. Keep buttons operable.
                menu.centerY() < dog.centerY() -> top = max(top, menu.bottom)
                else -> bottom = min(bottom, menu.top)
            }
        }
        if (area.width() < 48f * d || area.height() < 48f * d) return
        val window = WindowManager.LayoutParams(
            area.width(), area.height(), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            setTitle("CuteDog play item")
            gravity = Gravity.TOP or Gravity.LEFT
            x = area.left
            y = area.top
            if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
        }
        dog.offset(-area.left, -area.top)
        val view = PlaySurface(context, pet, action == "ball", area, dog, onOutside)
        try {
            wm.addView(view, window)
            surface = view
        } catch (_: WindowManager.BadTokenException) {
            close()
        } catch (_: WindowManager.InvalidDisplayException) {
            close()
        } catch (_: SecurityException) {
            close()
        }
    }

    fun close() {
        val view = surface ?: return
        surface = null
        view.reset()
        runCatching { wm.removeViewImmediate(view) }
    }

    private fun screenBounds(view: View): Rect {
        val xy = IntArray(2).also(view::getLocationOnScreen)
        return Rect(xy[0], xy[1], xy[0] + view.width, xy[1] + view.height)
    }
}

private class PlaySurface(
    context: Context,
    private val dog: PetView,
    private val ball: Boolean,
    private val area: Rect,
    initialDog: Rect,
    private val onOutside: () -> Unit,
) : FrameLayout(context) {
    private val d = resources.displayMetrics.density
    private val prefs = PetSettings(context)
    private val colors = PetWindowColors.forConfig(resources.configuration)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = colors.ink
        textSize = 12f * d
        typeface = Typeface.DEFAULT_BOLD
    }
    private val prop = ToyPainter(ball)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val lip = PointF()
    private val dogPosition = IntArray(2)
    private var petLeft = initialDog.left.toFloat()
    private var petTop = initialDog.top.toFloat()
    private val home: PointF
    private val button = View(context)
    private val round: PetPlayRound
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var offsetX = 0f
    private var offsetY = 0f
    private var moved = false
    private var lastFrame = 0L
    private var following = false

    init {
        setWillNotDraw(false)
        val facingRight = dog.muzzle(lip) && lip.x > dog.width / 2f
        home = dock(initialDog, facingRight)
        round = PetPlayRound(ball, d, area.width().toFloat(), area.height().toFloat(),
            home.x, home.y, petTop, initialDog.bottom.toFloat(), prefs.reducedMotion,
            hitsCoat = { x, y -> dog.hitsCoat(x - petLeft, y - petTop) },
            onCatch = { reaction ->
                if (prefs.haptics) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                dog.releaseProp()
                following = false
                dog.interact(reaction)
                dog.biteProp(ball)
            })
        // A real 48 dp target at the toy, also actionable with a screen reader.
        val side = (48 * d).roundToInt()
        button.contentDescription = if (ball) "抛给小狗" else "喂给小狗"
        button.setOnClickListener {
            if (round.phase == Phase.READY || round.phase == Phase.HELD) {
                updateAim()
                round.grab()
                round.release(true, 0f, 0f)
                animateRound()
            }
        }
        addView(button, LayoutParams(side, side, Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = (home.x - side / 2f).roundToInt()
            topMargin = (home.y - side / 2f).roundToInt()
        })
    }

    /** Prefer the muzzle side. If that edge is flush, offer the handle above or below. */
    private fun dock(box: Rect, right: Boolean): PointF {
        val w = area.width().toFloat()
        val h = area.height().toFloat()
        val margin = min(40f * d, w / 2f)
        val low = min(26f * d, h / 2f)
        val high = max(low, h - 48f * d)
        val side = if (right) 1f else -1f
        val forward = if (right) box.right.toFloat() else box.left.toFloat()
        val room = if (right) w - forward else forward
        val closeX = forward + side * 57f * d
        val point = when {
            room >= 70f * d -> PointF(closeX, box.exactCenterY())
            h - box.bottom >= 69f * d -> PointF(forward, box.bottom + 30f * d)
            box.top >= 69f * d -> PointF(forward, box.top - 49f * d)
            else -> PointF(box.exactCenterX() - side * (box.width() / 2f + 55f * d), box.bottom - 50f * d)
        }
        return PointF(point.x.coerceIn(margin, w - margin), point.y.coerceIn(low, high))
    }

    private fun updateAim() {
        dog.getLocationOnScreen(dogPosition)
        petLeft = (dogPosition[0] - area.left).toFloat()
        petTop = (dogPosition[1] - area.top).toFloat()
        if (!dog.muzzle(lip)) lip.set(dog.width * .21f, dog.height * .4f)
        round.aim(petLeft + lip.x, petTop + lip.y, lip.x > dog.width * .5f)
    }

    private fun animateRound() {
        lastFrame = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    fun reset() {
        tracker?.recycle()
        tracker = null
        round.cancel()
        dog.releaseProp()
        following = false
        invalidate()
    }

    override fun onDetachedFromWindow() {
        reset()
        super.onDetachedFromWindow()
    }

    override fun onInterceptTouchEvent(event: MotionEvent) = true

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val onItem = hypot(event.x - round.x, event.y - round.y) < 27f * d
                val onHint = round.phase == Phase.READY &&
                    abs(event.x - home.x) <= 40f * d && abs(event.y - home.y - 34f * d) <= 13f * d
                if (!onItem && !onHint) {
                    onOutside()
                    return true
                }
                if (round.biting) return true
                tracker?.recycle()
                tracker = VelocityTracker.obtain().also { it.addMovement(event) }
                downX = event.x
                downY = event.y
                offsetX = round.x - event.x
                offsetY = round.y - event.y
                moved = false
                round.grab()
                updateAim()
                animateRound()
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val speed = tracker ?: return true
                speed.addMovement(event)
                moved = moved || hypot(event.x - downX, event.y - downY) > slop
                updateAim()
                if (moved) round.drag(event.x + offsetX, event.y + offsetY)
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    speed.computeCurrentVelocity(1000)
                    val vx = speed.xVelocity
                    val vy = speed.yVelocity
                    speed.recycle()
                    tracker = null
                    when {
                        event.x !in 0f..width.toFloat() || event.y !in 0f..height.toFloat() -> reset()
                        !moved -> button.performClick()
                        else -> round.release(false, vx, vy)
                    }
                }
                animateRound()
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> reset()
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (round.phase != Phase.READY) {
            updateAim()
            round.advance((now - lastFrame) / 1000f)
        }
        lastFrame = now
        val ready = round.phase == Phase.READY
        button.isEnabled = ready || round.phase == Phase.HELD
        if (ready) {
            if (following) dog.releaseProp()
            following = false
            drawDock(canvas)
        } else {
            if (!round.biting) {
                dog.followProp(round.x - petLeft, round.y - petTop)
                following = true
            }
            if (round.phase == Phase.HELD) {
                val x = petLeft + lip.x
                val y = petTop + lip.y
                paint.color = if (round.nearMouth) 0xff76a57a.toInt() else 0xb3fff4df.toInt()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.8f * d
                canvas.drawCircle(x, y, (if (round.nearMouth) 17 else 20) * d, paint)
                paint.style = Paint.Style.FILL
            }
            if (round.biting && !ball && !prefs.reducedMotion) drawCrumbs(canvas)
            if (round.inMotion || round.phase == Phase.HELD) postInvalidateOnAnimation()
        }
        prop.draw(canvas, round.x, round.y, round.radius * round.scale, round.angle)
    }

    private fun drawDock(canvas: Canvas) {
        paint.color = colors.bubbleShadow
        canvas.drawCircle(home.x, home.y + d * 2f, d * 23f, paint)
        paint.color = colors.surface.first()
        canvas.drawCircle(home.x, home.y, d * 22f, paint)
        paint.color = colors.rim
        paint.strokeWidth = d
        paint.style = Paint.Style.STROKE
        canvas.drawCircle(home.x, home.y, d * 21.5f, paint)
        paint.style = Paint.Style.FILL
        val y = min(height - 12f * d, home.y + d * 35f)
        paint.color = colors.surface.last()
        val r = 11f * d
        canvas.drawRoundRect(home.x - 38f*d, y - r, home.x + 38f*d, y + r, r, r, paint)
        canvas.drawText(if (ball) "轻点或抛球" else "轻点或拖喂", home.x, y - (label.ascent()+label.descent()) / 2f, label)
    }

    private fun drawCrumbs(canvas: Canvas) {
        for (i in 0..5) {
            val t = (round.biteTime - i * .065f) / .32f
            if (t !in 0f..1f) continue
            val sign = if (i % 2 == 0) -1f else 1f
            paint.color = if (i % 3 == 1) 0xffaa6431.toInt() else 0xffe6ad69.toInt()
            paint.alpha = (255 * (1f - t * t)).roundToInt()
            canvas.drawCircle(round.x + d * sign * (5 + i * 2) * t, round.y + d * (32 * t * t - 7 * t),
                d * (if (i % 3 == 1) 1.4f else 2.2f), paint)
        }
    }
}

/** Lightweight, resolution-independent versions of the red paw ball and bone biscuit. */
private class ToyPainter(private val ball: Boolean) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = if (ball)
        RadialGradient(-.46f, -.56f, 1.65f, intArrayOf(0xffffa283.toInt(), 0xffed5145.toInt(),
            0xffa62220.toInt()), null, Shader.TileMode.CLAMP)
        else RadialGradient(-.32f, -.5f, 1.5f, 0xffffd892.toInt(), 0xffbd722c.toInt(), Shader.TileMode.CLAMP)
    private val outline = Path().apply {
        if (ball) {
            moveTo(-.97f, .17f)
            cubicTo(-.35f, -.05f, -.47f, -.71f, .32f, -.92f)
            moveTo(-.31f, .92f)
            cubicTo(.4f, .65f, .37f, .22f, .95f, .14f)
        } else {
            addRoundRect(-1.05f, -.39f, 1.05f, .39f, .28f, .28f, Path.Direction.CW)
            for (x in listOf(-.98f, .98f)) {
                addCircle(x, -.30f, .38f, Path.Direction.CW)
                addCircle(x, .30f, .38f, Path.Direction.CW)
            }
        }
    }

    fun draw(canvas: Canvas, x: Float, y: Float, radius: Float, angle: Float) {
        if (radius < .2f) return
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angle)
        canvas.scale(radius, radius)
        paint.color = 0x4c533426
        canvas.translate(0f, .09f)
        if (ball) canvas.drawCircle(0f, 0f, 1f, paint) else canvas.drawPath(outline, paint)
        canvas.translate(0f, -.09f)
        paint.color = 0xffffffff.toInt()
        paint.shader = fill
        if (ball) canvas.drawCircle(0f, 0f, 1f, paint) else canvas.drawPath(outline, paint)
        paint.shader = null
        if (ball) {
            paint.strokeWidth = .074f
            paint.style = Paint.Style.STROKE
            paint.color = 0xffbe3529.toInt()
            canvas.drawPath(outline, paint)
            canvas.translate(0f, -.06f)
            paint.color = 0xb6ffd4aa.toInt()
            canvas.drawPath(outline, paint)
            paint.style = Paint.Style.FILL
            canvas.rotate(28f)
            canvas.translate(.04f, .09f)
            paint.color = 0xb6982324.toInt()
            canvas.drawOval(-.21f, 0f, .21f, .24f, paint)
            canvas.drawCircle(-.22f, -.1f, .083f, paint)
            canvas.drawCircle(0f, -.21f, .094f, paint)
            canvas.drawCircle(.22f, -.1f, .083f, paint)
        } else {
            paint.color = 0xa08d491b.toInt()
            for (i in -2..2) {
                canvas.drawCircle(i * .39f, if (i % 2 == 0) -.11f else .11f, .07f, paint)
            }
        }
        canvas.restore()
    }
}
