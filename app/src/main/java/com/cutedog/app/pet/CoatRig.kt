package com.cutedog.app.pet

import com.cutedog.app.pet.animation.ClipHeading
import com.cutedog.app.pet.animation.CoatMotion
import com.cutedog.app.pet.animation.FrameClip
import kotlin.math.*

/**
 * Small secondary rotations on the original, connected 512 px coat. The neck, tail
 * and ears have separate pivots. No second face/limb texture and no opacity mixing.
 * The same projected vertices are retained by PointerGaze for inverse touch tests.
 */
internal class CoatRig {
    private var contact: PetPart? = null
    private var pressedAt = 0.0
    private var releasedAt = 0.0
    private var xAtPress = 0f
    private var yAtPress = 0f
    private var held = false
    private var clock = 0.0
    val responding get() = contact != null
    var shadowLift = 0f
        private set

    /** Reversible visual response only. The tap arbiter still owns menu, sound and growth. */
    fun press(part: PetPart, u: Float, v: Float, now: Double) {
        contact = part
        xAtPress = u * 512f
        yAtPress = v * 512f
        pressedAt = now
        held = true
    }

    fun release(now: Double) {
        if (!held) return
        held = false
        releasedAt = max(now, pressedAt + .09)
    }

    fun cancel() { contact = null; held = false }

    fun update(now: Double) {
        clock = now
        if (!held && now - releasedAt > .53) contact = null
    }

    // The locomotion skeleton, overlapping silhouettes and prop contacts are
    // authored together. Do not estimate extra motion from their outlines.
    fun canAnimate(clip: FrameClip): Boolean {
        val id = clip.variantOf ?: clip.id
        return id !in locked && (id !in gaitClips || responding)
    }

    /** Follow through the settling bridge; a moving hand must not snap the neck back mid-stroke. */
    fun projectGaze(clip: FrameClip) = (clip.phaseEntry?.sourceClip ?: clip.id) in gazeClips

    /** Applies the rig once after projecting any live pointer gaze into the same mesh. */
    fun pose(gaze: PointerGaze, regions: PetTouchRegions, motion: CoatMotion?, clip: FrameClip,
             frame: Int, fraction: Float, side: Float) {
        val name = clip.variantOf ?: clip.id
        val entry = clip.phaseEntry
        val f = frame + fraction
        val t = f / clip.frames.size
        val mirrored = clip.heading == ClipHeading.RIGHT
        val sign = if (mirrored) -1f else 1f
        val protectedProp = name == "treat"
        val standing = name in standingClips || entry != null
        val gait = name in gaitClips
        val flight = name == "jump" || name == "land" || name == "jump_takeoff" || name == "hop"
        val rest = name in restingClips
        val lying = rest || name in lowClips
        val head = regions.bounds(clip.id, frame, PetPart.HEAD)
        val tail = regions.bounds(clip.id, frame, PetPart.TAIL)
        val headX = if (standing || gait || flight || protectedProp || head == null) 171f
            else (if (mirrored) 512f - (head.left + head.right) * .5f else (head.left + head.right) * .5f) + 14f
        val headTop = when {
            flight -> head?.top ?: 78f
            standing || gait || protectedProp -> 78f
            else -> head?.top ?: 78f
        }
        val headY = headTop + if (rest) 86f else 140f
        val tailX = if (standing || gait || flight || protectedProp || tail == null) 357f
            else (if (mirrored) 512f - (tail.left + tail.right) * .5f else (tail.left + tail.right) * .5f)
        val tailY = if (standing || gait || protectedProp || tail == null) 225f else tail.bottom.coerceAtMost(410f)
        val phase = t * TAU
        val env = smooth(t / .18f) * smooth((1f - t) / .18f)
        fun beat(at: Float, span: Float) = smooth(1f - abs(t - at) / span)
        // Asymmetric inspiration / release. Slow body movement is independent of fast alert ears.
        val time = (clock % 300.0).toFloat()
        val breath = if (rest) sin(TAU * time * .26f) else sin(TAU * time * .34f + .23f * sin(TAU * time * .09f))
        val twitch = (time + .4f * sin(TAU * time * .06f)) % 5f
        val earBeat = smooth(1f - abs(twitch - .48f) / .14f) - .48f * smooth(1f - abs(twitch - .69f) / .15f)
        val age = max(.0, clock - pressedAt).toFloat()
        val returnAge = if (held) 0f else max(.0, clock - releasedAt).toFloat()
        val response = if (responding) (1f - exp(-age * 30f)) * exp(-returnAge * 8.4f) *
            cos(9f * returnAge) * (1f - smooth(returnAge / .53f)) else 0f
        val pressHead = if (contact == PetPart.HEAD) response else 0f
        val pressBody = if (contact == PetPart.BODY) response else 0f
        val pressPaw = if (contact == PetPart.PAW) response else 0f
        val pressTail = if (contact == PetPart.TAIL) response else 0f
        val touchX = if (mirrored) 512f - xAtPress else xAtPress
        val front = touchX < 258f
        val rooted = standing || gait || flight || name in uprightClips
        var nod = 0f
        var lean = 0f
        var lift = 0f
        var ear = 0f
        var wag = 0f
        var shoulder = 0f
        shadowLift = 0f
        when {
            gait -> Unit // The authored stride already includes the entire spine.
            flight -> {
                val u = if (name == "hop") t else (f + if (name == "land") 16 else 0) / 30f
                val spring = sin(TAU * u) * sin(PI.toFloat() * u)
                val landing = smooth(1f - abs(u - .765f) / .15f)
                shadowLift = smooth(1f - abs(u - .5f) / .26f)
                ear = 6f * spring - 4f * landing
                wag = -.085f * spring
                nod = .036f * spring - .028f * landing
                lift = 3.2f * landing
            }
            protectedProp -> {
                ear = -4.8f * beat(.19f,.17f) + 2f * sin(phase * 4f) * env
                wag = .104f * sin(phase * 4.5f - .8f) * env
            }
            name == "rebound" || name == "backstep" || name == "slide_correct" || name == "pause" -> {
                val beats = if (name == "rebound") 2f else 1f
                ear = 4f * sin(phase * beats - 1f) * env
                nod = -.041f * sin(phase * beats) * env
                wag = .09f * sin(phase * beats - 1.3f) * env
                lean = 3.5f * sin(phase) * env
            }
            name in lookingClips -> {
                val direction = if (name == "look_right" || name == "follow") 1f else -1f
                val reach = smooth(t/.24f) * smooth((1f-t)/.25f)
                val search = if (name == "look_around" || name == "seek") cos(phase - 1.15f) else 1f
                ear = -6.4f * beat(.105f, .105f) + 3.4f * beat(.30f,.14f) - 4f * beat(.64f,.13f)
                nod = (.054f * search + .018f * sin(phase*2f)) * reach
                lean = direction * (6f * search + 1.5f * sin(phase)) * reach
                lift = -3.7f * beat(.23f,.23f) + 3.2f * beat(.68f,.23f)
                wag = .057f * sin(phase * 1.5f - 1.3f) * env
            }
            name in affectionClips -> {
                val friendly = name == "happy" || name == "excited" || name == "request_pet"
                val beat = beat(.24f,.23f) + .71f * beat(.61f,.25f)
                lean = (if (friendly) -4.6f else -5.7f) * beat
                nod = (if (friendly) .036f else -.028f) * beat
                ear = (if (friendly) -4f else 3.5f) * beat
                shoulder = (if (friendly) -2.2f else 2.7f) * beat
                wag = (if (friendly) .111f else .078f) * sin(phase * (if (friendly) 2.5f else 1.8f) - .88f) * env
            }
            name == "tail_wag" -> {
                nod = .04f * beat(.16f,.16f) + .031f * beat(.6f,.21f)
                lean = -3.5f * beat(.22f,.19f)
                ear = -4.2f * beat(.125f,.12f) + 3.1f * beat(.54f,.14f)
                shoulder = 1.7f * sin(phase * 3f) * env
            }
            name == "stand" || name == "breathe" || entry != null || name == "sit_idle" || name == "lie_idle" -> {
                val gain = if (entry != null) {
                    if (entry.sourceClip == "tail_wag") 0f else smooth(1f - t)
                } else smooth(f / 6f) * smooth((clip.frames.size - f) / 6f)
                nod = .024f * sin(TAU * .23f * time) * gain
                lean = -2.1f * sin(TAU * .17f * time) * gain
                ear = -6.1f * earBeat * gain
                if (standing) wag = (.043f * sin(TAU * time * .42f) + .075f * earBeat) * gain
            }
            rest -> {
                shoulder = -1.4f * breath * env
                ear = if (name == "sleep") 0f else 1.6f * earBeat * env
            }
            else -> {
                ear = (if (name == "startled") -5.5f else 3.4f) * sin(phase + .3f) * env
                lift = 2.1f * sin(phase - .6f) * env
                nod = if (name == "blink") -.018f * env else .024f * sin(phase) * env
            }
        }
        val contactGain = if (lying) .57f else 1f
        if (!protectedProp) {
            lift += contactGain * (8.2f * pressHead - 3.4f * pressBody + 3.6f * pressPaw - 4f * pressTail)
            nod += contactGain * (-.057f * pressHead + .046f * pressBody - .067f * pressPaw + .05f * pressTail)
            lean += contactGain * (-2.8f * pressHead - 5f * pressBody + (if (front) -5f else 5f) * pressPaw)
            shoulder += 6.1f * pressBody + 2f * pressHead - 2f * pressPaw
        }
        ear += 6.6f * pressHead - 3.5f * pressPaw - 4f * pressTail
        if (!lying && tail != null) {
            wag += .156f * pressTail - .078f * pressBody + .064f * pressHead
            if (contact == PetPart.TAIL) wag += .084f * sin(27f * age) * exp(-returnAge * 6f) * smooth(age/.09f) * smooth(1f - returnAge/.53f)
        }
        val respiration = when {
            entry != null -> smooth(1f - t)
            name in idleClips -> smooth(f / 6f) * smooth((clip.frames.size - f) / 6f)
            else -> env
        }
        if (!protectedProp && !gait) shoulder -= breath * (if (lying) 2.8f else 1.65f) * respiration
        val sx = cos(nod) - 1f
        val sy = sin(nod)
        wag = wag.coerceIn(-.19f, .19f)
        val tx = cos(wag) - 1f
        val ty = sin(wag)
        // A subframe contains one rigid delta at (144,176), never independent
        // per-vertex flow. Compose with gaze and nod in projected coordinates.
        val step = motion?.get(clip.id, frame)
        val sub = fraction.coerceIn(0f, 1f)
        val yaw = (step?.roll ?: 0f) * sub
        val cs = cos(yaw) - 1f
        val sn = sin(yaw)
        val moveX = (step?.x ?: 0f) * sub
        val moveY = (step?.y ?: 0f) * sub
        val scale = side / 512f
        val vertices = gaze.vertices
        val grid = gaze.divisions
        val stride = grid + 1
        val left = vertices[0]
        val top = vertices[1]
        val centerY = when {
            lying -> (headTop + 108f).coerceIn(252f, 352f)
            else -> 246f
        }
        val centerX = if (rest) 257f else headX + 43f
        val pawLift = if (standing && !protectedProp && yAtPress >= 308f) pressPaw else 0f
        for (p in 0 until stride * stride) {
            val i = p * 2
            val orgX = (p % stride) * 512f / grid
            val x = if (mirrored) 512f - orgX else orgX
            val y = (p / stride) * 512f / grid
            val dx = x - headX
            val dy = y - headY
            val floor = smooth((410f - y) / 69f)
            // Keep the complete face at unit weight, including the leading
            // edge of the nose even when it reaches beyond the neutral pose.
            val neck = smooth((118f - dx) / 87f) * smooth((110f - dy) / 96f) * floor
            val earZone = smooth((headTop + 48f - y) / 36f) * neck
            val near = smooth((dx + 32f)/32f)
            val ears = ear * earZone
            val chest = smooth(1f - abs(x-centerX)/144f) * smooth(1f - abs(y-centerY)/119f) * floor * (1f - neck)
            val plumeX = x - tailX
            val plumeY = y - tailY
            val plume = if (!rooted || tail == null) 0f else
                smooth((plumeX + 110f)/60f) * smooth((-plumeY + .16f * plumeX + 8f)/64f) *
                    (1f - .48f * smooth((plumeX - 84f)/72f)) * floor
            val projected = (vertices[i] - left) / scale
            val px = if (mirrored) 512f - projected else projected
            val py = (vertices[i + 1] - top) / scale
            val hx = moveX + cs * (px - 144f) - sn * (py - 176f)
            val hy = moveY + sn * (px - 144f) + cs * (py - 176f)
            val rx = px + hx - headX
            val ry = py + hy - headY
            var ox = neck * (hx + lean + sx * rx - sy * ry) + ears * (near - .32f) +
                plume * (tx * plumeX - ty * plumeY)
            var oy = neck * (hy + lift + sy * rx + sx * ry) + ears * (.5f + .5f * near) +
                chest * shoulder + plume * (ty * plumeX + tx * plumeY)
            if (pawLift != 0f) {
                val toe = smooth((y - 302f) / 80f) * smooth((62f - abs(x - touchX)) / 38f)
                ox -= pawLift * toe * 2.5f
                oy -= pawLift * toe * 8f
            }
            ox *= sign
            vertices[i] += ox * scale
            vertices[i+1] += oy * scale
        }
    }

    private fun smooth(x: Float): Float {
        val u = x.coerceIn(0f, 1f)
        return u*u*(3f-2f*u)
    }

    companion object {
        private const val TAU = 6.2831853f
        private val locked = setOf("play_ball", "chase", "turn", "turn_to_left", "belly_up",
            "side_lie", "side_to_lie", "curl", "uncurl", "sit", "stand_up", "lie", "lie_to_stand",
            "wave", "lick_paw", "groom", "scratch", "stretch", "yawn")
        private val gazeClips = setOf("stand","stand_right","breathe","pet_head","cuddle","soothe","nuzzle","tilt","relax","happy")
        private val gaitClips = setOf("walk","trot","walk_start","walk_stop","walk_to_trot","trot_to_walk")
        private val uprightClips = setOf("pause","backstep","rebound","slide_correct")
        private val lookingClips = setOf("look_left","look_right","look_around","seek","follow","curious","call","expect","tilt","focus")
        private val affectionClips = setOf("pet_head","nuzzle","cuddle","soothe","excited","happy","request_pet")
        private val standingClips = lookingClips + affectionClips + setOf("stand","breathe","tail_wag","blink","relax","shy","startled","sleepy")
        private val restingClips = setOf("sleep","curl","curl_idle","uncurl","fall_asleep","belly_up","side_lie_idle")
        private val lowClips = setOf("lie","lie_idle","lie_to_stand","wake")
        val idleClips = setOf("stand","breathe","sit_idle","lie_idle","side_lie_idle","curl_idle","sleep")
    }
}
