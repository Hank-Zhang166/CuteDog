package com.cutedog.app.pet

import com.cutedog.app.pet.animation.ClipHeading
import com.cutedog.app.pet.animation.CoatMotion
import com.cutedog.app.pet.animation.FrameClip
import kotlin.math.*

/**
 * One connected 512 px coat driven by gait, posture or expression. The neck, tail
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

    // The pursuit is its own approved performance in both headings.
    fun canAnimate(clip: FrameClip) = (clip.variantOf ?: clip.id) != "chase"

    /** Follow through the settling bridge; a moving hand must not snap the neck back mid-stroke. */
    fun projectGaze(clip: FrameClip) = (clip.phaseEntry?.sourceClip ?: clip.id) in gazeClips

    /** Applies the rig once after projecting any live pointer gaze into the same mesh. */
    fun pose(gaze: PointerGaze, regions: PetTouchRegions, motion: CoatMotion?, clip: FrameClip,
             frame: Int, fraction: Float, side: Float) {
        val entry = clip.phaseEntry
        val name = entry?.sourceClip?.removeSuffix("_right") ?: clip.variantOf ?: clip.id
        val count = clip.frames.size
        val f = frame + fraction
        val mirrored = clip.heading == ClipHeading.RIGHT
        val sign = if (mirrored) -1f else 1f
        val protectedProp = name == "treat" || name == "play_ball"
        val stridePose = if (name in strides) StrideMotion.sample(name, f, count) else null
        val care = if (name in careClips) CareMotion.sample(name, f, count) else null
        // A bridge begins on the exact source pose. Decelerate its phase while returning to neutral.
        val t = f / count
        val gain = if (entry == null) 1f else 1f - smooth(t)
        val expr = if (stridePose != null || care != null) null else {
            val sourceFrame = if (entry == null) f else entry.atFrame + f * (1f - .5f * t)
            val duration = if (entry == null) count else when (name) {
                "tail_wag" -> 80
                "breathe" -> 72
                else -> 96
            }
            ExpressionMotion.sample(name, sourceFrame, duration, (clock % 300.0).toFloat())
        }
        val airborne = stridePose?.air ?: 0f
        val paintedHeight = StrideMotion.height(name, frame.toFloat())
        val betweenFrames = StrideMotion.height(name, f) - paintedHeight
        val headX = care?.pivotX ?: 171f
        val headY = care?.pivotY ?: (218f - paintedHeight)
        val headTop = care?.earTop ?: (78f - paintedHeight)
        val tailX = care?.tailX ?: 357f
        val tailY = care?.tailY ?: (225f - paintedHeight)
        val bodyX = (stridePose?.dx ?: care?.dx ?: expr?.dx ?: 0f) * gain
        val bodyY = (stridePose?.dy ?: care?.dy ?: expr?.dy ?: 0f) * gain
        val roll = (stridePose?.roll ?: care?.roll ?: expr?.roll ?: 0f) * gain
        val brx = cos(roll) - 1f
        val bry = sin(roll)
        var nod = (stridePose?.nod ?: care?.nod ?: expr?.nod ?: 0f) * gain
        var lean = (stridePose?.lean ?: care?.lean ?: expr?.lean ?: 0f) * gain
        var lift = (stridePose?.lift ?: care?.lift ?: expr?.lift ?: 0f) * gain
        var ear = (stridePose?.ear ?: care?.ear ?: expr?.ear ?: 0f) * gain
        var wag = (stridePose?.wag ?: care?.wag ?: expr?.wag ?: 0f) * gain
        var shoulder = (care?.shoulder ?: expr?.shoulder ?: 0f) * gain
        shadowLift = stridePose?.shadow ?: 0f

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
        // During paw-to-mouth or prop contact the authored relationship takes priority.
        if (!protectedProp && care == null) {
            lift += 8.2f * pressHead - 3.4f * pressBody + 3.6f * pressPaw - 4f * pressTail
            nod += -.057f * pressHead + .046f * pressBody - .067f * pressPaw + .05f * pressTail
            lean += -2.8f * pressHead - 5f * pressBody + (if (front) -5f else 5f) * pressPaw
            shoulder += 6.1f * pressBody + 2f * pressHead - 2f * pressPaw
            ear += 6.6f * pressHead - 3.5f * pressPaw - 4f * pressTail
            if (responding && regions.bounds(clip.id, frame, PetPart.TAIL) != null) {
                wag += .156f * pressTail - .078f * pressBody + .064f * pressHead
                if (contact == PetPart.TAIL) wag += .084f * sin(27f * age) * exp(-returnAge * 6f) *
                    smooth(age/.09f) * smooth(1f - returnAge/.53f)
            }
        }
        val sx = cos(nod) - 1f
        val sy = sin(nod)
        wag = wag.coerceIn(-.37f, .37f)
        val tx = cos(wag) - 1f
        val ty = sin(wag)
        // A subframe contains one rigid delta at (144,176), never independent
        // per-vertex flow. Compose with gaze and nod in projected coordinates.
        val step = if (!protectedProp && expr != null) motion?.get(clip.id, frame) else null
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
        val centerY = (headY + 28f).coerceAtMost(352f)
        val centerX = headX + 43f
        val pawLift = if (expr != null && !protectedProp && yAtPress >= 308f) pressPaw else 0f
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
            val neck = smooth((131f - dx) / 104f) * smooth((115f - dy) / 103f) * floor
            val earZone = smooth((headTop + 48f - y) / 36f) * neck * smooth((dx + 60f) / 28f)
            val near = smooth((dx + 32f)/32f)
            val ears = ear * earZone
            val propClearance = if (protectedProp) smooth((x - 160f) / 54f) else 1f
            val chest = smooth(1f - abs(x-centerX)/144f) * smooth(1f - abs(y-centerY)/119f) *
                floor * (1f - neck) * propClearance
            val plumeX = (x - tailX).coerceIn(-124f, 108f)
            val plumeY = (y - tailY).coerceIn(-122f, 105f)
            val plume = smooth((plumeX + 124f) / 100f) *
                smooth((-plumeY + .10f * plumeX + 6f) / 89f) * floor
            val projected = (vertices[i] - left) / scale
            val px = if (mirrored) 512f - projected else projected
            val py = (vertices[i + 1] - top) / scale
            val hx = moveX + cs * (px - 144f) - sn * (py - 176f)
            val hy = moveY + sn * (px - 144f) + cs * (py - 176f)
            val rx = (px + hx - headX).coerceIn(-142f, 132f)
            val ry = (py + hy - headY).coerceIn(-149f, 136f)
            var ox = neck * (hx + lean + sx * rx - sy * ry) + ears * (near - .32f) +
                plume * (tx * plumeX - ty * plumeY)
            var oy = neck * (hy + lift + sy * rx + sx * ry) + ears * (.5f + .5f * near) +
                chest * shoulder + plume * (ty * plumeX + tx * plumeY)
            if (pawLift != 0f) {
                val toe = smooth((y - 302f) / 80f) * smooth((62f - abs(x - touchX)) / 38f)
                ox -= pawLift * toe * 2.5f
                oy -= pawLift * toe * 8f
            }
            // Rotate the rib cage and pelvis as one, feathering only into the lower legs.
            // Flight is a translation of the whole dog, including the paws.
            val support = smooth((405f - y - paintedHeight) / 105f)
            val bx = px + ox - 255f
            val by = py + oy - 240f + paintedHeight
            ox += support * (bodyX + brx * bx - bry * by)
            oy += support * (bodyY + bry * bx + brx * by) - airborne - betweenFrames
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
        private val gazeClips = setOf("stand","stand_right","breathe","pet_head","cuddle","soothe","nuzzle","tilt","relax","happy")
        private val strides = setOf("walk","trot","walk_start","walk_stop","walk_to_trot","trot_to_walk",
            "pause","backstep","rebound","slide_correct","jump","jump_takeoff","land","hop")
        private val careClips = setOf("turn","turn_to_left","belly_up","side_lie","side_to_lie","curl","uncurl",
            "sit","stand_up","lie","lie_to_stand","wave","lick_paw","groom","scratch","stretch","yawn",
            "sit_idle","lie_idle","side_lie_idle","curl_idle","sleep","wake","fall_asleep")
        val idleClips = setOf("stand","breathe","sit_idle","lie_idle","side_lie_idle","curl_idle","sleep")
    }
}
