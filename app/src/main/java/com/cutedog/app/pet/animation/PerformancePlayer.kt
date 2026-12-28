package com.cutedog.app.pet.animation

/**
 * The director owns the starting posture. Hold that exact frame in its normal
 * cache while borrowing the other two display pins for the performance. Do not
 * advance props, poses or collision events when a source frame is late.
 */
internal class PerformancePlayer {
    private var pending: PetPerformance? = null
    private var active: PetPerformance? = null
    val action get() = active?.action
    val busy get() = active != null || pending != null
    var index = 0
        private set
    private var shown: ClipPlaybackFrame? = null
    private var lastPath: String? = null

    fun queue(value: PetPerformance?) { pending = value }

    fun clear() {
        pending = null
        active = null
        index = 0
        shown = null
        lastPath = null
    }

    fun draw(control: ClipDirector, loader: BitmapFrameLoader, clock: FrameCadence,
             dt: Double, base: ClipPlaybackFrame): ClipPlaybackFrame? {
        val track = active ?: pending?.takeIf { it.base == control.clipId }?.also {
            active = it
            pending = null
            index = 0
            clock.reset()
        } ?: return null
        val samples = track.samples
        fun path(i: Int): String {
            val sample = samples[i]
            return control.manifest.clips.getValue(sample.source).frames[sample.frame]
        }
        val fps = 24
        clock.rate = samples[index].rate
        val advance = shown != null
        if (advance) {
            clock.add(dt, fps)
            if (!clock.due(fps)) return shown
        }
        val next = index + if (advance) 1 else 0
        if (next >= samples.size) {
            active = null
            shown = null
            lastPath = null
            index = 0
            clock.reset()
            loader.prefetch(control.prefetchPaths())
            return null
        }
        val target = path(next)
        val pins = setOf(control.current.path, lastPath ?: target, target)
        val pixels = loader.readyAndPin(target, pins)
        loader.prefetch((next until minOf(next + 9, samples.size)).map(::path))
        if (pixels == null) {
            clock.blocked(fps)
            val error = loader.error(target)
            val last = shown ?: base
            if (error != null) {
                clear()
                clock.reset()
                return base.copy(error = error)
            }
            return last.copy(loading = true)
        }
        if (advance) clock.consumed(fps)
        val sample = samples[next]
        index = next
        clock.rate = sample.rate
        lastPath = target
        return ClipPlaybackFrame(pixels, sample.source, sample.frame, false, null).also { shown = it }
    }
}
