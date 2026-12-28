package com.cutedog.app.pet

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.cutedog.app.R
import com.cutedog.app.life.*
import kotlin.math.roundToInt

/** A single, bounded service window. It cannot open the IME or replace the foreground activity. */
@SuppressLint("ViewConstructor", "SetTextI18n")
internal class ReviewPanel(
    context: Context,
    private val onHold: (HoldToTalk.Action) -> Boolean,
    private val onConfirm: () -> Unit,
    private val onCancel: () -> Unit,
    private val onOutside: (Int, Int) -> Unit,
    private val onRemove: (Int) -> Unit,
    private val onUndo: () -> Unit,
    private val onContact: () -> Unit,
    private val onDetails: () -> Unit
) : LinearLayout(context) {
    private val palette = PetWindowColors.forConfig(resources.configuration)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun pill(colors: IntArray, radius: Int) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), palette.highlight)
        }

    private fun label(value: String, size: Int, strong: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size.toFloat()
        includeFontPadding = false
        setTextColor(if (strong) palette.ink else palette.muted)
        if (strong) setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER_VERTICAL
        setLineSpacing(dp(2).toFloat(), 1f)
    }

    private fun button(text: String, primary: Boolean = false, click: () -> Unit) =
        object : TextView(context) {
            override fun performClick() = super.performClick()
            override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(info)
                info.className = "android.widget.Button"
            }
        }.apply {
            this.text = text
            textSize = 15f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (primary) palette.onPrimary else palette.accent)
            minHeight = dp(48)
            setPadding(dp(6), dp(4), dp(6), dp(4))
            background = RippleDrawable(ColorStateList.valueOf(palette.ripple),
                pill(if (primary) palette.primary else palette.action, 15), null)
            setOnClickListener { click() }
        }

    private fun row() = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun weighted() = LayoutParams(0, -2, 1f)
    private val body = LinearLayout(context).apply { orientation = VERTICAL }
    private val scroll = ScrollView(context).apply { addView(body, -1, -2) }
    private val bar = row()
    private val mic = button("按住修改") {
        onHold(if (listening) HoldToTalk.Action.SUBMIT else HoldToTalk.Action.START)
    }
    private val accept = button("确认保存", true, onConfirm)
    private var listening = false
    private var holding = false
    private var busy = false
    private var regularMic = "按住修改"

    init {
        orientation = VERTICAL
        elevation = dp(8).toFloat()
        setPadding(dp(12), dp(10), dp(12), dp(12))
        background = pill(palette.surface, 23)
        addView(scroll, LayoutParams(-1, -2))
        addView(bar, LayoutParams(-1, -2).apply { topMargin = dp(8) })
        mic.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_pet_microphone, 0, 0, 0)
        mic.compoundDrawableTintList = ColorStateList.valueOf(palette.accent)
        mic.setOnTouchListener { view, event ->
            val inside = event.x >= 0 && event.y >= 0 && event.x < view.width && event.y < view.height
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> if (!busy) holding = onHold(HoldToTalk.Action.START)
                MotionEvent.ACTION_MOVE -> if (!inside) cancelHold()
                MotionEvent.ACTION_UP -> {
                    if (holding && inside && listening) view.performClick() else cancelHold()
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> cancelHold()
            }
            true
        }
    }

    private fun cancelHold() {
        if (!holding) return
        holding = false
        onHold(HoldToTalk.Action.CANCEL)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            onOutside(event.rawX.toInt(), event.rawY.toInt())
            return true
        }
        if (busy) return true
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_UP) onContact()
        return super.dispatchTouchEvent(event)
    }

    fun listening(on: Boolean) {
        listening = on
        if (!on) holding = false
        mic.text = if (on) "松手发送" else regularMic
        mic.isPressed = on
        accept.isEnabled = !on && !busy
        accept.alpha = if (on) .55f else 1f
    }

    fun busy() {
        busy = true
        accept.text = "保存中…"
        accept.isEnabled = false
        mic.isEnabled = false
    }

    fun show(rows: List<VoiceAction>, undo: Boolean, hint: String, answer: LocalAnswer?) {
        busy = false
        mic.isEnabled = true
        accept.isEnabled = true
        accept.alpha = 1f
        body.removeAllViews()
        bar.removeAllViews()
        val header = row()
        val title = if (rows.isEmpty()) "糯米的小纸条" else rows.reviewTitle()
        header.addView(label(title, 17, true).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_notification, 0, 0, 0)
            compoundDrawablePadding = dp(7)
            compoundDrawableTintList = ColorStateList.valueOf(palette.caramel)
            setPadding(dp(3), 0, 0, 0)
        }, weighted())
        header.addView(label(if (rows.isEmpty()) "关闭" else "取消", 14).apply {
            gravity = Gravity.CENTER
            minHeight = dp(44)
            minWidth = dp(48)
            setOnClickListener { onCancel() }
        })
        body.addView(header)
        for ((i, entry) in rows.withIndex()) {
            val line = entry.line()
            val card = row().apply {
                background = pill(palette.action, 14)
                setPadding(dp(12), dp(6), dp(6), dp(6))
            }
            val details = LinearLayout(context).apply { orientation = VERTICAL }
            if (rows.size > 1) {
                val heading = row()
                heading.addView(label("${i + 1}  ${line.title}", 12).apply {
                    setTextColor(palette.caramel)
                    setPadding(0, 0, dp(9), 0)
                })
                heading.addView(label(line.main, 16, true), weighted())
                details.addView(heading)
            } else details.addView(label(line.main, 16, true))
            if (line.detail.isNotBlank()) details.addView(label(line.detail, 14).apply {
                setPadding(0, dp(4), 0, 0)
            })
            card.addView(details, weighted())
            if (rows.size > 1) {
                card.addView(label("−", 22, true).apply {
                    gravity = Gravity.CENTER
                    contentDescription = "移除第${i + 1}条"
                    setOnClickListener { onRemove(i) }
                }, LayoutParams(dp(44), dp(48)))
            } else card.addView(label("详情", 14).apply {
                gravity = Gravity.CENTER
                setTextColor(palette.accent)
                contentDescription = "在应用中详细编辑"
                setOnClickListener { onDetails() }
            }, LayoutParams(dp(48), dp(48)))
            body.addView(card, LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        }
        val message = answer?.text ?: hint.ifBlank { rows.reviewHint() }
        val foot = row()
        foot.addView(label(message, if (answer == null) 13 else 16).apply {
            setPadding(dp(4), dp(5), dp(2), dp(4))
        }, weighted())
        if (undo) foot.addView(label("撤销", 14).apply {
            gravity = Gravity.CENTER
            minWidth = dp(48)
            minHeight = dp(44)
            setTextColor(palette.accent)
            setOnClickListener { onUndo() }
        })
        body.addView(foot)
        regularMic = if (rows.isEmpty()) "按住说话" else "按住修改"
        mic.text = regularMic
        bar.addView(mic, weighted())
        if (rows.isNotEmpty()) {
            accept.text = if (rows.size == 1) "确认保存" else "确认 ${rows.size} 条"
            bar.addView(accept, weighted().apply { marginStart = dp(7) })
        }
        scroll.scrollTo(0, 0)
    }

    fun place(viewport: Rect, dog: Rect): Rect? {
        val safe = Rect(viewport).apply { inset(dp(10), dp(10)) }
        val gap = dp(3)
        val spaces = listOf(
            Rect(safe.left, safe.top, safe.right, minOf(safe.bottom, dog.top - gap)),
            Rect(safe.left, maxOf(safe.top, dog.bottom + gap), safe.right, safe.bottom),
            Rect(safe.left, safe.top, minOf(safe.right, dog.left - gap), safe.bottom),
            Rect(maxOf(safe.left, dog.right + gap), safe.top, safe.right, safe.bottom)
        )
        val zone = spaces.filter { it.width() >= dp(224) && it.height() >= dp(190) }
            .maxByOrNull { minOf(dp(318), it.width()) * minOf(dp(418), it.height()) } ?: safe
        if (zone.width() < dp(180) || zone.height() < dp(160)) return null
        val wide = minOf(dp(318), zone.width())
        val widthSpec = MeasureSpec.makeMeasureSpec(wide - paddingLeft - paddingRight, MeasureSpec.EXACTLY)
        bar.measure(widthSpec, MeasureSpec.UNSPECIFIED)
        body.measure(widthSpec, MeasureSpec.UNSPECIFIED)
        val fixed = paddingTop + paddingBottom + dp(8) + bar.measuredHeight
        val h = minOf(zone.height(), dp(418), body.measuredHeight + fixed)
        scroll.layoutParams = LayoutParams(-1, (h - fixed).coerceAtLeast(1))
        val x = (dog.centerX() - wide / 2).coerceIn(zone.left, zone.right - wide)
        val y = (dog.centerY() - h / 2).coerceIn(zone.top, zone.bottom - h)
        return Rect(x, y, x + wide, y + h)
    }
}
