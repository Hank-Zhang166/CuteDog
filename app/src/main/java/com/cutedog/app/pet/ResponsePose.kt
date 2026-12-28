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
        if (hug) {
            // In the upright painting the paws cross the muzzle. A separate
            // screen-space warp for each paw also stretches the eyes and chest.
            // Lean into the embrace on one arc, with the bend below the elbows.
            val trunk = smooth((390f - y) / 166f)
            dx = trunk * (c * (x - 225f) - s * (y - 178f) - 5f * reach - 5f * embrace)
            dy = trunk * (s * (x - 225f) + c * (y - 178f) - 2f * reach + 14f * embrace + rebound)
        } else {
            // The forward-facing skull spans x=176..345. Keep its silhouette
            // rigid, transfer rotation through the ruff and lift only ear tips.
            val support = smooth((389f - y) / 140f)
            val head = smooth((336f - y) / 116f) * smooth((213f - abs(x - 257f)) / 108f)
            val earZone = smooth((112f - y) / 50f)
            dx = head * (c * (x - 257f) - s * (y - 178f))
            dy = head * (s * (x - 257f) + c * (y - 178f) - 9f * reach -
                earZone * (ear + 3f * reach)) + support * rebound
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
            return ResponsePose(true, reach, squeeze, -.058f * squeeze, 0f,
                -2.6f * reach * sin((f - 18f) * .55f))
        }

        fun listen(f: Float): ResponsePose {
            val face = smooth((f - 12f) / 12f) * smooth((47f - f) / 11f)
            val tilt = .190f * smooth((f - 19f) / 8f) - .32f * smooth((f - 28f) / 6f)
            return ResponsePose(false, face, 0f, tilt * face, 5f * face * sin(.75f * f),
                face * 4.6f * sin(.51f * f))
        }
    }
}
