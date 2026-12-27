package com.cutedog.app.pet

import com.cutedog.app.pet.PetSpace.Box
import com.cutedog.app.pet.PetSpace.Point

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

/** Deadline runs even when Android stops sending MOVE at the physical display limit. */
internal class EdgePush {
    var side: Rim? = null
        private set
    var deadline = 0L
        private set
    private var furthest = 0f

    fun reset() { side = null; deadline = 0; furthest = 0f }

    fun sample(p: Point, target: Point, box: Box, threshold: Float, now: Long) {
        val sideNow = Rim.entries.filter { it.anchor(p, box).distance(p) <= 1f }
            .maxByOrNull { it.pressure(p, target) }
        val pressure = sideNow?.pressure(p, target) ?: 0f
        if (sideNow == null || pressure < threshold || sideNow == side && furthest - pressure > threshold) {
            reset()
            return
        }
        if (side != sideNow) {
            side = sideNow
            deadline = now + PUSH_MS
            furthest = pressure
        } else furthest = maxOf(furthest, pressure)
    }
    fun ready(now: Long): Rim? = side?.takeIf { now >= deadline }

    companion object {
        const val IDLE_MS = 10_000L
        const val PUSH_MS = 300L
    }
}
