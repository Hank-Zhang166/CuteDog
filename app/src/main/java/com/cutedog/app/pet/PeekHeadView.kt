package com.cutedog.app.pet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.View
import android.os.SystemClock
import kotlin.math.min

/** The front-facing midpoint of the existing turn clip. The window itself ends at the ruff. */
internal class PeekHeadView(context: Context, private val head: Bitmap, val rim: Rim, name: String,
                            private val drawingSize: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val prefs = PetSettings(context)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var touch: PetPress? = null
    val talk = HoldToTalk(this)
    var drag: ((PetPress.Drag, Float, Float) -> Unit)? = null
    private val emerged = SystemClock.uptimeMillis()

    init {
        contentDescription = "${name}探头，点一下跳出来，按住移动或说话"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        isFocusable = true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelPress()
                val down = PetPress(event.rawX, event.rawY, event.eventTime, PetPress.DRAG_MS, slop, false, !prefs.locked)
                touch = down
                invalidate()
                drag?.invoke(PetPress.Drag.PRESS, 0f, 0f)
                talk.arm(down)
                requestUnbufferedDispatch(event)
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val down = touch ?: return true
                down.sample(event.rawX, event.rawY, event.eventTime)
                talk.moved(down)
                val up = event.actionMasked == MotionEvent.ACTION_UP
                if (up) {
                    touch = null
                    invalidate()
                    talk.finish(true)
                }
                if (down.dragging) {
                    drag?.invoke(if (up) PetPress.Drag.DROP else PetPress.Drag.MOVE, down.dx, down.dy)
                } else if (up && down.isTap(event.eventTime)) performClick()
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> cancelPress()
        }
        return true
    }

    private fun cancelPress() {
        val old = touch
        touch = null
        talk.finish(false)
        if (old != null) invalidate()
        if (old?.dragging == true) drag?.invoke(PetPress.Drag.CANCEL, 0f, 0f)
    }

    override fun onDetachedFromWindow() {
        cancelPress()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val side = min(drawingSize, min(width, height)).toFloat()
        val scale = side / 211f
        canvas.save()
        // Extra touch padding belongs on the inside, not between fur and edge.
        val left = (width - side) * (1 + rim.x) / 2
        val top = (height - side) * (1 + rim.y) / 2
        canvas.clipRect(left, top, left + side, top + side)
        canvas.translate(left + (side - width) * .5f, top + (side - height) * .5f)
        canvas.translate(width * .5f + rim.x * side * .06f, height * .5f + rim.y * side * .06f)
        // A tiny inquisitive lean around the resting neck, never a size pulse.
        val rest = !prefs.reducedMotion && !prefs.lowPower && touch == null
        val t = (SystemClock.uptimeMillis() - emerged) / 1000f
        val tilt = if (rest) 1.25f * kotlin.math.sin(t * 2f) + .8f * kotlin.math.sin(t * .73f) else 0f
        canvas.rotate(rim.tilt + tilt)
        if (rest) postInvalidateDelayed(80L)
        canvas.scale(scale * 512 / head.width, scale * 512 / head.height)
        // Face centre in the 512px artwork, with room above both ears.
        canvas.drawBitmap(head, -262f, -161f, paint)
        canvas.restore()
    }
}
