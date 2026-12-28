package com.cutedog.app.pet

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader

/** One painted prop in the dog's existing window, with a lip occlusion.
 * No overlay or touch target covers the app or the rest of the desktop. */
internal class CatchBall {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = RadialGradient(-.46f, -.56f, 1.65f,
        intArrayOf(0xffffa283.toInt(), 0xffed5145.toInt(), 0xffa62220.toInt()), null, Shader.TileMode.CLAMP)
    private val outline = Path().apply {
        moveTo(-.97f, .17f)
        cubicTo(-.35f, -.05f, -.47f, -.71f, .32f, -.92f)
        moveTo(-.31f, .92f)
        cubicTo(.4f, .65f, .37f, .22f, .95f, .14f)
    }

    fun draw(canvas: Canvas, ball: CatchMotion.Ball, left: Float, top: Float, scale: Float) {
        canvas.save()
        canvas.translate(left + ball.x * scale, top + ball.y * scale)
        val radius = scale * CatchMotion.RADIUS
        canvas.scale(radius, radius)
        if (ball.held > 0f) {
            // The top of the gripped ball slips behind the upper lip.
            canvas.rotate(-14f)
            canvas.clipRect(-1.35f, -1.18f + ball.held * .72f, 1.35f, 1.35f)
            canvas.rotate(14f)
        }
        canvas.rotate(ball.angle)
        paint.shader = fill
        paint.color = 0xffffffff.toInt()
        canvas.drawCircle(0f, 0f, 1f, paint)
        paint.shader = null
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
        canvas.restore()
    }
}
