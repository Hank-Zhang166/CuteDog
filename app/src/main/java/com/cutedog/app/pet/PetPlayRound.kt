package com.cutedog.app.pet

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** One reusable toy. A missed throw or a cancelled drag never credits an interaction. */
internal class PetPlayRound(
    private val ball: Boolean,
    private val density: Float,
    private val width: Float,
    private val height: Float,
    private val homeX: Float,
    private val homeY: Float,
    private val dogTop: Float,
    dogBottom: Float,
    private val reduced: Boolean,
    private val hitsCoat: (Float, Float) -> Boolean,
    private val onCatch: (String) -> Unit,
) {
    enum class Phase { READY, HELD, OFFER, FLIGHT, BITE, RETURN, MISSED, RELOAD }

    val radius = min(12f * density, min(width, height) * .12f)
    private val ground = max(homeY, dogBottom - (dogBottom - dogTop) * .15f)
        .coerceIn(radius, height - radius)
    private val reach = max(22f * density, (dogBottom - dogTop) * .14f)
    private var mouthX = 0f
    private var mouthY = 0f
    private var facing = -1f
    private var vx = 0f
    private var vy = 0f
    private var fromX = homeX
    private var fromY = homeY
    private var time = 0f
    private var floor = ground
    private var rebounds = 0
    private var tapped = false
    private var rearPass = false
    private var lane = 0f
    var phase = Phase.READY
        private set
    var x = homeX
        private set
    var y = homeY
        private set
    var angle = 0f
        private set
    var scale = 1f
        private set
    val biting get() = phase == Phase.BITE
    val biteTime get() = if (biting) time else 0f
    val nearMouth get() = hypot(mouthX - x, mouthY - y) <= reach
    val inMotion get() = phase != Phase.READY && phase != Phase.HELD

    fun aim(lipX: Float, lipY: Float, facingRight: Boolean) {
        facing = if (facingRight) 1f else -1f
        mouthX = (lipX + facing * radius * .45f).coerceIn(radius, width - radius)
        mouthY = lipY.coerceIn(radius, height - radius)
    }

    private fun begin(next: Phase) {
        fromX = x
        fromY = y
        time = 0f
        phase = next
        if (next == Phase.OFFER || next == Phase.RETURN) {
            val dockX = if (next == Phase.OFFER) x else homeX
            val dockY = if (next == Phase.OFFER) y else homeY
            rearPass = (dockX - mouthX) * facing < -radius
            lane = if (dockY < mouthY) max(radius, dogTop + radius * .5f)
                else min(height - radius, ground + radius * 1.6f)
        }
    }

    fun grab() {
        if (!biting) {
            scale = 1f
            begin(Phase.HELD)
        }
    }

    fun drag(px: Float, py: Float) {
        if (phase != Phase.HELD) return
        val next = px.coerceIn(radius, width - radius)
        angle = if (ball) angle + (next - x) * 57.3f / radius else ((py - y) / density).coerceIn(-18f, 18f)
        x = next
        y = py.coerceIn(radius, height - radius)
    }

    fun release(tap: Boolean, speedX: Float, speedY: Float) {
        if (phase != Phase.HELD) return
        tapped = tap
        rebounds = 0
        val limit = 1450f * density
        vx = speedX.coerceIn(-limit, limit)
        vy = speedY.coerceIn(-limit, limit)
        when {
            tap -> begin(Phase.OFFER)
            nearMouth -> caught()
            !ball || hitsCoat(x, y) -> begin(Phase.MISSED)
            else -> {
                floor = max(ground, y)
                begin(Phase.FLIGHT)
            }
        }
    }

    fun cancel() {
        x = homeX
        y = homeY
        angle = 0f
        scale = 1f
        begin(Phase.READY)
    }

    private fun caught() {
        begin(Phase.BITE)
        // The old full-length clips have their own baked props. They must not add a second toy.
        onCatch(when {
            !ball && !tapped && hypot(vx, vy) > 640f * density -> "excited"
            !ball -> "happy"
            tapped || abs(vy) > 400f * density -> "hop"
            else -> "excited"
        })
    }

    fun advance(seconds: Float) {
        val dt = seconds.coerceIn(0f, .08f)
        time += dt
        when (phase) {
            Phase.OFFER, Phase.RETURN -> {
                val offer = phase == Phase.OFFER
                val duration = when {
                    reduced -> .12f
                    !offer -> .42f
                    ball -> .49f
                    else -> .35f
                }
                val t = min(1f, time / duration)
                pass(if (offer) mouthX else homeX, if (offer) mouthY else homeY, t, offer)
                if (t == 1f) {
                    if (offer) caught() else cancel()
                }
            }
            Phase.FLIGHT -> {
                // Bound travel per step to a fraction of the ball, including on slow displays.
                var remaining = dt
                while (remaining > 0f && phase == Phase.FLIGHT) {
                    val step = min(remaining, min(.008f, radius * .38f / max(1f, hypot(vx, vy))))
                    remaining -= step
                    fly(step)
                }
            }
            Phase.BITE -> {
                // Yield the last few pixels to the muzzle, without snapping from finger to lips.
                val left = max(0f, 1f - time / .085f)
                val lag = left * left * left
                x = mouthX + (fromX - mouthX) * lag
                y = mouthY + (fromY - mouthY) * lag
                if (ball) {
                    scale = .78f + .22f * lag
                    if (time >= .66f) begin(Phase.RETURN)
                } else {
                    val bite = min(1f, time / .55f)
                    // Two bites, keeping the bitten end pinned at the muzzle.
                    scale = (1f - bite) * (.90f + .10f * kotlin.math.cos(12.57f * bite))
                    angle = 8f * sin(12.57f * bite)
                    x += facing * radius * .55f * scale
                    if (time >= .72f) begin(Phase.RELOAD)
                }
            }
            Phase.MISSED -> {
                val remaining = (if (ball) .74f else .23f) - time
                scale = (remaining / .2f).coerceIn(0f, 1f)
                if (scale == 0f) begin(Phase.RELOAD)
            }
            Phase.RELOAD -> {
                x = homeX
                y = homeY
                scale = min(1f, time / .18f)
                if (scale == 1f) cancel()
            }
            else -> Unit
        }
    }

    /** If the pet is against its facing edge, route a tap around the dog to the lip. */
    private fun pass(toX: Float, toY: Float, t: Float, offer: Boolean) {
        val u = t * t * (3f - 2f * t)
        if (rearPass) {
            val w = if (offer) u else 1f - u
            val frontX = (mouthX + facing * radius * 1.7f).coerceIn(radius, width - radius)
            // Overlap the two legs of the path so the turn at the edge remains rounded.
            fun eased(progress: Float): Float {
                val q = progress.coerceIn(0f, 1f)
                return q * q * (3f - 2f * q)
            }
            val across = eased(w / .69f)
            val turn = eased((w - .53f) / .47f)
            val dockX = if (offer) fromX else toX
            val dockY = if (offer) fromY else toY
            val lipX = if (offer) toX else fromX
            val lipY = if (offer) toY else fromY
            x = dockX + (frontX - dockX) * across + (lipX - frontX) * turn * turn
            y = dockY + (lane - dockY) * eased(w * 4f) + (lipY - lane) * turn
        } else {
            val lift = if (reduced) 0f else min(min(fromY, toY) - radius, density * if (ball) 44f else 14f)
            x = fromX + (toX - fromX) * u
            y = fromY + (toY - fromY) * u - 4f * t * (1f - t) * lift
        }
        if (ball && !reduced) angle = t * if (offer) 320f else -235f
        scale = if (offer) 1f else .78f + .22f * u
    }

    private fun fly(dt: Float) {
        vy += 1530f * density * dt
        val prevX = x
        val prevY = y
        x += vx * dt
        y += vy * dt
        if (nearMouth) {
            caught()
            return
        }
        if (x < radius || x > width - radius) {
            vx *= -.62f
            x = x.coerceIn(radius, width - radius)
        }
        if (y < radius) {
            vy = abs(vy) * .56f
            y = radius
        }
        if (y >= floor && vy > 0f) {
            y = floor
            vy *= -.57f
            vx *= .74f
            rebounds++
        }
        val speed = max(1f, hypot(vx, vy))
        if (hitsCoat(x, y) || hitsCoat(x + radius * vx / speed, y + radius * vy / speed)) {
            x = prevX
            y = prevY
            vx *= -.61f
            vy *= -.48f
            rebounds++
        }
        angle += vx * dt * 57.3f / radius
        if (rebounds >= 4 || time > 1.6f) begin(Phase.MISSED)
    }
}
