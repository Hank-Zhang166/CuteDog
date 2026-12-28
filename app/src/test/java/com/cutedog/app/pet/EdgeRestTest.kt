package com.cutedog.app.pet

import com.cutedog.app.pet.PetSpace.Box
import com.cutedog.app.pet.PetSpace.Point
import org.junit.Assert.*
import org.junit.Test

class EdgeRestTest {
    private val area = Box(50f, 70f, 350f, 680f)

    @Test fun leapStaysWholeThenCrossesTheRimAtEverySide() {
        val origin = Point(200f, 240f)
        for (rim in Rim.entries) {
            val edge = rim.anchor(origin, area)
            assertEquals(origin, EdgeLeap.pose(origin, edge, rim, 100f, 0f).center)
            val poses = (0..60).map { EdgeLeap.pose(origin, edge, rim, 100f, it / 60f) }
            assertTrue(poses.zipWithNext().all { (a,b) -> b.slip >= a.slip })
            assertEquals(103f, poses.last().slip, .001f)
            assertEquals(edge, poses.last().center)
            if (rim.x != 0) assertTrue(poses[30].center.y < origin.y - 30f)
            assertEquals(103f, EdgeLeap.pose(edge, edge, rim, 100f, 1f).slip, .001f)
        }
    }

    @Test fun idleUsesTheClosestReachableEdge() {
        val from = Point(300f, 250f)
        assertEquals(Rim.RIGHT, Rim.closest(from, area, emptyList()))
        assertEquals(Rim.TOP, Rim.closest(from, area, listOf(Box(320f, 220f, 360f, 280f))))
        assertEquals(10_000L, EdgePush.IDLE_MS)
    }

    @Test fun headOccupiesHalfThePaintedAreaAndKeepsAnAccessibleTarget() {
        val standard = PeekSize.forPet(378, 2.625f)
        assertEquals(.5f, standard.drawing * standard.drawing / (193f * 193f), .01f)
        assertEquals(standard.drawing, standard.target)
        val small = PeekSize.forPet(96, 1f)
        assertEquals(38, small.drawing)
        assertEquals(48, small.target)
        assertEquals(64, PeekSize.forPet(264, 1f).drawing)
    }

    @Test fun outwardComponentDocksImmediatelyWithoutADeadline() {
        for (edge in Rim.entries) {
            val at = edge.anchor(Point(200f, 300f), area)
            val push = EdgePush()
            push.start(at)
            assertNull(push.sample(at, at, area))
            val beyond = Point(at.x + .5f * edge.x, at.y + .5f * edge.y)
            assertEquals(edge, push.sample(at, beyond, area))
            assertNull(push.sample(at, beyond, area))
            assertNull(push.sample(at, at, area))
        }
    }

    @Test fun diagonalOutwardIsEnoughButTangentialOrInwardMotionIsNot() {
        val push = EdgePush()
        val p = Point(area.right, 180f)
        push.start(p)
        assertEquals(Rim.RIGHT, push.sample(p, Point(p.x + 4, 182f), area))
        assertNull(push.sample(p, Point(p.x + 4, 189f), area))
        assertNull(push.sample(p, Point(p.x + 2, 194f), area))
        assertNull(push.sample(Point(p.x - 40, 200f), Point(p.x + 8, 200f), area))
    }

    @Test fun allPosesShareABoundedJumpWithoutTurnOrDecoderWait() {
        assertEquals(0f, EdgeLeap.flight(EdgeLeap.LOAD_MS), .001f)
        assertEquals(1f, EdgeLeap.flight(EdgeLeap.VANISH_MS), .001f)
        assertEquals(0f, EdgeLeap.reveal(EdgeLeap.VANISH_MS), .001f)
        assertEquals(1f, EdgeLeap.reveal(EdgeLeap.DOCK_MS), .001f)
        assertTrue(EdgeLeap.DOCK_MS <= 450L)
    }
}
