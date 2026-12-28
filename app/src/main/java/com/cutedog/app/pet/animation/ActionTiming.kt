package com.cutedog.app.pet.animation

import kotlin.math.PI
import kotlin.math.cos

/** Playback rate at the centre of each authored interval. Never drops an interval or a step. */
internal object ActionTiming {
    fun rate(clip: FrameClip, frame: Int, approaching: Boolean = false): Double {
        if (clip.phaseEntry != null) return if (approaching) 1.50 else 1.16
        val id = clip.variantOf ?: clip.id
        val t = (frame + .5) / clip.frames.size
        fun accent(center: Double, width: Double): Double {
            val d = (t - center) / width
            return if (d <= -1 || d >= 1) 0.0 else .5 + .5 * cos(PI * d)
        }
        // Quicker pickup, time to read the expression, then a soft release.
        val settle = accent(.49, .30)
        val lead = accent(.08, .24)
        val finish = accent(.88, .24)
        return when (id) {
            "chase", "play_ball" -> 1.0 // Gravity, impacts and jaw contact share a fixed clock.
            "treat" -> when (frame) {
                in 46..68 -> 1.0 // biscuit and lips meet
                in 69..92 -> 1.11 + .09 * cos((frame - 73) * PI / 4)
                else -> 1.14 - .18 * accent(.81, .10)
            }
            "stand", "breathe", "sit_idle", "lie_idle", "side_lie_idle", "sleep", "curl_idle" ->
                if (approaching) 1.48 else when (id) {
                    "stand" -> 1.04 + .07 * cos(2 * PI * t)
                    "breathe" -> 1.04 - .13 * accent(.64, .32)
                    "sit_idle" -> 1.0 - .05 * settle
                    "lie_idle" -> .93 - .03 * settle
                    else -> .89 - .05 * settle
                }
            "walk", "trot" -> if (id == "walk") 1.12 else 1.08
            "walk_start" -> 1.12 + .18 * lead
            "walk_stop" -> 1.12 - .12 * finish
            "walk_to_trot" -> 1.12 - .04 * t
            "trot_to_walk" -> 1.08 + .04 * t
            "turn", "turn_to_left" -> 1.17 + .21 * settle + .12 * lead
            "jump", "jump_takeoff", "land" -> {
                val i = if (id == "land") frame + 16 else frame
                when (i) { in 9..20 -> 1.12; in 21..24 -> 1.05; else -> 1.23 }
            }
            // Give the hind legs time to gather, then preserve one clock
            // throughout free flight. The forefeet take the landing first.
            "hop" -> when (frame) {
                in 0..4 -> 1.02 - .14 * accent(.15, .133)
                in 5..6 -> 1.29
                in 7..18 -> 1.10
                else -> .98 + .19 * accent(.787, .09) - .15 * accent(.906, .089)
            }
            "backstep", "slide_correct" -> 1.19 + .12 * lead - .18 * finish
            "rebound" -> 1.20 - .14 * finish
            "pause" -> 1.20 - .22 * settle
            "sit", "lie", "side_lie", "curl", "fall_asleep" -> 1.15 + .13 * lead - .19 * finish
            "stand_up", "lie_to_stand", "side_to_lie", "uncurl", "wake" ->
                1.16 + .13 * settle - (if (id == "wake") .22 else .06) * lead
            "blink" -> 1.28 + .17 * lead - .11 * finish
            "scratch" -> if (frame in 33..56) 1.08 else 1.24 - .16 * finish
            "groom" -> 1.23 - .19 * accent(.43, .12) - .16 * accent(.60, .11)
            "lick_paw" -> 1.30 - .22 * settle
            "stretch", "yawn" -> 1.24 - .32 * settle + .06 * lead
            "belly_up" -> 1.20 - .15 * settle + .08 * finish
            "wave" -> 1.18 - .18 * accent(.295, .12) + .09 * accent(.385, .056) -
                .29 * accent(.52, .14) - .23 * accent(.70, .08)
            "tail_wag" -> if (approaching) 1.38 else 1.12 + .10 * cos(2 * PI * t)
            "look_left", "look_right", "curious", "look_around", "seek", "follow" ->
                1.21 + .32 * lead + .16 * finish - .21 * settle
            "tilt", "expect", "call", "focus", "request_pet" -> 1.15 + .23 * lead - .20 * settle
            "pet_head", "nuzzle", "cuddle", "soothe" ->
                1.18 + .22 * lead - .20 * accent(.29, .17) - .14 * accent(.65, .17)
            "sleepy", "relax", "shy" -> 1.11 + .14 * lead - .17 * settle
            "happy", "excited" -> 1.12 + .12 * lead + .17 * accent(.35,.10) -
                .19 * accent(.56,.13) + .15 * accent(.73,.115) - .18 * finish
            "startled" -> 1.18 + .19 * lead - .26 * accent(.35, .15)
            else -> 1.0
        }
    }
}
