package com.cutedog.app.pet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import kotlin.math.min

/** The front-facing midpoint of the existing turn clip. The window itself ends at the ruff. */
internal class PeekHeadView(context: Context, private val head: Bitmap, val rim: Rim, name: String) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    init {
        contentDescription = "${name}探头，点一下跳出来"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        val side = min(width, height).toFloat()
        val scale = side / 211f
        canvas.save()
        canvas.translate(width * .5f + rim.x * side * .06f, height * .5f + rim.y * side * .06f)
        canvas.rotate(rim.tilt)
        canvas.scale(scale * 512 / head.width, scale * 512 / head.height)
        // Face centre in the 512px artwork, with room above both ears.
        canvas.drawBitmap(head, -262f, -161f, paint)
        canvas.restore()
    }
}
