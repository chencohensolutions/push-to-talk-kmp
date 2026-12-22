package com.chencohen.ptt.talk.live

/**
 * Their pill after their voice or video ended outside the app: it stays where it was for [FloatChip.SHOW_MS] so I can
 * answer (2026-12-22, hen: "when someone sends me audio or video, i want that his pill will stay for 10 seconds after it
 * end so i can reply to his easily"; docs/screens/mocks/pill-reply). Their face with a still grey ring that empties as
 * the time goes and a ■ on it (they stopped), and Push in Silence's place: held, it talks to [chat]. A tap on the face
 * opens the floating chat, a swipe up puts it away, and a new voice there makes it the live pill again. [user] is whose
 * face it shows, [since] when the time started: their voice's end, or my answer's.
 */
data class ChipItem(
    val chat: String,
    val user: String,
    val since: Long,
    /** I hold its Push, or my push there goes out: the time stands still and full. */
    val holding: Boolean = false,
    /** When my answer from its Push went out (0: none yet): a ✓ on the face for [FloatChip.SENT_MS]. */
    val repliedAt: Long = 0L,
) {
    /** When it goes by itself (never while [holding]). */
    val until: Long get() = if (holding) Long.MAX_VALUE else since + FloatChip.SHOW_MS

    /** How much of its time is left at [now], 1 to 0. */
    fun left(now: Long): Float = if (holding) 1f else ((until - now).toFloat() / FloatChip.SHOW_MS).coerceIn(0f, 1f)

    /** The ✓ of my answer shows at [now]. */
    fun sentShown(now: Long): Boolean = !holding && repliedAt > 0L && now - repliedAt < FloatChip.SENT_MS
}

/**
 * Which chip shows (one per floating window, on one thread; FloatChipTest). Their voice that ended in the row (a push,
 * or a clip of theirs that played) leaves a chip for its chat; only the newest one, and only while nothing else floats
 * in the row (another chat's voice takes its place). It goes after [SHOW_MS], at a swipe up ([away]), and for good once
 * its chat comes on screen, the drawer opens or it was swiped away with its row (blocked); their next voice there is the
 * live pill again, and a new chip after it. While the chat is still a call (a hands-free side between two of its pushes)
 * it waits unseen, and its time starts once the call is over.
 *
 * My answer keeps it: while its Push is held ([hold]) or my held push there goes out, its time stands still, and once
 * that is over it has a fresh [SHOW_MS] (the talk goes back and forth).
 */
class FloatChip {
    private var last: Map<String, String> = emptyMap()
    private var chip: ChipItem? = null
    /** The chat was still a call when last looked at: the chip's time starts at the first look after it. */
    private var waiting = false
    private var held = false
    /** My push of this hold went out, and it was let go to send: its end is an answer (✓). */
    private var wentOut = false
    private var sent = false

    /** The chip was swiped up: it goes now. */
    fun away() {
        chip = null
        forget()
    }

    /** Its Push is held ([on]), or was let go ([send] false: a tap or a cancelled touch, nothing sent). */
    fun hold(on: Boolean, send: Boolean = true) {
        held = on
        if (on) {
            wentOut = false
            sent = false
        } else sent = send
    }

    private fun forget() {
        held = false
        wentOut = false
        sent = false
    }

    /**
     * The chip now, from the row at [now] ([row]: what floats in the row, FloatingView.row). [blocked]: the chip of
     * that chat may not show (on screen, swiped away, hung up); [drawer]: the floating chat's drawer is open; [inCall]:
     * the chat is still a hands-free call, which the call's own pill draws.
     */
    fun update(row: List<RowItem>, now: Long, drawer: Boolean, inCall: (String) -> Boolean, blocked: (String) -> Boolean): ChipItem? {
        val theirs = LinkedHashMap<String, String>()
        for (i in row) if (!i.mine) theirs[i.chat] = i.user
        // Their voice ended in a chat that floated a moment ago: its chip (the newest end wins).
        for ((c, user) in last) if (c !in theirs) {
            chip = ChipItem(c, user, now)
            waiting = false
        }
        last = theirs
        var c = chip ?: return null
        val myPush = row.any { it.mine && it.chat == c.chat && !it.handsFree }
        // Something else floats in the row (another chat's, or my hands-free): the chip gives way.
        val others = row.any { !(it.mine && it.chat == c.chat && !it.handsFree) }
        if (c.chat in theirs || blocked(c.chat) || drawer || others) {
            chip = null
            if (!held) forget()
            return null
        }
        if (inCall(c.chat)) {
            waiting = true
            return null
        }
        if (waiting) {
            waiting = false
            c = c.copy(since = now)
        }
        if (myPush && (held || sent)) wentOut = true
        val next = when {
            held || myPush -> c.copy(holding = true, repliedAt = 0L)
            c.holding -> c.copy(holding = false, since = now, repliedAt = if (wentOut && sent) now else 0L).also { forget() }
            else -> c
        }
        chip = next.takeIf { now < it.until }
        return chip
    }

    companion object {
        /** How long it stays after their voice, or my answer (2026-12-22, hen: 10 seconds; 30 s before, a small face). */
        const val SHOW_MS = 10_000L

        /** How long the ✓ of my answer stays on the face. */
        const val SENT_MS = 1_500L
    }
}
