package com.cutedog.app.pet

import com.cutedog.app.pet.animation.ClipManifest
import com.cutedog.app.pet.animation.ReleasedArtwork
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PawMotionTest {
    private val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
    private val clips = ClipManifest.parse(File(main, "assets/${ClipManifest.ASSET_PATH}").readText(),
        ReleasedArtwork.REQUIRED_ACTIONS).clips
    private val regions = PetTouchRegions(File(main, "res/raw/pet_touch_regions.gz").inputStream())
    private val mesh = PointerGaze()

    @Test fun eachPawUnloadsAndReturnsWithoutLiftingTheOtherThree() {
        for (mirror in listOf(false, true)) {
            val clip = clips.getValue(if (mirror) "stand_right" else "stand")
            fun screenX(x: Float) = if (mirror) 512f - x else x
            val soles = listOf(148f, 200f, 333f, 391f)
            for ((which, pad) in soles.withIndex()) {
                val rig = CoatRig()
                fun render(now: Double) {
                    rig.update(now)
                    mesh.position(0f, 0f, 512f, mirror)
                    rig.pose(mesh, regions, null, clip, 4, 0f, 512f)
                }
                fun height(x: Float): Float {
                    val split = rig.crossing
                    val leg = if (split != null && PawMotion.behind(split.gap, x, 416f))
                        rig.farMesh else rig.nearMesh
                    return 416f - mesh.screenAt(screenX(x), 416f, 1, leg ?: mesh.vertices)
                }
                for (hitY in listOf(400f, 360f)) {
                    val hitX = screenX(pad + if (hitY == 360f) 9f else 0f)
                    assertEquals(PetPart.PAW, regions.at(clip.id, 4, hitX / 512, hitY / 512))
                    rig.press(PetPart.PAW, hitX / 512, hitY / 512, 0.0)
                    rig.release(.031)
                    render(.05)
                    assertTrue(height(pad) > 3f)
                    render(.2)
                    assertTrue("paw $pad raised by ${height(pad)}", height(pad) > 24f)
                    for ((other, x) in soles.withIndex()) if (other != which) {
                        assertEquals("support paw $x moved under $pad", 0f, height(x), .01f)
                    }
                    render(.60)
                    assertFalse(rig.responding)
                    assertNull(rig.crossing)
                    for (x in soles) assertEquals(0f, height(x), .001f)
                }
            }
        }
    }

    @Test fun jawLeavesTheNoseAndEyesInPlaceAndReleasesAtTheEndOfTheBite() {
        val rig = CoatRig()
        fun y(x: Float, y: Float, time: Double): Float {
            rig.update(time)
            mesh.position(0f, 0f, 512f)
            rig.pose(mesh, regions, null, clips.getValue("stand"), 0, 0f, 512f)
            return mesh.screenAt(x, y, 1)
        }
        for (ball in listOf(false, true)) {
            rig.bite(.0, ball)
            assertTrue(y(112f, 208f, .134) > 212f)
            assertEquals(160f, y(144f, 160f, .134), .001f)
            assertEquals(176f, y(96f, 176f, .134), .001f)
            assertEquals(208f, y(112f, 208f, .62), .001f)
            assertFalse(rig.responding)
        }
    }
}
