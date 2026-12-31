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
        one.rows.zipWithNext { a, b -> assertEquals(step, b - a, step * 0.01f) }
        assertTrue(one.columns.all { it in 0f..1_000f } && one.rows.all { it in 0f..2_000f })
        // Both moved a little north: the lines came down by as much.
        val two = map(listOf(spot(10.0), spot(1_010.0)))
        assertEquals(one.at(spot(0.0)).y - one.rows.first(), two.at(spot(0.0)).y - two.rows.first(), step * 1.02f)
        val off = ((two.at(spot(0.0)).y - two.rows.first()) - (one.at(spot(0.0)).y - one.rows.first())) / step
        assertEquals(0f, off - kotlin.math.round(off), 0.05f)
    }

    @Test
    fun aHandMovesItAndWhatIsUnderItStaysUnderIt() {
        val map = map(listOf(spot(0.0), spot(1_000.0, 500.0)))
        val ground = spot(700.0, 200.0)
        val was = map.at(ground)
        val moved = map.looking(map.held(was.x, was.y, 60f, -40f, 1f)).at(ground)
        assertEquals(was.x + 60, moved.x, 0.5f)
        assertEquals(was.y - 40, moved.y, 0.5f)
        val zoomed = map.looking(map.held(was.x, was.y, 0f, 0f, 3f))
        assertEquals(was.x, zoomed.at(ground).x, 0.5f)
        assertEquals(was.y, zoomed.at(ground).y, 0.5f)
        assertEquals(map.length(80.0) * 3, zoomed.length(80.0), 0.1f)
        // The circle grows with it, and is never too small to see.
        assertEquals(zoomed.length(80.0), zoomed.ring(ground.copy(accuracy = 80f), 7f), 0.1f)
        assertEquals(7f, map.ring(ground.copy(accuracy = 0.5f), 7f))
        assertEquals(0f, map.ring(ground.copy(accuracy = 0f), 7f))
        // Not into the ground, not off the earth.
        val close = map.looking(map.held(500f, 800f, 0f, 0f, 1e9f))
        assertEquals(1_000f / 30, close.length(1.0), 0.1f)
        val far = map.looking(map.held(500f, 800f, 0f, 1e9f, 1e-9f))
        assertEquals(0f, far.on(0.0, 0.0).y, 0.5f)
        assertEquals(2_000f, far.on(0.0, 1.0).y, 0.5f)
    }

    @Test
    fun aTapBringsThemInWithWhoIsInView() {
        val near = spot(0.0)
        val far = spot(3_000.0)
        val map = map(listOf(near))
        val both = map.looking(map.including(far, listOf(near)))
        for (p in listOf(near, far)) assertTrue(both.at(p).let { it.x in 99f..901f && it.y in 299f..1_301f })
        // Someone a little outside: the map moves over, no closer than it was.
        val wide = map(listOf(near, far))
        assertEquals(wide.sight.world, wide.including(spot(-100.0), emptyList()).world, 1.0)
        assertEquals(map.sight, MapSight.between(wide.sight, map.sight, 1f))
        assertEquals(wide.sight.latitude, MapSight.between(wide.sight, map.sight, 0f).latitude, 1e-9)
    }

    private val seen = MapBox(0f, 200f, 1_000f, 1_400f)
    private val edge = MapBox(50f, 250f, 950f, 1_350f)
    private fun edges(vararg at: Pair<Float, Float>) = MapEdge.of(at.mapIndexed { i, (x, y) -> "u$i" to PlacesMap.Point(x, y) }, seen, edge, 100f)

    @Test
    fun aFaceOutsideStandsAtTheEdgeOnItsWay() {
        assertEquals(emptyList(), edges(500f to 800f, 10f to 1_390f), "in view, also right at the side")
        assertEquals(listOf(EdgeFace("u0", 950f, 800f, 90f)), edges(5_000f to 800f))
        assertEquals(listOf(EdgeFace("u0", 500f, 250f, 0f)), edges(500f to -900f))
        assertEquals(listOf(EdgeFace("u0", 50f, 800f, 270f)), edges(-300f to 800f))
        assertEquals(listOf(EdgeFace("u0", 500f, 1_350f, 180f)), edges(500f to 9_000f))
        // North-east at 45 degrees from the middle: the right side, as the box is taller than wide.
        val slant = edges(2_500f to -1_200f).single()
        assertEquals(950f, slant.x, 0.1f)
        assertEquals(350f, slant.y, 0.1f)
        assertEquals(45f, slant.angle, 0.1f)
    }

    @Test
    fun facesAtTheSameEdgeMakeRoomForEachOther() {
        fun EdgeFace.to(o: EdgeFace) = hypot(x - o.x, y - o.y)
        val two = edges(5_000f to 800f, 5_000f to 810f).sortedBy { it.y }
        assertEquals(100f, two[0].to(two[1]), 0.5f)
        assertEquals(800.5f, (two[0].y + two[1].y) / 2, 1f, "each by as much")
        assertEquals(listOf("u0", "u1"), two.map { it.user })
        // Round a corner, and over the line's own start at the top left.
        for (corner in listOf(10_000f to -11_900f, -9_000f to -10_900f, 10_000f to 12_400f)) {
            val three = edges(corner, corner.first + 20f to corner.second, corner.first to corner.second + 20f)
            assertEquals(3, three.size)
            for (i in 0..2) for (j in 0 until i) assertTrue(three[i].to(three[j]) >= 99f, "$three")
            assertTrue(three.all { (it.x == 50f || it.x == 950f || it.y == 250f || it.y == 1_350f) && it.x in 50f..950f && it.y in 250f..1_350f }, "$three")
        }
        // Far apart: nobody moves for anyone.
        assertEquals(edges(5_000f to 800f) + edges(-300f to 800f).map { it.copy(user = "u1") }, edges(5_000f to 800f, -300f to 800f))
        // More than the edge holds: still on it, evenly.
        assertEquals(80, MapEdge.of(List(80) { "u$it" to PlacesMap.Point(5_000f, 800f + it) }, seen, edge, 100f).size)
    }

    @Test
    fun theGroundUnderAFingerIsWhereItIsDrawn() {
        val map = PlacesMap(listOf(spot(0.0), spot(900.0, 400.0)), 900f, 1600f, 40f, 200f, 500f, 100.0)
        for (place in listOf(spot(100.0, 300.0), spot(900.0, 400.0))) {
            val at = map.at(place)
            val ground = map.ground(at.x, at.y)
            assertEquals(0.0, Geo.metres(place.latitude, place.longitude, ground.latitude, ground.longitude), 0.5)
        }
    }
}
