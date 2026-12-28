package com.cutedog.app.pet

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import com.cutedog.app.R
import kotlin.math.sin

/** Touch-transparent indicator. Only mounted while the recorder owns the microphone. */
internal class VoiceBadge(context: Context, private val quiet: Boolean) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mic = context.getDrawable(R.drawable.ic_pet_microphone)?.mutate()?.apply { setTint(0xFFFFFAF2.toInt()) }
    private val start = SystemClock.uptimeMillis()

    init {
        contentDescription = "正在语音输入，松手发送，滑开取消"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }

    override fun onDraw(canvas: Canvas) {
        val r = width / 2f
        val pulse = if (quiet) .5f else .5f + .5f * sin((SystemClock.uptimeMillis() - start) * .008f)
        ink.color = 0x4087573C
        canvas.drawCircle(r, r, r * (.83f + .17f * pulse), ink)
        ink.color = 0xFFFFE8CC.toInt()
        canvas.drawCircle(r, r, r * .79f, ink)
        ink.color = 0xFF74452D.toInt()
        canvas.drawCircle(r, r, r * .735f, ink)
        val pad = (r * .46f).toInt()
        mic?.setBounds(pad, pad, width - pad, height - pad)
        mic?.draw(canvas)
        if (!quiet) postInvalidateDelayed(32L)
    }
}
