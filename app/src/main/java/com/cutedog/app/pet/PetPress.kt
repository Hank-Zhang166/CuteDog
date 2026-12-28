package com.cutedog.app.pet

/** One contact in screen coordinates. Moving the overlay changes local coordinates. */
internal class PetPress(
    val x: Float, val y: Float, downAt: Long, holdMs: Int,
    private val slop: Int, private val canStroke: Boolean, val canDrag: Boolean
) {
    enum class Drag { PRESS, MOVE, DROP, CANCEL }

    val deadline = downAt + holdMs
    val voiceAt = downAt + VOICE_MS
    var voiceClaimed = false
        private set

    fun claimVoice(now: Long): Boolean {
        if (now < voiceAt || moved || dragging || stroking || voiceClaimed) return false
        voiceClaimed = true
        return true
    }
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
        if (dragging || stroking || voiceClaimed) return
        val distanceSquared = dx * dx + dy * dy
        if (distanceSquared > slop * slop) moved = true
        if (time < deadline) {
            if (canStroke && moved) stroking = true
        } else if (canDrag) {
            // Once the hold has identified a drag, ignore only fingertip tremor.
            val threshold = (slop * .65f).coerceAtLeast(1f)
            dragging = distanceSquared >= threshold * threshold
        }
    }

    fun isTap(time: Long) = time < deadline && !moved && !dragging && !voiceClaimed

    companion object {
        const val DRAG_MS = 200
        const val VOICE_MS = 1_000L
    }
}
