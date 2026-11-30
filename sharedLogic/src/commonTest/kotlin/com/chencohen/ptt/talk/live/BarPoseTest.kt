package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.live.BarPose.Ask
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The floating bar's one pose and what moves it (refactor step 5: one animator instead of four). */
class BarPoseTest {
    @Test
    fun aBarOnItsWayAwayIsMovedByNothingButANewWindow() {
        // 2026-11-29, hen: "the bar went half way out": a fold or a shape change stopped the swipe away half way.
        for (ask in Ask.entries.filter { it != Ask.ARRIVE }) assertNull(BarPose.AWAY.next(ask), "$ask")
        assertEquals(BarPose.SHOWN, BarPose.AWAY.next(Ask.ARRIVE))
    }

    @Test
    fun anyPoseCanBeSentAway() {
        for (p in listOf(BarPose.SHOWN, BarPose.FOLDED, BarPose.DRAGGING)) assertEquals(BarPose.AWAY, p.next(Ask.AWAY))
    }

    @Test
    fun foldingAndUnfolding() {
        assertEquals(BarPose.FOLDED, BarPose.SHOWN.next(Ask.FOLD))
        // Pushed a third of the way toward its edge and let go: it folds from the finger's place.
        assertEquals(BarPose.FOLDED, BarPose.DRAGGING.next(Ask.FOLD))
        assertNull(BarPose.FOLDED.next(Ask.FOLD))
        assertEquals(BarPose.SHOWN, BarPose.FOLDED.next(Ask.UNFOLD))
        assertNull(BarPose.SHOWN.next(Ask.UNFOLD))
        assertNull(BarPose.DRAGGING.next(Ask.UNFOLD))
    }

    @Test
    fun aSwipeFollowsTheFingerAndSettlesBack() {
        assertEquals(BarPose.DRAGGING, BarPose.SHOWN.next(Ask.DRAG))
        assertEquals(BarPose.DRAGGING, BarPose.DRAGGING.next(Ask.DRAG))
        assertEquals(BarPose.SHOWN, BarPose.DRAGGING.next(Ask.SETTLE))
        // A folded bar's handle unfolds it; it isn't dragged.
        assertNull(BarPose.FOLDED.next(Ask.DRAG))
        assertNull(BarPose.FOLDED.next(Ask.SETTLE))
    }

    @Test
    fun theBeatUnfoldsWhenTalkStartsAndFoldsWhenQuiet() {
        assertEquals(Ask.UNFOLD, BarPose.beat(BarPose.FOLDED, started = true, folds = false, held = false))
        assertNull(BarPose.beat(BarPose.FOLDED, started = false, folds = true, held = false))
        assertEquals(Ask.FOLD, BarPose.beat(BarPose.SHOWN, started = false, folds = true, held = false))
        // In a hand, or already moving: not now.
        assertNull(BarPose.beat(BarPose.SHOWN, started = false, folds = true, held = true))
        assertNull(BarPose.beat(BarPose.SHOWN, started = true, folds = false, held = false))
        // Quiet long enough, nothing live (FloatDock.folds): it folds.
        assertEquals(Ask.FOLD, BarPose.beat(BarPose.SHOWN, started = false, folds = FloatDock.folds(FloatDock.QUIET_MS, false, false, false, false, false), held = false))
        assertNull(BarPose.beat(BarPose.SHOWN, started = false, folds = FloatDock.folds(FloatDock.QUIET_MS, false, false, holding = true, liveVideo = false, ringing = false), held = false))
    }

    @Test
    fun eachPoseRestsAtItsOwnOffset() {
        assertEquals(0f, BarPose.offset(BarPose.SHOWN, reach = 150f, off = 400f))
        assertEquals(150f, BarPose.offset(BarPose.FOLDED, reach = 150f, off = 400f))
        assertEquals(400f, BarPose.offset(BarPose.AWAY, reach = 150f, off = 400f))
        assertEquals(40f, BarPose.offset(BarPose.DRAGGING, reach = 150f, off = 400f, drag = 40f))
        // Never past its place the other way.
        assertEquals(0f, BarPose.offset(BarPose.DRAGGING, reach = 150f, off = 400f, drag = -30f))
    }
}
