package com.cutedog.app.pet.animation

/** Seconds-based clock: clip sampling rate may change, wall time does not. */
class FrameCadence {
    private var seconds = 0.0
    var rate = 1.0
        set(value) { require(value.isFinite() && value > 0); field = value }
    private fun period(fps: Int) = 1.0 / (fps * rate)
    fun progress(fps: Int): Float = (seconds / period(fps)).coerceIn(0.0, 1.0).toFloat()
    private var consecutiveLateTicks = 0
    val hostTooSlow: Boolean get() = consecutiveLateTicks >= 8
    fun add(deltaSeconds: Double, fps: Int) {
        require(fps > 0)
        val step = period(fps)
        val delta = deltaSeconds.takeIf { it.isFinite() && it > 0 }?.coerceAtMost(.25) ?: 0.0
        consecutiveLateTicks = if (delta > step * 1.1) consecutiveLateTicks + 1 else 0
        seconds = (seconds + delta).coerceAtMost(step * 2)
    }
    fun due(fps: Int): Boolean = seconds + 1e-9 >= period(fps)
    /** Earliest callback boundary; Choreographer rounds this to the next physical display vsync. */
    fun delayUntilNextFrameMillis(fps: Int, elapsedSinceVsyncNanos: Long = 0L): Long {
        require(fps > 0)
        val remainingMs = (period(fps) - seconds) * 1000.0 - elapsedSinceVsyncNanos.coerceAtLeast(0L) / 1_000_000.0
        return kotlin.math.floor(remainingMs.coerceAtLeast(0.0)).toLong()
    }
    fun consumed(fps: Int) { seconds = (seconds - period(fps)).coerceAtLeast(0.0) }
    fun blocked(fps: Int) { seconds = period(fps).coerceAtMost(seconds) }
    fun reset() { seconds = 0.0; consecutiveLateTicks = 0 }
}
