package com.cutedog.app.pet

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Extra articulation of the standing-on-hind-legs and facing-front poses.
 * Coordinates are in the source painting. All four ground contacts stay put.
 * One scratch object per pose, shared by the complete mesh.
 */
internal class ResponsePose private constructor(
    private val hug: Boolean, private val reach: Float, private val embrace: Float,
    angle: Float, private val ear: Float, private val rebound: Float,
) {
    private val c = cos(angle) - 1f
    private val s = sin(angle)
    var dx = 0f
        private set
    var dy = 0f
        private set

    fun evaluate(x: Float, y: Float) {
        val support = smooth((389f - y) / 114f)
        if (hug) {
            // Lift and bring both forelegs inwards around the viewer. The head
            // nuzzles down between them as the back legs carry the weight.
            val left = smooth((215f - x) / 44f) * smooth((x - 77f) / 42f) * smooth((y - 63f) / 70f)
            val right = smooth((x - 213f) / 31f) * smooth((354f - x) / 56f) * smooth((y - 108f) / 61f)
            val arms = smooth((279f - y) / 64f)
            val chest = support * smooth((436f - x) / 120f)
            val face = smooth((192f - y) / 55f) * smooth((x - 131f) / 66f) * smooth((351f - x) / 64f)
            dx = chest * ((x - 235f) * .147f * reach - 10f * embrace) +
                (left - right) * arms * (26f * embrace - 6f * reach) +
                face * (c * (x - 232f) - s * (y - 136f))
            dy = chest * ((y - 168f) * .09f * reach + 19f * embrace + rebound) +
                face * (s * (x - 232f) + c * (y - 136f) + 11f * embrace) +
                (left + right) * arms * 14f * embrace
        } else {
            // Orient to the sound, lift the ears first, cock the head, then
            // tip it back inquisitively. Keep the nose and eyes on one skull.
            val head = smooth((286f - y) / 76f) * smooth((157f - abs(x - 257f)) / 62f)
            val earZone = smooth((131f - y) / 48f)
            dx = head * (c * (x - 257f) - s * (y - 178f))
            dy = head * (s * (x - 257f) + c * (y - 178f) - 9f * reach -
                earZone * (ear + 4f * reach)) + support * rebound
        }
    }

    companion object {
        private fun smooth(x: Float): Float {
            val t = x.coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        fun hug(f: Float): ResponsePose {
            val reach = smooth((f - 17f) / 12f) * smooth((47f - f) / 10f)
            val squeeze = smooth((f - 25f) / 6f) * smooth((43f - f) / 6f) *
                (1f - .21f * smooth((f - 31f) / 2.5f) * smooth((37f - f) / 3.5f))
            return ResponsePose(true, reach, squeeze, -.128f * squeeze, 0f,
                -4.2f * reach * sin((f - 18f) * .55f))
        }

        fun listen(f: Float): ResponsePose {
            val face = smooth((f - 12f) / 12f) * smooth((47f - f) / 11f)
            val tilt = .225f * smooth((f - 19f) / 8f) - .37f * smooth((f - 28f) / 6f)
            return ResponsePose(false, face, 0f, tilt * face, 5f * face * sin(.75f * f),
                face * 4.6f * sin(.51f * f))
        }
    }
}
