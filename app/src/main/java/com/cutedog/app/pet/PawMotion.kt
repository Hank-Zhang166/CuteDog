package com.cutedog.app.pet

import kotlin.math.abs

/**
 * A contact on the paw is a local flex of the existing painting. The paw pad
 * rolls around the wrist while the elbow (or hock) folds in the opposite
 * direction. There is no separate leg sprite or alternate clip to cut to.
 * All anchors are in the left-facing 512 px source, before gaze projection.
 */
internal class PawMotion private constructor(
    private val toeX: Float, private val sole: Float, private val outer: Float,
    private val fore: Boolean, private val height: Float, private val reach: Float,
    val overlaps: Boolean = false
) {
    val far get() = outer < 0f
    val gap get() = if (fore) frontGap else hindGap
    val overlap get() = if (fore) hiddenPad else hiddenHock
    private val span = if (reach > 100f) 46f else 39f
    private val root = sole - reach
    private val back = if (fore) 1f else -1f

    class Bend(val flex: Float, val pad: Float, val balance: Float)

    fun bend(age: Float, release: Float): Bend {
        // Unload first. The wrist breaks after the elbow, then the pad unrolls
        // just before ground contact. A quick tap still completes this sequence.
        val load = smooth(age / .092f) * (1f - smooth((release - .042f) / .268f))
        val flex = smooth(age / .147f) * (1f - smooth(release / .253f))
        val pad = smooth((age - .019f) / .171f) * (1f - smooth(release / .215f))
        return Bend(flex, pad, load)
    }

    /** Weight transferred onto the contralateral pair without moving any planted pads. */
    val weightX get() = back * height * .128f
    val weightY get() = height * .088f
    val weightRoll get() = back * height * .00051f

    fun apply(points: FloatArray, i: Int, x: Float, y: Float, sign: Float, scale: Float, bend: Bend) {
        if (y <= root || y >= sole + 72f) return
        val shaft = smooth((y - root) / (reach - 26f))
        val center = toeX + (1f - shaft) * if (fore) 7f else 5f
        val dx = x - center
        val lateral = when {
            overlaps -> smooth((83f - abs(dx)) / 43f)
            !fore && reach > 120f -> smooth((if (far) 368f - x else x - 352f) / 16f) *
                smooth((64f - abs(dx)) / 26f)
            else -> smooth((span - abs(dx)) / (span - 14f))
        }
        val w = lateral * smooth((sole + 72f - y) / 65f)
        if (w == 0f) return
        val joint = smooth((y - root) / (.5f * reach)) * (1f - smooth((y - root - .45f * reach) / (.43f * reach)))
        val pad = smooth((y - sole + 62f) / 34f)
        // The outer edge travels away from the planted paw, leaving a clear
        // gap when the near and far pads touch in the standing source frame.
        val turn = .122f * back * pad * bend.pad
        val travel = height * (back * .17f * joint * bend.flex +
            (.15f * outer - .08f * back) * shaft * bend.pad) - turn * (y - sole + 17f)
        val lift = height * shaft * (.63f * bend.flex + .37f * bend.pad)
        points[i] += sign * w * travel * scale
        points[i+1] += w * (turn * dx - lift) * scale
    }

    companion object {
        // Occlusion edge measured in the standing coat, including a narrow overlap
        // under the nearer toes. The two paths coincide under the shoulder.
        private val frontGap = floatArrayOf(84f, 274f, 139f, 274f, 155f, 286f, 169f, 304f,
            181f, 322f, 184f, 339f, 187f, 358f, 188f, 377f, 185f, 394f, 182f, 399f, 177f, 404f,
            173f, 410f, 170f, 418f, 172f, 428f, 172f, 465f, 84f, 465f)
        private val hiddenPad = floatArrayOf(84f, 270f, 152f, 270f, 169f, 292f, 208f, 308f, 210f, 328f,
            201f, 349f, 193f, 366f, 190f, 378f, 186f, 392f, 183f, 398f, 177f, 404f,
            173f, 410f, 169f, 416f, 165f, 420f, 160f, 423f, 145f, 425f, 84f, 425f)
        private val hindGap = floatArrayOf(291f, 320f, 306f, 313f, 325f, 318f, 348f, 339f,
            370f, 363f, 374f, 378f, 369f, 400f, 362f, 414f, 362f, 458f, 273f, 458f, 273f, 342f)
        private val hiddenHock = floatArrayOf(278f, 302f, 318f, 297f, 342f, 312f, 361f, 332f,
            374f, 354f, 371f, 374f, 368f, 393f, 362f, 408f, 354f, 425f, 268f, 425f, 268f, 327f)
        fun behind(gap: FloatArray, x: Float, y: Float): Boolean {
            var inside = false
            var j = gap.size - 2
            for (i in gap.indices step 2) {
                val y0 = gap[i + 1]; val y1 = gap[j + 1]
                if ((y0 > y) != (y1 > y) && x < gap[i] +
                    (gap[j] - gap[i]) * (y - y0) / (y1 - y0)) inside = !inside
                j = i
            }
            return inside
        }

        private fun smooth(t: Float): Float {
            val v = t.coerceIn(0f, 1f)
            return v * v * (3f - 2f * v)
        }

        fun pick(name: String, frame: Float, x: Float, y: Float, altitude: Float): PawMotion {
            // Choose once, while the finger is on the exact painted surface.
            // A moving toe cannot transfer the gesture to its neighbour.
            val upright = name == "wave" && frame in 21f..44f
            val sitting = name in seated || (name == "sit" && frame >= 14f) ||
                (name == "stand_up" && frame < 10f) || (name == "wave" && frame in 7f..56f)
            val low = name in resting || (name == "lie" && frame > 13f) ||
                (name == "lie_to_stand" && frame < 30f) || name == "stretch" && x < 265f
            if (y + altitude < 288f || name == "belly_up" || name.startsWith("turn")) {
                return PawMotion(x, y + 16f, 0f, x < 256f, 10f, 77f)
            }
            if (low) {
                val toe = if (name == "lie_idle" && x < 262f) {
                    if (x < 101f) 79f else 130f
                } else x
                return PawMotion(toe, 424f, if (x < 162f) -1f else 1f, x < 258f, 12f, 84f)
            }
            if (upright) return PawMotion(if (x < 232f) 202f else 262f, 428f, if (x < 232f) -1f else 1f, false, 19f, 111f)
            if (sitting && x > 229f) return PawMotion(266f, 425f, 1f, false, 13f, 83f)
            val fore = x < 266f
            val near = if (fore) x >= 175f + .085f * (414f - y - altitude) else x >= 365f
            val toe = if (fore) {
                if (near) 201f else 148f
            } else if (near) 391f else 333f
            val sole = (if (near) 428f else 423f) - altitude
            // The nearer rear paw has its own transparent margin in the source.
            val overlap = (fore || !near) && !sitting && altitude == 0f && name !in moving
            return PawMotion(toe, sole, if (near) 1f else -1f, fore,
                if (overlap && fore) 36f else if (fore) 19f else 27f, if (fore) 146f else 138f, overlap)
        }

        private val seated = setOf("sit_idle", "groom", "yawn", "scratch")
        private val moving = setOf("wave", "sit", "stand_up", "walk", "trot", "walk_start",
            "walk_stop", "walk_to_trot", "trot_to_walk", "jump", "jump_takeoff", "land", "hop",
            "rebound", "pause", "backstep", "slide_correct", "lie", "lie_to_stand")
        private val resting = setOf("lie_idle", "side_lie_idle", "side_lie", "side_to_lie",
            "curl", "uncurl", "curl_idle", "sleep", "fall_asleep", "wake", "lick_paw")
    }
}
