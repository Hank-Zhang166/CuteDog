package com.cutedog.app.pet

/** Offsets in the original 512 px drawing. Positive y is down, rotations are clockwise radians. */
internal data class CarePose(
    val dx: Float = 0f, val dy: Float = 0f, val roll: Float = 0f,
    val nod: Float = 0f, val lean: Float = 0f, val lift: Float = 0f,
    val ear: Float = 0f, val wag: Float = 0f, val shoulder: Float = 0f,
    val pivotX: Float = 171f, val pivotY: Float = 218f,
    val tailX: Float = 357f, val tailY: Float = 225f, val earTop: Float = 78f,
)

/**
 * Secondary weight, gaze and ear motion over the authored 24 Hz posture tracks.
 * Sample the same clock as the original paws and jaw, including fractional frames.
 * All envelopes land at zero speed. Low silhouettes use fixed pose landmarks so a
 * passing paw or folded ear cannot move the pivot of the whole head.
 */
internal object CareMotion {
    fun sample(name: String, frame: Float, count: Int): CarePose {
        val t = (frame / count.coerceAtLeast(1)).coerceIn(0f, 1f)
        return when (name) {
            "sit", "stand_up" -> seat(t, name == "stand_up")
            "lie" -> lower(t * 43f)
            "lie_to_stand" -> lower(t * 42f, rising = true)
            "stretch" -> lower(t * 63f, stretching = true)
            "side_lie", "side_to_lie" -> side(if (name == "side_lie") t else 1f - t)
            "curl", "uncurl" -> curl(if (name == "curl") t else 1f - t)
            "fall_asleep" -> if (t * 56f < 37f) curl(t * 56f / 37f) else
                rest((t * 56f - 37f) / 19f, sleeping = true)
            "wake" -> wake(t * 57f)
            "belly_up" -> belly(t * 109f)
            "wave" -> wave(t * 64f)
            "groom" -> groom(t * 125f)
            "scratch" -> scratch(t * 83f)
            "lick_paw" -> lick(t * 213f)
            "yawn" -> yawn(t * 64f)
            "turn", "turn_to_left" -> turn(t * 57f, name == "turn_to_left")
            "sit_idle", "lie_idle" -> attentive(t, name == "lie_idle")
            "side_lie_idle", "curl_idle", "sleep" -> rest(t, name == "sleep", name == "side_lie_idle")
            else -> CarePose()
        }
    }

    private fun ease(f: Float, start: Float, end: Float): Float {
        val x = ((f - start) / (end - start)).coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    private fun beat(f: Float, start: Float, top: Float, end: Float) =
        if (f < top) ease(f, start, top) else 1f - ease(f, top, end)

    private fun hold(f: Float, start: Float, top: Float, release: Float, end: Float) =
        ease(f, start, top) * (1f - ease(f, release, end))

    private fun seat(t: Float, rising: Boolean, gain: Float = 1f): CarePose {
        // The haunches settle behind the paws. Rising needs a stronger forward rock.
        val fold = ease(if (rising) 1f - t else t, .08f, .92f)
        val rock = gain * beat(t, 0f, if (rising) .26f else .16f, .55f)
        val swing = gain * beat(t, .12f, .55f, .85f)
        val settle = gain * beat(t, .57f, .80f, 1f)
        val motion = if (rising) -swing else swing
        return CarePose(
            dx = (if (rising) -4.3f else -2.4f) * rock + 2.8f * motion + 1.4f * settle,
            dy = 2.9f * rock + 2f * motion - 2f * settle,
            roll = .022f * motion - .012f * rock,
            nod = -.039f * rock + .032f * swing - .024f * settle,
            lean = -2.7f * rock + 1.8f * swing, lift = -2f * swing + 1.8f * settle,
            ear = 3.6f * swing - 3.3f * settle, wag = .054f * motion * (1f - fold),
            shoulder = 2.2f * rock - 1.8f * settle,
            pivotX = 171f + 15f * fold, pivotY = 218f - 2f * fold,
            tailX = 357f - 12f * fold, tailY = 225f + 127f * fold
        )
    }

    private fun lower(f: Float, rising: Boolean = false, stretching: Boolean = false): CarePose {
        // Stand -> bow -> tucked hocks -> lie. The stretch holds the bow for 25 frames.
        val bow: Float
        val tucked: Float
        val flat: Float
        val end: Float
        when {
            stretching -> {
                end = 63f
                bow = hold(f, 0f, 18f, 43f, end)
                tucked = 0f
                flat = 0f
            }
            rising -> {
                end = 42f
                bow = 1f - ease(f, 24f, end)
                tucked = 1f - ease(f, 12f, 24f)
                flat = 1f - ease(f, 0f, 12f)
            }
            else -> {
                end = 43f
                bow = ease(f, 0f, 16f)
                tucked = ease(f, 16f, 29f)
                flat = ease(f, 29f, end)
            }
        }
        val takeWeight = beat(f, 0f, 6f, 14f)
        val press = when {
            stretching -> beat(f, 7f, 21f, 35f) + .82f * beat(f, 26f, 39f, 53f)
            rising -> beat(f, 13f, 23f, 32f)
            else -> beat(f, 7f, 16f, 27f)
        }
        val release = beat(f, end - 18f, end - 8f, end)
        val bounce = beat(f, end - 9f, end - 4f, end)
        val reach = if (stretching) 1.32f * press else press
        return CarePose(
            dx = -2.8f * takeWeight - 3.2f * reach + 2f * release,
            dy = 2f * takeWeight + 2.5f * reach - 2.8f * release + 1.9f * bounce,
            roll = -.018f * reach + .012f * release,
            nod = -.035f * takeWeight + .036f * press + .039f * release - .026f * bounce,
            lean = -3.4f * reach + 1.7f * bounce,
            lift = -2.4f * release + 1.7f * bounce,
            ear = 3.5f * takeWeight - 3.7f * press + 3.2f * bounce,
            wag = .066f * (takeWeight - press + release),
            shoulder = 2.4f * press - 2.1f * release,
            pivotX = 171f + 5f * bow - 9f * flat,
            pivotY = 218f + 139f * bow - 19f * tucked - 34f * flat,
            earTop = 78f + 150f * bow - 23f * tucked - 37f * flat,
            tailX = 357f + 38f * bow - 36f * tucked, tailY = 225f - 24f * bow + 54f * tucked + 45f * flat
        )
    }

    private fun side(t: Float): CarePose {
        val down = ease(t, .09f, .83f)
        val lean = beat(t, 0f, .37f, .71f)
        val sink = beat(t, .28f, .66f, 1f)
        val settle = beat(t, .63f, .81f, 1f)
        return CarePose(
            dx = -3f * lean + 1.8f * settle, dy = 2.4f * sink - 1.4f * settle,
            roll = -.014f * lean, nod = -.042f * lean,
            lean = -2.5f * lean, ear = 3.8f * sink - 2.2f * settle,
            shoulder = 2.6f * sink - 1.7f * settle,
            pivotX = 167f - 25f * down, pivotY = 304f + 50f * down, earTop = 168f + 94f * down
        )
    }

    private fun curl(t: Float): CarePose {
        val tuck = ease(t, .07f, .89f)
        val reach = beat(t, 0f, .36f, .82f)
        val sink = beat(t, .38f, .72f, 1f)
        return CarePose(
            dx = 3.2f * reach - 1.6f * sink, dy = -2.4f * reach + 1.6f * sink,
            roll = .011f * reach, nod = .021f * reach, ear = -2.3f * reach + 2.7f * sink,
            shoulder = -1.8f * reach + 1.5f * sink,
            pivotX = 142f + 45f * tuck, pivotY = 354f - 11f * tuck, earTop = 262f - 4f * tuck
        )
    }

    private fun wake(f: Float): CarePose {
        if (f >= 36f) return side((57f - f) / 21f)
        if (f >= 14f) return curl((36f - f) / 22f)
        val inhale = beat(f, 0f, 9f, 14f)
        return CarePose(dy = -2f * inhale, shoulder = -1.5f * inhale,
            ear = -4f * beat(f, 0f, 4f, 9f) + 1.5f * beat(f, 5f, 9f, 14f),
            pivotX = 187f, pivotY = 343f, earTop = 258f)
    }

    private fun attentive(t: Float, low: Boolean): CarePose {
        val inhale = beat(t, 0f, .37f, 1f)
        val alert = beat(t, .08f, .27f, .61f)
        val relax = beat(t, .40f, .73f, 1f)
        val head = (alert - .65f * relax) * if (low) .70f else 1f
        return CarePose(
            dx = -1.4f * alert + .8f * relax, dy = -1.9f * inhale,
            nod = .044f * head, lean = -2.7f * head, lift = -1.7f * head,
            ear = -4.2f * beat(t, .08f, .16f, .26f) + 2.3f * beat(t, .19f, .27f, .38f),
            shoulder = -1.7f * inhale,
            pivotX = if (low) 167f else 186f, pivotY = if (low) 304f else 216f,
            earTop = if (low) 168f else 78f
        )
    }

    private fun rest(t: Float, sleeping: Boolean, side: Boolean = false): CarePose {
        val breath = beat(t, 0f, .36f, 1f)
        val twitch = beat(t, .54f, .61f, .72f) - .4f * beat(t, .63f, .72f, .85f)
        return CarePose(
            dx = -.8f * breath, dy = -2.1f * breath, shoulder = -1.8f * breath,
            ear = (if (sleeping) -.9f else -2.6f) * twitch,
            pivotX = if (side) 142f else 187f, pivotY = if (side) 354f else 343f,
            earTop = if (side) 262f else 258f
        )
    }

    private fun wave(f: Float): CarePose {
        if (f < 8f) return seat(f / 8f, false, .42f)
        if (f > 56f) return seat((f - 56f) / 8f, true, .42f)
        // Transfer the centre of mass above both hind paws. Counter the
        // forelimbs with the pelvis, then absorb the return on bent knees.
        val balance = hold(f, 8f, 16f, 46f, 56f)
        val upright = hold(f, 21f, 27f, 38f, 43f)
        val preload = beat(f, 13f, 20f, 25f)
        val spring = beat(f, 20f, 26f, 31f)
        val hello = beat(f, 26f, 31.6f, 37f)
        val lag = beat(f, 31f, 36.3f, 41f)
        val setDown = beat(f, 39f, 44f, 49f)
        return CarePose(
            dx = 5.7f * balance - 6f * hello + 3.7f * lag,
            dy = 6.4f * preload - 4.3f * spring + 3.6f * lag + 7.9f * setDown,
            roll = .021f * balance - .057f * hello + .033f * lag,
            nod = .042f * spring - .073f * hello + .056f * lag,
            lean = -3.1f * lag + 2f * hello, ear = 4.5f * spring - 4f * hello + 3.4f * setDown,
            wag = .092f * (spring - hello + lag - setDown),
            shoulder = -1.7f * hello + 1.9f * setDown,
            pivotX = 186f + 12f * balance + 28f * upright,
            pivotY = 216f - 57f * upright, earTop = 78f - 54f * upright,
            tailX = 345f - 24f * upright, tailY = 352f - 30f * upright
        )
    }

    private fun scratch(f: Float): CarePose {
        // Toe reaches the ear on 38, 45 and 52. Let the whole upper body yield
        // just afterwards, with no independent neck motion during contact.
        val brace = hold(f, 3f, 29f, 57f, 80f)
        val pressure = beat(f, 36f, 39f, 43f) + .92f * beat(f, 43f, 46f, 50f) +
            .78f * beat(f, 50f, 53f, 57f)
        val tilt = beat(f, 6f, 23f, 34f)
        val recover = beat(f, 57f, 71f, 83f)
        return CarePose(
            dx = -3.2f * brace - 1.4f * pressure + 1.5f * recover,
            dy = 1.8f * brace - 1.6f * pressure - 1.5f * recover,
            roll = -.014f * brace + .009f * pressure,
            nod = .042f * tilt - .041f * recover, lean = 2.8f * tilt - 2.4f * recover,
            ear = 3.8f * tilt + 3.2f * pressure - 4.6f * beat(f, 57f, 63f, 72f),
            shoulder = 1.4f * brace, pivotX = 186f, pivotY = 216f
        )
    }

    private fun groom(f: Float): CarePose {
        if (f < 22f) return seat(f / 22f, false)
        if (f > 103f) return seat((f - 103f) / 22f, true)
        val look = beat(f, 22f, 35f, 48f)
        val fold = hold(f, 31f, 48f, 75f, 96f)
        val stroke = beat(f, 48f, 53f, 61f) + .84f * beat(f, 62f, 67f, 75f)
        val release = beat(f, 76f, 91f, 103f)
        // Both combing strokes carry the muzzle and shoulder as one.
        return CarePose(
            dx = 2.8f * look + 3.6f * fold + 1.9f * stroke - 2.6f * release,
            dy = -2.1f * look + 1.9f * fold + 2f * stroke - 2.4f * release,
            roll = .019f * fold + .012f * stroke - .013f * release,
            nod = .047f * look - .035f * release,
            lean = 2.5f * look - 2f * release,
            ear = -4f * look + 2.6f * stroke + 3.4f * release,
            shoulder = -1.5f * look - 1.8f * release,
            pivotX = 186f + 44f * fold, pivotY = 216f + 32f * fold, earTop = 78f + 32f * fold
        )
    }

    private fun lick(f: Float): CarePose = when {
        // The exact same lie and roll clips bracket the 72-frame tongue pass.
        f < 43f -> lower(f)
        f < 71f -> side((f - 43f) / 28f)
        f > 171f -> lower(f - 171f, rising = true)
        f > 143f -> side((171f - f) / 28f)
        else -> {
            val press = beat(f, 84f, 90f, 96f) + .92f * beat(f, 96f, 102f, 109f) +
                .87f * beat(f, 110f, 117f, 125f)
            val steady = hold(f, 71f, 83f, 123f, 143f)
            // At ground level leave the jaw, tongue and front paw registered.
            CarePose(dx = -1.8f * steady, dy = 1.8f * press - 1.2f * steady,
                roll = -.009f * press, shoulder = 1.5f * press,
                ear = -3f * beat(f, 74f, 80f, 89f) + 2.1f * press,
                pivotX = 142f, pivotY = 354f, earTop = 262f)
        }
    }

    private fun yawn(f: Float): CarePose {
        val inhale = hold(f, 4f, 27f, 36f, 54f)
        val open = beat(f, 10f, 36f, 55f)
        val release = beat(f, 43f, 54f, 64f)
        return CarePose(
            dx = 2.6f * inhale - 2.1f * release, dy = -3.8f * inhale + 2.7f * release,
            roll = .013f * open, nod = .064f * open - .045f * release,
            lean = 2.6f * open - 1.8f * release, lift = -1.9f * open + 1.4f * release,
            ear = 4.8f * inhale - 3.6f * beat(f, 49f, 57f, 64f),
            shoulder = -3.1f * inhale + 1.9f * release, pivotX = 186f, pivotY = 216f
        )
    }

    private fun belly(f: Float): CarePose {
        val roll = beat(f, 0f, 16f, 37f) - beat(f, 70f, 93f, 109f)
        val onBack = hold(f, 4f, 37f, 70f, 105f)
        val kick = beat(f, 35f, 43f, 52f) - .87f * beat(f, 49f, 58f, 69f)
        return CarePose(
            dx = -3.1f * roll + 2.7f * kick, dy = -2.2f * onBack + 1.6f * kick,
            roll = .024f * roll - .019f * kick,
            nod = -.023f * roll + .018f * kick, shoulder = 1.8f * kick,
            pivotX = 142f - 9f * onBack, pivotY = 354f - 7f * onBack, earTop = 262f
        )
    }

    private fun turn(f: Float, reverse: Boolean): CarePose {
        // turn_to_left uses the artwork in reverse time. The parent mesh has
        // already normalised its right-facing entry, so reverse the lateral forces.
        val u = if (reverse) 57f - f else f
        val sign = if (reverse) -1f else 1f
        val rock = beat(u, 0f, 8f, 19f) - beat(u, 33f, 44f, 57f)
        val shift = beat(u, 10f, 19f, 27f) - beat(u, 25f, 33f, 42f)
        val load = beat(u, 0f, 6f, 13f) + beat(u, 19f, 26f, 33f) + beat(u, 43f, 51f, 57f)
        val glance = beat(f, 0f, 5f, 15f)
        return CarePose(
            dx = sign * (3.6f * shift - 2.3f * rock), dy = 2.5f * load - 2.1f * (rock * rock),
            roll = sign * (.022f * shift - .013f * rock),
            nod = .032f * glance, ear = -3.1f * glance,
            pivotX = 171f + 170f * ease(f, 0f, 57f)
        )
    }
}
