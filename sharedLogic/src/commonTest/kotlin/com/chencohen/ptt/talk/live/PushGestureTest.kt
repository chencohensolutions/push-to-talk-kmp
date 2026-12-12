package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.live.PushGesture.Phase
import com.chencohen.ptt.talk.live.PushGesture.Step
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The Push gesture (one state machine for the chat, the Talk tab, the floating chat, the floating bar and iOS). */
class PushGestureTest {
    private val side = PushGesture.SIDE_DP
    private val lock = PushGesture.LOCK_DP

    private fun chat(cantHear: Boolean = false, canVideo: Boolean = true) =
        PushGesture(PushOffer.CHAT).also { assertEquals(listOf(Step.Down), it.down(1_000, cantHear, canVideo)) }

    private fun bar(edge: DockEdge = DockEdge.BOTTOM, cantHear: Boolean = false) =
        PushGesture(PushOffer.bar(edge)).also { it.down(1_000, cantHear, true) }

    // The merged card's face: nearer targets.

    private fun merged() = PushGesture(PushOffer.MERGED_TOP).also { it.down(1_000, false, true) }

    @Test
    fun theMergedCardsSideTargetLightsAtItsOwnDistance() {
        val g = merged()
        assertEquals(emptyList(), g.move(-49f, 0f, 1_500))
        assertEquals(listOf(Step.Target), g.move(-50f, 0f, 1_600))
        assertEquals(listOf(Step.Lock(LockKind.VOICE)), g.up(2_000))
        // The bar's own is still farther.
        assertEquals(emptyList(), bar(DockEdge.TOP).move(-50f, 0f, 1_500))
        assertEquals(PushGesture.SIDE_DP, PushOffer.bar(DockEdge.TOP).sideDp)
    }

    @Test
    fun theMergedCardsLockLightsAtItsOwnDistance() {
        val g = merged()
        assertEquals(listOf(Step.Warm(true)), g.move(0f, 51f, 1_500))
        assertEquals(listOf(Step.LockTarget), g.move(0f, 52f, 1_600))
        assertEquals(1f, g.toLock)
        assertTrue(Step.Lock(LockKind.VIDEO) in g.up(2_000))
        assertEquals(PushGesture.LOCK_DP, PushOffer.bar(DockEdge.TOP).lockDp)
    }

    // The tap rule and a hold.

    @Test
    fun aQuickTapIsATap() {
        val g = chat()
        assertEquals(listOf(Step.Up(tap = true)), g.up(1_000 + PushGesture.TAP_MS - 1))
        assertEquals(Phase.IDLE, g.phase)
    }

    @Test
    fun aHoldIsSentFromTheTapRulesTime() {
        assertEquals(listOf(Step.Up(tap = false)), chat().up(1_000 + PushGesture.TAP_MS))
        assertEquals(listOf(Step.Up(tap = false)), chat().up(5_000))
        assertEquals(PushRuns.TAP_MS, PushGesture.TAP_MS)
    }

    @Test
    fun aHoldThatWandersShortOfEveryTargetIsAHold() {
        val g = chat()
        assertEquals(emptyList(), g.move(-(side - 1), 0f, 1_100))
        assertEquals(listOf(Step.Warm(true)), g.move(0f, -(lock - 1), 1_200))
        // Down and to the right (away from both targets): nothing; the chat has no edge.
        assertEquals(listOf(Step.Warm(false)), g.move(80f, 200f, 1_300))
        assertEquals(Phase.HELD, g.phase)
        assertEquals(listOf(Step.Up(tap = false)), g.up(2_000))
    }

    @Test
    fun aTapThatSlidOntoTheTargetIsNotATap() {
        val g = chat()
        g.move(-side, 0f, 1_050)
        assertEquals(listOf(Step.Lock(LockKind.VOICE)), g.up(1_100))
    }

    @Test
    fun nothingHappensAtRest() {
        val g = PushGesture(PushOffer.CHAT)
        assertEquals(emptyList(), g.move(-200f, -200f, 1))
        assertEquals(emptyList(), g.up(2))
        assertEquals(emptyList(), g.cancel(3))
        assertEquals(emptyList(), g.lost())
        assertEquals(emptyList(), g.hearing(true))
    }

    // The side target.

    @Test
    fun theSideTargetIsReachedAtItsThresholdAndOnlyTakesOnRelease() {
        val g = chat()
        assertEquals(emptyList(), g.move(-(side - 0.5f), 0f, 1_100))
        assertEquals(listOf(Step.Target), g.move(-side, 0f, 1_200))
        assertEquals(1f, g.toSide)
        // It buzzes once, and nothing else is said while the finger stays on it.
        assertEquals(emptyList(), g.move(-side - 5, 0f, 1_250))
        assertTrue(g.onTarget)
        assertEquals(listOf(Step.Lock(LockKind.VOICE)), g.up(1_400))
    }

    @Test
    fun draggingOffTheSideTargetAbortsIt() {
        val g = chat()
        g.move(-side, 0f, 1_100)
        // Off it: it goes out, and letting go is the plain hold's end.
        assertEquals(listOf(Step.Leave), g.move(0f, 0f, 1_300))
        assertFalse(g.onTarget)
        assertEquals(listOf(Step.Up(false)), g.up(1_400))
        // Back on it again: it buzzes again and takes.
        val h = chat()
        h.move(-side, 0f, 1_100)
        h.move(0f, 0f, 1_200)
        assertEquals(listOf(Step.Target), h.move(-side, 0f, 1_300))
        assertEquals(listOf(Step.Lock(LockKind.VOICE)), h.up(1_400))
    }

    @Test
    fun theSideTargetIsTheBellWhileSomeoneCantHear() {
        val g = chat(cantHear = true)
        assertTrue(g.bell)
        // Nothing urgent is said until it is let go on the bell.
        assertEquals(listOf(Step.Target), g.move(-side, 0f, 1_100))
        assertTrue(g.urgent)
        assertEquals(emptyList(), g.move(-side - 10, 0f, 1_200))
        assertEquals(listOf(Step.Lock(LockKind.URGENT)), g.up(1_300))
        // Dragged off the bell: not urgent, nothing taken.
        val a = chat(cantHear = true)
        a.move(-side, 0f, 1_100)
        assertEquals(listOf(Step.Leave), a.move(0f, 0f, 1_200))
        assertFalse(a.urgent)
        assertEquals(listOf(Step.Up(false)), a.up(1_300))
    }

    @Test
    fun theTargetTurnsIntoTheBellUnderTheThumb() {
        val g = chat()
        g.move(-side, 0f, 1_100)
        assertFalse(g.urgent)
        assertEquals(emptyList(), g.hearing(true))
        assertTrue(g.urgent)
        assertEquals(listOf(Step.Lock(LockKind.URGENT)), g.up(1_300))
    }

    @Test
    fun theBellTurnsBackToTheMicrophone() {
        val g = chat(cantHear = true)
        assertEquals(emptyList(), g.hearing(false))
        assertFalse(g.bell)
        g.hearing(true)
        g.move(-side, 0f, 1_100)
        g.hearing(false)
        assertFalse(g.bell)
        assertEquals(listOf(Step.Lock(LockKind.VOICE)), g.up(1_300))
    }

    @Test
    fun someoneStoppingHearingOffTheTargetChangesOnlyItsLook() {
        val g = chat()
        assertEquals(emptyList(), g.hearing(true))
        assertTrue(g.bell)
        assertEquals(listOf(Step.Up(false)), g.up(2_000))
    }

    @Test
    fun noSideTargetWhereItIsntOffered() {
        val g = PushGesture(PushOffer(PushAxes.SCREEN, sides = false, video = true))
        g.down(0, true, true)
        assertEquals(emptyList(), g.move(-300f, 0f, 100))
        assertEquals(listOf(Step.Up(false)), g.up(1_000))
    }

    // The slide up.

    @Test
    fun aPlainPushNeverWarms() {
        fun noWarm(steps: List<Step>) = assertFalse(steps.any { it is Step.Warm && it.on }, "warmed: $steps")
        // Down then up.
        val tap = chat()
        noWarm(tap.up(1_050))
        // A hold with less than WARM_DP of drift.
        val hold = chat()
        noWarm(hold.move(3f, -(PushGesture.WARM_DP - 1), 1_100))
        noWarm(hold.move(-4f, -(PushGesture.WARM_DP - 2), 1_500))
        noWarm(hold.up(2_000))
        // A slide to the side target.
        val sideSlide = chat()
        noWarm(sideSlide.move(-(side / 2), 0f, 1_100))
        noWarm(sideSlide.move(-side, 0f, 1_200))
        noWarm(sideSlide.up(1_300))
    }

    @Test
    fun aLockThenTheLiftNeverWarmsAgain() {
        val g = chat()
        assertEquals(listOf(Step.Warm(true), Step.LockTarget), g.move(0f, -lock, 1_100))
        assertEquals(listOf(Step.Lock(LockKind.VIDEO), Step.Warm(false)), g.up(1_200))
        val after = g.up(1_250) + g.move(0f, -lock, 1_300) + g.move(0f, -(lock + 20), 1_400) + g.up(1_500)
        assertFalse(after.any { it is Step.Warm && it.on }, "warmed after the lock and the lift: $after")
        assertEquals(Phase.IDLE, g.phase)
    }

    @Test
    fun theCameraWarmsPastItsThresholdAndCoolsBackDown() {
        val g = chat()
        assertEquals(emptyList(), g.move(0f, -PushGesture.WARM_DP, 1_100))
        assertEquals(listOf(Step.Warm(true)), g.move(0f, -PushGesture.WARM_DP - 1, 1_200))
        assertEquals(emptyList(), g.move(0f, -40f, 1_300))
        assertEquals(listOf(Step.Warm(false)), g.move(0f, -10f, 1_400))
        g.move(0f, -40f, 1_500)
        assertEquals(listOf(Step.Warm(false), Step.Up(false)), g.up(2_000))
    }

    @Test
    fun theLockLightsOnSlideAndIsHandsFreeVideoOnlyOnRelease() {
        val g = chat()
        assertEquals(listOf(Step.Warm(true)), g.move(0f, -(lock - 0.5f), 1_100))
        assertEquals(listOf(Step.LockTarget), g.move(0f, -lock, 1_200))
        // Still held: the press goes on, nothing is hands-free yet.
        assertEquals(Phase.HELD, g.phase)
        assertTrue(g.onLock)
        assertEquals(1f, g.toLock)
        assertTrue(g.showsTargets)
        // Past it: nothing more.
        assertEquals(emptyList(), g.move(0f, -300f, 1_300))
        assertEquals(listOf(Step.Lock(LockKind.VIDEO), Step.Warm(false)), g.up(1_400))
        assertEquals(Phase.IDLE, g.phase)
    }

    @Test
    fun draggingOffTheLockAbortsTheVideo() {
        val g = chat()
        g.move(0f, -lock, 1_100)
        // Off the video button (back down, or away sideways): it goes out, and the release is a plain hold's end.
        assertEquals(listOf(Step.Warm(false), Step.Leave), g.move(0f, -10f, 1_200))
        assertFalse(g.onLock)
        assertEquals(listOf(Step.Up(false)), g.up(1_300))
        // Back on it: buzzes again and takes.
        val h = chat()
        h.move(0f, -lock, 1_100)
        h.move(0f, -10f, 1_200)
        assertEquals(listOf(Step.Warm(true), Step.LockTarget), h.move(0f, -lock, 1_300))
        assertEquals(listOf(Step.Lock(LockKind.VIDEO), Step.Warm(false)), h.up(1_400))
    }

    @Test
    fun aThumbHeadingSidewaysNeverReachesTheLock() {
        val g = chat()
        // More sideways than up: no warm, no lock.
        assertEquals(emptyList(), g.move(-(side - 1), -(side - 2), 1_100))
        assertEquals(listOf(Step.Target), g.move(-side - 2, -lock - 1, 1_150))
        // On the side target: straight up from there neither.
        // Straight up from there: the thumb left the side target (it goes out); more up than sideways now is the lock's.
        assertEquals(listOf(Step.Warm(true), Step.Leave, Step.LockTarget), g.move(0f, -200f, 1_200))
        assertEquals(listOf(Step.Lock(LockKind.VIDEO), Step.Warm(false)), g.up(1_300))
    }

    @Test
    fun asMuchUpAsSidewaysGoesUp() {
        val g = chat()
        assertEquals(listOf(Step.Warm(true), Step.LockTarget), g.move(-(side - 1), -lock, 1_100))
    }

    @Test
    fun withoutTheCameraTheLockAsksOnceAndTheHoldGoesOn() {
        val g = chat(canVideo = false)
        assertEquals(listOf(Step.Warm(true), Step.AskCamera), g.move(0f, -lock, 1_100))
        assertEquals(emptyList(), g.move(0f, -lock - 20, 1_200))
        assertEquals(Phase.HELD, g.phase)
        // Allowed now: the next move locks.
        g.camera(true)
        assertEquals(listOf(Step.LockTarget), g.move(0f, -lock - 21, 1_300))
        assertEquals(listOf(Step.Lock(LockKind.VIDEO), Step.Warm(false)), g.up(1_400))
    }

    @Test
    fun noVideoWhereItIsntOffered() {
        val g = PushGesture(PushOffer.VOICE_ONLY)
        g.down(0, false, true)
        assertEquals(emptyList(), g.move(0f, -500f, 100))
        assertEquals(listOf(Step.Target), g.move(-side, -500f, 200))
        assertEquals(listOf(Step.Lock(LockKind.VOICE)), g.up(300))
    }

    // Cancel and lost.

    @Test
    fun aCancelledPressIsLetGoAsALift() {
        val g = chat()
        assertEquals(listOf(Step.Up(false)), g.cancel(2_000))
        val h = chat()
        h.move(-side, 0f, 1_100)
        assertEquals(listOf(Step.Lock(LockKind.VOICE)), h.cancel(1_200))
    }

    @Test
    fun aLostPressIsLetGoNeverHandsFree() {
        val g = chat(cantHear = true)
        g.move(-side, 0f, 1_100)
        g.move(0f, 0f, 1_150)
        assertEquals(listOf(Step.Up(false)), g.lost())
        assertEquals(Phase.IDLE, g.phase)
        assertEquals(emptyList(), g.up(1_300))
        val w = chat()
        w.move(0f, -30f, 1_100)
        assertEquals(listOf(Step.Warm(false), Step.Up(false)), w.lost())
        val l = chat()
        l.move(0f, -lock, 1_100)
        assertEquals(listOf(Step.Warm(false), Step.Up(false)), l.lost())
    }

    @Test
    fun aResetSaysNothing() {
        val g = chat()
        g.move(-side, 0f, 1_100)
        g.reset()
        assertEquals(Phase.IDLE, g.phase)
        assertFalse(g.onTarget)
        assertEquals(emptyList(), g.up(1_200))
    }

    @Test
    fun aNewPressStartsClean() {
        val g = chat(cantHear = true)
        g.move(-side, 0f, 1_100)
        g.down(5_000, false, true)
        assertFalse(g.onTarget)
        assertFalse(g.urgent)
        assertFalse(g.bell)
        assertEquals(listOf(Step.Up(true)), g.up(5_010))
    }

    // The floating bar's Push.

    @Test
    fun theBarsTargetsFollowItsEdge() {
        // At the bottom: the lock up, the side target left. At the top: the lock down.
        for ((edge, lockDir, sideDir) in listOf(
            Triple(DockEdge.BOTTOM, 0f to -1f, -1f to 0f),
            Triple(DockEdge.TOP, 0f to 1f, -1f to 0f),
            Triple(DockEdge.LEFT, 1f to 0f, 0f to -1f),
            Triple(DockEdge.RIGHT, -1f to 0f, 0f to -1f),
        )) {
            val g = bar(edge)
            assertEquals(listOf(Step.Warm(true), Step.LockTarget), g.move(lockDir.first * lock, lockDir.second * lock, 1_100), "$edge lock")
            assertEquals(listOf(Step.Lock(LockKind.VIDEO), Step.Warm(false)), g.up(1_200), "$edge release")
            val s = bar(edge)
            assertEquals(listOf(Step.Target), s.move(sideDir.first * side, sideDir.second * side, 1_100), "$edge side")
        }
    }

    @Test
    fun theBarsThresholdsAreTheChats() {
        val g = bar()
        assertEquals(emptyList(), g.move(-(side - 1), 0f, 1_100))
        assertEquals(listOf(Step.Target), g.move(-side, 0f, 1_200))
        val h = bar()
        assertEquals(listOf(Step.Warm(true)), h.move(0f, -(lock - 1), 1_100))
        assertEquals(listOf(Step.LockTarget), h.move(0f, -lock, 1_200))
    }

    @Test
    fun towardTheBarsEdgeThePressGoesAndTheBarIsSwiped() {
        val g = bar()
        assertEquals(emptyList(), g.move(0f, PushGesture.EDGE_DP, 1_100))
        assertEquals(listOf(Step.Up(tap = true, grab = true), Step.Swipe(4f)), g.move(0f, PushGesture.EDGE_DP + 4, 1_100))
        assertEquals(Phase.SWIPING, g.phase)
        assertEquals(listOf(Step.Swipe(50f)), g.move(-100f, 66f, 1_200))
        assertEquals(listOf(Step.SwipeEnd(50f, false)), g.up(1_300))
        val c = bar()
        c.move(0f, 300f, 2_000)
        assertEquals(listOf(Step.SwipeEnd(284f, true)), c.cancel(2_100))
        val l = bar()
        l.move(0f, 300f, 2_000)
        assertEquals(listOf(Step.SwipeEnd(284f, true)), l.lost())
    }

    @Test
    fun aHeldPressSwipedAwayIsSent() {
        val g = bar(DockEdge.RIGHT)
        assertEquals(listOf(Step.Up(tap = false), Step.Swipe(14f)), g.move(30f, 0f, 1_000 + PushGesture.GRAB_MS))
    }

    @Test
    fun aGrabOfTheBarFromTheFaceSendsNothing() {
        // 2026-12-12, hen: "it many times send push accidently". Swiped soon after going down: nothing is sent.
        val s = bar(DockEdge.RIGHT)
        assertEquals(listOf(Step.Up(tap = false, grab = true), Step.Swipe(14f)), s.move(30f, 0f, 1_400))
        // Off the face (past its radius, toward no target) soon after going down, let go off every target: nothing.
        val g = bar(DockEdge.RIGHT)
        // (On the right edge: down along it is toward no target and not toward the edge.)
        assertEquals(emptyList(), g.move(0f, PushGesture.GRAB_DP + 1, 1_300))
        assertEquals(listOf(Step.Up(tap = false, grab = true)), g.up(1_900))
        // A real push whose thumb drifts off later, or that is held long, still sends.
        val late = bar(DockEdge.RIGHT)
        late.move(0f, PushGesture.GRAB_DP + 1, 1_000 + PushGesture.GRAB_MS + 1)
        assertEquals(listOf(Step.Up(tap = false)), late.up(3_000))
        val long = bar(DockEdge.RIGHT)
        long.move(0f, PushGesture.GRAB_DP + 1, 1_200)
        assertEquals(listOf(Step.Up(tap = false)), long.up(1_000 + PushGesture.GRAB_LET_GO_MS))
        // Not in the chat: its Push has no bar to grab.
        val c = chat()
        c.move(0f, PushGesture.GRAB_DP + 10, 1_200)
        assertEquals(listOf(Step.Up(tap = false)), c.up(1_500))
    }

    @Test
    fun moreSidewaysThanTowardTheEdgeIsNoSwipe() {
        val g = bar()
        assertEquals(emptyList(), g.move(30f, 20f, 1_100))
        assertEquals(emptyList(), g.move(-30f, 20f, 1_100))
        assertEquals(Phase.HELD, g.phase)
    }

    @Test
    fun onTheSideTargetTheEdgeNoLongerSwipes() {
        val g = bar()
        g.move(-side, 0f, 1_100)
        assertEquals(emptyList(), g.move(-side, 200f, 1_200))
        assertEquals(listOf(Step.Lock(LockKind.VOICE)), g.up(1_300))
    }

    @Test
    fun aWarmCameraCoolsWhenTheSwipeTakesOver() {
        val g = bar()
        g.move(0f, -30f, 1_100)
        assertEquals(listOf(Step.Warm(false), Step.Up(false, grab = true), Step.Swipe(14f)), g.move(0f, 30f, 1_300))
    }

    @Test
    fun theChatHasNoEdge() {
        val g = chat()
        assertEquals(emptyList(), g.move(0f, 400f, 1_100))
        assertEquals(Phase.HELD, g.phase)
    }

    @Test
    fun drawing() {
        val g = chat()
        g.move(-side / 2, -lock / 4, 1_100)
        assertEquals(0.5f, g.toSide)
        assertEquals(0.25f, g.toLock)
        assertTrue(g.showsTargets)
        g.move(50f, 50f, 1_200)
        assertEquals(0f, g.side)
        assertEquals(0f, g.lift)
    }
}

/** The floating bar's own touches: hold or drag to lift it, swipe toward its edge, folded tap or swipe in, the grip. */
class BarTouchTest {
    private val slop = 8f

    private fun pressed(onPush: Boolean = false, canLift: Boolean = true, edge: DockEdge = DockEdge.BOTTOM, spot: BarSpot? = null) =
        BarTouch(slop).also { it.down(1_000, edge, false, spot ?: if (onPush) BarSpot.PUSH else BarSpot.BUTTON, canLift) }

    @Test
    fun aLongPressLiftsTheBarFromAnywhereButPush() {
        // Its empty part, "···", the menu's background, a menu button (2026-12-10, hen: "drag to move should be on long press").
        for (spot in listOf(BarSpot.EMPTY, BarSpot.BUTTON)) {
            val t = pressed(spot = spot)
            assertEquals(1_000 + BarTouch.LONG_PRESS_MS, t.longPressAt)
            assertEquals(emptyList(), t.time(1_000 + BarTouch.LONG_PRESS_MS - 1, true))
            assertEquals(listOf(BarTouch.Step.Lift), t.time(1_000 + BarTouch.LONG_PRESS_MS, true))
            // Lifted, the bar has the touch: a button under the finger gets a cancel, never its click.
            assertTrue(t.takes)
            assertEquals(listOf(BarTouch.Step.Move(30f, -40f)), t.move(30f, -40f, true, true))
            assertEquals(listOf(BarTouch.Step.DropMove(false)), t.up(30f, -40f, false))
            assertFalse(t.takes)
        }
        // On Push a long press is Push's (talking).
        assertEquals(-1L, pressed(onPush = true).longPressAt)
    }

    @Test
    fun aPlainDragDoesNotMoveTheBar() {
        for (spot in listOf(BarSpot.EMPTY, BarSpot.BUTTON)) {
            val t = pressed(spot = spot)
            // Across the edge (not a swipe): nothing, and the long press is off.
            assertEquals(emptyList(), t.move(40f, -5f, true, true))
            assertEquals(-1L, t.longPressAt)
            assertEquals(emptyList(), t.time(2_000, true))
            assertEquals(emptyList(), t.move(120f, -80f, true, true))
            assertEquals(emptyList(), t.up(120f, -80f, false))
        }
    }

    @Test
    fun liftedAndLetGoWhereItWasItStaysExactlyThere() {
        // A button (or the bar) held long and let go without moving: back where it was, not re-placed (2026-12-09, hen).
        val t = pressed(spot = BarSpot.BUTTON)
        t.move(slop / 2, slop / 2, true, true)
        assertEquals(listOf(BarTouch.Step.Lift), t.time(2_000, true))
        assertEquals(listOf(BarTouch.Step.Move(slop / 2, 0f)), t.move(slop / 2, 0f, true, true))
        assertEquals(listOf(BarTouch.Step.DropMove(true)), t.up(slop / 2, 0f, false))
    }

    @Test
    fun aHoldThatMovedOrCantLiftDoesNothing() {
        val t = pressed(spot = BarSpot.EMPTY)
        // Toward the edge but under the slop: still a hold.
        t.move(0f, slop, true, true)
        assertEquals(listOf(BarTouch.Step.Lift), t.time(2_000, true))
        val m = pressed(spot = BarSpot.EMPTY)
        m.move(slop + 1, 0f, true, false)
        assertEquals(-1L, m.longPressAt)
        assertEquals(emptyList(), m.time(2_000, true))
        assertEquals(emptyList(), pressed(spot = BarSpot.EMPTY).time(2_000, false))
        assertEquals(-1L, pressed(canLift = false).longPressAt)
    }

    @Test
    fun aSwipeTowardTheEdgeFoldsOrSendsAway() {
        val t = pressed()
        assertEquals(listOf(BarTouch.Step.Swipe(12f)), t.move(5f, 20f, true, true))
        assertEquals(BarTouch.Mode.SWIPING, t.mode)
        assertEquals(listOf(BarTouch.Step.Swipe(92f)), t.move(5f, 100f, true, true))
        assertEquals(listOf(BarTouch.Step.DropSwipe(112f, false)), t.up(5f, 120f, false))
        // A swipe from Push is nothing here (Push has its own slides).
        val p = pressed(onPush = true)
        assertEquals(emptyList(), p.move(0f, 40f, true, true))
        // Each edge has its own "away".
        val r = pressed(edge = DockEdge.RIGHT)
        assertEquals(listOf(BarTouch.Step.Swipe(22f)), r.move(30f, 0f, true, true))
        val top = pressed(edge = DockEdge.TOP)
        assertEquals(listOf(BarTouch.Step.Swipe(22f)), top.move(0f, -30f, true, true))
        val l = pressed(edge = DockEdge.LEFT)
        assertEquals(listOf(BarTouch.Step.Swipe(22f)), l.move(-30f, 0f, true, true))
    }

    @Test
    fun theFoldedBarComesOutOnATapOrASwipeIn() {
        val tap = BarTouch(slop).also { it.down(0, DockEdge.BOTTOM, true, BarSpot.EMPTY, false) }
        assertTrue(tap.takes)
        assertEquals(-1L, tap.longPressAt)
        assertEquals(listOf(BarTouch.Step.Unfold), tap.up(2f, 2f, false))
        val swipe = BarTouch(slop).also { it.down(0, DockEdge.BOTTOM, true, BarSpot.EMPTY, false) }
        assertEquals(emptyList(), swipe.move(0f, -slop, false, false))
        assertEquals(listOf(BarTouch.Step.Unfold), swipe.move(0f, -slop - 1, false, false))
        assertEquals(emptyList(), swipe.move(0f, -40f, false, false))
        assertEquals(emptyList(), swipe.up(0f, -40f, false))
        val out = BarTouch(slop).also { it.down(0, DockEdge.BOTTOM, true, BarSpot.EMPTY, false) }
        out.move(0f, 30f, false, false)
        assertEquals(emptyList(), out.up(0f, 30f, false))
        val c = BarTouch(slop).also { it.down(0, DockEdge.BOTTOM, true, BarSpot.EMPTY, false) }
        assertEquals(emptyList(), c.up(0f, 0f, true))
    }

    @Test
    fun whatIsUnderTheFinger() {
        val push = BarCircle(98f, 38f, 30f)
        val chat = BarCircle(32f, 38f, 24f)
        assertEquals(BarSpot.PUSH, BarSpot.at(98f, 38f, push, listOf(chat)))
        assertEquals(BarSpot.BUTTON, BarSpot.at(32f, 38f, push, listOf(chat)))
        assertEquals(BarSpot.EMPTY, BarSpot.at(64f, 4f, push, listOf(chat)))
        assertEquals(BarSpot.EMPTY, BarSpot.at(98f, 38f, null, listOf(chat)))
    }
}
