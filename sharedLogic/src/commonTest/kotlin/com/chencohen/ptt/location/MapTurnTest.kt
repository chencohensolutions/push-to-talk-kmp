package com.chencohen.ptt.location

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapTurnTest {
    private fun map(places: List<Place>, turn: Float) = PlacesMap(places, 1_000f, 2_000f, margin = 100f, top = 200f, bottom = 600f, least = 100.0, turn = turn)

    @Test
    fun theShortWayRound() {
        assertEquals(20f, MapTurn.way(350f, 10f))
        assertEquals(-20f, MapTurn.way(10f, 350f))
        assertEquals(0f, MapTurn.way(90f, 90f))
        assertEquals(180f, abs(MapTurn.way(0f, 180f)))
    }

    @Test
    fun itGoesSoftlyOverNorthAndStandsInAStillHand() {
        val turn = MapTurn(340f)
        var now = 1_000L
        fun hold(heading: Float, times: Int): List<Float> = List(times) { now += 20; turn.take(heading, now) }
        val way = hold(20f, 100)
        // Clockwise over north, never back, never too far.
        val gone = way.map { MapTurn.way(340f, it) }
        assertTrue(gone.zipWithNext().all { (a, b) -> b >= a } && gone.all { it in 0f..40f }, "$gone")
        assertTrue(gone.first() < 10f, "no jump")
        assertTrue(gone[14] > 40f * 0.8f, "most of it in 0.3 s: ${gone[14]}")
        val rest = way.last()
        assertEquals(0f, MapTurn.way(rest, 20f), MapTurn.STOPS)
        // It trembles: the map doesn't.
        assertEquals(setOf(rest), listOf(22f, 18f, 21f, 19.5f, 22.4f).flatMap { hold(it, 3) }.toSet())
        // Turned a little for real: it goes all the way.
        assertEquals(0f, MapTurn.way(hold(24f, 60).last(), 24f), MapTurn.STOPS)
    }

    @Test
    fun aSlowCompassGetsThereAsSoon() {
        fun after(everyMs: Long): Float {
            val turn = MapTurn()
            var now = 5L
            turn.take(0f, now)
            repeat((300 / everyMs).toInt()) { now += everyMs; turn.take(90f, now) }
            return turn.shown
        }
        assertEquals(after(20), after(100), 1f)
    }

    @Test
    fun whatIsAheadIsUp() {
        val me = spot(0.0)
        val around = listOf(spot(500.0) to 0f, spot(0.0, 500.0) to 90f, spot(-500.0) to 180f, spot(0.0, -500.0) to 270f, spot(500.0, 500.0) to 45f)
        for ((there, heading) in around) {
            val map = map(listOf(me, there), heading)
            val a = map.at(me)
            val b = map.at(there)
            assertEquals(a.x, b.x, 1f, "$heading")
            assertTrue(b.y < a.y - 100, "$heading")
        }
        // Facing east, north is at the left.
        val east = map(listOf(me), 90f)
        assertTrue(east.at(spot(20.0)).let { it.x < 499f && abs(it.y - 800f) < 1f })
    }

    @Test
    fun everyoneIsInViewAtAnyTurnAndTheMiddleStays() {
        val places = listOf(spot(0.0), spot(1_500.0, 400.0), spot(300.0, -900.0))
        for (turn in 0 until 360 step 15) {
            val map = map(places, turn.toFloat())
            for (p in places.map(map::at)) assertTrue(p.x in 99f..901f && p.y in 299f..1_301f, "$turn: $p")
            // Someone in the middle stays there, a hand's map turns about it too.
            val held = map.looking(map.centring(places[1]))
            assertEquals(500f, held.at(places[1]).x, 0.5f)
            assertEquals(800f, held.at(places[1]).y, 0.5f)
            assertEquals(held.sight, map.looking(held.sight).sight)
            // To scale, whichever way.
            val (a, b) = places.take(2).map(map::at)
            assertEquals(map.length(Geo.metres(places[0], places[1])), hypot(a.x - b.x, a.y - b.y), 5f)
            val including = map.looking(map.including(spot(4_000.0), places)).at(spot(4_000.0))
            assertTrue(including.x in 99f..901f && including.y in 299f..1_301f)
        }
    }

    @Test
    fun aHandAndAHoldGoByTheScreen() {
        val map = map(listOf(spot(0.0), spot(1_000.0, 500.0)), 130f)
        val ground = spot(700.0, 200.0)
        val was = map.at(ground)
        val moved = map.looking(map.held(was.x, was.y, 60f, -40f, 1f)).at(ground)
        assertEquals(was.x + 60, moved.x, 0.5f)
        assertEquals(was.y - 40, moved.y, 0.5f)
        val zoomed = map.looking(map.held(was.x, was.y, 0f, 0f, 3f)).at(ground)
        assertEquals(was.x, zoomed.x, 0.5f)
        assertEquals(was.y, zoomed.y, 0.5f)
        val under = map.ground(was.x, was.y)
        assertEquals(0.0, Geo.metres(ground.latitude, ground.longitude, under.latitude, under.longitude), 0.5)
    }

    @Test
    fun theStreetsAreToldToShowTheSame() {
        val places = listOf(spot(0.0), spot(1_000.0, 500.0))
        for (turn in listOf(0f, 40f, 180f, 275f)) {
            val map = map(places, turn)
            val camera = assertNotNull(map.camera(2f))
            assertEquals(turn.toDouble(), camera.bearing)
            assertEquals(log2(map.sight.world / 1_024), camera.zoom, 1e-9)
            // The ground it has in its middle is what is drawn in the box's middle.
            val middle = map.at(camera.latitude, camera.longitude)
            assertEquals(500f, middle.x, 0.5f)
            assertEquals(1_000f, middle.y, 0.5f)
        }
        // Lying on its side the box reaches over the earth's ends sooner or later than upright: never asked for there.
        val whole = map(places, 0f).let { it.looking(it.held(500f, 800f, 0f, 0f, 1e-9f)) }
        assertNotNull(whole.camera(1f))
        val slant = PlacesMap(places, 1_000f, 2_000f, 100f, 200f, 600f, 100.0, looks = whole.sight, turn = 30f)
        assertNull(slant.camera(1f))
    }

    @Test
    fun theGridCoversTheBoxHoweverItIsTurned() {
        val map = map(listOf(spot(0.0), spot(1_000.0)), 45f)
        val step = map.length(map.round.toDouble())
        assertTrue(map.columns.first() <= map.grid.left + step * 1.02f && map.columns.last() >= map.grid.right - step * 1.02f)
        assertTrue(map.rows.first() <= map.grid.top + step * 1.02f && map.rows.last() >= map.grid.bottom - step * 1.02f)
        for ((x, y) in listOf(0f to 0f, 1_000f to 0f, 0f to 2_000f, 1_000f to 2_000f)) assertTrue(hypot(x - map.pivot.x, y - map.pivot.y) <= map.grid.right - map.pivot.x + 0.5f)
        assertEquals(MapBox(0f, 0f, 1_000f, 2_000f), map(listOf(spot(0.0)), 0f).grid)
    }
}
