package com.chencohen.ptt.talk.live

/**
 * The small chip their voice pill shrinks into once their voice ends outside the app (2026-12-19, hen chose "C, no bar"
 * of docs/screens/mocks/floating-bar-rethink): only their face with the chat's unread count, in the pill's own place at
 * the top, for [FloatChip.SHOW_MS]; then it leaves through the top. A tap opens the floating chat's drawer for [chat], a
 * swipe up puts it away, and a new voice there grows it back into the pill. It is the way back for a reply that the bar
 * used to be (FloatingView.barStays). [user] is whose face it shows, [since] when their voice ended.
 */
data class ChipItem(val chat: String, val user: String, val since: Long) {
    /** When it goes by itself. */
    val until: Long get() = since + FloatChip.SHOW_MS
}

/**
 * Which chip shows (one per floating window, on one thread; FloatChipTest). Their voice that ended in the row (a push,
 * or a clip of theirs that played) leaves a chip for its chat; only the newest one, and only while nothing else floats
 * in the row (another chat's voice takes its place). It goes after [SHOW_MS], at a swipe up ([away]), and for good once
 * its chat comes on screen, the drawer opens, the chat is in a call (the call's pill draws it) or it was swiped away
 * with its row ([blocked]); their next voice there is the pill again, and a new chip after it.
 */
class FloatChip {
    private var last: Map<String, String> = emptyMap()
    private var chip: ChipItem? = null

    /** The chip was swiped up: it goes now. */
    fun away() {
        chip = null
    }

    /**
     * The chip now, from the row at [now] ([row]: what floats in the row, FloatingView.row). [blocked]: the chip of
     * that chat may not show (on screen, swiped away, in a call); [drawer]: the floating chat's drawer is open.
     */
    fun update(row: List<RowItem>, now: Long, drawer: Boolean, blocked: (String) -> Boolean): ChipItem? {
        val theirs = LinkedHashMap<String, String>()
        for (i in row) if (!i.mine) theirs[i.chat] = i.user
        // Their voice ended in a chat that floated a moment ago: its chip (the newest end wins).
        for ((c, user) in last) if (c !in theirs) chip = ChipItem(c, user, now)
        last = theirs
        val c = chip ?: return null
        if (now >= c.until || c.chat in theirs || blocked(c.chat) || drawer) {
            chip = null
            return null
        }
        // Something else floats in the row: the chip gives way (one row, one chip, its newest voice's).
        if (row.isNotEmpty()) {
            chip = null
            return null
        }
        return c
    }

    companion object {
        /** How long the chip stays (2026-12-19, hen: "a small chip keeps the way back for 30 s"). */
        const val SHOW_MS = 30_000L
    }
}
