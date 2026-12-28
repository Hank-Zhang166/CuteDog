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
    private var paw: PawMotion? = null
    // The two front pads touch in the standing drawing. Project their shared
    // occlusion contour twice so the raised pad cannot pull the planted one.
    private var supportMesh = FloatArray(0)
    var nearMesh: FloatArray? = null
        private set
    var farMesh: FloatArray? = null
        private set
    var crossing: PawMotion? = null
        private set
    var facingRight = false
        private set
    var pawResponses = 0
        private set
    var lastPawX = 0f
        private set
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
        paw = null
        if (part == PetPart.PAW) {
            lastPawX = xAtPress
            pawResponses++
        }
        pressedAt = now
        held = true
    }

    fun release(now: Double) {
        if (!held) return
        held = false
        releasedAt = max(now, pressedAt + if (contact == PetPart.PAW) .238 else .09)
    }

    fun cancel() { contact = null; held = false; paw = null }

    fun update(now: Double) {
        clock = now
        if (!held && now - releasedAt > if (contact == PetPart.PAW) .31 else .53) cancel()
    }

    // The pursuit is its own approved performance in both headings.
    fun canAnimate(clip: FrameClip) = (clip.variantOf ?: clip.id) != "chase"

    /** Follow through the settling bridge; a moving hand must not snap the neck back mid-stroke. */
    fun projectGaze(clip: FrameClip) = (clip.phaseEntry?.sourceClip ?: clip.id) in gazeClips

    /** Applies the rig once after projecting any live pointer gaze into the same mesh. */
    fun pose(gaze: PointerGaze, regions: PetTouchRegions, motion: CoatMotion?, clip: FrameClip,
             frame: Int, fraction: Float, side: Float,
             performance: String? = null, phase: Float = 0f) {
        val entry = clip.phaseEntry
        val name = entry?.sourceClip?.removeSuffix("_right") ?: clip.variantOf ?: clip.id
        val count = clip.frames.size
        val f = frame + fraction
        val mirrored = clip.heading == ClipHeading.RIGHT
        val sign = if (mirrored) -1f else 1f
        val upright = name == "wave"
        val protectedProp = name == "treat" || name == "play_ball"
        val stridePose = if (name in strides) StrideMotion.sample(name, f, count) else null
        val care = if (name in careClips) CareMotion.sample(name, f, count) else null
        // A bridge begins on the exact source pose. Decelerate its phase while returning to neutral.
        val t = f / count
        val gain = if (entry == null) 1f else 1f - smooth(t)
        val sourceFrame = if (entry == null) f else entry.atFrame + f * (1f - .5f * t)
        val duration = if (entry == null) count else when (name) {
            "tail_wag" -> 80
            "breathe" -> 72
            else -> 96
        }
        val time = (clock % 300.0).toFloat()
        val expr = if (stridePose != null || care != null) null else
            ExpressionMotion.sample(name, sourceFrame, duration, time)
        // About 60 ms of inertia at a 24 Hz source rate. Sampling the same
        // animation, rather than the last draw call, keeps the tip lag exact
        // on a slow device, during a phase exit and after a stalled decoder.
        val late = (sourceFrame - 1.55f).coerceAtLeast(0f)
        val lateExpr = if (expr == null) null else ExpressionMotion.sample(name, late, duration, time - .061f)
        val lateStride = if (stridePose == null) null else StrideMotion.sample(name, late, count)
        val lateCare = if (care == null) null else CareMotion.sample(name, late, count)
        val lagGain = smooth((duration - sourceFrame) / 3.2f) * gain
        val airborne = stridePose?.air ?: 0f
        val paintedHeight = StrideMotion.height(name, frame.toFloat())
        val betweenFrames = StrideMotion.height(name, f) - paintedHeight
        val headX = care?.pivotX ?: 171f
        val headY = care?.pivotY ?: (218f - paintedHeight)
        val headTop = care?.earTop ?: (78f - paintedHeight)
        // The catch follows decoded poses, even if loading stalls halfway
        // through the bite. The muzzle yaw and the ball use one projection.
        val jaw = if (performance == "play_ball") CatchMotion.openJaw(phase) else 0f
        val jawX = if (jaw > 0f) CatchMotion.lipX(phase.toInt()) else 0f
        val jawY = if (jaw > 0f) CatchMotion.lipY(phase.toInt()) - 6f else 0f
        val responsePose = when (performance) {
            "cuddle" -> if (upright) ResponsePose.hug(f) else null
            "call" -> if (name == "turn") ResponsePose.listen(phase) else null
            else -> null
        }
        val tailX = care?.tailX ?: 357f
        val tailY = care?.tailY ?: (225f - paintedHeight)
        val age = max(.0, clock - pressedAt).toFloat()
        val returnAge = if (held) 0f else max(.0, clock - releasedAt).toFloat()
        // A little in-place prance. Each forepaw is replanted before the
        // opposite forepaw is allowed to swing. A real touch has priority.
        val prance = name == "excited" || name == "happy"
        val leg = when {
            contact == PetPart.PAW -> paw ?: PawMotion.pick(name, f, if (mirrored) 512f - xAtPress else xAtPress,
                yAtPress, paintedHeight).also { paw = it }
            contact != null || !prance -> null
            t in .12f.. .42f -> nearFore
            t in .465f.. .84f -> farFore
            else -> null
        }
        val bend = when {
            leg == null -> null
            contact == PetPart.PAW -> leg.bend(age, returnAge)
            else -> {
                val phase = if (leg.far) (t - .465f) / .375f else (t - .12f) / .3f
                val amount = if (name == "excited") .74f else .43f
                PawMotion.Bend(amount * smooth(phase / .46f) * smooth((1f - phase) / .54f),
                    amount * smooth((phase - .09f) / .44f) * smooth((.93f - phase) / .4f),
                    amount * smooth(phase / .24f) * smooth((1f - phase) / .4f))
            }
        }
        val balance = if (protectedProp) 0f else bend?.balance ?: 0f
        val bodyX = (stridePose?.dx ?: care?.dx ?: expr?.dx ?: 0f) * gain + balance * (leg?.weightX ?: 0f)
        val bodyY = (stridePose?.dy ?: care?.dy ?: expr?.dy ?: 0f) * gain + balance * (leg?.weightY ?: 0f)
        val roll = (stridePose?.roll ?: care?.roll ?: expr?.roll ?: 0f) * gain + balance * (leg?.weightRoll ?: 0f)
        val brx = cos(roll) - 1f
        val bry = sin(roll)
        var nod = (stridePose?.nod ?: care?.nod ?: expr?.nod ?: 0f) * gain
        var lean = (stridePose?.lean ?: care?.lean ?: expr?.lean ?: 0f) * gain
        var lift = (stridePose?.lift ?: care?.lift ?: expr?.lift ?: 0f) * gain
        var ear = (stridePose?.ear ?: care?.ear ?: expr?.ear ?: 0f) * gain
        var wag = (stridePose?.wag ?: care?.wag ?: expr?.wag ?: 0f) * gain
        val tailFollow = ((lateStride?.wag ?: lateCare?.wag ?: lateExpr?.wag ?: 0f) * gain - wag) * lagGain
        val earFollow = ((lateStride?.ear ?: lateCare?.ear ?: lateExpr?.ear ?: 0f) * gain - ear) * lagGain
        var shoulder = (care?.shoulder ?: expr?.shoulder ?: 0f) * gain
        shadowLift = stridePose?.shadow ?: 0f

        val response = if (responding) (1f - exp(-age * 30f)) * exp(-returnAge * 8.4f) *
            cos(9f * returnAge) * (1f - smooth(returnAge / .53f)) else 0f
        val pressHead = if (contact == PetPart.HEAD) response else 0f
        val pressBody = if (contact == PetPart.BODY) response else 0f
        val pressTail = if (contact == PetPart.TAIL) response else 0f
        // During paw-to-mouth or prop contact the authored relationship takes priority.
        if (!protectedProp && care == null) {
            lift += 8.2f * pressHead - 3.4f * pressBody - 4f * pressTail
            nod += -.057f * pressHead + .046f * pressBody + .05f * pressTail
            lean += -2.8f * pressHead - 5f * pressBody
            shoulder += 6.1f * pressBody + 2f * pressHead
            ear += 6.6f * pressHead - 4f * pressTail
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
        val plumeLag = (wag + .78f * tailFollow).coerceIn(-.37f, .37f)
        val tipX = cos(plumeLag) - 1f - tx
        val tipY = sin(plumeLag) - ty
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
        facingRight = mirrored
        crossing = leg?.takeIf { it.overlaps }
        if (leg != null && leg.overlaps) {
            if (supportMesh.size != vertices.size) supportMesh = FloatArray(vertices.size)
            nearMesh = if (leg.far) supportMesh else vertices
            farMesh = if (leg.far) vertices else supportMesh
        } else {
            nearMesh = null
            farMesh = null
        }
        val grid = gaze.divisions
        val stride = grid + 1
        val left = vertices[0]
        val top = vertices[1]
        val centerY = (headY + 28f).coerceAtMost(352f)
        val centerX = headX + 43f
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
            val neck = smooth((151f - dx) / 124f) * smooth((138f - dy) / 126f) * floor
            val earZone = smooth((headTop + 48f - y) / 36f) * neck * smooth((dx + 60f) / 28f)
            val near = smooth((dx + 32f)/32f)
            val ears = (ear + (.88f - .72f * near) * earFollow) * earZone
            val propClearance = if (protectedProp) smooth((x - 160f) / 54f) else 1f
            val chest = smooth(1f - abs(x-centerX)/144f) * smooth(1f - abs(y-centerY)/119f) *
                floor * (1f - neck) * propClearance
            val plumeX = (x - tailX).coerceIn(-124f, 108f)
            val plumeY = (y - tailY).coerceIn(-122f, 105f)
            // Clamping the lever arm alone extends the tail field to the
            // top of the bitmap, pulling ears when the dog sits or curls.
            val plume = smooth((y - tailY + 192f) / 82f) * smooth((x - tailX + 149f) / 125f) *
                smooth((-plumeY + .10f * plumeX + 14f) / 108f) * floor
            val tip = smooth((-plumeY - .18f * plumeX - 32f) / 99f)
            val projected = (vertices[i] - left) / scale
            val px = if (mirrored) 512f - projected else projected
            val py = (vertices[i + 1] - top) / scale
            val hx = moveX + cs * (px - 144f) - sn * (py - 176f)
            val hy = moveY + sn * (px - 144f) + cs * (py - 176f)
            val rx = (px + hx - headX).coerceIn(-142f, 132f)
            val ry = (py + hy - headY).coerceIn(-149f, 136f)
            var ox = neck * (hx + lean + sx * rx - sy * ry) + ears * (near - .32f) +
                plume * ((tx + tipX * tip) * plumeX - (ty + tipY * tip) * plumeY)
            var oy = neck * (hy + lift + sy * rx + sx * ry) + ears * (.5f + .5f * near) +
                chest * shoulder + plume * ((ty + tipY * tip) * plumeX + (tx + tipX * tip) * plumeY)
            if (stridePose != null && (stridePose.frontFold > 0f || stridePose.hindFold > 0f)) {
                val lower = smooth((y + paintedHeight - 260f) / 125f)
                val front = smooth((290f - x) / 74f) * stridePose.frontFold
                val hind = smooth((x - 262f) / 75f) * stridePose.hindFold
                val joint = 4f * lower * (1f - lower)
                // Forefeet tuck as the wrists flex; hind feet leave the
                // floor later and sweep forward under the pelvis.
                ox += (7f * front - 5f * hind) * joint + (3.5f * front - 9f * hind) * lower
                oy -= (12f * front + 9f * hind) * lower
            }
            if (jaw != 0f && x < jawX + 54f && y > jawY - 16f && y < jawY + 68f) {
                // Rotate only the lower lip towards the chin; keep the nose,
                // upper jaw and the prop's attachment point on the skull.
                val jawLine = y - jawY + .28f * (x - jawX)
                val open = smooth((jawX + 54f - x) / 48f) * smooth(jawLine / 22f) *
                    smooth((jawY + 68f - y) / 46f)
                ox += jaw * .24f * open
                oy += jaw * open
            }
            // Rotate the rib cage and pelvis as one, feathering only into the lower legs.
            // Flight is a translation of the whole dog, including the paws.
            val support = if (upright) smooth((390f - y) / 166f)
                else smooth((405f - y - paintedHeight) / 105f)
            val bx = px + ox - 255f
            val by = py + oy - 240f + paintedHeight
            ox += support * (bodyX + brx * bx - bry * by)
            oy += support * (bodyY + bry * bx + brx * by) - airborne - betweenFrames
            if (responsePose != null) {
                // Compose rotations in the projected pose. Adding rotations
                // evaluated on the original mesh changes bone lengths.
                responsePose.evaluate(px + ox, py + oy)
                ox += responsePose.dx
                oy += responsePose.dy
            }
            ox *= sign
            vertices[i] += ox * scale
            vertices[i+1] += oy * scale
            if (nearMesh != null) {
                supportMesh[i] = vertices[i]
                supportMesh[i+1] = vertices[i+1]
            }
            if (leg != null && bend != null) leg.apply(vertices, i, x, y, sign, scale, bend)
        }
    }

    private fun smooth(x: Float): Float {
        val u = x.coerceIn(0f, 1f)
        return u*u*(3f-2f*u)
    }

    companion object {
        private val nearFore = PawMotion.pick("stand", 0f, 200f, 408f, 0f)
        private val farFore = PawMotion.pick("stand", 0f, 147f, 408f, 0f)
        private val gazeClips = setOf("stand","stand_right","breathe","pet_head","cuddle","soothe","nuzzle","tilt","relax","happy")
        private val strides = setOf("walk","trot","walk_start","walk_stop","walk_to_trot","trot_to_walk",
            "pause","backstep","rebound","slide_correct","jump","jump_takeoff","land","hop")
        private val careClips = setOf("turn","turn_to_left","belly_up","side_lie","side_to_lie","curl","uncurl",
            "sit","stand_up","lie","lie_to_stand","wave","lick_paw","groom","scratch","stretch","yawn",
            "sit_idle","lie_idle","side_lie_idle","curl_idle","sleep","wake","fall_asleep")
        val idleClips = setOf("stand","breathe","sit_idle","lie_idle","side_lie_idle","curl_idle","sleep")
    }
}
