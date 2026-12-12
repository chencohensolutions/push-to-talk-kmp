package com.chencohen.ptt.talk.live

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.Test

/** The floating bar's edges, its folding, and the videos' own place (2026-11-27, hen). */
class FloatDockTest {
    private val screen = FloatScreen(w = 1080f, h = 2340f, topInset = 100f, bottomInset = 130f, margin = 24f)

    @Test
    fun aBarDroppedOnTheCloseTargetCloses() {
        // 2026-12-12, hen: "it is difficult to exit the floating bar" (Fable's mock B): the ✕ at the bottom centre,
        // above the bottom edge's zone, and only a bar let go near it closes.
        val d = 3f
        val (cx, cy) = FloatDock.closeAt(screen, d)
        assertEquals(540f, cx)
        assertEquals(2340f - 130f - (8f + 92f + 20f + 28f) * d, cy)
        assertTrue(FloatDock.overClose(cx, cy, screen, d))
        assertTrue(FloatDock.overClose(cx + 60f * d, cy, screen, d))
        assertFalse(FloatDock.overClose(cx + 70f * d, cy, screen, d))
        // Not the bottom zone itself: a bar let go there docks at the bottom as before.
        val bottomZone = 2340f - 130f - (8f + 46f) * d
        assertFalse(FloatDock.overClose(cx, bottomZone, screen, d))
        assertFalse(FloatDock.overClose(100f, 1170f, screen, d))
    }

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
    fun videosNeverCoverTheAppsTabBarWhileItIsOnScreen() {
        val bottom = VideoPlace(Lean.CENTRE, Height.BOTTOM, 0f)
        // No tab bar: at the screen's bottom, above the system's bar and the margin.
        assertEquals(2340f - 130f - 24f - 500f, FloatDock.videosAt(bottom, 400f, 500f, screen, null, null, 12f).second, 0.01f)
        // The tab bar's top at 2100, 8 above it: the videos' bottom edge is at 2092.
        val withBar = screen.copy(appBarTop = 2100f, appBarGap = 8f)
        assertEquals(2092f - 500f, FloatDock.videosAt(bottom, 400f, 500f, withBar, null, null, 12f).second, 0.01f)
        assertEquals(2092f, withBar.lowest, 0.01f)
        // A tab bar lower than the system's room doesn't lift them past it.
        assertEquals(2186f, screen.copy(appBarTop = 2300f, appBarGap = 8f).lowest, 0.01f)
        // Dropped low (free), they are lifted off the bar; dropped above it, they stay.
        assertEquals(2092f - 500f, FloatDock.videosAt(VideoPlace(Lean.CENTRE, Height.FREE, 2000f), 400f, 500f, withBar, null, null, 12f).second, 0.01f)
        assertEquals(800f, FloatDock.videosAt(VideoPlace(Lean.CENTRE, Height.FREE, 800f), 400f, 500f, withBar, null, null, 12f).second, 0.01f)
        // The top ones don't move.
        assertEquals(100f, FloatDock.videosAt(VideoPlace.DEFAULT, 400f, 500f, withBar, null, null, 12f).second, 0.01f)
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
    fun aBottomBarRestsRightAboveTheGestureArea() {
        // A 48 px gesture area over a 24 px navigation bar: the taller of the two, never both.
        assertEquals(48f, FloatDock.bottomInset(navBar = 24f, gestures = 48f))
        assertTrue(FloatDock.bottomEdge(screenH = 2340f, navBar = 24f, gestures = 48f, density = 1f) <= 2340f - 48f)
        // Three-button navigation, no gesture area: the navigation bar.
        assertEquals(126f, FloatDock.bottomInset(navBar = 126f, gestures = 0f))
        // The S25's real numbers (2026-11-30): a screen 2340 px tall, navigation bar 42 px, gesture area 90 px,
        // 2.8125 px to the dp. The gesture area's top is y = 2250; the bar's bottom edge rests 4 dp (11.25 px) above it
        // (2026-11-30, hen: "make the button right above the gesture area, i think its too far": it was 24 dp, 67.5 px).
        val density = 2.8125f
        assertEquals(90f, FloatDock.bottomInset(navBar = 42f, gestures = 90f))
        assertEquals(101.25f, FloatDock.bottomRoom(navBar = 42f, gestures = 90f, density = density))
        val edge = FloatDock.bottomEdge(2340f, navBar = 42f, gestures = 90f, density = density)
        assertEquals(2238.75f, edge)
        assertTrue(edge <= 2250f, "all of the bar is above the gesture area: every touch on it is its own")
        assertTrue(2250f - edge <= 12f, "and right above it")
        // Push, 8 dp inside the bar (76 dp, Push 60): its lower edge 12 dp above the gesture area (it was 38 dp, 107 px:
        // the bar 24 dp above the area, and the 48 dp Push 14 dp inside the bar).
        val push = edge - (76 - PushRing.SIZE_DP) / 2 * density
        assertEquals(33.75f, 2250f - push)
    }

    @Test
    fun theBottomBarIsACardOnlyWhenThePillsRestAtTheBottom() {
        val bottomPills = VideoPlace(Lean.CENTRE, Height.BOTTOM)
        assertEquals(CardSide.BOTTOM, FloatDock.card(Dock(DockEdge.BOTTOM), bottomPills))
        assertEquals(CardSide.NONE, FloatDock.card(Dock(DockEdge.BOTTOM), VideoPlace.DEFAULT), "pills at the top: the bar stays itself")
        assertEquals(CardSide.NONE, FloatDock.card(Dock(DockEdge.BOTTOM), VideoPlace(Lean.CENTRE, Height.FREE, 900f)))
        assertEquals(CardSide.TOP, FloatDock.card(Dock(DockEdge.TOP), VideoPlace.DEFAULT))
        assertEquals(CardSide.NONE, FloatDock.card(Dock(DockEdge.TOP), bottomPills))
        assertEquals(CardSide.NONE, FloatDock.card(Dock(DockEdge.LEFT, 0.5f), VideoPlace.DEFAULT))
        assertEquals(CardSide.NONE, FloatDock.card(Dock(DockEdge.RIGHT, 0.5f), bottomPills))
    }

    private val bar = BarSizes.at(1f, 136f, chatCentre = -36f, pushCentre = 30f)

    @Test
    fun atTheBottomTheButtonsAreAlwaysTheLowestLevel() {
        // idle, holding, locked or they're live, holding while they're live: the stack sits above the buttons.
        val cases = listOf(
            Triple(false, 0f, 0f), // idle
            Triple(true, 0f, 68f), // holding
            Triple(false, 120f, 0f), // locked, or they're live
            Triple(true, 120f, 68f), // holding while they're live
        )
        for ((held, pillsW, hold) in cases) {
            val plan = BarCard.stack(pillsW, 52f, 0f, 52f, 52f, bar, held)
            val pills = if (pillsW > 0f) 52f + 2 * bar.pad else 0f
            assertEquals(pills + hold, plan.level, 0.01f, "held $held, pills $pillsW")
            // The whole stack is above the buttons: they are the card's bottom, so Push never moves.
            assertEquals(plan.level, plan.buttonsDown, 0.01f)
            assertEquals(plan.level + bar.depth, plan.height(bar.depth), 0.01f)
            assertEquals(if (plan.level > 0f) CardLevels.PILLS_ABOVE else CardLevels.NONE, plan.levels)
        }
        assertEquals(CardLevels.NONE, BarCard.levels(CardSide.BOTTOM, pills = false, held = false, atDown = CardLevels.NONE))
        assertEquals(CardLevels.PILLS_ABOVE, BarCard.levels(CardSide.BOTTOM, pills = true, held = false, atDown = CardLevels.NONE))
        assertEquals(CardLevels.PILLS_ABOVE, BarCard.levels(CardSide.BOTTOM, pills = false, held = true, atDown = CardLevels.NONE))
    }

    @Test
    fun holdingAtTheBottomPutsMyFaceOverTheSideTargetAndTheLockOverPush() {
        for (pillsW in listOf(0f, 120f)) {
            val plan = BarCard.stack(pillsW, 52f, 0f, 52f, 52f, bar, true)
            assertEquals(68f, plan.holdLevel, 0.01f)
            // From the card's top: the hold level is the one right above the buttons; its middle is the lock's centre and my
            // face's, 72 dp above Push's centre (the buttons start at [level], Push's centre 38 dp into them).
            val holdMiddle = plan.level - plan.holdLevel / 2
            val pushCentre = plan.buttonsDown + bar.depth / 2
            assertEquals(PushGesture.LOCK_DP, pushCentre - holdMiddle, 0.01f)
            assertEquals(holdMiddle, plan.holdTop + 52f / 2, 0.01f, "my face is centred in the hold level")
            // The face is over the side target (Chat's place) and the lock over Push: 66 dp apart sideways.
            assertEquals(66f, bar.pushCentre - bar.chatCentre, 0.01f)
        }
        // Not held: no hold level.
        assertEquals(0f, BarCard.stack(120f, 52f, 0f, 52f, 52f, bar, false).holdLevel)
    }
}
