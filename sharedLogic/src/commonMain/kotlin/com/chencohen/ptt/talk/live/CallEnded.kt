package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.HungUp

/**
 * The call-ended pill (2026-12-01, hen: no words, a pill in place of the "hung up" toast): the other side ended the
 * call while I was live in the chat, so my pill stays a moment with a crossed-out microphone where its clock was (his
 * face leaving the joined pill in the same move), then goes up off the screen. One rule for the chat's live row and the
 * floating window's; they only draw it.
 */
object CallEnded {
    /** How long the pill stays, from the call's end, unless it is tapped. */
    const val SHOW_MS = 2_000L

    /**
     * The call's end that [chat]'s pill shows at [now], or null: none. Only someone else's end of a call I was live in
     * ([HungUp.wasLive]); over after [SHOW_MS], once tapped ([tapped]: that end's [HungUp.at]), and as soon as the
     * chat has something live of its own again: a push of mine or theirs begun since, or someone else still talking
     * there (a group). What is left over of the push that just ended (begun before it) doesn't count.
     */
    fun showing(chat: ChatLive, now: Long, tapped: Long): HungUp? {
        val end = chat.hungUp ?: return null
        if (end.by.isEmpty() || !end.wasLive || end.at == tapped || now - end.at >= SHOW_MS) return null
        if (chat.mine?.let { it.since > end.at } == true) return null
        if (chat.talkers.any { it.user != end.by || it.since > end.at }) return null
        return end
    }

    /** Its leaving up past the top, after [SHOW_MS] or a tap: one move of the call's (CallMotion). */
    const val LEAVE_MS = 300L

    /**
     * How late a screen may first draw it after [HungUp.at] (a busy moment as the call's room closes): it still shows
     * its whole [SHOW_MS] from when it is first drawn, within this.
     */
    const val LATE_MS = 2_000L

    /**
     * The call's end the call at the top draws in [chat] at [now] (2026-12-09, hen: every screen on the new pill): as
     * [showing], a tap aside, until it has left up ([SHOW_MS] from
     * when first drawn, at most [LATE_MS] late, then [LEAVE_MS]). The screen keeps the chat's call drawn
     * that long (CallChatKeep.over), and the pill leaves up at [SHOW_MS] or at a tap.
     */
    fun drawn(chat: ChatLive, now: Long): HungUp? {
        val end = chat.hungUp ?: return null
        if (now - end.at >= SHOW_MS + LATE_MS + LEAVE_MS) return null
        return showing(chat, end.at, tapped = -1L)?.takeIf { chat.mine?.let { it.since > end.at } != true }
    }

    /** How long from [now] until [end]'s pill is over by itself. */
    fun left(end: HungUp, now: Long): Long = (end.at + SHOW_MS - now).coerceAtLeast(0L)
}

/**
 * The call-ended pill taking over a joined VIDEO pill (2026-12-01, hen: "also the same for videos"). The pill's one grey
 * ([SHELL], an item of the row's own move) narrows from the joined pill to my frame; the other side's tile slides out
 * the side it stood on, as far as it is wide, fading; my video shrinks into the pill. All one move.
 */
object EndedVideo {
    /** The grey's key in LiveMotion. */
    const val SHELL = "ended-shell"

    /**
     * Where their tile goes: out sideways, away from mine, from where it is ([theirs]; [mine] my frame): to the right
     * when it stood right of mine, else to the left. Frames are counted from the left in either language, so Hebrew
     * changes only which side it stood on.
     */
    fun away(theirs: LiveRect, mine: LiveRect): LiveRect =
        theirs.copy(x = theirs.x + if (theirs.centreX >= mine.centreX) theirs.w else -theirs.w)

    /** How far their tile is gone, 0 to 1, from where it started ([from]) and is now (null: all the way). */
    fun gone(from: LiveRect, now: LiveRect?): Float =
        if (now == null || from.w <= 0f) 1f else (kotlin.math.abs(now.x - from.x) / from.w).coerceIn(0f, 1f)
}

/** The floating window's call-ended pill: of [chat]'s call, ended by [by] at [at]. */
data class EndedItem(val chat: String, val by: String, val at: Long)
