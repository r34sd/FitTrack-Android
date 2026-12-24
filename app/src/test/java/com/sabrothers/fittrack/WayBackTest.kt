package com.sabrothers.fittrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

class WayBackTest {
    /** Metres east and north of a point in London. */
    private fun p(x: Double, y: Double) = GeoPoint(51.5 + y / 111_195, -0.16 + x / (111_195 * cos(Math.toRadians(51.5))))
    private fun line(vararg corners: Pair<Int, Int>) = corners.toList().zipWithNext().flatMap { (a, b) ->
        val n = maxOf(kotlin.math.abs(b.first - a.first), kotlin.math.abs(b.second - a.second)) / 10
        (0 until n).map { p(a.first + (b.first - a.first) * it / n.toDouble(), a.second + (b.second - a.second) * it / n.toDouble()) }
    } + p(corners.last().first.toDouble(), corners.last().second.toDouble())

    @Test fun leadsBackAlongTheSamePath() {
        val g = PathGuide.wayBack(line(0 to 0, 500 to 0, 500 to 300))!!
        assertEquals(p(0.0, 0.0), g.points.last())
        val far = g.update(p(500.0, 300.0))
        assertEquals(800.0, far.remaining, 10.0)
        assertEquals("south", compassPoint(far.direction))
        val turned = g.update(p(300.0, 0.0))
        assertEquals(300.0, turned.remaining, 10.0)
        assertEquals("west", compassPoint(turned.direction))
        assertFalse(turned.arrived)
        assertTrue(g.update(p(5.0, 0.0)).arrived)
    }

    @Test fun pointsBackToTheLineWhenOffIt() {
        val g = PathGuide.wayBack(line(0 to 0, 500 to 0))!!
        g.update(p(300.0, 0.0))
        val off = g.update(p(300.0, 80.0))
        assertTrue(off.offPath)
        assertEquals(80.0, off.offBy, 2.0)
        assertEquals("south", compassPoint(off.direction))
        assertTrue(g.update(p(300.0, 30.0)).offPath) // not until properly back on it
        assertFalse(g.update(p(290.0, 5.0)).offPath)
    }

    @Test fun skipsDeadEnds() {
        // 300 m along, 200 m up a side path and back, then 100 m further.
        val g = PathGuide.wayBack(line(0 to 0, 300 to 0, 300 to 200, 300 to 0, 400 to 0))!!
        assertEquals(400.0, g.length, 25.0)
    }

    @Test fun aLoopStartsAtItsBeginning() {
        val loop = line(0 to 0, 200 to 0, 200 to 200, 0 to 200, 0 to 0)
        val g = PathGuide.of(loop)!!
        assertFalse(g.update(p(0.0, 0.0)).arrived)
        assertEquals(800.0, g.progress!!.remaining, 20.0)
    }

    @Test fun needsALine() {
        assertNull(PathGuide.wayBack(listOf(p(0.0, 0.0))))
        assertNull(PathGuide.of(listOf(p(0.0, 0.0), p(0.0, 0.0))))
    }

    @Test fun savedTracksKeepBothEnds() {
        val long = List(20_000) { p(it * 9.0, 0.0) }
        val (kept, _) = WorkoutStore.thinRoute(long, emptyList())
        assertEquals(long.first(), kept.first())
        assertEquals(long.last(), kept.last())
        assertTrue(kept.size <= 3000)
    }
}
