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

    @Test fun pushingRequires300msOnTheSameSideIncludingAtTheScreenLimit() {
        for (edge in Rim.entries) {
            val at = edge.anchor(Point(200f, 300f), area)
            val beyond = Point(at.x + 14 * edge.x, at.y + 14 * edge.y)
            val hold = EdgePush()
            hold.sample(at, at, area, 5f, 40)
            assertNull(hold.ready(800))
            hold.sample(at, beyond, area, 5f, 900)
            hold.sample(at, beyond, area, 5f, 1150)
            assertNull(hold.ready(1199))
            assertEquals(edge, hold.ready(1200))
            hold.reset()
            assertNull(hold.ready(5000))
        }
    }

    @Test fun inwardMotionAndChangingEdgesCancelTheOriginalTimer() {
        val hold = EdgePush()
        val p = Point(50f,70f)
        hold.sample(p, Point(15f,70f), area, 4f, 0)
        hold.sample(p, Point(30f,70f), area, 4f, 250)
        assertNull(hold.ready(300))
        hold.sample(p, Point(10f,70f), area, 4f, 400)
        hold.sample(p, Point(50f,30f), area, 4f, 680)
        assertNull(hold.ready(700))
        assertEquals(Rim.TOP, hold.ready(980))
    }
}
