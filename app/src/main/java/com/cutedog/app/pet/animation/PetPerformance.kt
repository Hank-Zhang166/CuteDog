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
            // Slow down gradually as the dog reaches or listens. A hard
            // change of frame interval makes a stationary pose look stuck.
            fun tempo(distance: Double, slow: Double, fast: Double): Double {
                val t = distance.coerceIn(0.0, 1.0)
                return slow + (fast - slow) * t * t * (3 - 2 * t)
            }
            when (action) {
                "cuddle" -> {
                    // Sit back on the haunches, reach both forepaws around the
                    // viewer, lean in for a beat, and ease back onto four feet.
                    for (i in 0..63) {
                        val distance = kotlin.math.abs(i - 32.5) / 24
                        poseAt("wave", i, tempo(distance, .80, 1.42))
                    }
                }
                "call" -> {
                    // Orient towards the voice. Stop at the frontal pose, listen
                    // with alternating ear/neck tilt, then return without walking.
                    for (i in 0..60) {
                        val distance = kotlin.math.abs(i - 30)
                        poseAt("turn", 30 - distance, tempo(distance / 14.0, .80, 1.60))
                    }
                }
                "belly_up" -> {
                    // Compact shoulder tuck. No idle, play bow, nap or sleep
                    // sequence between the standing contact and the first roll.
                    // Allocate consecutive frames to fast shoulder and hip
                    // rotations, skipping only the smaller silhouette changes.
                    if (base == "stand") for (i in intArrayOf(0, 4, 7, 9, 12, 19, 23, 27, 35))
                        poseAt("lie", i, 1.47)
                    if (base != "side_lie_idle") for (i in intArrayOf(3, 9, 13, 15, 17, 20, 27))
                        poseAt("side_lie", i, 1.55)
                    for (i in intArrayOf(0, 2, 5, 7, 9, 11, 13, 14, 15, 16, 18, 22))
                        poseAt("belly_up", i, 1.34)
                    passage("belly_up", 24..78, 1.65)
                    for (i in intArrayOf(79, 81, 83, 86, 90, 93, 94, 95, 96, 97, 98, 99, 101, 103, 106, 108))
                        poseAt("belly_up", i, 1.35)
                    if (base != "side_lie_idle") for (i in intArrayOf(0, 6, 10, 12, 13, 14, 16, 19, 22, 27))
                        poseAt("side_to_lie", i, 1.46)
                    if (base == "stand") for (i in intArrayOf(1, 4, 6, 9, 14, 16, 18, 20, 22, 26, 28, 30, 31, 32, 33, 34, 35, 36, 37, 39, 41))
                        poseAt("lie_to_stand", i, 1.46)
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
