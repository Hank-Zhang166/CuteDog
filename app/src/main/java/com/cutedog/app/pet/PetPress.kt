package com.cutedog.app.pet

/** One contact in screen coordinates. Moving the overlay changes local coordinates. */
internal class PetPress(
    val x: Float, val y: Float, downAt: Long, holdMs: Int,
    private val slop: Int, private val canStroke: Boolean, val canDrag: Boolean
) {
    enum class Drag { PRESS, MOVE, DROP, CANCEL }

    val deadline = downAt + holdMs
    var dragging = false
        private set
    var stroking = false
        private set
    private var moved = false
    var dx = 0f
        private set
    var dy = 0f
        private set

    fun sample(rawX: Float, rawY: Float, time: Long) {
        dx = rawX - x
        dy = rawY - y
        if (dragging || stroking) return
        val distanceSquared = dx * dx + dy * dy
        if (distanceSquared > slop * slop) moved = true
        if (time < deadline) {
            if (canStroke && moved) stroking = true
        } else if (canDrag) {
            // Once the hold has identified a drag, ignore only fingertip tremor.
            val threshold = (slop * .25f).coerceAtLeast(1f)
            dragging = distanceSquared >= threshold * threshold
        }
    }

    fun isTap(time: Long) = time < deadline && !moved && !dragging

    companion object {
        const val MIN_HOLD = 150
        const val DEFAULT_HOLD = 250
        const val MAX_HOLD = 900
        const val HOLD_STEP = 50

        // Saving the old gesture dialog also wrote 450 when only the tap action changed.
        fun holdTime(saved: Int?, legacy: Int): Int =
            (saved ?: legacy.takeUnless { it == 450 } ?: DEFAULT_HOLD).coerceIn(MIN_HOLD, MAX_HOLD)
    }
}
