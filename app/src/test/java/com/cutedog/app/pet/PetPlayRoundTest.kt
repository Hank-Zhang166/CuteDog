package com.cutedog.app.pet

import com.cutedog.app.pet.PetPlayRound.Phase
import org.junit.Assert.*
import org.junit.Test

class PetPlayRoundTest {
    private val reactions = mutableListOf<String>()

    private fun round(ball: Boolean = true, blocked: (Float, Float) -> Boolean = { _, _ -> false }) =
        PetPlayRound(ball, 1f, 320f, 240f, 49f, 126f, 35f, 180f, false, blocked) { reactions += it }
            .apply { aim(199f, 88f, false) }

    @Test fun selectionDoesNotPlayACannedClipOrRecordGrowth() {
        val toy = round()
        repeat(40) { toy.advance(.05f) }
        assertEquals(Phase.READY, toy.phase)
        toy.grab()
        toy.drag(196f, 91f)
        assertTrue(toy.nearMouth)
        toy.cancel()
        toy.release(true, 0f, 0f)
        assertTrue(reactions.isEmpty())
        assertEquals(49f, toy.x, .001f)
    }

    @Test fun tapAndDirectFeedAreRepeatableAndOnlyCountOnContact() {
        for (ball in listOf(false, true)) {
            val toy = round(ball)
            toy.grab()
            toy.release(true, 0f, 0f)
            assertEquals(Phase.OFFER, toy.phase)
            repeat(60) { toy.advance(.04f) }
            assertEquals(Phase.READY, toy.phase)
            toy.grab()
            toy.drag(188f, 95f)
            toy.release(false, 0f, 0f)
            assertTrue(toy.biting)
            repeat(60) { toy.advance(.04f) }
            assertEquals(Phase.READY, toy.phase)
        }
        assertEquals(listOf("happy", "happy", "hop", "excited"), reactions)
    }

    @Test fun foodCannotBeCreditedWhenReleasedAwayFromTheMouth() {
        val toy = round(false)
        toy.grab()
        toy.drag(99f, 18f)
        toy.release(false, 1000f, 400f)
        repeat(50) { toy.advance(.05f) }
        assertEquals(Phase.READY, toy.phase)
        assertTrue(reactions.isEmpty())
    }

    @Test fun handVelocityChangesArcAndTheFloorReturnsEnergyOnlyPartly() {
        val low = round()
        val high = round()
        for (toy in listOf(low, high)) {
            toy.grab()
            toy.release(false, 0f, if (toy === high) -430f else -160f)
        }
        repeat(10) {
            low.advance(.016f)
            high.advance(.016f)
        }
        assertTrue(high.y < low.y - 25f)
        var bounced = false
        var previous = high.y
        var reboundTop = 200f
        repeat(90) {
            high.advance(.016f)
            if (previous > 147f && high.y < previous) bounced = true
            if (bounced) reboundTop = minOf(high.y, reboundTop)
            previous = high.y
        }
        assertTrue(bounced)
        assertTrue(reboundTop in 80f..150f)
        assertTrue(reactions.isEmpty())
    }

    @Test fun fastSweepsCatchAtLowRefreshRatesAndFollowTheMovingMuzzle() {
        for (dt in listOf(.08f, .016f)) {
            val toy = round()
            toy.grab()
            toy.drag(40f, 77f)
            toy.release(false, 1450f, 0f)
            repeat(20) { if (!toy.biting) toy.advance(dt) }
            assertTrue(toy.biting)
            toy.aim(186f, 54f, false)
            repeat(5) { toy.advance(.02f) }
            assertEquals(54f, toy.y, 0f)
            assertTrue(toy.nearMouth)
        }
        assertEquals(2, reactions.size)
    }

    @Test fun fastMissReboundsOffTheCoatInsteadOfGoingThroughIt() {
        val toy = round { x, _ -> x in 120f..128f }
        toy.grab()
        toy.release(false, 1450f, -170f)
        repeat(40) {
            toy.advance(.057f)
            assertTrue(toy.x < 120f)
        }
        assertTrue(reactions.isEmpty())
    }

    @Test fun changingThrowSpeedOnlyAffectsTheCurrentCatch() {
        val toy = round()
        for (vy in listOf(-610f, 0f)) {
            toy.grab()
            toy.drag(194f, 88f)
            toy.release(false, 0f, vy)
            repeat(45) { toy.advance(.04f) }
        }
        assertEquals(listOf("hop", "excited"), reactions)
    }

    @Test fun tapGoesAroundTheBodyWhenTheDogsNoseFacesTheScreenEdge() {
        val toy = round()
        toy.aim(290f, 96f, true)
        toy.grab()
        toy.release(true, 0f, 0f)
        repeat(120) {
            toy.advance(.014f)
            assertFalse("Prop crossed the torso", toy.x in 136f..250f && toy.y in 85f..150f)
            assertTrue(toy.x in 0f..320f && toy.y in 0f..240f)
        }
        assertEquals(Phase.READY, toy.phase)
        assertEquals(listOf("hop"), reactions)
    }

    @Test fun interruptingTheFlightStopsMotionAndCancelsThePendingCatch() {
        val toy = round()
        toy.grab()
        toy.release(true, 0f, 0f)
        repeat(5) { toy.advance(.045f) }
        toy.cancel()
        repeat(24) { toy.advance(.045f) }
        assertEquals(Phase.READY, toy.phase)
        assertTrue(reactions.isEmpty())
    }
}
