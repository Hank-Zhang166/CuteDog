package com.cutedog.app.pet

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Additional performance on the existing whole-dog drawings, in left-facing source pixels.
 * The muzzle is part of the skull. A positive pitch raises the nose. */
internal data class ExpressionPose(
    val lean: Float = 0f, val lift: Float = 0f, val nod: Float = 0f,
    val ear: Float = 0f, val wag: Float = 0f,
    val dx: Float = 0f, val dy: Float = 0f, val roll: Float = 0f, val shoulder: Float = 0f,
)

internal object ExpressionMotion {
    private const val TAU = 6.2831853f
    private val neutral = ExpressionPose()
    // Extrema measured on the original plume. It reverses direction at unequal intervals.
    private val sweeps = floatArrayOf(3f, 9.5f, 15.4f, 22.6f, 29.2f, 38.3f, 46.4f, 55.3f, 61.8f, 69.1f, 75f)

    private fun wagAt(frame: Float): Float {
        var i = 0
        while (i < sweeps.lastIndex - 1 && frame > sweeps[i + 1]) i++
        val phase = i + (frame - sweeps[i]) / (sweeps[i + 1] - sweeps[i])
        return cos(TAU * .5f * phase)
    }

    private fun ease(v: Float): Float {
        val u = v.coerceIn(0f, 1f)
        return u * u * (3f - 2f * u)
    }

    /** The stage clock is used only for breathing. Choreography is locked to decoded frames. */
    fun sample(name: String, frame: Float, count: Int, clock: Float): ExpressionPose {
        val t = (frame / count).coerceIn(0f, 1f)
        fun hold(start: Float, peak: Float, release: Float, end: Float) =
            ease((t - start) / (peak - start)) * ease((end - t) / (end - release))
        fun beat(at: Float, width: Float) = ease(1f - abs(t - at) / width)
        val env = hold(0f, .15f, .80f, 1f)
        val phase = TAU * t
        // The ear anticipates the turn. The rib cage follows after the head commits.
        val alert = -7.4f * beat(.103f, .10f) + 4.4f * beat(.26f, .13f) - 4.2f * beat(.68f, .115f)
        val reach = hold(.04f, .32f, .64f, .975f)
        val carry = hold(.13f, .44f, .67f, 1f)
        val sweep = sin(phase * 1.65f - 1.1f) * env
        val leanIn = hold(.02f, .27f, .32f, .54f)
        val answer = hold(.43f, .63f, .69f, .955f)
        return when (name) {
            "stand", "breathe" -> {
                // Short intake, longer exhale. A scent catches the ears, then
                // the muzzle, and finally shifts the weight towards the toes.
                val gain = ease(frame / 5f) * ease((count - frame) / 5f)
                val phaseAir = clock * (TAU * 91f / 300f) + .21f * sin(clock * (TAU * 23f / 300f))
                val breath = sin(phaseAir + .27f * sin(phaseAir)) * gain
                val rib = sin(phaseAir + .34f + .27f * sin(phaseAir)) * gain
                val listening = hold(.04f,.18f,.26f,.43f) - .81f * hold(.52f,.68f,.74f,.98f)
                val sniff = beat(.55f,.072f) + .68f * beat(.664f,.059f)
                val step = hold(.41f,.625f,.713f,.96f)
                val flick = beat(.076f,.052f) - .43f * beat(.143f,.048f) + .79f * beat(.76f,.054f)
                val air = if (name == "breathe") 1.28f else 1f
                ExpressionPose(5.6f * listening - 3f * sniff, -3.3f * breath * air + 3f * sniff,
                    .078f * listening - .032f * sniff + .015f * breath, -9f * flick + 1.7f * rib,
                    .117f * sweep + .092f * flick + .052f * breath, -4.2f * step + 2f * listening,
                    -2.8f * rib + 2.2f * step, .01f * listening, -3.5f * rib * air + 2f * step)
            }
            "blink" -> ExpressionPose(1.7f * env, 2.8f * beat(.49f,.43f), -.042f * env,
                3.9f * beat(.62f,.37f), .042f * env)
            "tilt" -> {
                val tip = hold(0f,.29f,.44f,.73f) - .51f * hold(.49f,.72f,.76f,1f)
                ExpressionPose(7f * tip, -4f * tip, .183f * tip, -6f * tip + 2f * sweep,
                    .116f * sweep, -2f * carry, 1f * answer)
            }
            "look_left", "look_right" -> {
                val side = if (name == "look_left") -1f else 1f
                val turn = reach + .17f * beat(.30f,.125f) - .11f * beat(.83f,.12f)
                ExpressionPose(side * 13f * turn, -4.5f * leanIn + 3f * answer,
                    side * .083f * turn + .035f * leanIn, alert, .095f * sweep,
                    1.5f * side * carry, 0f, 0f, -1.4f * carry)
            }
            "look_around", "seek", "follow" -> {
                val turn = when (name) {
                    "look_around" -> -hold(0f,.135f,.255f,.42f) + hold(.32f,.565f,.76f,1f)
                    "seek" -> hold(0f,.245f,.315f,.50f) - hold(.37f,.56f,.70f,1f)
                    else -> -.65f * beat(.13f,.13f) + hold(.18f,.39f,.52f,.76f) - .46f * beat(.84f,.16f)
                }
                val dip = if (name == "seek") hold(.36f,.52f,.71f,.94f) else beat(.36f,.16f)
                ExpressionPose(13.5f * turn, 10f * dip - 6f * abs(turn), .088f * turn - .06f * dip,
                    alert + 4.8f * beat(.415f,.089f), .125f * sweep,
                    if (name == "look_around") 0f else 3f * turn, 0f, 0f, 2f * dip)
            }
            "curious", "focus" -> {
                val curious = name == "curious"
                val sniff = beat(.38f,.105f) + .66f * beat(.578f,.10f)
                ExpressionPose(if (curious) 7f * reach else -13f * reach - 3f * sniff,
                    4f * sniff - 4f * reach, (if (curious) .158f else -.063f) * reach - .043f * sniff,
                    alert, .116f * sweep, -4.5f * carry, 3f * carry, -.014f * carry)
            }
            "call", "expect" -> {
                val call = name == "call"
                val pop = beat(.156f,.155f)
                val eager = leanIn + .82f * answer
                ExpressionPose(if (call) 9f * reach else -8f * reach,
                    -7f * pop - 3f * eager, .126f * pop + .055f * eager, alert,
                    .17f * sin(phase * 2.6f - 1.3f) * env, -4f * carry,
                    3.9f * beat(.075f,.074f) - 3.6f * eager, .014f * carry)
            }
            "happy", "excited" -> {
                val high = name == "excited"
                val down = beat(.13f,.126f) + .79f * beat(.45f,.145f) + .53f * beat(.79f,.112f)
                val up = if (high) beat(.27f,.14f) + .8f * beat(.62f,.15f)
                    else beat(.36f,.196f) + .53f * beat(.742f,.16f)
                val bounce = up - .8f * down
                ExpressionPose(-5f * leanIn + 4f * answer, -4.5f * bounce, .078f * bounce + .03f * sweep,
                    6f * bounce, (if (high) .196f * cos(phase * 4.2f - .94f) else .215f * sin(phase * 2.65f - .8f)) * env,
                    -4.6f * sweep, -6.7f * bounce, .023f * bounce, -1.8f * up)
            }
            "request_pet", "pet_head", "nuzzle", "cuddle", "soothe" -> {
                val pet = name == "pet_head"
                val ask = name == "request_pet"
                val press = leanIn + .72f * answer
                val rub = when (name) {
                    "nuzzle" -> leanIn - .82f * beat(.52f,.156f) + .57f * beat(.73f,.17f)
                    "cuddle" -> reach - .42f * beat(.51f,.15f)
                    "soothe" -> .82f * reach + .23f * sin(phase * 2f) * env
                    "request_pet" -> .75f * leanIn - answer
                    else -> leanIn - .60f * beat(.47f,.16f) + .8f * answer
                }
                val release = beat(.835f,.143f)
                ExpressionPose((if (ask) -8f else -10.8f) * press + 3.1f * release,
                    (if (pet) 9f else 6.8f) * rub - 3f * release,
                    (if (pet) -.14f else -.112f) * rub + .037f * release,
                    7.2f * rub - 5.9f * beat(.82f,.105f),
                    .174f * sin(phase * (if (ask) 3.15f else 2.15f) - .96f) * env,
                    -6.7f * carry, 4.3f * rub, -.021f * rub, 3.4f * press)
            }
            "shy", "startled", "relax", "sleepy" -> {
                val startle = name == "startled"
                val shy = name == "shy"
                val flinch = if (startle) beat(.151f,.15f) else 0f
                val bow = when (name) {
                    "shy" -> reach + .17f * beat(.31f,.12f)
                    "startled" -> .47f * carry - flinch
                    "sleepy" -> .78f * reach + .27f * beat(.71f,.12f) - .32f * beat(.814f,.105f)
                    else -> .83f * carry + .24f * leanIn
                }
                ExpressionPose((if (shy) 8f else -4f) * bow + 5f * flinch, 7.4f * bow,
                    -.122f * bow, 5.8f * bow - 2.1f * flinch, .09f * sweep - .14f * flinch,
                    if (shy) 5f * carry else 6f * flinch, 4.5f * bow, -.013f * bow, 2f * bow)
            }
            "tail_wag" -> {
                val wag = wagAt(frame) * hold(0f,.103f,.875f,1f)
                val hips = wagAt(frame + 1.68f) * hold(0f,.086f,.835f,1f)
                ExpressionPose(-5.6f * leanIn, -3f * answer, .068f * leanIn + .04f * answer,
                    alert, .345f * wag, -4.7f * hips, 1.5f * hips, -.017f * hips, -2f * hips)
            }
            "play_ball", "treat" -> {
                // Nothing near the prop moves during contact. The ears and plume react to the catch.
                val ball = name == "play_ball"
                val caught = if (ball) beat(.45f,.069f) + beat(.65f,.064f) else beat(.384f,.07f) + beat(.57f,.07f)
                val chew = if (ball) 0f else hold(.62f,.67f,.80f,.86f) * sin(phase * 13.8f)
                ExpressionPose(0f, 2.8f * chew, -.024f * chew, -5.6f * caught + 3.9f * sweep,
                    (.178f + .069f * caught) * sin(phase * (if (ball) 7f else 5.8f) - .48f) * env,
                    shoulder = -3.8f * caught)
            }
            else -> neutral
        }
    }
}
