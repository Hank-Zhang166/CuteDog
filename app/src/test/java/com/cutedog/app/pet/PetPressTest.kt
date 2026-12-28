package com.cutedog.app.pet

import org.junit.Assert.*
import org.junit.Test

class PetPressTest {
    private fun press(locked: Boolean = false) = PetPress(20f, 40f, 100, 250, 16, true, !locked)

    @Test fun keepsFirstAndLastPixelsEvenWhenMovesWereBatched() {
        val p = press()
        p.sample(23f, 42f, 349)
        assertTrue(p.isTap(349))
        p.sample(32f, 42f, 350)
        assertTrue(p.dragging)
        assertEquals(12f, p.dx, 0f)
        p.sample(120f, 220f, 360)
        p.sample(157f, 261f, 366)
        assertEquals(137f, p.dx, 0f)
        assertEquals(221f, p.dy, 0f)
        p.sample(20f, 40f, 400)
        assertTrue(p.dragging)
        assertEquals(0f, p.dx, 0f)
        assertFalse(p.isTap(400))
    }

    @Test fun earlyStrokeCannotTurnIntoDrag() {
        val p = press()
        p.sample(50f, 40f, 190)
        p.sample(80f, 40f, 560)
        assertTrue(p.stroking)
        assertFalse(p.dragging)
        assertFalse(p.isTap(560))
    }

    @Test fun tremorAndLockedDogStayPut() {
        val p = press()
        p.sample(20f, 42f, 360)
        assertFalse(p.dragging)
        assertFalse(p.isTap(360))
        val locked = press(true)
        locked.sample(250f, 40f, 610)
        assertFalse(locked.dragging)
        assertFalse(locked.isTap(610))
    }

    @Test fun heldContactCanOnlyBecomeOneOfDragStrokeOrSpeech() {
        assertEquals(200, PetPress.DRAG_MS)
        val head = PetPress(0f, 0f, 20, PetPress.DRAG_MS, 12, false, true)
        head.sample(4f, 0f, 219)
        assertFalse(head.dragging)
        head.sample(14f, 2f, 220)
        assertTrue(head.dragging)
        head.sample(0f, 0f, 500)
        assertFalse(head.claimVoice(1_100))
        val spoken = press()
        spoken.sample(23f, 40f, 585)
        assertFalse(spoken.claimVoice(599))
        assertFalse(spoken.claimVoice(1_099))
        assertTrue(spoken.claimVoice(1_100))
        assertFalse(spoken.claimVoice(1_120))
        spoken.sample(150f, 200f, 1_150)
        assertFalse(spoken.dragging || spoken.stroking || spoken.isTap(1_150))
        assertTrue(press(locked = true).claimVoice(1_100))
        val stroked = press()
        stroked.sample(50f, 140f, 180)
        assertFalse(stroked.claimVoice(1_100))
    }

    @Test fun followsEdgesWithoutTunnellingThroughAvoidanceZone() {
        val area = PetSpace.Box(0f, 0f, 200f, 200f)
        val wall = listOf(PetSpace.Box(70f, 50f, 90f, 140f))
        val initial = PetSpace.Point(40f, 80f)
        val edge = PetSpace.dragTo(initial, PetSpace.Point(180f, 88f), area, wall)
        assertEquals(PetSpace.Point(70f, 88f), edge)
        assertEquals(PetSpace.Point(70f, 113f), PetSpace.dragTo(edge, PetSpace.Point(120f, 113f), area, wall))
        assertEquals(PetSpace.Point(0f, 200f), PetSpace.dragTo(edge, PetSpace.Point(-400f, 700f), area, wall))
    }
}
