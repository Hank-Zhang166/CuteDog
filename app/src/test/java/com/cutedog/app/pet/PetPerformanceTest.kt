package com.cutedog.app.pet

import com.cutedog.app.pet.animation.ClipManifest
import com.cutedog.app.pet.animation.PetPerformance
import com.cutedog.app.pet.animation.ReleasedArtwork
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PetPerformanceTest {
    private val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
    private val clips = ClipManifest.parse(File(main, "assets/${ClipManifest.ASSET_PATH}").readText(),
        ReleasedArtwork.REQUIRED_ACTIONS).clips
    private fun track(action: String, base: String = "stand") =
        requireNotNull(PetPerformance.create(action, base)).samples

    @Test fun oneTapLeadsToVerifiedInPlacePosesWithNoWalkingOrDuplicateProps() {
        for (name in listOf("cuddle", "call", "belly_up", "play_ball", "treat")) {
            val samples = track(name)
            for (s in samples) {
                val source = clips.getValue(s.source)
                assertTrue(s.frame in source.frames.indices)
                assertFalse(source.travelEnabled)
                assertNotEquals("play_ball", s.source)
                assertTrue(s.rate in .5..1.8)
            }
            assertTrue(samples.sumOf { 1.0 / (24 * it.rate) } < 6.5)
        }
        assertTrue(track("cuddle").any { it.source == "wave" && it.frame in 30..37 })
        assertTrue(track("call").any { it.source == "turn" && it.frame == 28 })
    }

    @Test fun bellyRollHasShortEntryAndSkipsAlreadyCompletedPostures() {
        val entry = track("belly_up").takeWhile { it.source != "belly_up" }
        assertTrue(entry.sumOf { 1.0 / (24 * it.rate) } < .5)
        assertTrue(entry.none { it.source.endsWith("idle") || it.source.contains("sleep") })
        assertEquals("side_lie", track("belly_up", "lie_idle").first().source)
        assertEquals("belly_up", track("belly_up", "side_lie_idle").first().source)
    }

    @Test fun afterSwallowTheDogSpringsUpAndPrances() {
        val samples = track("treat")
        assertEquals(listOf("treat", "hop", "excited"), samples.map { it.source }.distinct())
        assertEquals(119, samples.last { it.source == "treat" }.frame)
    }

    @Test fun contactIsAirborneAndBallFollowsMovingLipsThroughLanding() {
        val samples = track("play_ball")
        val catch = samples[CatchMotion.CONTACT]
        assertEquals("hop", catch.source)
        assertTrue(StrideMotion.windowLift(catch.source, catch.frame.toFloat()) > 69f)
        assertTrue(CatchMotion.openJaw(CatchMotion.CONTACT - 1f) > CatchMotion.openJaw(CatchMotion.CONTACT + 4f))
        for (i in CatchMotion.CONTACT until CatchMotion.RELEASE) {
            val x = CatchMotion.lipX(i)
            val y = CatchMotion.lipY(i)
            val ball = requireNotNull(CatchMotion.sample(i.toFloat(), x, y, 0f))
            assertEquals(x, ball.x, .001f)
            assertEquals(y + 4f, ball.y, .001f)
            assertEquals(1f, ball.held, .001f)
        }
        assertEquals("happy", samples[CatchMotion.RELEASE].source)
        assertNull(CatchMotion.sample(samples.size.toFloat(), 0f, 0f, 0f))
    }

    @Test fun hugAndListeningArticulationKeepTheWeightBearingFeetGrounded() {
        for (pose in listOf(ResponsePose.hug(34f), ResponsePose.listen(29f))) {
            for (x in 150..410 step 10) {
                pose.evaluate(x.toFloat(), 412f)
                assertEquals(0f, pose.dx, 1e-5f)
                assertEquals(0f, pose.dy, 1e-5f)
            }
            pose.evaluate(190f, 127f)
            assertTrue(kotlin.math.hypot(pose.dx, pose.dy) > 10f)
        }
    }

    @Test fun performanceMeshPreservesTriangleWindingIncludingTheMouthAtFullExtension() {
        val rig = CoatRig()
        val mesh = PointerGaze()
        val regions = PetTouchRegions(File(main, "res/raw/pet_touch_regions.gz").inputStream())
        val n = mesh.divisions
        val stride = (n + 1) * 2
        val v = mesh.vertices
        fun area(i: Int, j: Int, k: Int) =
            (v[j] - v[i]) * (v[k+1] - v[i+1]) - (v[k] - v[i]) * (v[j+1] - v[i+1])
        for (action in listOf("cuddle", "call", "play_ball", "treat", "belly_up")) {
            for ((i, sample) in track(action).withIndex()) {
                val source = clips.getValue(sample.source)
                rig.update(i / 24.0)
                mesh.position(0f, 0f, 512f)
                rig.pose(mesh, regions, null, source, sample.frame, .5f, 512f, action, i + .5f)
                for (y in 0 until n) for (x in 0 until n) {
                    val a = y * stride + 2*x
                    if (area(a, a+2, a+stride) <= 0f ||
                        area(a+stride+2, a+stride, a+2) <= 0f)
                        fail("folded mesh at $action $i ($x,$y)")
                }
            }
        }
    }
}
