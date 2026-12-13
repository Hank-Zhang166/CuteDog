package com.cutedog.app.pet

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Rect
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
import androidx.core.view.ViewCompat
import com.cutedog.app.R
import com.cutedog.app.voice.OverlayVoiceController
import kotlin.math.roundToInt

internal class PetMenuView(
    context: Context,
    name: String,
    onAction: (String) -> Unit,
    voiceReady: () -> Boolean,
) : ScrollView(context) {
    private val heading = TextView(context)
    private val mic = Button(context)
    private val status = TextView(context)
    private val stop = Button(context)
    private val actions = mutableListOf<Button>()
    private var holding = false
    private val voice = OverlayVoiceController(context, onStatus = { status.text = it },
        voiceReady = voiceReady, onTurnEnd = {
            holding = false
            resetMic()
            stop.visibility = View.GONE
        })

    init {
        isClickable = true
        clipToOutline = true
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(12))
        }
        panel.addView(heading.apply {
            text = "和${name}互动"
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_notification, 0, 0, 0)
            compoundDrawablePadding = dp(7)
            setPadding(dp(3), dp(2), dp(3), dp(8))
            ViewCompat.setAccessibilityHeading(this, true)
        })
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
        voice.close()
        super.onDetachedFromWindow()
    }

    private fun pressMic() {
        if (holding) return
        stop.visibility = View.GONE
        holding = voice.start()
        if (holding) {
            mic.isPressed = true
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
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors.surface).apply {
            cornerRadius = dp(22).toFloat()
            setStroke(dp(1), colors.highlight)
        }
        heading.setTextColor(colors.ink)
        heading.compoundDrawableTintList = ColorStateList.valueOf(colors.caramel)
        status.setTextColor(colors.muted)
        styleAction(mic, colors, primary = true)
        styleAction(stop, colors)
        actions.forEach { styleAction(it, colors) }
    }

    private fun styleAction(button: Button, colors: PetWindowColors, primary: Boolean = false) {
        val shape = GradientDrawable(
            if (primary) GradientDrawable.Orientation.TL_BR else GradientDrawable.Orientation.TOP_BOTTOM,
            if (primary) colors.primary else colors.action
        ).apply {
            cornerRadius = dp(if (primary) 17 else 15).toFloat()
            setStroke(dp(1), if (primary) colors.rim else colors.highlight)
        }
        val ripple = if (primary) colors.primaryRipple else colors.ripple
        button.backgroundTintList = null
        button.background = RippleDrawable(ColorStateList.valueOf(ripple), shape, null)
        button.setTextColor(if (primary) colors.onPrimary else colors.ink)
        button.textSize = if (primary) 16f else 15f
        button.minHeight = dp(48)
        button.isAllCaps = false
        button.setPadding(dp(10), dp(4), dp(10), dp(4))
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
        val areas = listOf(
            Gravity.TOP to Rect(safe.left, safe.top, safe.right, minOf(safe.bottom, dog.top - margin)),
            Gravity.BOTTOM to Rect(safe.left, maxOf(safe.top, dog.bottom + margin), safe.right, safe.bottom),
            Gravity.LEFT to Rect(safe.left, safe.top, minOf(safe.right, dog.left - margin), safe.bottom),
            Gravity.RIGHT to Rect(maxOf(safe.left, dog.right + margin), safe.top, safe.right, safe.bottom),
        )
        val widthLimit = dp(284)
        val heightLimit = dp(332)
        val (side, area) = areas.filter { (_, r) -> r.width() >= dp(144) && r.height() >= dp(108) }
            .maxByOrNull { (_, r) ->
                minOf(r.width(), widthLimit).toLong() * minOf(r.height(), heightLimit)
            } ?: return null
        val width = minOf(area.width(), widthLimit)
        val height = minOf(area.height(), heightLimit)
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
