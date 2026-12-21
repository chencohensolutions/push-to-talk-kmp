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
     * The bar on the lock view, from what it would show elsewhere: Push (or Stop while I'm hands-free), Hang up
     * beside it as everywhere ([HangUps]), and no Silence: Dismiss, in Chat's place, is that mute.
     */
    fun bar(shown: BarButtons.Shown): BarButtons.Shown = BarButtons.Shown(shown.main, BarButtons.Silence.HIDDEN)

    /**
     * The lock view's slide to answer (2026-12-21, hen: "maybe swipe to answer first?", after "dangerous that the push
     * button in lock screen is without some gesture"): the share of the track ([at], 0 to 1) at which a let go answers.
     */
    const val ANSWER_AT: Float = 0.8f

    /** A let go at [at] of the track answers; anywhere short of [ANSWER_AT] the handle goes back. */
    fun answers(at: Float): Boolean = at >= ANSWER_AT

    /** What the lock view's middle says (2026-12-21, hen chose Fable's B of lock-screen-call: a call screen). */
    enum class State {
        /** They hold Push to me: "Talking". */
        TALKING,

        /** They are hands-free and I only hear them: "Hands-free". */
        HANDS_FREE,

        /** They and I are both hands-free: "Call". */
        CALL,

        /** Only my own hands-free goes on, they stopped: "You are hands-free". */
        MINE,
    }

    /**
     * The lock view's middle (B, a call screen): [people] (their users, in the order they started) big in the middle,
     * mine beside theirs once I joined ([meIn]), what goes on ([state]) and since when ([since], this phone's clock,
     * 0 when not known), and whether what they send is [video] (it fills the screen behind, the middle steps aside).
     */
    data class Centre(val people: List<String>, val meIn: Boolean, val state: State, val since: Long, val video: Boolean)

    /** At most this many faces side by side in the middle; more show as "+n". */
    const val MAX_FACES = 3

    /**
     * The middle for a chat with [talkers] (everyone talking there, silenced ones too, in the order they started),
     * my hands-free run since [myHandsFreeSince] (null: not), its call time [callSince]; [me] is this phone's user
     * (my other phone's push is not someone talking to me). Null: nothing goes on there.
     */
    fun centre(talkers: List<LiveTalker>, myHandsFreeSince: Long?, callSince: Long?, me: String): Centre? {
        val theirs = talkers.filter { it.user != me }
        val people = theirs.map { it.user }.distinct()
        val meIn = myHandsFreeSince != null
        if (people.isEmpty()) return if (meIn) Centre(emptyList(), true, State.MINE, myHandsFreeSince ?: 0L, false) else null
        val video = theirs.any { it.video }
        val handsFree = theirs.filter { it.handsFree }
        return when {
            meIn && handsFree.isNotEmpty() -> Centre(people, true, State.CALL, callSince ?: minOf(myHandsFreeSince ?: 0L, handsFree.minOf { start(it) }), video)
            handsFree.isNotEmpty() -> Centre(people, meIn, State.HANDS_FREE, handsFree.minOf { start(it) }, video)
            else -> Centre(people, meIn, State.TALKING, theirs.minOf { it.since }, video)
        }
    }

    private fun start(t: LiveTalker): Long = t.handsFreeSince.takeIf { it > 0 } ?: t.since
}
