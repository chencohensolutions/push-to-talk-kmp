package com.chencohen.ptt.location

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlacesMapTest {
    private fun map(places: List<Place>) = PlacesMap(places, 1_000f, 2_000f, margin = 100f, top = 200f, bottom = 600f, least = 100.0)

    @Test
    fun everyoneIsInsideWithNorthUp() {
        val south = spot(0.0)
        val north = spot(1_500.0, 400.0)
        val map = map(listOf(south, north))
        val a = map.at(south)
        val b = map.at(north)
        for (p in listOf(a, b)) assertTrue(p.x in 99f..901f && p.y in 299f..1_301f, "$p")
        assertTrue(b.y < a.y && b.x > a.x)
        // As far apart on the map as its scale says.
        val metres = Geo.metres(south, north)
        assertTrue(abs(hypot(a.x - b.x, a.y - b.y) - map.length(metres)) < 5f)
    }

    @Test
    fun onePlaceIsInTheMiddleOfWhatShows() {
        val map = map(listOf(spot(0.0)))
        val p = map.at(spot(0.0))
        assertEquals(500f, p.x, 0.5f)
        assertEquals(800f, p.y, 0.5f)
        assertTrue(map.length(100.0) <= 800.5f, "never closer than the least")
        assertTrue(map.length(map.round.toDouble()) <= 1_000f / 3)
    }

    @Test
    fun theGridStaysWithTheGround() {
        val one = map(listOf(spot(0.0), spot(1_000.0)))
        val step = one.length(one.round.toDouble())
        assertTrue(one.columns.size > 1 && one.rows.size > 1)
        one.rows.zipWithNext { a, b -> assertEquals(step, b - a, 0.5f) }
        assertTrue(one.columns.all { it in 0f..1_000f } && one.rows.all { it in 0f..2_000f })
        // Both moved a little north: the lines came down by as much.
        val two = map(listOf(spot(10.0), spot(1_010.0)))
        assertEquals(one.at(spot(0.0)).y - one.rows.first(), two.at(spot(0.0)).y - two.rows.first(), step * 1.02f)
        val off = ((two.at(spot(0.0)).y - two.rows.first()) - (one.at(spot(0.0)).y - one.rows.first())) / step
        assertEquals(0f, off - kotlin.math.round(off), 0.05f)
    }
}
