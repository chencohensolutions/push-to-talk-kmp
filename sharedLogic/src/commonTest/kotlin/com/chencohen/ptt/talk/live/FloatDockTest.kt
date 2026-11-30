package com.chencohen.ptt.talk.live

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.Test

/** The floating bar's edges, its folding, and the videos' own place (2026-11-27, hen). */
class FloatDockTest {
    private val screen = FloatScreen(w = 1080f, h = 2340f, topInset = 100f, bottomInset = 130f, margin = 24f)

    @Test
    fun aBarLetGoNearASideGoesToThatEdgeAtThatHeight() {
        assertEquals(Dock(DockEdge.LEFT, 0.5f), FloatDock.nearest(100f, 1170f, screen))
        assertEquals(DockEdge.RIGHT, FloatDock.nearest(1000f, 600f, screen).edge)
        assertEquals(600f / 2340f, FloatDock.nearest(1000f, 600f, screen).along, 0.001f)
        // Not into a corner: the along is kept off the very ends.
        assertEquals(FloatDock.ALONG_MAX, FloatDock.nearest(1000f, 2330f, screen).along, 0.001f)
    }

    @Test
    fun aBarLetGoInTheMiddleGoesToTheTopOrBottom() {
        assertEquals(Dock(DockEdge.TOP), FloatDock.nearest(540f, 500f, screen))
        assertEquals(Dock(DockEdge.BOTTOM), FloatDock.nearest(540f, 1800f, screen))
    }

    @Test
    fun aDockIsSavedAndReadBack() {
        val dock = Dock(DockEdge.RIGHT, 0.3f)
        assertEquals(dock, Dock.parse(dock.save()))
        assertEquals(Dock.DEFAULT, Dock.parse(null))
        assertEquals(Dock.DEFAULT, Dock.parse("SIDEWAYS:0.4"))
    }

    @Test
    fun theBarFoldsForTheKeyboardOrFullScreenWhenNothingMustStayInView() {
        assertTrue(FloatDock.folds(keyboard = true, fullScreen = false, holding = false, liveVideo = false, ringing = false))
        assertTrue(FloatDock.folds(keyboard = false, fullScreen = true, holding = false, liveVideo = false, ringing = false))
        // Never while Push is held, video is live or a call rings.
        assertFalse(FloatDock.folds(keyboard = true, fullScreen = false, holding = true, liveVideo = false, ringing = false))
        assertFalse(FloatDock.folds(keyboard = true, fullScreen = false, holding = false, liveVideo = true, ringing = false))
        assertFalse(FloatDock.folds(keyboard = false, fullScreen = true, holding = false, liveVideo = false, ringing = true))
    }

    @Test
    fun theBarStaysShownAfterALongQuietSpell() {
        // 2026-11-30, hen: "remove this auto hide feature". Nobody talking, nothing live, for any length of time: no
        // keyboard and no full screen, so nothing folds it, and the shown bar has no other way into its edge.
        assertFalse(FloatDock.folds(keyboard = false, fullScreen = false, holding = false, liveVideo = false, ringing = false))
        assertEquals(0f, BarPose.offset(BarPose.SHOWN, reach = 150f, off = 400f))
    }

    @Test
    fun videosStayAtTheTopWhateverTheBarDoes() {
        val place = VideoPlace.DEFAULT
        val bar = ScreenRect(980f, 1000f, 1080f, 1300f)
        val (x, y) = FloatDock.videosAt(place, 700f, 500f, screen, Dock(DockEdge.RIGHT, 0.5f), bar, 12f)
        assertEquals((1080f - 700f) / 2, x, 0.01f)
        assertEquals(100f, y, 0.01f)
    }

    @Test
    fun videosJoinTheBarOnlyAtItsPlace() {
        // Bar at the top, videos at the top: under the bar.
        val topBar = ScreenRect(390f, 100f, 690f, 250f)
        assertEquals(262f, FloatDock.videosAt(VideoPlace.DEFAULT, 700f, 500f, screen, Dock(DockEdge.TOP), topBar, 12f).second, 0.01f)
        // Bar on the right, videos dropped at the right beside it: they sit at its inner side, level with it.
        val sideBar = ScreenRect(980f, 1000f, 1080f, 1300f)
        val dropped = VideoPlace(Lean.RIGHT, Height.FREE, 1000f)
        val (x, y) = FloatDock.videosAt(dropped, 400f, 500f, screen, Dock(DockEdge.RIGHT, 0.49f), sideBar, 12f)
        assertEquals(980f - 12f - 400f, x, 0.01f)
        assertEquals(1150f - 250f, y, 0.01f)
        // The same videos on the left: not joined, they stay where they were dropped.
        val left = VideoPlace(Lean.LEFT, Height.FREE, 1000f)
        assertEquals(24f to 1000f, FloatDock.videosAt(left, 400f, 500f, screen, Dock(DockEdge.RIGHT, 0.49f), sideBar, 12f))
    }

    @Test
    fun droppedVideosSnapToTheTopOrBottomWhenNear() {
        assertEquals(VideoPlace(Lean.CENTRE, Height.TOP, 0f), FloatDock.dropVideos(ScreenRect(190f, 150f, 890f, 650f), screen))
        assertEquals(Height.BOTTOM, FloatDock.dropVideos(ScreenRect(190f, 1750f, 890f, 2250f), screen).height)
        val free = FloatDock.dropVideos(ScreenRect(20f, 900f, 420f, 1400f), screen)
        assertEquals(VideoPlace(Lean.LEFT, Height.FREE, 900f), free)
    }

    @Test
    fun aDragFromAnywhereOnTheBarButPushMovesIt() {
        // 2026-11-30, hen: a fast drag from the bar's empty middle did nothing; only its edge's grip or a hold moved it.
        assertTrue(FloatDock.dragLifts(onPush = false, moved = true, towardEdge = false, canLift = true), "the empty part, or a button")
        assertFalse(FloatDock.dragLifts(onPush = true, moved = true, towardEdge = false, canLift = true), "Push: a hold talks, a slide locks")
        assertFalse(FloatDock.dragLifts(onPush = false, moved = false, towardEdge = false, canLift = true), "a tap stays a tap")
        assertFalse(FloatDock.dragLifts(onPush = false, moved = true, towardEdge = true, canLift = true), "toward the edge: it folds or goes")
        assertFalse(FloatDock.dragLifts(onPush = false, moved = true, towardEdge = false, canLift = false), "Push held, a call ringing, folded")
    }

    @Test
    fun aBottomBarRestsAboveTheGestureArea() {
        // A 48 px gesture area over a 24 px navigation bar: the bar's bottom edge is at or above the gesture area.
        val bottom = FloatDock.bottomEdge(screenH = 2340f, navBar = 24f, gestures = 48f, gap = 0f)
        assertTrue(bottom <= 2340f - 48f)
        // The S25's real numbers (2026-11-30): navigation bar 42 px, gesture area 90 px; Push clears y = 2250.
        assertEquals(90f, FloatDock.bottomInset(navBar = 42f, gestures = 90f))
        assertTrue(FloatDock.bottomEdge(2340f, navBar = 42f, gestures = 90f, gap = 67f) <= 2250f)
        // Three-button navigation, no gesture area: the navigation bar.
        assertEquals(126f, FloatDock.bottomInset(navBar = 126f, gestures = 0f))
    }
}
