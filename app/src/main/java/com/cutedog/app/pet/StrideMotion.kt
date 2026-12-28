package com.cutedog.app.pet

import kotlin.math.cos
import kotlin.math.sin

/** Offsets in the left-facing 512 px painting. Only air also moves the soles. */
internal data class StridePose(
    val dx: Float = 0f, val dy: Float = 0f, val roll: Float = 0f,
    val nod: Float = 0f, val lean: Float = 0f, val lift: Float = 0f,
    val ear: Float = 0f, val wag: Float = 0f, val shadow: Float = 0f, val air: Float = 0f,
    val frontFold: Float = 0f, val hindFold: Float = 0f,
)

/** The phase clock and contacts come from review2/gait/locomotion.py. No independent timer. */
internal object StrideMotion {
    private val neutral = StridePose()

    // Additional altitude outside the 512 px painting. The two pieces of
    // the forward jump share one parabola, including their join at frame 16.
    fun windowLift(name: String, frame: Float): Float = when (name) {
        "hop" -> 80f * arc(frame, 7f, 19f)
        "jump", "jump_takeoff" -> 65f * arc(frame, 9f, 21f)
        "land" -> 65f * arc(frame + 16f, 9f, 21f)
        "rebound" -> 32f * arc(frame, 5f, 13f) + 12f * arc(frame, 19f, 25f)
        else -> 0f
    }

    // The baked shoulder follows these parabolas. Only the change since the decoded
    // frame is added to the mesh, so integral frames and split landings stay aligned.
    fun height(name: String, f: Float): Float = when (name) {
        "jump", "jump_takeoff" -> 47.94f * arc(f, 9f, 21f)
        "land" -> 47.94f * arc(f + 16f, 9f, 21f)
        "hop" -> 61.11f * arc(f, 7f, 19f)
        "rebound" -> 27f * arc(f, 5f, 13f) + 11f * arc(f, 19f, 25f)
        else -> 0f
    }

    fun sample(name: String, frame: Float, count: Int): StridePose {
        if (count <= 0) return neutral
        val f = frame.coerceIn(0f, count.toFloat())
        val t = f / count
        return when (name) {
            "walk", "trot" -> stride(t, if (name == "walk") 0f else 1f)
            "walk_start" -> stride((f - count) / 24f, 0f, smooth(t),
                drive = pulse(t, .18f, .50f, .93f) - .55f * pulse(t, 0f, .16f, .36f))
            "walk_stop" -> stride(f / 24f, 0f, smooth(1f - t),
                drive = pulse(t, 0f, .36f, .78f) - .44f * pulse(t, .55f, .78f, 1f))
            "walk_to_trot", "trot_to_walk" -> {
                // Cubic Hermite, one complete stride. The seam velocities match 24 / 16 intervals.
                val faster = name == "walk_to_trot"
                val enter = count / (if (faster) 24f else 16f)
                val leave = count / (if (faster) 16f else 24f)
                val phase = smooth(t) + t * (1f - t) * ((1f - t) * enter - t * leave)
                stride(phase, if (faster) smooth(t) else smooth(1f - t))
            }
            "jump", "jump_takeoff" -> jump(f, 9f, 21f, 30f, 11.5f)
            "land" -> jump(16f + f, 9f, 21f, 30f, 11.5f)
            "hop" -> jump(f, 7f, 19f, 26f, 5.5f)
            "rebound" -> rebound(f)
            "pause" -> pause(t)
            "backstep" -> backstep(t)
            "slide_correct" -> brake(t)
            else -> neutral
        }
    }

    private fun stride(phase: Float, trot: Float, gain: Float = 1f, drive: Float = 0f): StridePose {
        // Hind plants at 0 and .50. Walking fore contacts follow by .235 of a cycle.
        // At a trot the opposite forefoot follows by only .015, so both ends compress together.
        val angle = (phase % 1f) * 6.2831853f
        val side = sin(angle)
        val sweep = 1f - cos(angle)
        val load = sin(2f * angle)
        val reach = 1f - cos(2f * angle)
        val release = sin(4f * angle)
        fun blend(walk: Float, jog: Float) = gain * (walk + (jog - walk) * trot)
        val shoulder = blend(-3.6f * load - .60f * reach + .92f * side + .52f * release,
            4.05f * load - .55f * reach + .72f * side + .38f * release)
        val hip = blend(3.35f * load - .35f * reach - .85f * side + .43f * release,
            3.1f * load + .73f * reach - .66f * side - .25f * release)
        // One small rotation across the source shoulder (191) and hip (365), pivot x=255.
        val roll = (hip - shoulder) / 174f
        return StridePose(
            dx = blend(2.1f * side - 1.3f * load, 1.7f * side - 1.8f * load) - 3.8f * drive,
            dy = shoulder + 64f * roll + 1.6f * drive,
            roll = roll - .017f * drive,
            nod = blend(-.024f * load + .009f * reach, .029f * load + .012f * reach) + .037f * drive,
            lean = blend(-1.85f * load - 1.4f * sweep, 1.4f * load - .81f * sweep) - 2.3f * drive,
            lift = blend(-1.45f * load + .62f * reach, -1.7f * load + .41f * reach),
            ear = blend(-2.8f * load + 1.5f * reach + side, 3.7f * load - 1.35f * reach) + 3f * drive,
            wag = blend(.116f * side - .023f * sweep + .016f * load,
                .103f * side - .027f * sweep + .025f * load) + .041f * drive,
        )
    }

    private fun backstep(t: Float): StridePose {
        // Rear near / front far step back first, returning to support at .46 / .52.
        val shift = pulse(t, 0f, .32f, .72f) + .72f * pulse(t, .53f, .77f, 1f)
        val plant = pulse(t, .30f, .51f, .68f) + .66f * pulse(t, .76f, .91f, 1f)
        val check = pulse(t, .04f, .22f, .58f) - .67f * pulse(t, .51f, .74f, .98f)
        return StridePose(dx = 5f * shift - 1.8f * plant, dy = 4.3f * plant - 2.6f * shift,
            roll = .023f * check, nod = .057f * shift - .039f * plant,
            lean = 5f * shift, lift = -2.8f * check, ear = 5f * plant - 3f * check,
            wag = -.13f * check + .04f * plant)
    }

    private fun pause(t: Float): StridePose {
        // Transfer weight onto the other three legs before the near forepaw rises (.15–.65).
        val gather = pulse(t, 0f, .19f, .51f)
        val alert = pulse(t, .06f, .39f, .76f)
        val plant = pulse(t, .56f, .70f, 1f)
        return StridePose(dx = 3.9f * gather - 3.2f * alert, dy = 2.1f * gather - 3f * alert + 3.5f * plant,
            roll = .022f * alert - .017f * plant, nod = .06f * alert - .032f * plant,
            lean = -5f * alert + 2.6f * plant, lift = -2f * alert,
            ear = -5.5f * gather + 3f * plant, wag = .12f * alert - .085f * plant)
    }

    private fun brake(t: Float): StridePose {
        // The paws skid until .52, then replant in two diagonal pairs at .75 and .97.
        val skid = pulse(t, 0f, .37f, .68f)
        val push = pulse(t, .44f, .64f, .81f)
        val step = pulse(t, .65f, .76f, .91f) - .55f * pulse(t, .77f, .89f, 1f)
        return StridePose(dx = -4.7f * skid + 3.2f * push, dy = 3.1f * skid - 3.8f * push + 2.7f * step,
            roll = -.024f * skid + .023f * push, nod = .075f * skid - .042f * push,
            lean = -4.7f * skid + 3.9f * push, lift = -2f * skid + 2.1f * step,
            ear = 5f * skid - 4f * push + 2.5f * step, wag = .08f * skid - .12f * push + .048f * step)
    }

    private fun jump(f: Float, takeoff: Float, contact: Float, end: Float, height: Float): StridePose {
        val gather = pulse(f, 0f, takeoff * .63f, takeoff)
        val spring = pulse(f, takeoff - 3.4f, takeoff + .5f, takeoff + 5.6f)
        val tuck = pulse(f, takeoff, (takeoff + contact) / 2f, contact)
        val brace = pulse(f, contact - 1.4f, contact + 1.55f, end - 1f)
        val settle = pulse(f, contact, contact + 3.15f, end)
        val recover = pulse(f, contact + 3f, end - 1.6f, end)
        val flight = arc(f, takeoff, contact)
        val foreReach = pulse(f, takeoff - 1f, takeoff + 3.3f, contact - .7f)
        val hindReach = pulse(f, takeoff + .6f, takeoff + 7.1f, contact + .7f)
        return StridePose(dx = 6.2f * gather - 4.2f * spring - 5f * brace + 2.4f * recover,
            dy = 9f * gather - 1.7f * spring + 7.6f * brace + 3.3f * settle - 3.8f * recover,
            roll = .039f * gather + .029f * spring - .052f * brace + .029f * settle,
            nod = -.079f * gather + .08f * spring - .025f * tuck + .062f * brace - .035f * recover,
            lean = -4.4f * spring - 3.1f * brace, lift = 2.7f * gather + 1.4f * tuck + 1.8f * brace,
            ear = -4.8f * gather + 7.2f * spring + 2f * tuck - 5.6f * brace + 4.2f * recover,
            wag = -.138f * gather + .105f * tuck - .112f * brace + .069f * recover,
            shadow = flight, air = height * flight, frontFold = foreReach, hindFold = hindReach)
    }

    private fun rebound(f: Float): StridePose {
        val squash = pulse(f, 0f, 4.6f, 8.4f) + .85f * pulse(f, 11.8f, 15.7f, 19.8f) +
            .43f * pulse(f, 24f, 27.8f, 34f)
        val spring = pulse(f, 3.3f, 6.2f, 10.5f) + .52f * pulse(f, 16f, 19.9f, 23f)
        val first = arc(f, 5f, 13f)
        val second = arc(f, 19f, 25f)
        val height = first + .44f * second
        return StridePose(dx = 3f * squash - 3.3f * spring, dy = 4.5f * squash - 2f * spring,
            roll = -.026f * squash + .027f * spring, nod = -.042f * squash + .064f * spring,
            lean = -3.1f * spring, lift = 1.7f * squash - 1.5f * height,
            ear = -4f * squash + 6f * spring, wag = -.085f * squash + .12f * height,
            shadow = .63f * height, air = 10f * height)
    }

    private fun smooth(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun pulse(t: Float, start: Float, peak: Float, end: Float): Float =
        if (t < peak) smooth((t - start) / (peak - start)) else smooth((end - t) / (end - peak))

    private fun arc(t: Float, start: Float, end: Float): Float {
        val u = ((t - start) / (end - start)).coerceIn(0f, 1f)
        return 4f * u * (1f - u)
    }
}
