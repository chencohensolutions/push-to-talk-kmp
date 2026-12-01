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
     * once; once nothing of talk goes on ([goingOn] false, NoticeRules.wokenScreenStays) it closes, unless it was
     * [touched]: then it stays until the screen goes off.
     */
    fun next(locked: Boolean, acted: Boolean, touched: Boolean, goingOn: Boolean): Next = when {
        !locked -> Next.UNLOCKED
        acted -> Next.CLOSE
        !goingOn && !touched -> Next.CLOSE
        else -> Next.STAY
    }

    /**
     * The bar on the lock view, from what it would show elsewhere: Push (or Stop while I'm hands-free) with Hang up
     * always beside it. No Mute toggle: Dismiss, in Chat's place, is that mute.
     */
    fun bar(shown: BarButtons.Shown): BarButtons.Shown = BarButtons.Shown(shown.main, BarButtons.Side.NONE, true)
}
