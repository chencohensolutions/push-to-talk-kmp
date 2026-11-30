package com.chencohen.ptt.talk.live

/**
 * Where the floating bar is (refactor step 5, P5; docs/screens/notifications.md, "Floating window"): shown at its
 * edge, folded into it (a slim handle or tab showing), on its way away (swiped off or put away; the window goes at the
 * end), or following a finger that swipes it toward its edge. One pose at a time, and one animator takes the bar from
 * one to the next (Android's FloatingWindows): a fold, a swipe away and a settle can't each move the bar on their
 * own any more, which once left it stopped half way out.
 */
enum class BarPose {
    SHOWN, FOLDED, AWAY, DRAGGING;

    /** What asks the bar to move. */
    enum class Ask {
        /** Into its edge: quiet for a while, the keyboard up, an app full screen, or pushed a third of the way. */
        FOLD,
        /** Out of its edge: a tap or a swipe in on the handle, or someone talking. */
        UNFOLD,
        /** A finger swipes it toward its edge. */
        DRAG,
        /** The finger let go short of folding or sending it: back to its place. */
        SETTLE,
        /** Off the screen through its edge: flung, or the window put away. */
        AWAY,
        /** A new window: the bar arrives, shown. */
        ARRIVE,
    }

    /**
     * The pose [ask] takes the bar to from this one, or null when it doesn't move it: nothing moves a bar on its way
     * away (until its window is new); only a folded bar unfolds; a folded one isn't dragged or settled (its handle's
     * touches unfold it); a fold from a fold is nothing.
     */
    fun next(ask: Ask): BarPose? = when {
        this == AWAY && ask != Ask.ARRIVE -> null
        else -> when (ask) {
            Ask.FOLD -> if (this == SHOWN || this == DRAGGING) FOLDED else null
            Ask.UNFOLD -> if (this == FOLDED) SHOWN else null
            Ask.DRAG -> if (this == SHOWN || this == DRAGGING) DRAGGING else null
            Ask.SETTLE -> if (this == SHOWN || this == DRAGGING) SHOWN else null
            Ask.AWAY -> AWAY
            Ask.ARRIVE -> SHOWN
        }
    }

    companion object {
        /**
         * What the bar's own beat (16 times a second) asks of its pose: out of its edge the moment talk starts
         * ([started]: someone talks now and didn't a beat ago), into it once [FloatDock.folds] says so; nothing while
         * the bar is in a hand or already moving ([held]: lifted, swiped, or the pose's move still running).
         */
        fun beat(pose: BarPose, started: Boolean, folds: Boolean, held: Boolean): Ask? = when {
            pose == FOLDED && started -> Ask.UNFOLD
            pose != FOLDED && !held && folds -> Ask.FOLD
            else -> null
        }

        /**
         * Where the bar rests in [pose], counted toward its edge in pixels: at its place, all but its peek into the edge
         * ([reach]), or past the screen's edge ([off]). Dragging: where the finger has it ([drag]).
         */
        fun offset(pose: BarPose, reach: Float, off: Float, drag: Float = 0f): Float = when (pose) {
            SHOWN -> 0f
            FOLDED -> reach
            AWAY -> off
            DRAGGING -> drag.coerceAtLeast(0f)
        }
    }
}
