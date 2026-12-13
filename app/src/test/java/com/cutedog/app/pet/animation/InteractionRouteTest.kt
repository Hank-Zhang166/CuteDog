package com.cutedog.app.pet.animation

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** These bounds count submitted intervals with a ready decoder, not Android wall-clock latency. */
class InteractionRouteTest {
    private companion object {
        val art by lazy {
            val assets = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.isDirectory }
            ClipManifest.parse(File(assets, ClipManifest.ASSET_PATH).readText(), ReleasedArtwork.REQUIRED_ACTIONS)
        }
    }

    private fun at(source: String, index: Int): ClipDirector {
        val d = ClipDirector(art)
        assertTrue(d.request(source))
        repeat(200) {
            if (d.clipId == source && d.frameIndex == index) return d
            d.commit(d.peekNext())
        }
        error("Cannot reach $source:$index")
    }

    @Test fun everyStandingPhaseCanRespondWithoutAnotherFullIdleCycle() {
        for (source in listOf("stand", "breathe", "tail_wag")) {
            for (target in listOf("pet_head", "cuddle", "wave", "tail_wag") - source) {
                for (index in art.clips.getValue(source).frames.indices) {
                    val d = at(source, index)
                    assertTrue(d.request(target))
                    var steps = 0
                    // At most six frames to the next anchor, eight to recover, one neutral entry.
                    while (d.clipId != target && steps < 15) {
                        assertTrue(d.approachingInteraction)
                        d.commit(d.planNext { true })
                        steps++
                    }
                    assertEquals("$source:$index to $target", target, d.clipId)
                    assertEquals(0, d.frameIndex)
                    assertFalse(d.approachingInteraction)
                }
            }
        }
    }

    @Test fun indirectGestureUsesTheWholeRecoveryAndARealNeutralEntry() {
        val d = at("stand", 5)
        val bridge = art.phaseExits("stand").first()
        assertFalse("pet_head" in bridge.transitions)
        assertTrue(d.request("pet_head"))
        for (i in bridge.frames.indices) {
            d.commit(d.planNext { true })
            assertEquals(bridge.id, d.clipId)
            assertEquals(i, d.frameIndex)
        }
        assertTrue(d.prefetchPaths().containsAll(art.clips.getValue("pet_head").frames.take(3)))
        d.commit(d.planNext { true })
        assertEquals("stand", d.clipId)
        assertEquals(0, d.frameIndex)
        val plan = d.planNext { true }
        assertEquals("pet_head", plan.next.clipId)
        assertTrue(d.request("happy"))
        assertThrows(IllegalArgumentException::class.java) { d.commit(plan) }
        assertTrue(d.approachingInteraction)
        d.commit(d.planNext { true })
        assertEquals("happy", d.clipId)
        assertFalse(d.approachingInteraction)
    }

    @Test fun pendingTapCanOnlySettleTheCurrentIdleAndNeverPlaysAnActionOnDoubleTap() {
        for (n in 0..12) {
            val d = at("stand", 5)
            d.prepareTouch()
            repeat(n) { d.commit(d.planNext { true }) }
            d.finishPreparation()
            repeat(110) {
                assertTrue(d.clipId == "stand" || d.clipId == "stand_exit_006")
                d.commit(d.planNext { true })
            }
        }
        val d = at("stand", 5)
        d.request("wave")
        d.prepareTouch()
        assertEquals("wave", d.requestedClip)
    }

    @Test fun aConfirmedTapUsesTheRecoveryAlreadyUnderway() {
        val d = at("stand", 5)
        d.prepareTouch()
        repeat(7) { d.commit(d.planNext { true }) }
        assertEquals("stand_exit_006", d.clipId)
        assertEquals(6, d.frameIndex)
        d.finishPreparation()
        d.request("pet_head")
        repeat(3) { d.commit(d.planNext { true }) }
        assertEquals("pet_head", d.clipId)
    }

    @Test fun variableTimingKeepsEveryIntervalAt60HzAndDoesNotRetimeTheChase() {
        for (clip in art.clips.values) {
            val clock = FrameCadence()
            var expected = 0.0
            var ticks = 0
            for (i in clip.frames.indices) {
                clock.rate = ActionTiming.rate(clip, i)
                assertTrue(clock.rate in .7..1.6)
                if (clip.id in setOf("chase", "chase_right", "play_ball"))
                    assertEquals(1.0, clock.rate, 0.0)
                expected += 1.0 / (clip.fps * clock.rate)
                assertFalse(clock.due(clip.fps))
                while (!clock.due(clip.fps)) {
                    ticks++
                    clock.add(1.0 / 60, clip.fps)
                }
                clock.consumed(clip.fps)
                assertEquals(clip.id, expected, ticks / 60.0, 1.0 / 60)
            }
        }
    }

    @Test fun idlePrefetchIsSpeculativeButAnActiveRequestPrioritizesTheExactBridge() {
        val d = at("stand", 5)
        val warm = art.phaseExits("stand").first().frames.take(2)
        assertEquals(warm, d.prefetchPaths().takeLast(2))
        assertNull(d.planNext { true }.phaseBridge)
        assertTrue(d.request("pet_head"))
        assertEquals(warm, d.prefetchPaths().take(4).drop(2))
        val late = d.planNext { it != warm.last() }
        assertNull(late.phaseBridge)
        d.commit(late)
        assertEquals(6, d.frameIndex)
        assertEquals(12, d.upcomingPhaseBridge()!!.phaseEntry!!.atFrame)
    }

    @Test fun aPoseLabelAloneCannotProveTheNeutralSeam() {
        val clips = art.clips.values.map {
            if (it.id != "pet_head") it else it.copy(frameSha256 = listOf("0".repeat(64)) + it.frameSha256.drop(1))
        }
        val d = ClipDirector(ClipManifest(art.width, art.height, art.initialClip, clips,
            ReleasedArtwork.REQUIRED_ACTIONS, art.version))
        assertTrue(d.request("pet_head"))
        assertFalse(d.canInterrupt)
        assertNull(d.upcomingPhaseBridge())
        assertEquals("stand", d.peekNext().clipId)
    }

    @Test fun sharingASeamNeverWaivesTravelApprovalOrTheRealTurn() {
        val d = at("stand", 0)
        assertTrue(d.request("walk"))
        assertFalse(d.approachingInteraction)
        val plan = d.planNext { true }
        assertEquals("walk_start", plan.next.clipId)
        assertNotNull(d.travelReservationFor(plan))
        assertNull(d.commitIfTravelAllowed(plan, { true }, { _, _ -> false }))
        assertEquals("stand", d.clipId)
        assertEquals(0, d.frameIndex)
        val right = at("stand_right", 5)
        assertTrue(right.request("pet_head"))
        repeat(10) { right.commit(right.planNext { true }) }
        for (i in art.clips.getValue("turn_to_left").frames.indices) {
            assertEquals("turn_to_left", right.clipId)
            assertEquals(i, right.frameIndex)
            right.commit(right.planNext { true })
        }
        assertEquals("pet_head", right.clipId)
    }
}
