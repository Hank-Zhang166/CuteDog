package com.cutedog.app.pet

import android.animation.ObjectAnimator
import android.animation.StateListAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import com.cutedog.app.R
import com.cutedog.app.voice.OverlayVoiceController
import kotlin.math.roundToInt

internal class PetMenuView(
    context: Context,
    name: String,
    onAction: (String) -> Unit,
    voiceReady: () -> Boolean,
    desktop: com.cutedog.app.voice.DesktopCommands? = null,
) : ScrollView(context) {
    internal var onContact: ((Boolean) -> Unit)? = null
    internal val voiceActive get() = holding || stop.visibility == View.VISIBLE

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> onContact?.invoke(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onContact?.invoke(false)
        }
        return super.dispatchTouchEvent(ev)
    }

    private val panel = LinearLayout(context)
    private val header = LinearLayout(context)
    private val heading = TextView(context)
    private val autoPeek = android.widget.Switch(context)
    private val mic = Button(context)
    private val status = TextView(context)
    private val stop = Button(context)
    private val actions = mutableListOf<Button>()
    private var holding = false
    private val pulse = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 720L
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { mic.invalidate() }
    }
    private val voice = OverlayVoiceController(context, onStatus = { status.text = it },
        voiceReady = voiceReady, desktop = desktop?.let { commands ->
            object : com.cutedog.app.voice.DesktopCommands by commands {
                // The menu already shows the result. Closing it here would cancel playback.
                override fun showAnswer(result: com.cutedog.app.life.LocalAnswer) = Unit
            }
        }, onTurnEnd = {
            holding = false
            resetMic()
            stop.visibility = View.GONE
        })

    init {
        isClickable = true
        clipToOutline = true
        panel.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(12))
        }
        header.gravity = Gravity.CENTER_VERTICAL
        header.addView(heading.apply {
            text = "和${name}互动"
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_notification, 0, 0, 0)
            compoundDrawablePadding = dp(7)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(3), dp(2), dp(3), dp(2))
            ViewCompat.setAccessibilityHeading(this, true)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val prefs = PetSettings(context)
        header.addView(autoPeek.apply {
            text = "10 秒贴边"
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            switchPadding = dp(6)
            textSize = 13f
            contentDescription = "无操作 10 秒后自动贴边"
            isChecked = prefs.autoPeek
            setOnCheckedChangeListener { _, enabled -> prefs.autoPeek = enabled }
        }, LinearLayout.LayoutParams(-2, -2))
        panel.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        mic.apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_pet_microphone, 0, 0, 0)
            setTypeface(typeface, Typeface.BOLD)
            setOnClickListener { if (holding) releaseMic(true) else pressMic() }
            setOnTouchListener { view, event ->
                val inside = event.x in 0f..<view.width.toFloat() && event.y in 0f..<view.height.toFloat()
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.parent.requestDisallowInterceptTouchEvent(true)
                        pressMic()
                    }
                    MotionEvent.ACTION_MOVE -> if (!inside) releaseMic(false)
                    MotionEvent.ACTION_UP -> {
                        view.parent.requestDisallowInterceptTouchEvent(false)
                        releaseMic(inside)
                    }
                    MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                        view.parent.requestDisallowInterceptTouchEvent(false)
                        releaseMic(false)
                    }
                }
                true
            }
        }
        resetMic()
        panel.addView(mic)
        status.apply {
            text = "松手发送，滑出取消"
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(5), dp(4), dp(5))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
        }
        panel.addView(status)
        stop.apply {
            text = "停止播放"
            visibility = View.GONE
            setOnClickListener { stopVoice(); status.text = "已停止语音。" }
        }
        panel.addView(stop)
        for (pair in PetInteractionMenu.actions.chunked(2)) {
            val row = LinearLayout(context)
            for (action in pair) {
                row.addView(Button(context).apply {
                    text = action.label
                    actions.add(this)
                    setOnClickListener { onAction(action.intent) }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(2), dp(3), dp(2)) })
            }
            if (pair.size == 1) row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            panel.addView(row)
        }
        addView(panel)
        applyTheme(resources.configuration)
    }

    fun stopVoice() {
        holding = false
        resetMic()
        stop.visibility = View.GONE
        voice.cancel()
    }

    override fun onDetachedFromWindow() {
        pulse.cancel()
        voice.close()
        super.onDetachedFromWindow()
    }

    private fun pressMic() {
        if (holding) return
        stop.visibility = View.GONE
        holding = voice.start()
        if (holding) {
            mic.isPressed = true
            if (ValueAnimator.areAnimatorsEnabled()) pulse.start()
            mic.text = "松手发送"
            mic.contentDescription = "结束并发送录音"
        }
    }

    private fun releaseMic(submit: Boolean) {
        if (!holding) return
        holding = false
        resetMic()
        if (submit) {
            stop.visibility = View.VISIBLE
            voice.submit()
        } else {
            voice.cancel()
            status.text = "已取消录音。"
        }
    }

    private fun resetMic() {
        pulse.cancel()
        mic.isPressed = false
        mic.text = "按住说话"
        mic.contentDescription = "麦克风，按住说话，松手发送，滑出取消"
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyTheme(newConfig)
    }

    private fun applyTheme(config: Configuration) {
        val colors = PetWindowColors.forConfig(config)
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
            colors.surface.first(), colors.surface.last(),
            ColorUtils.blendARGB(colors.surface.last(), colors.caramel, .09f)
        )).apply {
            cornerRadius = dp(22).toFloat()
            setStroke(dp(1), colors.highlight)
        }
        heading.setTextColor(colors.ink)
        heading.compoundDrawableTintList = ColorStateList.valueOf(colors.caramel)
        status.setTextColor(colors.muted)
        autoPeek.setTextColor(colors.ink)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        autoPeek.thumbTintList = ColorStateList(states, intArrayOf(colors.accent, colors.muted))
        autoPeek.trackTintList = ColorStateList(states, intArrayOf(
            ColorUtils.setAlphaComponent(colors.caramel, 150), ColorUtils.setAlphaComponent(colors.muted, 46)))

        styleAction(mic, colors, primary = true)
        styleAction(stop, colors)
        actions.forEachIndexed { index, button ->
            styleAction(button, colors, action = PetInteractionMenu.actions[index].intent)
        }
    }

    private fun styleAction(
        button: Button, colors: PetWindowColors, primary: Boolean = false, action: String? = null,
    ) {
        val density = resources.displayMetrics.density
        val glyph = action?.let(::menuGlyph)
        val palette = colors
        // Artwork stays in the button background. It cannot resize a row, intercept input or
        // introduce a second accessibility target. Larger fonts and narrow side panels take priority.
        val shape = object : GradientDrawable(
            if (primary) GradientDrawable.Orientation.TL_BR else GradientDrawable.Orientation.TOP_BOTTOM,
            if (primary) colors.primary else colors.action
        ) {
            private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            private var glaze: Shader? = null

            override fun onBoundsChange(bounds: Rect) {
                super.onBoundsChange(bounds)
                if (!bounds.isEmpty) glaze = LinearGradient(0f, 0f, 0f, bounds.height().toFloat(),
                    intArrayOf(if (primary) 0x55FFFFFF else palette.highlight, Color.TRANSPARENT, palette.rim),
                    null, Shader.TileMode.CLAMP)
            }

            override fun draw(canvas: Canvas) {
                super.draw(canvas)
                val width = bounds.width() / density
                val height = bounds.height() / density
                val save = canvas.save()
                canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
                pen.style = Paint.Style.STROKE
                pen.strokeWidth = density
                pen.shader = glaze
                val edge = 1.4f * density
                val radius = cornerRadius - edge
                canvas.drawRoundRect(edge, edge, bounds.width() - edge, bounds.height() - edge, radius, radius, pen)
                pen.shader = null
                canvas.scale(density, density)
                val labelSpace = (width - button.paint.measureText(button.text.toString()) / density) / 2f
                if (button.lineCount == 1 && labelSpace >= 31f) {
                    if (primary) {
                        if (labelSpace >= 44f && holding) {
                            val x = if (button.layoutDirection == View.LAYOUT_DIRECTION_RTL) 23f else width - 23f
                            pen.style = Paint.Style.FILL
                            pen.color = ColorUtils.setAlphaComponent(palette.onPrimary, 54)
                            canvas.drawCircle(x, height / 2, 7f + pulse.animatedFraction * 4f, pen)
                            pen.color = palette.onPrimary
                            canvas.drawCircle(x, height / 2, 4f, pen)
                        }
                    } else {
                        val start = if (button.layoutDirection == View.LAYOUT_DIRECTION_RTL) width - 18f else 18f
                        canvas.translate(start, height / 2)
                        pen.style = Paint.Style.FILL
                        pen.color = ColorUtils.setAlphaComponent(palette.caramel, if (button.isPressed) 72 else 28)
                        canvas.drawCircle(0f, 0f, 11f, pen)
                        pen.color = palette.accent
                        if (glyph == null) {
                            canvas.drawRoundRect(-4f, -4f, 4f, 4f, 1.5f, 1.5f, pen)
                        } else {
                            val scale = if (button.isPressed) .63f else .74f
                            canvas.scale(scale, scale)
                            canvas.translate(-12f, -12f)
                            pen.style = Paint.Style.STROKE
                            pen.strokeWidth = 2f
                            canvas.drawPath(glyph, pen)
                        }
                    }
                }
                canvas.restoreToCount(save)
            }
        }.apply {
            cornerRadius = dp(if (primary) 17 else 15).toFloat()
            setStroke(dp(1), if (primary) palette.rim else palette.highlight)
        }
        val ripple = if (primary) colors.primaryRipple else colors.ripple
        button.backgroundTintList = null
        button.background = RippleDrawable(ColorStateList.valueOf(ripple), shape, null)
        button.setTextColor(if (primary) colors.onPrimary else colors.ink)
        button.textSize = if (primary) 16f else 15f
        button.minHeight = dp(48)
        button.isAllCaps = false
        button.setPadding(dp(10), dp(4), dp(10), dp(4))
        button.elevation = density * (if (primary) 3f else 1.7f)
        button.stateListAnimator = StateListAnimator().apply {
            addState(intArrayOf(android.R.attr.state_pressed),
                ObjectAnimator.ofFloat(button, View.TRANSLATION_Z, -density).setDuration(75L))
            addState(intArrayOf(), ObjectAnimator.ofFloat(button, View.TRANSLATION_Z, 0f).setDuration(170L))
        }
        if (primary) button.compoundDrawableTintList = ColorStateList.valueOf(colors.onPrimary)
        if (Build.VERSION.SDK_INT >= 28) {
            button.outlineAmbientShadowColor = colors.buttonShadow
            button.outlineSpotShadowColor = colors.buttonShadow
        }
    }

    private fun dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()

    fun place(viewport: Rect, dog: Rect): Rect? {
        val margin = dp(8)
        val safe = Rect(viewport).apply { inset(margin, margin) }
        // The body window rises by up to 80/512 of its side. Keep the
        // catch, ear tips and raised forepaws clear of the panel as well.
        val jumpSpace = (dog.height() * .16f).toInt()
        val areas = listOf(
            Gravity.TOP to Rect(safe.left, safe.top, safe.right, minOf(safe.bottom, dog.top - margin - jumpSpace)),
            Gravity.BOTTOM to Rect(safe.left, maxOf(safe.top, dog.bottom + margin), safe.right, safe.bottom),
            Gravity.LEFT to Rect(safe.left, safe.top, minOf(safe.right, dog.left - margin), safe.bottom),
            Gravity.RIGHT to Rect(maxOf(safe.left, dog.right + margin), safe.top, safe.right, safe.bottom),
        )
        val widthLimit = dp(284)
        val heightLimit = dp(424)
        val (side, area) = areas.filter { (_, r) -> r.width() >= dp(144) && r.height() >= dp(108) }
            .maxByOrNull { (_, r) ->
                minOf(r.width(), widthLimit).toLong() * minOf(r.height(), heightLimit)
            } ?: return null
        val width = minOf(area.width(), widthLimit)
        val height = minOf(area.height(), heightLimit)
        // If the dog leaves less space above it, share a row between voice and the idle switch.
        // Keep 48 dp touch targets and a scrolling fallback for large type and narrow screens.
        val compact = height < dp(414) && width >= dp(244)
        if (compact != (mic.parent === header)) {
            if (compact) {
                panel.removeView(mic)
                heading.visibility = View.GONE
                header.addView(mic, 0, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
            } else {
                header.removeView(mic)
                heading.visibility = View.VISIBLE
                panel.addView(mic, 1, LinearLayout.LayoutParams(-1, -2))
            }
            (header.layoutParams as LinearLayout.LayoutParams).bottomMargin = if (compact) 0 else dp(6)
            val gap = dp(if (compact) 1 else 2)
            actions.forEach { button ->
                (button.layoutParams as LinearLayout.LayoutParams).setMargins(dp(3), gap, dp(3), gap)
            }
            val inset = dp(if (compact) 1 else 5)
            status.setPadding(dp(4), inset, dp(4), inset)
            panel.setPadding(dp(12), dp(if (compact) 4 else 8), dp(12), dp(if (compact) 4 else 12))
        }
        val left = when (side) {
            Gravity.LEFT -> area.right - width
            Gravity.RIGHT -> area.left
            else -> (dog.centerX() - width / 2).coerceIn(area.left, area.right - width)
        }
        val top = when (side) {
            Gravity.TOP -> area.bottom - height
            Gravity.BOTTOM -> area.top
            else -> (dog.centerY() - height / 2).coerceIn(area.top, area.bottom - height)
        }
        return Rect(left, top, left + width, top + height)
    }
}

/** Small single-stroke illustrations on a 24-unit grid. Paths are built once per theme. */
private fun menuGlyph(action: String) = Path().apply {
    fun ring(x: Int, y: Int, r: Float) = addCircle(x.toFloat(), y.toFloat(), r, Path.Direction.CW)
    fun line(x: Int, y: Int, endX: Int, endY: Int) {
        moveTo(x.toFloat(), y.toFloat())
        lineTo(endX.toFloat(), endY.toFloat())
    }
    fun heart() {
        moveTo(12f, 20f)
        cubicTo(10f, 18f, 3f, 14f, 3f, 9f)
        cubicTo(3f, 4f, 9f, 2f, 12f, 7f)
        cubicTo(15f, 2f, 21f, 4f, 21f, 9f)
        cubicTo(21f, 14f, 14f, 18f, 12f, 20f)
    }
    fun paw() {
        addOval(6f, 11f, 18f, 21f, Path.Direction.CW)
        ring(4, 10, 1.6f)
        ring(9, 5, 1.6f)
        ring(15, 5, 1.6f)
        ring(20, 10, 1.6f)
    }
    when (action) {
        "ball" -> {
            ring(12, 12, 9f)
            moveTo(8f, 4f); quadTo(18f, 7f, 20f, 16f)
            moveTo(4f, 8f); quadTo(6f, 17f, 16f, 20f)
        }
        "treat" -> {
            line(3, 11, 21, 11)
            cubicTo(20f, 23f, 4f, 23f, 3f, 11f)
            moveTo(5f, 10f); quadTo(6f, 6f, 9f, 7f)
            quadTo(12f, 1f, 15f, 7f); quadTo(19f, 6f, 19f, 10f)
        }
        "pet" -> paw()
        "call" -> {
            line(3, 9, 8, 9); lineTo(16f, 4f); lineTo(16f, 20f)
            lineTo(8f, 15f); lineTo(3f, 15f); close()
            moveTo(20f, 9f); quadTo(23f, 12f, 20f, 15f)
        }
        "sleep" -> {
            moveTo(11f, 3f); cubicTo(0f, 4f, 1f, 21f, 13f, 21f)
            quadTo(19f, 21f, 21f, 14f); cubicTo(14f, 18f, 8f, 10f, 11f, 3f)
            line(18, 4, 18, 9); line(15, 7, 21, 7)
        }
        "cuddle" -> heart()
        "wave" -> {
            moveTo(3f, 9f); quadTo(5f, 5f, 8f, 4f)
            moveTo(16f, 20f); quadTo(20f, 18f, 21f, 14f)
            moveTo(5f, 13f); cubicTo(8f, 21f, 18f, 19f, 17f, 10f)
            lineTo(16f, 5f); line(12, 5, 13, 10); line(9, 8, 10, 12)
        }
        "jump" -> {
            line(5, 11, 12, 4); lineTo(19f, 11f); line(12, 5, 12, 16)
            moveTo(5f, 19f); quadTo(12f, 22f, 19f, 19f)
        }
        "touch_tail" -> {
            moveTo(3f, 17f); cubicTo(11f, 17f, 4f, 4f, 14f, 4f)
            cubicTo(23f, 4f, 22f, 16f, 15f, 15f)
            cubicTo(11f, 14f, 14f, 9f, 16f, 11f)
            moveTo(4f, 21f); quadTo(12f, 22f, 16f, 18f)
        }
        "belly_up" -> {
            moveTo(4f, 8f); cubicTo(6f, 0f, 22f, 4f, 21f, 13f)
            cubicTo(21f, 23f, 4f, 24f, 3f, 13f)
            line(1, 17, 3, 13); lineTo(7f, 15f)
            ring(12, 12, 3f)
        }
        else -> paw()
    }
}
