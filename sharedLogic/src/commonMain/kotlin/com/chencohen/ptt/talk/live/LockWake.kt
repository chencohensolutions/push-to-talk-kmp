package com.chencohen.ptt.talk.live

/**
 * The lock view (docs/screens/talk.md, "Woken by a push"; 2026-12-01, hen): a push that wakes the locked phone shows
 * only the floating window's pieces over black, on the lock screen, with the bar's Dismiss · 5 min, Push and Hang up.
 * The rules of that view; the platform shows it and does what they say.
 */
object LockWake {
    enum class Next {
        /** The view stays. */
        STAY,

        /** The view goes, back to the lock screen. */
        CLOSE,

        /** The phone was unlocked: the view goes and the push's chat opens. */
        UNLOCKED,
    }

    /**
     * What the view does now: unlocked ([locked] false), the app takes over; Dismiss or Hang up ([acted]) close it at
     * once; once nothing of talk has gone on for [lingerMs] ([quietMs]: since NoticeRules.wokenScreenStays turned
     * false, 0 while it holds) it closes, unless it was [touched]: then it stays until the screen goes off. [video]:
     * what went on last was video.
     */
    fun next(locked: Boolean, acted: Boolean, touched: Boolean, goingOn: Boolean, quietMs: Long, video: Boolean): Next = when {
        !locked -> Next.UNLOCKED
        acted -> Next.CLOSE
        !goingOn && !touched && quietMs >= lingerMs(video) -> Next.CLOSE
        else -> Next.STAY
    }

    /**
     * A video that ends closes the view at once. Voice may turn into video: the talker's voice burst ends before the
     * video one starts (2026-12-01, hen's S25: nothing live for a moment, and with Turn the screen off right after
     * talk the phone locked in it), so the view waits out the one gap that still counts as the same run.
     */
    fun lingerMs(video: Boolean): Long = if (video) 0L else LiveRun.GAP_MS

    /**
     * The bar on the lock view, from what it would show elsewhere: Push (or Stop while I'm hands-free), the Hang ups
     * beside it as everywhere ([HangUps]), and no Silence: Dismiss, in Chat's place, is that mute.
     */
    fun bar(shown: BarButtons.Shown): BarButtons.Shown = BarButtons.Shown(shown.main, BarButtons.Silence.HIDDEN)
}
