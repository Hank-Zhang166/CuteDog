package com.cutedog.app.pet

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tanh

/** Project the same single painted head surface as the authored HeadTail model, around the neck. */
internal class PointerGaze {
    val divisions = 32
    private val stride = divisions + 1
    val vertices = FloatArray(stride * stride * 2)

    private class SurfacePoint(val x: Float, val y: Float, val neckWeight: Float)
    private val surface = Array(stride * stride) { index ->
        val x = (index % stride) * 512f / divisions
        val y = (index / stride) * 512f / divisions
        SurfacePoint(x, y, smooth((320f - y) / 96f) * smooth((280f - x) / 88f))
    }

    private var targetYaw = 0f
    private var targetPitch = 0f
    private var yaw = 0f
    private var pitch = 0f
    val active get() = yaw != 0f || pitch != 0f

    fun target(u: Float, v: Float) {
        if (!u.isFinite() || !v.isFinite()) return
        targetYaw = (u.coerceIn(0f, 1f) - .5f) * .42f
        targetPitch = (v.coerceIn(0f, 1f) - .5f) * .36f
    }
    /** A small object draws a faster, stronger response than a stroke across the fur. */
    fun follow(u: Float, v: Float) {
        if (!u.isFinite() || !v.isFinite()) return
        targetYaw = (.66f * (u - .24f)).coerceIn(-.32f, .32f)
        targetPitch = (.81f * (v - .36f)).coerceIn(-.32f, .32f)
    }
    fun release() { targetYaw = 0f; targetPitch = 0f }
    fun reset() { release(); yaw = 0f; pitch = 0f }

    fun step(seconds: Float): Boolean {
        if (yaw == targetYaw && pitch == targetPitch) return false
        val gain = 1f - exp(-12f * seconds.coerceIn(0f, .25f))
        yaw += (targetYaw - yaw) * gain
        pitch += (targetPitch - pitch) * gain
        if (abs(targetYaw - yaw) < .00015f) yaw = targetYaw
        if (abs(targetPitch - pitch) < .00015f) pitch = targetPitch
        return true
    }

    fun position(left: Float, top: Float, side: Float, mirrored: Boolean = false) =
        position(left, top, side, mirrored, project = true)

    fun position(left: Float, top: Float, side: Float, mirrored: Boolean, project: Boolean) {
        if (!project || !active) {
            val step = side / divisions
            for (i in surface.indices) {
                vertices[2*i] = left + (i % stride) * step
                vertices[2*i + 1] = top + (i / stride) * step
            }
            return
        }
        val angle = if (mirrored) -yaw else yaw
        // One pivot for the skull, including the far eye, nose and lower jaw.
        // Only the ruff stretches. A separate depth per feature pinches the muzzle.
        val roll = .14f * angle - .28f * pitch
        val cr = cos(roll) - 1f
        val sr = sin(roll)
        val reach = 49f * sin(angle)
        val lift = 47f * sin(pitch)
        val scale = side / 512f
        for ((i, point) in surface.withIndex()) {
            val dx = point.x - 148f
            val dy = point.y - 170f
            val offsetX = (reach + cr * dx - sr * dy) * point.neckWeight
            val offsetY = (lift + sr * dx + cr * dy) * point.neckWeight
            val column = i % stride
            val index = if (mirrored) i - column + divisions - column else i
            val px = if (mirrored) 512f - point.x - offsetX else point.x + offsetX
            vertices[2 * index] = left + scale * px
            vertices[2 * index + 1] = top + scale * (point.y + offsetY)
        }
    }

    /** Same piecewise affine triangles used by Canvas.drawBitmapMesh. */
    fun screenAt(x: Float, y: Float, axis: Int, points: FloatArray = vertices): Float {
        val gx = x.coerceIn(0f, 512f) * divisions / 512f
        val gy = y.coerceIn(0f, 512f) * divisions / 512f
        val col = gx.toInt().coerceAtMost(divisions - 1)
        val row = gy.toInt().coerceAtMost(divisions - 1)
        val tl = 2 * (row * stride + col) + axis
        val tr = tl + 2
        val bl = tl + 2 * stride
        val br = bl + 2
        val a = gx - col; val b = gy - row
        return if (a + b <= 1f) points[tl] * (1f-a-b) + points[tr] * a + points[bl] * b
        else points[br] * (a+b-1f) + points[tr] * (1f-b) + points[bl] * (1f-a)
    }

    /** Invert the mesh last drawn so taps on a turned cheek still use its source pixels. */
    fun sourceAt(x: Float, y: Float, left: Float, top: Float, side: Float,
                 points: FloatArray = vertices): Pair<Float, Float> {
        var u = (x - left) / side
        var v = (y - top) / side
        repeat(10) {
            val sx = screenAt(u * 512f, v * 512f, 0, points)
            val sy = screenAt(u * 512f, v * 512f, 1, points)
            if (abs(x - sx) + abs(y - sy) < .01f) return u to v
            u += (x - sx) / side
            v += (y - sy) / side
        }
        return u to v
    }

    private fun smooth(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
