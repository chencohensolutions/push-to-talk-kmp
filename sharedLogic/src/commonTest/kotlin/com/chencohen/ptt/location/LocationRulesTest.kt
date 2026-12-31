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
        assertFalse(LocationRules.due(here, 0, spot(20.0), false, 2_000), "elsewhere, but too soon")
        assertTrue(LocationRules.due(here, 0, spot(20.0), false, 3_000))
        assertFalse(LocationRules.due(here, 0, spot(20.0, accuracy = 25f), false, 3_000), "not surely elsewhere")
        assertFalse(LocationRules.due(here, 0, spot(3.0), false, 30_000), "at rest")
        assertTrue(LocationRules.due(here, 0, spot(3.0), false, 60_000), "the heartbeat")
        assertTrue(LocationRules.due(here, 0, here, true, 1_000), "watched")
        assertFalse(LocationRules.due(here, 0, here, true, 500))
    }

    @Test
    fun aFaceGoesOnTheWayItWentForTwentySecondsAtMost() {
        val north = spot(0.0, at = 1_000, speed = 2f, heading = 0f)
        near(6.0, Geo.metres(north, Glide.at(north, 4_000)), 0.05)
        near(0.0, Geo.bearing(north, Glide.at(north, 4_000)), 0.1)
        near(40.0, Geo.metres(north, Glide.at(north, 60_000)), 0.1)
        assertEquals(north, Glide.at(north, 500), "before it, by a clock a little off")
        val west = spot(0.0, at = 0, speed = 10f, heading = 270f)
        near(100.0, Geo.metres(west, Glide.at(west, 10_000)), 0.5)
        near(270.0, Geo.bearing(west, Glide.at(west, 10_000)), 0.2)
        // Standing, or which way isn't known, or where is only guessed.
        for (p in listOf(north.copy(speed = 0.4f), north.copy(speed = null), north.copy(heading = null), north.copy(accuracy = 200f))) assertEquals(p, Glide.at(p, 4_000))
        fun share(user: String, until: Long) = LiveShare("1", "dana", user, north, until, 0, emptyList(), 1_000)
        assertTrue(Glide.of(share("dana", 9_000), 4_000) != north)
        assertEquals(north, Glide.of(share("dana", 4_000), 4_000), "over")
        assertEquals(north, Glide.of(share("", 9_000), 4_000), "mine is read, not guessed")
    }

    @Test
    fun aPlaceGoesWhenIAmNotWhereTheyThink() {
        val told = spot(0.0, at = 0, speed = 1.4f, heading = 0f)
        fun here(s: Int, north: Double, east: Double = 0.0, speed: Float? = 1.4f, heading: Float? = 0f, accuracy: Float = 5f) = spot(north, east, s * 1_000L, accuracy, speed, heading)
        assertFalse(Glide.differs(told, here(8, 11.2)))
        assertFalse(Glide.differs(told, here(8, 18.0, heading = 20f, speed = 2f)), "a little faster and aside")
        assertTrue(Glide.differs(told, here(8, 25.0)))
        assertFalse(Glide.differs(told, here(8, 25.0, accuracy = 20f)))
        assertTrue(Glide.differs(told, here(3, 4.0, speed = 0f, heading = null)), "stopped")
        assertFalse(Glide.differs(told, here(3, 4.0, speed = 0.4f)), "slow, not stopped")
        assertTrue(Glide.differs(told, here(3, 4.0, heading = 300f)), "a turn")
        assertFalse(Glide.differs(told.copy(heading = 350f), here(3, 4.0, heading = 20f)), "30 degrees, over north")
        val stood = told.copy(speed = 0f, heading = null)
        assertTrue(Glide.differs(stood, here(3, 1.0)), "began to go")
        assertFalse(Glide.differs(stood, here(3, 1.0, speed = 0.6f)), "a fix that wanders")
        assertFalse(Glide.differs(stood, here(3, 9.0, speed = null, heading = null)))
    }

    /** A place each second along [at], through the sender's rule: when each went. */
    private fun sent(seconds: Int, at: (Int) -> Place): List<Int> {
        var last: Place? = null
        var lastAt = 0L
        return (0..seconds).filter { s ->
            val here = at(s)
            LocationRules.due(last, lastAt, here, false, s * 1_000L).also { if (it) { last = here; lastAt = s * 1_000L } }
        }
    }

    @Test
    fun aSteadyWalkSendsFewAndEveryChangeAtOnce() {
        val steady = sent(300) { spot(1.4 * it, at = it * 1_000L, accuracy = 6f, speed = 1.4f, heading = 0f) }
        println("a steady walk of 300 s: ${steady.size}")
        assertTrue(steady.size in 15..20, "$steady")
        assertTrue(steady.zipWithNext().all { (a, b) -> (b - a) * 1_000L < Glide.MOST_MS }, "the next comes before their guess runs out")
        // As a phone reads it: the place, the speed and the heading wander.
        val r = kotlin.random.Random(3)
        val real = sent(300) { spot(1.4 * it + r.nextDouble(-2.0, 2.0), r.nextDouble(-2.0, 2.0), it * 1_000L, 6f, 1.4f + r.nextFloat() * 0.4f - 0.2f, Geo.turn(r.nextDouble(-15.0, 15.0)).toFloat()) }
        println("wandering: ${real.size}")
        assertTrue(real.size < 30, "$real")
        val drive = sent(300) { spot(14.0 * it, at = it * 1_000L, accuracy = 6f, speed = 14f, heading = 0f) }
        println("a steady drive: ${drive.size}")
        assertTrue(drive.size in 15..20, "$drive")
        // Walking north, east from 100 s, standing from 150 s to 250 s, and on.
        val mixed = sent(300) {
            val t = it * 1_000L
            when {
                it < 100 -> spot(1.4 * it, at = t, accuracy = 6f, speed = 1.4f, heading = 0f)
                it < 150 -> spot(140.0, 1.4 * (it - 100), t, 6f, 1.4f, 90f)
                it < 250 -> spot(140.0, 70.0, t, 6f, 0f)
                else -> spot(140.0, 70.0 + 1.4 * (it - 250), t, 6f, 1.4f, 90f)
            }
        }
        for (change in listOf(100, 150, 250)) assertTrue(mixed.any { it in change..change + 2 }, "$change in $mixed")
        assertEquals(1, mixed.count { it in 153..249 }, "standing, the heartbeat alone")
    }

    @Test
    fun standingStillIsThirtySecondsInOnePlace() {
        fun still(seconds: Int, slow: Boolean = false, every: Int = 1, at: (Int) -> Place): Stillness = Stillness().also { s -> for (i in 0..seconds step every) s.take(at(i), slow) }
        assertFalse(still(29) { spot(0.0, at = it * 1_000L) }.still)
        assertTrue(still(30) { spot(it % 3.0, at = it * 1_000L, speed = 0f) }.still)
        assertFalse(still(60) { spot(1.4 * it, at = it * 1_000L, speed = 1.4f) }.still)
        assertFalse(still(60) { spot(1.4 * it, at = it * 1_000L) }.still, "no speed said")
        assertFalse(still(60) { spot(0.9 * it, at = it * 1_000L, accuracy = 90f) }.still, "slow and vague, but 30 m away")
        assertTrue(still(40) { spot(it % 4.0, at = it * 1_000L, speed = 0.7f).copy(speedAccuracy = 1.5f) }.still, "a speed that is less than it may be wrong by")
        assertFalse(still(60, every = 15) { spot(0.0, at = it * 1_000L) }.still, "too seldom to tell")
        val rest = still(31) { spot(0.0, at = it * 1_000L, accuracy = 5f) }
        rest.take(spot(60.0, at = 91_000, accuracy = 80f), slow = true)
        assertTrue(rest.still, "a vague one that may be the same place")
        rest.take(spot(60.0, at = 151_000, accuracy = 20f), slow = true)
        assertFalse(rest.still)
    }

    @Test
    fun aWayGrowsBackwardsWithNothingDrawnMoving() {
        val path = (0..3_000).map { spot(it * 3.0, at = it * 1_000L) }
        val late = LocationRules.way(path.drop(2_500), 3_000_000)
        val more = LocationRules.way(path.drop(1_500), 3_000_000)
        assertEquals(late.points.last(), late.points[late.anchor])
        assertEquals(late.points, more.points.takeLast(late.points.size - 1).let { listOf(late.points.first()) + it }, "all but where it began")
        assertEquals(more.points.last(), more.points[more.anchor])
        // Going on, the anchor stays the same point, also as the way is thinned.
        var on = more
        for (i in 1..3_000) on = LocationRules.on(on, spot(9_000.0 + i * 3.0, at = 3_000_000L + i * 1_000))
        assertTrue(on.points.size <= LocationRules.WAY_MOST)
        near(9_000.0, Geo.metres(32.0853, 34.7818, on.points[on.anchor].latitude, 34.7818), 50.0)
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
    fun farEnoughForACoarsePlace() {
        fun far(metres: Double, was: Boolean = false, mine: Float = 10f, theirs: Float = 10f) = LocationRules.far(spot(0.0, accuracy = mine), spot(metres, accuracy = theirs), was)
        assertTrue(far(1_300.0))
        assertFalse(far(1_100.0), "not yet")
        assertTrue(far(1_100.0, was = true), "still")
        assertFalse(far(1_000.0, was = true))
        // The nearest they can be counts, whosever place is vague.
        assertFalse(far(1_400.0, was = true, mine = 500f))
        assertFalse(far(1_400.0, was = true, theirs = 500f))
        assertTrue(far(1_600.0, was = true, mine = 500f))
        // Not known: a fine one.
        assertFalse(LocationRules.far(null, spot(9_000.0), was = true))
        assertFalse(far(9_000.0, mine = 0f))
        assertFalse(far(9_000.0, theirs = 0f))
        assertTrue(LocationRules.FAR_EVERY_MS < LocationRules.FRESH_MS)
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
        assertEquals("l", LocationRules.offer(listOf(mine), 90_000, open = true)?.id, "not while its menu is open")
        assertNull(LocationRules.offer(listOf(mine, mine.copy(id = "m", location = null)), 90_000, open = true))
        assertNull(LocationRules.offer(listOf(mine, mine.copy(id = "m", location = null)), 30_000), "I wrote on")
        assertNull(LocationRules.offer(listOf(mine.copy(location = SharedLocation(spot(0.0)))), 30_000), "sent from another phone of mine")
        assertNull(LocationRules.offer(listOf(mine.copy(location = SharedLocation(spot(0.0), until = 90_000, here = true))), 30_000))
    }

    @Test
    fun untilHomeAndUntilTogetherAreOfferedWhereTheyCanCome() {
        assertEquals(listOf(ShareEnd.HOME, ShareEnd.TOGETHER), LocationRules.ends(homeKnown = true, home = false, someone = true))
        assertEquals(listOf(ShareEnd.TOGETHER), LocationRules.ends(homeKnown = false, home = false, someone = true), "no home Wi-Fi chosen")
        assertEquals(listOf(ShareEnd.BACK_HOME, ShareEnd.TOGETHER), LocationRules.ends(homeKnown = true, home = true, someone = true), "home already: out and back")
        assertEquals(emptyList(), LocationRules.ends(homeKnown = false, home = true, someone = false))
        assertEquals(listOf(ShareEnd.HOME), LocationRules.ends(homeKnown = true, home = false, someone = false), "nobody else there")
        // On the sheet of a share that runs: what it doesn't do already.
        val out = listOf(ShareEnd.HOME, ShareEnd.TOGETHER)
        assertEquals(out, LocationRules.instead(ShareEnd.TIME, out))
        assertEquals(listOf(ShareEnd.TOGETHER), LocationRules.instead(ShareEnd.BACK_HOME, out), "out now, the two are one")
        assertEquals(listOf(ShareEnd.HOME), LocationRules.instead(ShareEnd.TOGETHER, out))
    }

    @Test
    fun whatEndsAShareTravelsAndAnOlderOrNewerAppStillHasItsTime() {
        for (ends in ShareEnd.entries) assertEquals(ends, LocationContent.of(SharedLocation(spot(0.0), until = 9, since = 1, ends = ends)).toShared()?.ends)
        assertEquals(ShareEnd.TIME, LocationContent(SpotContent.of(spot(0.0)), until = 9).toShared()?.ends, "from an older app")
        // An older app reads "until I'm home" for "until I'm back home".
        assertEquals(ShareEnd.HOME, ShareEnd.of(LocationContent.of(SharedLocation(spot(0.0), until = 9, since = 1, ends = ShareEnd.BACK_HOME)).ends))
        val newer = LocationContent(SpotContent.of(spot(0.0)), until = 9, ends = 7).toShared()
        assertEquals(ShareEnd.TIME to 9L, newer?.ends to newer?.until)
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
