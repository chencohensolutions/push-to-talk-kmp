package com.chencohen.ptt.film

import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LookAwayTest {
    private fun half(degrees: Float) = sin(degrees / 2 * PI.toFloat() / 180)

    private fun LookAway.aside(degrees: Float, ms: Long) = turned(0f, half(degrees), 0f, ms)

    @Test
    fun aHandThatShakesKeepsTheTap() {
        val look = LookAway(1f)
        for (ms in 0L..5000L step 100) assertFalse(look.aside(if (ms % 200 == 0L) 0f else 10f, ms))
    }

    @Test
    fun pointedElsewhereForAMomentItIsOver() {
        val look = LookAway(1f)
        assertFalse(look.aside(0f, 0))
        assertFalse(look.aside(40f, 100))
        assertFalse(look.aside(40f, 700))
        assertTrue(look.aside(40f, 800))
    }

    @Test
    fun aQuickLookAsideAndBackDoesNotCount() {
        val look = LookAway(1f)
        look.aside(0f, 0)
        assertFalse(look.aside(40f, 100))
        assertFalse(look.aside(0f, 500))
        assertFalse(look.aside(40f, 900))
        assertFalse(look.aside(40f, 1500))
    }

    @Test
    fun zoomedInALittleTurnIsEnough() {
        val near = LookAway(5f)
        val wide = LookAway(1f)
        listOf(near, wide).forEach { it.aside(0f, 0); it.aside(8f, 100) }
        assertTrue(near.aside(8f, 900))
        assertFalse(wide.aside(8f, 900))
    }

    @Test
    fun turnedOnItsSideItStillSeesTheSame() {
        val look = LookAway(1f)
        look.turned(0f, 0f, 0f, 0)
        assertFalse(look.turned(0f, 0f, half(90f), 100))
        assertFalse(look.turned(0f, 0f, half(90f), 2000))
    }
}
