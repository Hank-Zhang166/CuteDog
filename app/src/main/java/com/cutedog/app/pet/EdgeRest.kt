package com.cutedog.app.pet

import com.cutedog.app.pet.PetSpace.Box
import com.cutedog.app.pet.PetSpace.Point
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Half the face area. Very small pets still get an inward 48 dp touch target. */
internal data class PeekSize(val drawing: Int, val target: Int) {
    companion object {
        fun forPet(width: Int, density: Float): PeekSize {
            val full = (width * .51f).roundToInt().coerceIn((54 * density).roundToInt(),
                (90 * density).roundToInt()).coerceAtMost(width)
            val drawing = (full * sqrt(.5f)).roundToInt().coerceAtLeast(1)
            return PeekSize(drawing, maxOf(drawing, (48 * density).roundToInt()).coerceAtMost(width))
        }
    }
}

/** Positions are centres of the full dog. Bounds already exclude the pet radius and system bars. */
internal enum class Rim(val x: Int, val y: Int, val tilt: Float) {
    LEFT(-1, 0, 66f), RIGHT(1, 0, -66f), TOP(0, -1, 171f), BOTTOM(0, 1, 0f);

    fun anchor(p: Point, box: Box) = when (this) {
        LEFT -> p.copy(x = box.left)
        RIGHT -> p.copy(x = box.right)
        TOP -> p.copy(y = box.top)
        BOTTOM -> p.copy(y = box.bottom)
    }

    fun pressure(p: Point, target: Point) = (target.x - p.x) * x + (target.y - p.y) * y

    companion object {
        fun closest(p: Point, box: Box, avoid: List<Box>): Rim? =
            entries.filter {
                val edge = it.anchor(p, box)
                PetSpace.valid(edge, box, avoid) && PetSpace.clearSegment(p, edge, avoid)
            }.minByOrNull { it.anchor(p, box).distance(p) }
    }
}

/** The finger must actually be moving out, even if a clamped axis still has overshoot. */
internal class EdgePush {
    private var previous: Point? = null
    fun start(point: Point) { previous = point }
    fun reset() { previous = null }
    fun sample(p: Point, target: Point, box: Box): Rim? {
        val last = previous ?: p
        previous = target
        return Rim.entries.asSequence().filter { side ->
            side.anchor(p, box).distance(p) <= .51f && side.pressure(p, target) > 0f &&
                side.pressure(last, target) > 0f
        }.maxByOrNull { it.pressure(last, target) }
    }
    companion object { const val IDLE_MS = 10_000L }
}

/** Launch distance and height use the same air time. The last portion passes outside the rim. */
internal object EdgeLeap {
    // One real-time timeline for the anticipation, flight and head reveal.
    // Leave room for the final WindowManager traversal on 60 Hz and slower screens.
    const val LOAD_MS = 68L
    const val VANISH_MS = 264L
    const val DOCK_MS = 410L
    fun flight(ms: Long) = ((ms - LOAD_MS).toFloat() / (VANISH_MS - LOAD_MS)).coerceIn(0f, 1f)
    fun reveal(ms: Long): Float {
        val rest = 1f - ((ms - VANISH_MS).toFloat() / (DOCK_MS - VANISH_MS)).coerceIn(0f, 1f)
        return 1f - rest * rest * (1.6f * rest - .6f)
    }
    data class Pose(val center: Point, val slip: Float, val pitch: Float)
    fun pose(home: Point, anchor: Point, rim: Rim, side: Float, t: Float): Pose {
        val phase = t.coerceIn(0f, 1f)
        val full = home.distance(anchor) + side * 1.03f
        val distance = full * phase
        val inside = minOf(distance, home.distance(anchor))
        val arc = side * (if (rim == Rim.TOP) .12f else .33f) * 4f * phase * (1f - phase)
        val center = Point(home.x + rim.x * inside, home.y + rim.y * inside - arc)
        val pitch = if (rim.x == 0) 0f else rim.x * (phase - .5f) * 18f * kotlin.math.sin(Math.PI * phase).toFloat()
        return Pose(center, distance - inside, pitch)
    }
}
