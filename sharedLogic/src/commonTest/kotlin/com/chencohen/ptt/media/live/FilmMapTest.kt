package com.chencohen.ptt.media.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilmMapTest {
    // A made-up way: 100 m north, then 100 m east, at 60 degrees north, where a degree east is half as long.
    private val step = 100 / FilmMap.METRES
    private val way = listOf(LivePlace(0, 60.0, 10.0, 5), LivePlace(10_000, 60.0 + step, 10.0, 5), LivePlace(20_000, 60.0 + step, 10.0 + 2 * step, 5))
    private val map = FilmMap(way, 200f, 200f, 20f)

    @Test
    fun theWayFillsItsBoxNorthUp() {
        val (a, b, c) = map.way
        assertEquals(180f, a.y, 1f)
        assertEquals(20f, b.y, 1f)
        assertEquals(a.x, b.x, 0.01f)
        assertEquals(20f, b.x, 1f)
        assertEquals(180f, c.x, 1f)
    }

    @Test
    fun theDotMovesBetweenThePlaces() {
        assertEquals(100f, map.at(5_000)!!.y, 1f)
        assertEquals(map.way.last().x, map.at(99_000)!!.x)
        assertNull(FilmMap(emptyList(), 200f, 200f, 20f).at(5))
    }

    @Test
    fun aTouchOnTheWayIsAMoment() {
        assertEquals(10_000, map.moment(25f, 24f, 20f))
        assertNull(map.moment(150f, 150f, 20f))
    }

    @Test
    fun standingStillStaysInTheMiddle() {
        val still = FilmMap(listOf(LivePlace(0, 60.0, 10.0, 5), LivePlace(1_000, 60.0 + 2 / FilmMap.METRES, 10.0, 5)), 200f, 200f, 20f)
        assertTrue(still.way.all { it.x in 95f..105f && it.y in 95f..105f })
        assertEquals(20, still.round)
    }
}
