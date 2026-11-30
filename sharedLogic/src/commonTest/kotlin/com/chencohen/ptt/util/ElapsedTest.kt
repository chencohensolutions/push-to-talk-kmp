package com.chencohen.ptt.util

import kotlin.test.Test
import kotlin.test.assertEquals

class ElapsedTest {
    @Test
    fun aRunningClockCountsWholeSecondsGone() {
        assertEquals("0:00", Elapsed.since(10_000, 10_000))
        assertEquals("0:00", Elapsed.since(10_000, 10_999))
        assertEquals("0:01", Elapsed.since(10_000, 11_000))
        // The bar and the chat read the same second: 3.6 s is 0:03 on both (the chat's rounding said 0:04).
        assertEquals("0:03", Elapsed.since(0, 3_600))
        assertEquals("1:05", Elapsed.since(0, 65_000))
        assertEquals("75:03", Elapsed.since(0, (75 * 60 + 3) * 1000L))
        // A start a little ahead of this phone's clock reads 0:00, never a minus.
        assertEquals("0:00", Elapsed.since(5_000, 4_000))
        assertEquals(0, Elapsed.seconds(5_000, 4_000))
    }

    @Test
    fun aCountdownRoundsUpAndEndsAtZero() {
        assertEquals("5:00", Elapsed.left(300_000, 0))
        assertEquals("5:00", Elapsed.left(300_000, 1))
        assertEquals("4:59", Elapsed.left(300_000, 1_000))
        assertEquals("0:01", Elapsed.left(300_000, 299_999))
        assertEquals("0:00", Elapsed.left(300_000, 300_000))
        assertEquals("0:00", Elapsed.left(300_000, 400_000))
        assertEquals("60:00", Elapsed.left(3_600_000, 0))
    }

    @Test
    fun aLengthIsToTheNearestSecond() {
        assertEquals("0:04", Elapsed.length(3_600))
        assertEquals("0:03", Elapsed.length(3_499))
        assertEquals("0:00", Elapsed.length(-20))
        assertEquals("1:05", Elapsed.length(65_000))
    }

    @Test
    fun clocksTickWhenTheirSecondTurns() {
        assertEquals(1_000, Elapsed.nextTick(10_000, 10_000))
        assertEquals(750, Elapsed.nextTick(10_000, 10_250))
        assertEquals(1, Elapsed.nextTick(10_000, 10_999))
        assertEquals(500, Elapsed.nextTick(10_000, 9_500))
        // At each tick the shown second has just changed.
        val at = 12_345L
        val next = at + Elapsed.nextTick(10_000, at)
        assertEquals(Elapsed.seconds(10_000, at) + 1, Elapsed.seconds(10_000, next))
        assertEquals(Elapsed.seconds(10_000, at), Elapsed.seconds(10_000, next - 1))

        assertEquals(1_000, Elapsed.nextTickLeft(300_000, 0))
        assertEquals(250, Elapsed.nextTickLeft(300_000, 750))
        val left = 299_250L - 120_000
        val turn = left + Elapsed.nextTickLeft(300_000, left)
        assertEquals(Elapsed.left(300_000, left), Elapsed.left(300_000, turn - 1))
        assertEquals(Elapsed.left(300_000, turn + 1), Elapsed.left(300_000, turn))
        assertEquals(false, Elapsed.left(300_000, turn - 1) == Elapsed.left(300_000, turn))
    }

    @Test
    fun theClockWritesSeconds() {
        assertEquals("0:00", Elapsed.clock(0))
        assertEquals("0:09", Elapsed.clock(9))
        assertEquals("0:10", Elapsed.clock(10))
        assertEquals("10:00", Elapsed.clock(600))
        assertEquals("0:00", Elapsed.clock(-3))
    }
}
