package com.chencohen.ptt.talk.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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

    @Test
    fun aFoldedBarShowsOnlyItsSlimPeekFromTheScreensEdge() {
        // 2026-11-29, hen: "when the call ended, the bar went half way out". At the bottom: the bar 76 dp, the window's
        // room below it down to the screen's edge (the system bar's 16 dp and 24 more), a gesture bar of 16 dp.
        val d = density
        val across = 76 * d
        val inset = 16 * d
        val pad = inset + 24 * d
        val reach = FloatDock.foldReach(across, pad, inset, peek = 20 * d, above = 8 * d, edge = DockEdge.BOTTOM)
        // What still shows: the bar's top part above the screen's edge.
        val shows = across + pad - reach
        assertEquals(20 * d, shows, 0.01f)
        // Three buttons (48 dp): the handle just above them.
        val tall = 48 * d
        assertEquals(tall + 8 * d, across + (tall + 24 * d) - FloatDock.foldReach(across, tall + 24 * d, tall, 20 * d, 8 * d, DockEdge.BOTTOM), 0.01f)
    }

    @Test
    fun atTheTopOnlyTheHandlePeeksBelowTheStatusBar() {
        // 2026-11-30, hen: folded at the top, about 160 px of the bar showed over a status bar of 142 px (the handle kept
        // 8 dp below it), and a tap there reached the status bar. Now the bar goes all the way up but its 20 dp handle,
        // which hangs below the status bar, and nothing of it is drawn over the status bar.
        val d = 2.625f
        val across = 60 * d
        val status = 142f
        val pad = status + 12 * d
        val reach = FloatDock.foldReach(across, pad, status, peek = 20 * d, above = 8 * d, edge = DockEdge.TOP)
        val bottom = across + pad - reach
        assertEquals(status + 20 * d, bottom, 0.01f, "the handle's lower edge, 20 dp below the status bar")
        assertTrue(FloatDock.hidesUnderInset(DockEdge.TOP))
        // The other docks fold as before: from the screen's edge, or 8 dp above three buttons.
        for (edge in listOf(DockEdge.BOTTOM, DockEdge.LEFT, DockEdge.RIGHT)) {
            assertFalse(FloatDock.hidesUnderInset(edge))
            assertEquals(20 * d, across + (16 * d + 24 * d) - FloatDock.foldReach(across, 16 * d + 24 * d, 16 * d, 20 * d, 8 * d, edge), 0.01f)
        }
        // A status bar shorter than the peek (or none, full screen): still the peek below it.
        assertEquals(20 * d, across + 12 * d - FloatDock.foldReach(across, 12 * d, 0f, 20 * d, 8 * d, DockEdge.TOP), 0.01f)
    }
}
