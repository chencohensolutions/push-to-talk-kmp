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

    @Test
    fun aFoldedBarShowsOnlyItsSlimPeekFromTheScreensEdge() {
        // 2026-11-29, hen: "when the call ended, the bar went half way out". At the bottom: the bar 76 dp, the window's
        // room below it down to the screen's edge (the system bar's 16 dp and 24 more), a gesture bar of 16 dp.
        val d = density
        val across = 76 * d
        val inset = 16 * d
        val pad = inset + 24 * d
        val reach = FloatDock.foldReach(across, pad, inset, peek = 20 * d, above = 8 * d)
        // What still shows: the bar's top part above the screen's edge.
        val shows = across + pad - reach
        assertEquals(20 * d, shows, 0.01f)
        // Three buttons (48 dp): the handle just above them.
        val tall = 48 * d
        assertEquals(tall + 8 * d, across + (tall + 24 * d) - FloatDock.foldReach(across, tall + 24 * d, tall, 20 * d, 8 * d), 0.01f)
    }

    @Test
    fun theChosenChatNeverShowsTwiceInTheRow() {
        // 2026-11-29, S25 log: "chat:testbot2 voice, chat:testbot voice, theirs voice" for two chats.
        assertEquals(listOf("testbot2"), OtherChatPills.of(listOf("testbot", "testbot2"), rowChat = "testbot", theirShown = "testbot"))
        // Mid-switch: the row is testbot2's now, testbot's pill still "theirs" going up.
        assertEquals(emptyList<String>(), OtherChatPills.of(listOf("testbot", "testbot2"), rowChat = "testbot2", theirShown = "testbot"))
        // A steady order, whoever renewed last.
        assertEquals(listOf("a", "b"), OtherChatPills.of(listOf("b", "a", "c"), rowChat = "c", theirShown = null))
    }
}
