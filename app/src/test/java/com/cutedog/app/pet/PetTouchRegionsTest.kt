package com.cutedog.app.pet

import java.io.File
import com.cutedog.app.pet.animation.ClipManifest
import com.cutedog.app.pet.animation.ReleasedArtwork
import org.junit.Assert.*
import org.junit.Test

class PetTouchRegionsTest {
    private val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
    private val regions = PetTouchRegions(File(main, "res/raw/pet_touch_regions.gz").inputStream())

    @Test fun touchesFollowThePaintedDogThroughTurnsLyingDownAndRollingOver() {
        fun point(clip: String, frame: Int, x: Int, y: Int, expected: PetPart?) =
            assertEquals("$clip/$frame at $x,$y", expected, regions.at(clip, frame, x / 512f, y / 512f))
        point("stand", 0, 138, 159, PetPart.HEAD)
        point("stand", 0, 189, 394, PetPart.PAW)
        point("stand", 0, 348, 154, PetPart.TAIL)
        point("stand_right", 0, 374, 159, PetPart.HEAD)
        point("stand_right", 0, 323, 394, PetPart.PAW)
        point("stand_right", 0, 164, 154, PetPart.TAIL)
        point("turn", 28, 256, 171, PetPart.HEAD)
        point("turn", 28, 350, 180, null) // hidden tail in the front view
        point("belly_up", 40, 202, 270, PetPart.PAW)
        point("side_lie_idle", 0, 127, 366, PetPart.HEAD)
        point("groom", 63, 248, 190, PetPart.HEAD)
        // Similar silhouettes during transitions used to borrow the wrong pose's labels.
        point("groom", 44, 266, 212, PetPart.HEAD) // nose, not the paw from scratching
        point("wave", 12, 138, 166, PetPart.HEAD)
        point("wave", 12, 107, 346, PetPart.PAW)
        point("wave", 30, 208, 105, PetPart.HEAD)
        point("wave", 30, 147, 123, PetPart.PAW)
        point("wave", 30, 248, 156, PetPart.PAW)
        point("wave", 30, 197, 408, PetPart.PAW)
        point("wave", 30, 326, 266, PetPart.TAIL)
        point("curl", 13, 157, 416, PetPart.PAW)
        point("stretch", 10, 168, 177, PetPart.HEAD)
        point("lie", 9, 165, 174, PetPart.HEAD)
        point("side_lie", 13, 97, 337, PetPart.HEAD)
        point("sit_idle", 4, 230, 285, PetPart.BODY)
        point("stand", 0, 262, 260, PetPart.BODY)
        point("stand", 0, 92, 410, null)
        point("stand", 0, 12, 12, null)
        point("treat", 25, 36, 200, null)
        point("play_ball", 75, 82, 215, null)
    }

    @Test fun strokesAddressTheTouchedPartAndBodyTapsStillRespectTheSelectedShortcut() {
        for ((part, intent) in mapOf(PetPart.BODY to "touch_body", PetPart.HEAD to "touch_head",
            PetPart.PAW to "touch_paw", PetPart.TAIL to "touch_tail")) {
            assertEquals(intent, part.strokeIntent)
            assertEquals(intent, part.tapIntent("pet"))
            for (shortcut in listOf("wave", "cuddle")) {
                assertEquals(if (part == PetPart.BODY) shortcut else intent, part.tapIntent(shortcut))
            }
        }
    }

    @Test fun edgeRecoveryIsLocalAndCannotTurnToysIntoTouches() {
        // Alpha 246 on the tip of the left ear, beyond the coarse cell centre.
        assertEquals(PetPart.HEAD, regions.onCoat("stand", 0, 144 / 512f, 84 / 512f))
        assertNull(regions.onCoat("stand", 0, 92 / 512f, 410 / 512f))
        assertNull(regions.onCoat("treat", 25, 36 / 512f, 200 / 512f))
        assertNull(regions.onCoat("play_ball", 75, 82 / 512f, 215 / 512f))
        assertNull(regions.onCoat("stand", 0, Float.NaN, .5f))
        assertNull(regions.onCoat("stand", 0, 1f, .5f))
    }

    @Test fun boundsFollowDisplayedPoseAndNeverLeakIntoHiddenOrUnknownParts() {
        val first = requireNotNull(regions.bounds("stand", 0, PetPart.HEAD))
        assertTrue(first.left < 138 && first.right > 138 && first.top < 159 && first.bottom > 159)
        assertSame(first, regions.bounds("stand", 0, PetPart.HEAD))
        val mirrored = requireNotNull(regions.bounds("stand_right", 0, PetPart.HEAD))
        assertEquals(512f - first.right, mirrored.left, 6f)
        assertEquals(512f - first.left, mirrored.right, 6f)
        assertNotNull(regions.bounds("stand_right", 0, PetPart.TAIL))
        assertNull(regions.bounds("turn", 28, PetPart.TAIL))
        assertNull(regions.bounds("turn", -1, PetPart.HEAD))
        assertNull(regions.bounds(null, 0, PetPart.HEAD))
        assertNull(regions.bounds("missing", 0, PetPart.BODY))
    }

    @Test fun everyDisplayedFrameHasTouchableCoatAndClearCorners() {
        val manifest = ClipManifest.parse(File(main, "assets/${ClipManifest.ASSET_PATH}").readText(), ReleasedArtwork.REQUIRED_ACTIONS)
        for (clip in manifest.clips.values) for (frame in clip.frames.indices) {
            assertNull(regions.at(clip.id, frame, .02f, .02f))
            for (part in PetPart.entries) {
                val bounds = regions.bounds(clip.id, frame, part)
                if (bounds == null && part == PetPart.TAIL && clip.id in setOf("turn", "turn_to_left")) continue
                assertTrue("Bad bounds for ${clip.id}/$frame/$part", bounds != null &&
                    0f <= bounds.left && bounds.left < bounds.right && bounds.right <= 512f &&
                    0f <= bounds.top && bounds.top < bounds.bottom && bounds.bottom <= 512f)
            }
            assertTrue("Missing mask for ${clip.id}/$frame", (1..7).any { y ->
                (1..7).any { x -> regions.at(clip.id, frame, x / 8f, y / 8f) != null }
            })
        }
    }
}
