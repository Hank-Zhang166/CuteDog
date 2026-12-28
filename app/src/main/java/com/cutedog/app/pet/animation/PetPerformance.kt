package com.cutedog.app.pet.animation

/**
 * Short in-place performances drawn from the same verified whole-dog frames.
 * Each sequence leaves and returns to its own support pose. No other source
 * image is composited over a dog, and no dog with an embedded ball is reused.
 */
internal class PetPerformance private constructor(
    val action: String,
    val base: String,
    val samples: List<Sample>,
) {
    data class Sample(val source: String, val frame: Int, val rate: Double)

    companion object {
        private val actions = setOf("cuddle", "call", "belly_up", "treat", "play_ball")
        fun create(action: String, pose: String?): PetPerformance? {
            if (action !in actions) return null
            val base = if (action == "belly_up") when (pose) {
                "lie", "lie_idle", "side_to_lie" -> "lie_idle"
                "side_lie", "side_lie_idle", "sleep", "wake", "fall_asleep", "uncurl", "curl", "curl_idle" -> "side_lie_idle"
                else -> "stand"
            } else "stand"
            val samples = ArrayList<Sample>()
            fun poseAt(id: String, i: Int, rate: Double = 1.0) { samples += Sample(id, i, rate) }
            fun passage(id: String, frames: IntProgression, rate: Double) {
                for (i in frames) poseAt(id, i, rate)
            }
            when (action) {
                "cuddle" -> {
                    // Sit back on the haunches, reach both forepaws around the
                    // viewer, lean in for a beat, and ease back onto four feet.
                    passage("wave", 0..16, 1.55)
                    passage("wave", 17..29, 1.21)
                    passage("wave", 30..37, .55)
                    passage("wave", 38..48, 1.09)
                    passage("wave", 49..63, 1.5)
                }
                "call" -> {
                    // Orient towards the voice. Stop at the frontal pose, listen
                    // with alternating ear/neck tilt, then return without walking.
                    passage("turn", 0..25, 1.72)
                    passage("turn", 26..30, .61)
                    passage("turn", 29 downTo 26, .69)
                    passage("turn", 25 downTo 0, 1.51)
                }
                "belly_up" -> {
                    // Compact shoulder tuck. No idle, play bow, nap or sleep
                    // sequence between the standing contact and the first roll.
                    if (base == "stand") for (i in intArrayOf(0, 4, 7, 12, 17, 21, 24, 28, 35))
                        poseAt("lie", i, 1.47)
                    if (base != "side_lie_idle") passage("side_lie", 3..27 step 4, 1.55)
                    passage("belly_up", 0..23 step 2, 1.34)
                    passage("belly_up", 24..78, 1.65)
                    passage("belly_up", 79..107 step 2, 1.35)
                    poseAt("belly_up", 108, 1.42)
                    if (base != "side_lie_idle") passage("side_to_lie", 0..27 step 3, 1.46)
                    if (base == "stand") passage("lie_to_stand", 1..41 step 2, 1.46)
                }
                "play_ball" -> {
                    passage("stand", 0..12, 1.15)
                    // The prop and support motion are sampled from this one
                    // timeline. The same hop is safe on both screen edges.
                    passage("hop", 0..25, 1.0)
                    passage("happy", 0..31, 1.15)
                }
                "treat" -> {
                    // Keep original mouth/biscuit contact and the swallow.
                    passage("treat", 0..45, 1.69)
                    passage("treat", 46..73, 1.16)
                    passage("treat", 74..119, 1.73)
                    passage("hop", 0..25, 1.23)
                    passage("excited", 0..43, 1.43)
                }
            }
            return PetPerformance(action, base, samples)
        }
    }
}
