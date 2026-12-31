package com.chencohen.ptt.location

import com.chencohen.ptt.messaging.TextMessage
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [north] and [east] metres from a corner of Tel Aviv. */
internal fun spot(north: Double, east: Double = 0.0, at: Long = 0, accuracy: Float = 10f, speed: Float? = null, heading: Float? = null) =
    Place(32.0853 + north / 111_195.0, 34.7818 + east / (111_195.0 * 0.84727), accuracy, at, speed, heading)

class LocationRulesTest {
    private fun near(expected: Double, value: Double, by: Double) = assertTrue(abs(expected - value) <= by, "$value is not $expected")

    @Test
    fun distancesAndWays() {
        near(1000.0, Geo.metres(spot(0.0), spot(1000.0)), 1.0)
        near(1000.0, Geo.metres(spot(0.0), spot(0.0, 1000.0)), 1.0)
        near(0.0, Geo.bearing(spot(0.0), spot(100.0)), 0.1)
        near(90.0, Geo.bearing(spot(0.0), spot(0.0, 100.0)), 0.1)
        near(225.0, Geo.bearing(spot(0.0), spot(-100.0, -100.0)), 0.1)
        assertEquals(Way.NORTH, Way.of(350.0))
        assertEquals(Way.NORTH, Way.of(-10.0))
        assertEquals(Way.NORTH_EAST, Way.of(23.0))
        assertEquals(Way.SOUTH_WEST, Way.of(225.0))
        assertEquals(Way.NORTH_WEST, Way.of(337.0))
        // Over the date line it is a short way.
        near(222.0, Geo.metres(0.0, 179.999, 0.0, -179.999), 1.0)
    }

    @Test
    fun aDistanceAsItIsSaid() {
        assertEquals(HowFar("0", false), HowFar.of(0.2))
        assertEquals(HowFar("87", false), HowFar.of(87.4))
        assertEquals(HowFar("350", false), HowFar.of(347.0))
        assertEquals(HowFar("1.0", true), HowFar.of(997.0))
        assertEquals(HowFar("1.2", true), HowFar.of(1_234.0))
        assertEquals(HowFar("12", true), HowFar.of(12_345.0))
    }

    @Test
    fun timeLeftCountsAMinuteBegun() {
        assertEquals(TimeLeft(0, 58), TimeLeft.of(57 * 60_000L + 10_000))
        assertEquals(TimeLeft(1, 0), TimeLeft.of(60 * 60_000L))
        assertEquals(TimeLeft(0, 0), TimeLeft.of(-5))
    }

    @Test
    fun aKnownPlaceGoesAtOnceUnderTwoMinutes() {
        assertTrue(LocationRules.goesAtOnce(spot(0.0, at = 1_000), 120_000))
        assertFalse(LocationRules.goesAtOnce(spot(0.0, at = 0), 120_000))
        assertFalse(LocationRules.goesAtOnce(null, 0))
        assertTrue(LocationRules.sharper(spot(0.0, accuracy = 8f, at = 5), spot(0.0, accuracy = 40f, at = 1)))
        assertFalse(LocationRules.sharper(spot(0.0, accuracy = 38f, at = 5), spot(0.0, accuracy = 40f, at = 1)), "hardly better")
        assertFalse(LocationRules.sharper(spot(0.0, accuracy = 8f, at = 0), spot(0.0, accuracy = 40f, at = 1)), "older")
    }

    @Test
    fun aSentPlaceGivesWayToABetterOne() {
        val sent = spot(0.0, accuracy = 10f, at = 1_000)
        assertTrue(LocationRules.better(spot(0.0, accuracy = 7f, at = 2_000), sent))
        assertFalse(LocationRules.better(spot(3.0, accuracy = 9f, at = 2_000), sent), "a fix that moves about")
        assertFalse(LocationRules.better(spot(19.0, accuracy = 10f, at = 2_000), sent), "both may be wrong by that much")
        assertTrue(LocationRules.better(spot(21.0, accuracy = 10f, at = 2_000), sent), "I walked on")
        assertFalse(LocationRules.better(spot(21.0, accuracy = 30f, at = 2_000), sent), "too vague to say so")
        assertFalse(LocationRules.better(spot(21.0, accuracy = 10f, at = 500), sent), "older")
        assertFalse(LocationRules.better(spot(4.0, accuracy = 1f, at = 2_000), spot(0.0, accuracy = 1f, at = 1_000)), "a step")
        // Good enough only once it was read again later.
        val good = spot(0.0, accuracy = 5f, at = 1_000)
        assertFalse(LocationRules.goodEnough(good, 1_000, spot(1.0, accuracy = 5f, at = 10_000)))
        assertTrue(LocationRules.goodEnough(good, 1_000, spot(1.0, accuracy = 5f, at = 11_000)))
        assertFalse(LocationRules.goodEnough(sent, 1_000, spot(1.0, accuracy = 10f, at = 50_000)))
        assertFalse(LocationRules.goodEnough(spot(0.0, accuracy = 0f), 0, spot(0.0, at = 50_000)), "how exact isn't known")
    }

    @Test
    fun placesGoByMovingByTimeAndByWhoWatches() {
        val here = spot(0.0)
        assertTrue(LocationRules.due(null, 0, here, false, 0))
        assertFalse(LocationRules.due(here, 0, spot(20.0), false, 4_000), "moving, but too soon")
        assertTrue(LocationRules.due(here, 0, spot(20.0), false, 5_000))
        assertFalse(LocationRules.due(here, 0, spot(3.0), false, 30_000), "at rest")
        assertTrue(LocationRules.due(here, 0, spot(3.0), false, 60_000), "the heartbeat")
        assertTrue(LocationRules.due(here, 0, here, true, 1_000), "watched")
        assertFalse(LocationRules.due(here, 0, here, true, 500))
    }

    @Test
    fun closeAndTheSamePlace() {
        assertEquals(Near.SAME, LocationRules.near(spot(0.0), spot(40.0)))
        assertEquals(Near.CLOSE, LocationRules.near(spot(0.0), spot(80.0)))
        assertEquals(Near.FAR, LocationRules.near(spot(0.0), spot(120.0)))
        assertNull(LocationRules.near(spot(0.0), spot(0.0, accuracy = 2_000f)), "a rough place says nothing")
        // Far is said only after close; close again every half a minute.
        assertFalse(LocationRules.sayNear(Near.FAR, null, 0, 0))
        assertTrue(LocationRules.sayNear(Near.CLOSE, null, 0, 0))
        assertFalse(LocationRules.sayNear(Near.CLOSE, Near.CLOSE, 0, 29_000))
        assertTrue(LocationRules.sayNear(Near.CLOSE, Near.CLOSE, 0, 30_000))
        assertTrue(LocationRules.sayNear(Near.FAR, Near.CLOSE, 0, 1))
        assertFalse(LocationRules.sayNear(Near.FAR, Near.FAR, 0, 90_000))
        assertTrue(LocationRules.together(listOf(Near.SAME, Near.SAME)))
        assertFalse(LocationRules.together(listOf(Near.SAME, null)))
        assertFalse(LocationRules.together(emptyList()))
    }

    @Test
    fun theTrailStaysShort() {
        var trail = emptyList<TrailPoint>()
        for (i in 0 until 1_000) trail = LocationRules.trail(trail, spot(i * 12.0))
        assertTrue(trail.size in 40..120, "${trail.size}")
        assertEquals(spot(0.0).latitude, trail.first().latitude)
        assertEquals(spot(999 * 12.0).latitude, trail.last().latitude)
        assertEquals(trail, LocationRules.trail(trail, spot(999 * 12.0 + 4)))
    }

    @Test
    fun keepSharingStandsAMinuteUnderMyNewestLocation() {
        val mine = TextMessage("l", "dana", outgoing = true, body = "", at = 1_000, location = SharedLocation(spot(0.0), here = true))
        val theirs = TextMessage("t", "dana", outgoing = false, body = "ok", at = 2_000)
        assertEquals("l", LocationRules.offer(listOf(mine, theirs), 30_000)?.id, "their answer doesn't take it away")
        assertNull(LocationRules.offer(listOf(mine), 61_000))
        assertNull(LocationRules.offer(listOf(mine, mine.copy(id = "m", location = null)), 30_000), "I wrote on")
        assertNull(LocationRules.offer(listOf(mine.copy(location = SharedLocation(spot(0.0)))), 30_000), "sent from another phone of mine")
        assertNull(LocationRules.offer(listOf(mine.copy(location = SharedLocation(spot(0.0), until = 90_000, here = true))), 30_000))
    }

    @Test
    fun closingIsTheLastTenSeconds() {
        val closing = Closing()
        assertEquals(Closing.Kind.NEITHER, closing.at(0, 1_000.0).kind)
        assertEquals(Closing.Kind.NEITHER, closing.at(1_000, 990.0).kind, "too soon to say")
        for (s in 2..12) closing.at(s * 1_000L, 1_000.0 - s * 10)
        // 10 m/s, 870 m to go: a minute and a half.
        assertEquals(Closing.Now(Closing.Kind.CLOSER, 2), closing.at(13_000, 870.0))
        for (s in 14..30) closing.at(s * 1_000L, 870.0 + (s - 14) * 2)
        assertEquals(Closing.Now(Closing.Kind.APART, null), closing.at(31_000, 904.0))
        closing.forget()
        for (s in 32..45) closing.at(s * 1_000L, 900.0 + s % 2)
        assertEquals(Closing.Kind.NEITHER, closing.at(46_000, 900.0).kind, "a fix that moves about")
    }

    @Test
    fun aPlaceTravelsInItsNumbers() {
        val place = Place(-33.8567844, 151.2152967, 11.2f, 1_234, speed = 11.7f, heading = 359.8f)
        val back = assertNotNull(SpotContent.of(place).toPlace())
        near(place.latitude, back.latitude, 1e-7)
        near(place.longitude, back.longitude, 1e-7)
        assertEquals(12f, back.accuracy)
        assertEquals(11.7f, back.speed)
        assertEquals(0f, back.heading)
        assertNull(SpotContent.of(place.copy(speed = 0.1f)).toPlace()?.heading, "standing, it heads nowhere")
        assertNull(SpotContent(latE7 = 1_000_000_000).toPlace())
        assertEquals("📍 -33.85678, 151.21530", place.fallback())
        assertEquals("📍 0.00000, -0.50000", Place(0.0, -0.5).fallback())
    }

    @Test
    fun whenAShareIsOver() {
        val live = SharedLocation(spot(0.0), until = 100, since = 1)
        assertTrue(live.live(50))
        assertFalse(live.live(100))
        assertEquals(0L, live.over(50))
        assertEquals(100L, live.over(150))
        assertEquals(60L, live.copy(endedAt = 60).over(150))
        assertEquals(100L, live.copy(endedAt = 160).over(170))
        assertEquals(0L, SharedLocation(spot(0.0)).over(9))
        assertEquals(70L, live.ended(70).endedAt)
    }

    @Test
    fun theCompassHoldsAtAnyTilt() {
        // Rows: the world's east, north and up of the phone's x, y and z.
        val flatNorth = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        near(0.0, Compass.heading(flatNorth, 0).toDouble(), 0.1)
        // Flat, its top to the east: x points south, y east.
        val flatEast = floatArrayOf(0f, 1f, 0f, -1f, 0f, 0f, 0f, 0f, 1f)
        near(90.0, Compass.heading(flatEast, 0).toDouble(), 0.1)
        // Held up, its back to the east: x south, y up, z west.
        val upEast = floatArrayOf(0f, 0f, -1f, -1f, 0f, 0f, 0f, 1f, 0f)
        near(90.0, Compass.heading(upEast, 0).toDouble(), 0.1)
        // On its side, flat, the screen's top the phone's x: south.
        near(180.0, Compass.heading(flatEast, 1).toDouble(), 0.1)
        near(180.0, Compass.heading(flatNorth, 2).toDouble(), 0.1)
    }
}
