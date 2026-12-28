package com.cutedog.app.pet

import com.cutedog.app.pet.animation.ClipHeading
import com.cutedog.app.pet.animation.ClipManifest
import com.cutedog.app.pet.animation.CoatMotion
import com.cutedog.app.pet.animation.FrameClip
import com.cutedog.app.pet.animation.ReleasedArtwork
import java.io.File
import kotlin.math.hypot
import org.junit.Assert.*
import org.junit.Test

/** Exercise the shipped coat and touch fields in the same 512 px coordinates as the paintings. */
class CoatRigTest {
    private companion object {
        val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        val bytes = File(main, "assets/${ClipManifest.ASSET_PATH}").readBytes()
        val art = ClipManifest.parse(bytes.toString(Charsets.UTF_8), ReleasedArtwork.REQUIRED_ACTIONS)
        val motion = CoatMotion(File(main, "res/raw/coat_motion.gz").inputStream(), art, bytes)
        val fixedFeet = setOf("stand", "breathe", "walk", "trot", "walk_start", "walk_stop",
            "walk_to_trot", "trot_to_walk")
        val touches = mapOf(PetPart.HEAD to (144 to 160), PetPart.BODY to (256 to 256),
            PetPart.PAW to (192 to 400), PetPart.TAIL to (352 to 160))
    }

    private val regions = PetTouchRegions(File(main, "res/raw/pet_touch_regions.gz").inputStream())
    private val rig = CoatRig()
    private val gaze = PointerGaze()
    private val row = 2 * (gaze.divisions + 1)
    private val spacing = 512 / gaze.divisions

    private fun pose(clip: FrameClip, frame: Int, fraction: Float, now: Double): FloatArray {
        rig.update(now)
        gaze.position(0f, 0f, 512f, clip.heading == ClipHeading.RIGHT)
        if (rig.canAnimate(clip)) rig.pose(gaze, regions, motion, clip, frame, fraction, 512f)
        return gaze.vertices
    }

    private fun vertex(x: Int, y: Int) = y / spacing * row + x / spacing * 2

    @Test fun jumpHeightUsesThePaintedTakeoffAndLandingAndDoesNotMoveTheFloor() {
        val hop = art.clips.getValue("hop")
        assertFalse(hop.travelEnabled)
        assertTrue(hop.projectedTravel.all { it == 0.0 })
        assertEquals(0f, StrideMotion.windowLift("hop", 7f), .001f)
        assertEquals(0f, StrideMotion.windowLift("hop", 19f), .001f)
        val apex = StrideMotion.windowLift("hop", 13f) + StrideMotion.height("hop", 13f) +
            StrideMotion.sample("hop", 13f, hop.frames.size).air
        assertTrue("apex = $apex", apex > 140f)
        for (i in 0..24) {
            val f = i / 2f
            assertEquals(StrideMotion.windowLift("hop", 7f + f), StrideMotion.windowLift("hop", 19f - f), .001f)
        }
        assertEquals(StrideMotion.windowLift("jump_takeoff", 16f), StrideMotion.windowLift("land", 0f), .001f)
        assertEquals(0f, StrideMotion.windowLift("wave", 32f), .001f)
        assertEquals(0f, StrideMotion.windowLift("chase", 14f), .001f)
    }

    // Positive, non-degenerate triangles on both sides of the texture diagonal.
    private fun checkMesh(points: FloatArray, label: String) {
        fun area(a: Int, b: Int, c: Int): Float =
            ((points[b] - points[a]) * (points[c+1] - points[a+1]) -
                (points[b+1] - points[a+1]) * (points[c] - points[a])) / (spacing * spacing)
        for (y in 0 until 512 step spacing) for (x in 0 until 512 step spacing) {
            val i = vertex(x, y)
            val first = area(i, i + 2, i + row)
            val second = area(i + row + 2, i + row, i + 2)
            if (first !in .1f..2.5f || second !in .1f..2.5f)
                fail("$label at $x,$y has invalid triangle area ratios $first, $second")
        }
    }

    @Test fun everyFrameAndItsInbetweensKeepTheSurfaceConnectedAndTheGroundFixed() {
        val fractions = floatArrayOf(0f, .5f, .99f)
        for (clip in art.clips.values) {
            val name = clip.variantOf ?: clip.id
            var moved = false
            for (frame in clip.frames.indices) {
                val untouched = name == "chase"
                assertEquals("${clip.id}:$frame", !untouched, rig.canAnimate(clip))
                for (fraction in fractions) {
                    val points = pose(clip, frame, fraction, (frame + fraction).toDouble() / clip.fps)
                    val label = "${clip.id}:$frame+$fraction"
                    checkMesh(points, label)
                    if (!moved) moved = points.indices.any { i ->
                        val grid = if (i % 2 == 0) i % row / 2 else i / row
                        kotlin.math.abs(points[i] - grid * spacing) > .1f
                    }
                    if (name in fixedFeet) {
                        // The source already contains the footfalls. Secondary motion must
                        // add no displacement to the paws in either travel direction.
                        for (x in 0..512 step spacing) {
                            val i = vertex(x, 416)
                            assertEquals(label, x.toFloat(), points[i], .001f)
                            assertEquals(label, 416f, points[i+1], .001f)
                        }
                    }
                }
            }
            assertEquals("Secondary motion in ${clip.id}", rig.canAnimate(clip), moved)
        }
    }

    @Test fun standingAndHugKeepTheSkullAndRaisedPawsRigidAboveTheHips() {
        val clip = art.clips.getValue("wave")
        // Nose, ears, both paw pads and elbows in the upright drawing.
        val landmarks = listOf(208 to 112, 240 to 32, 288 to 48, 144 to 128,
            256 to 160, 160 to 192, 240 to 192)
        val nose = vertex(208, 112)
        var difference = 0f
        for (frame in 10..53) for (sub in listOf(0f, .25f, .5f, .99f)) {
            val now = (frame + sub).toDouble() / clip.fps
            val base = pose(clip, frame, sub, now).copyOf()
            gaze.position(0f, 0f, 512f)
            rig.pose(gaze, regions, motion, clip, frame, sub, 512f, "cuddle", frame + sub)
            val hug = gaze.vertices
            difference = maxOf(difference, hypot(base[nose] - hug[nose], base[nose+1] - hug[nose+1]))
            for (points in listOf(base, hug)) {
                val label = "wave $frame+$sub, hug=${points === hug}"
                for ((x, y) in landmarks) for ((u, v) in landmarks) {
                    val a = vertex(x, y)
                    val b = vertex(u, v)
                    assertEquals(label, hypot((x - u).toFloat(), (y - v).toFloat()),
                        hypot(points[a] - points[b], points[a+1] - points[b+1]), .002f)
                }
                for (x in 128..352 step spacing) {
                    val foot = vertex(x, 416)
                    assertEquals(label, x.toFloat(), points[foot], .001f)
                    assertEquals(label, 416f, points[foot + 1], .001f)
                    for (y in 192..384 step spacing) {
                        val a = vertex(x, y)
                        for (b in intArrayOf(a + 2, a + row)) {
                            val ratio = hypot(points[b] - points[a], points[b+1] - points[a+1]) / spacing
                            assertTrue("$label torso at $x,$y stretched by $ratio", ratio in .75f..1.25f)
                        }
                    }
                }
            }
        }
        assertTrue("The hug must still lean forward", difference > 12f)
    }

    @Test fun phaseBridgesPickUpTheExactHeadAndTailPose() {
        for (bridge in art.clips.values) {
            val entry = bridge.phaseEntry ?: continue
            val from = art.clips.getValue(entry.sourceClip)
            val before = pose(from, entry.atFrame, 0f, 2.1).copyOf()
            assertArrayEquals(bridge.id, before, pose(bridge, 0, 0f, 2.1), .001f)
        }
    }

    @Test fun turnsTailAndShouldersReadAtDesktopScale() {
        fun span(id: String, x: Int, y: Int, axis: Int): Float {
            val clip = art.clips.getValue(id)
            val values = clip.frames.indices.map {
                pose(clip, it, 0f, it.toDouble() / clip.fps)[vertex(x, y) + axis]
            }
            return values.max() - values.min()
        }
        assertTrue(span("tilt", 80, 176, 1) > 26f)
        assertTrue(span("look_around", 80, 176, 0) > 30f)
        assertTrue(span("tail_wag", 352, 144, 0) > 38f)
        for (id in listOf("walk", "trot")) {
            assertTrue(span(id, 192, 240, 1) > 6f)
            assertTrue(span(id, 368, 240, 1) > 5f)
        }
    }

    @Test fun propsAndMouthNeverSeparateWhileTouching() {
        for (id in listOf("play_ball", "treat")) {
            val clip = art.clips.getValue(id)
            rig.press(PetPart.HEAD, .26f, .29f, 0.0)
            val contacts = if (id == "treat") 46..68 else clip.frames.indices
            for (i in contacts) for (sub in floatArrayOf(0f, .5f, .99f)) {
                val p = pose(clip, i, sub, .16 + (i+sub).toDouble() / clip.fps)
                for (x in 0..144 step spacing) for (y in 144..384 step spacing) {
                    val j = vertex(x, y)
                    assertEquals("$id $i", x.toFloat(), p[j], .001f)
                    assertEquals("$id $i", y.toFloat(), p[j+1], .001f)
                }
            }
            rig.cancel()
        }
    }

    @Test fun shortTapsMoveTheTouchedPartInBothHeadingsAndSettleBackToTheSamePose() {
        for ((part, at) in touches) {
            val left = art.clips.getValue("stand")
            val right = art.clips.getValue("stand_right")
            fun tap(clip: FrameClip, x: Int, y: Int): FloatArray {
                val u = x / 512f
                val v = y / 512f
                assertEquals(part, regions.at(clip.id, 4, u, v))
                val before = pose(clip, 4, .5f, .05).copyOf()
                rig.press(part, u, v, 0.0)
                rig.release(.03)
                val after = pose(clip, 4, .5f, .05).copyOf()
                checkMesh(after, "${clip.id} $part")
                val i = vertex(x, y)
                val distance = hypot(after[i] - before[i], after[i+1] - before[i+1])
                assertTrue("${clip.id} $part moved $distance px", distance > 2f)
                val settled = pose(clip, 4, .5f, 1.0).copyOf()
                assertFalse(rig.responding)
                rig.cancel()
                assertArrayEquals(settled, pose(clip, 4, .5f, 1.0), .001f)
                return after
            }
            val a = tap(left, at.first, at.second)
            val b = tap(right, 512 - at.first, at.second)
            for (y in 0..512 step spacing) for (x in 0..512 step spacing) {
                val l = vertex(x, y)
                val r = vertex(512 - x, y)
                // The same skull and tail pivots reflect exactly.
                assertEquals(512f - a[l], b[r], .001f)
                assertEquals(a[l + 1], b[r + 1], .001f)
            }
        }
    }

    @Test fun touchesOnBothProjectedTrianglesResolveToTheirOriginalSurface() {
        for (id in listOf("stand", "stand_right")) {
            val clip = art.clips.getValue(id)
            val right = clip.heading == ClipHeading.RIGHT
            gaze.reset()
            gaze.target(if (right) .2f else .8f, .25f)
            repeat(12) { gaze.step(1f / 24) }
            for ((part, at) in touches) {
                val x = if (right) 512 - at.first else at.first
                val y = at.second
                rig.press(part, x / 512f, y / 512f, 0.0)
                val points = pose(clip, 4, .75f, .09)
                checkMesh(points, "$id $part with gaze")
                val i = vertex(x, y)
                for (far in listOf(false, true)) {
                    val corner = if (far) i + row + 2 else i
                    fun center(axis: Int) = (points[corner + axis] + points[i + 2 + axis] + points[i + row + axis]) / 3f
                    val (u, v) = gaze.sourceAt(center(0), center(1), 0f, 0f, 512f)
                    val offset = spacing * (if (far) 2f else 1f) / 3f
                    assertEquals(x + offset, u * 512f, .5f)
                    assertEquals(y + offset, v * 512f, .5f)
                }
                rig.cancel()
            }
        }
    }

    @Test fun muzzleEyesAndMouthStayRigidWithSubframesGazeAndPress() {
        for (id in listOf("stand", "stand_right", "look_left", "look_right", "look_around",
                "curious", "call", "seek", "tilt", "pet_head", "follow", "nuzzle")) {
            val clip = art.clips.getValue(id)
            val mirror = clip.heading == ClipHeading.RIGHT
            fun feature(x: Int, y: Int) = vertex(if (mirror) 512 - x else x, y)
            val marks = listOf(feature(64,160), feature(96,176), feature(144,144),
                feature(128,160), feature(96,208), feature(160,192))
            gaze.reset()
            if (rig.projectGaze(clip)) {
                gaze.target(if (mirror) 0f else 1f, 0f)
                repeat(20) { gaze.step(1f / 24) }
            }
            rig.press(PetPart.HEAD, .28f, .24f, 0.0)
            for (i in clip.frames.indices) for (f in floatArrayOf(0f,.45f,.98f)) {
                val points = pose(clip, i, f, .15 + (i+f).toDouble()/clip.fps)
                checkMesh(points, "$id $i")
                for (a in marks) for (b in marks) {
                    val distance = hypot(points[a]-points[b], points[a+1]-points[b+1])
                    val neutral = spacing * hypot((a%row-b%row)*.5f, (a/row-b/row).toFloat())
                    assertEquals("$id $i $f: $a to $b", neutral, distance, .001f)
                }
            }
            rig.cancel()
        }
    }
}
