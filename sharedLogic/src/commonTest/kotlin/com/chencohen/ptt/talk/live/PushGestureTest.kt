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
    fun theSideTargetIsReachedAtItsThresholdAndStays() {
        val g = chat()
        assertEquals(emptyList(), g.move(-(side - 0.5f), 0f, 1_100))
        assertEquals(listOf(Step.Target), g.move(-side, 0f, 1_200))
        assertEquals(1f, g.toSide)
        // Coming back doesn't leave it (once reached it stays, as the chat's did), and it buzzes once.
        assertEquals(emptyList(), g.move(0f, 0f, 1_300))
        assertTrue(g.onTarget)
        assertEquals(listOf(Step.Lock(LockKind.VOICE)), g.up(1_400))
    }

    @Test
    fun theSideTargetIsTheBellWhileSomeoneCantHear() {
        val g = chat(cantHear = true)
        assertTrue(g.bell)
        assertEquals(listOf(Step.Target, Step.Urgent), g.move(-side, 0f, 1_100))
        assertTrue(g.urgent)
        assertEquals(emptyList(), g.move(-side - 10, 0f, 1_200))
        assertEquals(listOf(Step.Lock(LockKind.URGENT)), g.up(1_300))
    }

    @Test
    fun theTargetTurnsIntoTheBellUnderTheThumb() {
        val g = chat()
        g.move(-side, 0f, 1_100)
        assertFalse(g.urgent)
        assertEquals(listOf(Step.Urgent), g.hearing(true))
        assertEquals(emptyList(), g.hearing(true))
        assertEquals(listOf(Step.Lock(LockKind.URGENT)), g.up(1_300))
    }

    @Test
    fun theBellTurnsBackButAnUrgentPressStaysUrgent() {
        val g = chat(cantHear = true)
        assertEquals(emptyList(), g.hearing(false))
        assertFalse(g.bell)
        g.hearing(true)
        g.move(-side, 0f, 1_100)
        g.hearing(false)
        assertTrue(g.bell)
        assertEquals(listOf(Step.Lock(LockKind.URGENT)), g.up(1_300))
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
    fun theLockIsHandsFreeVideoAndTheLiftChangesNothing() {
        val g = chat()
        assertEquals(listOf(Step.Warm(true)), g.move(0f, -(lock - 0.5f), 1_100))
        assertEquals(listOf(Step.Lock(LockKind.VIDEO)), g.move(0f, -lock, 1_200))
        assertEquals(Phase.LOCKED, g.phase)
        assertFalse(g.showsTargets)
        // Past it, or onto the side target now: nothing more.
        assertEquals(emptyList(), g.move(-300f, -300f, 1_300))
        assertEquals(listOf(Step.Warm(false)), g.up(1_400))
        assertEquals(Phase.IDLE, g.phase)
    }

    @Test
    fun aThumbHeadingSidewaysNeverReachesTheLock() {
        val g = chat()
        // More sideways than up: no warm, no lock.
        assertEquals(emptyList(), g.move(-(side - 1), -(side - 2), 1_100))
        assertEquals(listOf(Step.Target), g.move(-side - 2, -lock - 1, 1_150))
        // On the side target: straight up from there neither.
        assertEquals(emptyList(), g.move(0f, -200f, 1_200))
        assertEquals(listOf(Step.Lock(LockKind.VOICE)), g.up(1_300))
    }

    @Test
    fun asMuchUpAsSidewaysGoesUp() {
        val g = chat()
        assertEquals(listOf(Step.Warm(true), Step.Lock(LockKind.VIDEO)), g.move(-(side - 1), -lock, 1_100))
    }

    @Test
    fun withoutTheCameraTheLockAsksOnceAndTheHoldGoesOn() {
        val g = chat(canVideo = false)
        assertEquals(listOf(Step.Warm(true), Step.AskCamera), g.move(0f, -lock, 1_100))
        assertEquals(emptyList(), g.move(0f, -lock - 20, 1_200))
        assertEquals(Phase.HELD, g.phase)
        // Allowed now: the next move locks.
        g.camera(true)
        assertEquals(listOf(Step.Lock(LockKind.VIDEO)), g.move(0f, -lock - 21, 1_300))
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
        assertEquals(listOf(Step.Warm(false)), l.lost())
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
            assertEquals(listOf(Step.Warm(true), Step.Lock(LockKind.VIDEO)), g.move(lockDir.first * lock, lockDir.second * lock, 1_100), "$edge lock")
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
        assertEquals(listOf(Step.Lock(LockKind.VIDEO)), h.move(0f, -lock, 1_200))
    }

    @Test
    fun towardTheBarsEdgeThePressGoesAndTheBarIsSwiped() {
        val g = bar()
        assertEquals(emptyList(), g.move(0f, PushGesture.EDGE_DP, 1_100))
        assertEquals(listOf(Step.Up(tap = true), Step.Swipe(4f)), g.move(0f, PushGesture.EDGE_DP + 4, 1_100))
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
        assertEquals(listOf(Step.Up(tap = false), Step.Swipe(14f)), g.move(30f, 0f, 1_500))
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
        assertEquals(listOf(Step.Warm(false), Step.Up(false), Step.Swipe(14f)), g.move(0f, 30f, 1_300))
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

    private fun pressed(onPush: Boolean = false, grip: Boolean = false, canLift: Boolean = true, edge: DockEdge = DockEdge.BOTTOM) =
        BarTouch(slop).also { it.down(1_000, edge, false, onPush, grip, canLift) }

    @Test
    fun aHoldLiftsTheBar() {
        val t = pressed()
        assertEquals(1_000 + BarTouch.LONG_PRESS_MS, t.longPressAt)
        assertEquals(emptyList(), t.time(1_000 + BarTouch.LONG_PRESS_MS - 1, true))
        assertEquals(listOf(BarTouch.Step.Lift), t.time(1_000 + BarTouch.LONG_PRESS_MS, true))
        assertTrue(t.takes)
        // It follows from where the finger went down.
        assertEquals(listOf(BarTouch.Step.Move(30f, -40f)), t.move(30f, -40f, true, true))
        assertEquals(listOf(BarTouch.Step.DropMove(false)), t.up(30f, -40f, false))
        assertFalse(t.takes)
    }

    @Test
    fun aHoldThatMovedOrCantLiftDoesNothing() {
        val t = pressed()
        // Toward the edge but under the slop: still a hold.
        t.move(0f, slop, true, true)
        assertEquals(listOf(BarTouch.Step.Lift), t.time(2_000, true))
        val m = pressed(canLift = true)
        m.move(0f, slop + 1, true, false)
        assertEquals(-1L, m.longPressAt)
        assertEquals(emptyList(), m.time(2_000, true))
        val c = pressed()
        assertEquals(emptyList(), c.time(2_000, false))
        assertEquals(-1L, pressed(canLift = false).longPressAt)
        assertEquals(-1L, pressed(onPush = true).longPressAt)
        assertEquals(-1L, pressed(grip = true).longPressAt)
    }

    @Test
    fun aDragFromAnywhereButPushLiftsAtOnce() {
        val t = pressed()
        assertEquals(emptyList(), t.move(slop, 0f, true, true))
        assertEquals(listOf(BarTouch.Step.Lift), t.move(slop + 2, -3f, true, true))
        // Counted from where it lifted: no jump by the slop.
        assertEquals(listOf(BarTouch.Step.Move(10f, 3f)), t.move(slop + 12, 0f, true, true))
        assertEquals(listOf(BarTouch.Step.DropMove(true)), t.up(0f, 0f, true))
        // From Push: never (Push has its own gesture).
        val p = pressed(onPush = true)
        assertEquals(emptyList(), p.move(-40f, -40f, true, true))
        // Not while it can't be lifted.
        val n = pressed(canLift = false)
        assertEquals(emptyList(), n.move(-40f, -40f, false, true))
        assertEquals(emptyList(), n.up(-40f, -40f, false))
    }

    @Test
    fun aSwipeTowardTheEdgeFoldsOrSendsAway() {
        val t = pressed()
        assertEquals(listOf(BarTouch.Step.Swipe(12f)), t.move(5f, 20f, true, true))
        assertEquals(BarTouch.Mode.SWIPING, t.mode)
        assertEquals(listOf(BarTouch.Step.Swipe(92f)), t.move(5f, 100f, true, true))
        assertEquals(listOf(BarTouch.Step.DropSwipe(112f, false)), t.up(5f, 120f, false))
        // More across than toward the edge: a drag that lifts instead.
        val a = pressed()
        assertEquals(listOf(BarTouch.Step.Lift), a.move(30f, 20f, true, true))
        // A swipe from Push (it can't swipe now: Push talks) is nothing here.
        val p = pressed(onPush = true)
        assertEquals(emptyList(), p.move(0f, 40f, true, false))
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
        val tap = BarTouch(slop).also { it.down(0, DockEdge.BOTTOM, true, false, false, false) }
        assertTrue(tap.takes)
        assertEquals(-1L, tap.longPressAt)
        assertEquals(listOf(BarTouch.Step.Unfold), tap.up(2f, 2f, false))
        val swipe = BarTouch(slop).also { it.down(0, DockEdge.BOTTOM, true, false, false, false) }
        assertEquals(emptyList(), swipe.move(0f, -slop, false, false))
        assertEquals(listOf(BarTouch.Step.Unfold), swipe.move(0f, -slop - 1, false, false))
        assertEquals(emptyList(), swipe.move(0f, -40f, false, false))
        assertEquals(emptyList(), swipe.up(0f, -40f, false))
        // Moved but not in, or cancelled: it stays folded.
        val out = BarTouch(slop).also { it.down(0, DockEdge.BOTTOM, true, false, false, false) }
        out.move(0f, 30f, false, false)
        assertEquals(emptyList(), out.up(0f, 30f, false))
        val c = BarTouch(slop).also { it.down(0, DockEdge.BOTTOM, true, false, false, false) }
        assertEquals(emptyList(), c.up(0f, 0f, true))
    }

    @Test
    fun theGripLiftsAtTheFirstMove() {
        val t = pressed(grip = true)
        assertEquals(emptyList(), t.move(0f, slop, true, true))
        // Even toward the edge (the grip has no swipe).
        assertEquals(listOf(BarTouch.Step.Lift), t.move(0f, slop + 1, true, true))
        assertEquals(listOf(BarTouch.Step.DropMove(false)), t.up(0f, 50f, false))
        val no = pressed(grip = true, canLift = false)
        assertEquals(emptyList(), no.move(0f, 50f, false, true))
        // A tap on the grip of an open bar: nothing.
        assertEquals(emptyList(), pressed(grip = true).up(0f, 0f, false))
    }
}
