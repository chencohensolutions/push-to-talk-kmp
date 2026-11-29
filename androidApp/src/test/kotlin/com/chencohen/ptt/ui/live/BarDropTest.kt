package com.chencohen.ptt.ui.live

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The floating bar let go after a swipe toward its edge (2026-11-29, hen: "when swiping down the floating bar it gets
 * stuck half out of the screen, it shouldn't, it should go away").
 */
class BarDropTest {
    private val density = 3f
    private val depth = 76 * density

    @Test
    fun aFlingSendsItAwayASlowPushFoldsItALittleIsBack() {
        assertEquals(FloatDock.Drop.AWAY, FloatDock.drop(20 * density, 1.0f * density, depth, density, cancelled = false))
        assertEquals(FloatDock.Drop.FOLD, FloatDock.drop(depth / 2, 0.1f * density, depth, density, cancelled = false))
        assertEquals(FloatDock.Drop.BACK, FloatDock.drop(depth / 5, 0.1f * density, depth, density, cancelled = false))
        assertEquals(FloatDock.Drop.BACK, FloatDock.drop(depth, 2f * density, depth, density, cancelled = true))
    }

    @Test
    fun pushedMostOfTheWayOutItGoesNotHalfOut() {
        assertEquals(FloatDock.Drop.AWAY, FloatDock.drop(depth * 0.7f, 0f, depth, density, cancelled = false))
    }

    @Test
    fun aFingerSlowingAsItLiftsStillCountsAsTheFlingItWas() {
        // Fast for 100 ms, then the last sample barely moves: over the last 100 ms it is still a fling.
        val samples = listOf(0L to 0f, 20L to 60f, 40L to 120f, 60L to 180f, 80L to 240f, 100L to 300f, 110L to 302f)
        val speed = FloatDock.swipeSpeed(samples)
        assertEquals(FloatDock.Drop.AWAY, FloatDock.drop(302f, speed, depth, density, cancelled = false))
        // The last two alone would have said slow.
        assertEquals(0.2f, (302f - 300f) / 10f, 0.001f)
    }
}
