package com.chencohen.ptt.messaging

/**
 * The floating chat's drawer (2026-12-01, hen picked A of mockups/floating-drawer/drawer.png: one drawer from the top
 * with the last 15 minutes of the chat, the writing line and Push in it): which messages it shows, and how tall it may
 * be. The phone draws it (Android: QuickReplyWindow).
 */
object FloatingBubbles {
    /** The most messages it keeps in its list (it scrolls); nothing but their age takes one away. */
    const val MOST = 30

    /** A message this old doesn't show; one that turns this old while showing drops out. */
    const val FRESH_MS = 15 * 60_000L

    /** The drawer is this share of the screen's height at most. */
    const val MAX_SHARE = 0.55f

    /**
     * Compact (2026-12-12, hen picked Fable's B of project files floating-chat-compact/): closed, the drawer lists only
     * the newest [CLOSED] of what [shown] gives, each cut at [CLOSED_LINES]; the rest shows once it is opened (a pull
     * down on its handle or header, or a tap on its pill). What it doesn't list is never revealed, so it stays unread.
     */
    const val CLOSED = 3
    const val CLOSED_LINES = 3

    /** A long text is cut at this many lines once the drawer is opened. */
    const val OPEN_LINES = 8

    /** What the drawer lists of [shown] (oldest first): all of it [opened], else the newest [CLOSED]. */
    fun listed(shown: List<TextMessage>, opened: Boolean): List<TextMessage> = if (opened) shown else shown.takeLast(CLOSED)

    /**
     * The same while my draft is a bubble at the list's end ([MyDraft], [drafting]): it is one of the newest [CLOSED],
     * as the message it becomes will be, so on Send the list keeps its length and nothing moves.
     */
    fun listed(shown: List<TextMessage>, opened: Boolean, drafting: Boolean): List<TextMessage> =
        if (opened || !drafting) listed(shown, opened) else shown.takeLast(CLOSED - 1)

    /** How many [listed] leaves out, [drafting] as there. */
    fun hidden(shown: List<TextMessage>, opened: Boolean, drafting: Boolean): Int =
        if (opened || !drafting) hidden(shown, opened) else (shown.size - (CLOSED - 1)).coerceAtLeast(0)

    /** How many of [shown] the closed drawer leaves out (its pill's "↑ 2 earlier"); none once [opened]. */
    fun hidden(shown: List<TextMessage>, opened: Boolean): Int = if (opened) 0 else (shown.size - CLOSED).coerceAtLeast(0)

    /**
     * The messages that show, oldest first: of [messages] (as the chat has them, oldest first), the last [MOST] that
     * are younger than [FRESH_MS] at [now], mine and theirs. Not deleted ones nor calls' lines; a talk burst only where
     * the chat keeps it as a bubble ([keepVoice], [keepVideo], or missed), and never one still being said ([live], clip
     * ids: the row at the top of the screen has it).
     */
    fun shown(messages: List<TextMessage>, now: Long, keepVoice: Boolean, keepVideo: Boolean, live: Set<String>): List<TextMessage> {
        val out = ArrayList<TextMessage>()
        // A push that came as words shows as its text with the voice chip, not again as a voice bubble (2026-12-10).
        val voiced = messages.mapNotNullTo(HashSet()) { it.voice?.clip }
        for (i in messages.indices.reversed()) {
            val m = messages[i]
            if (!fresh(m, now) || m.deleted || m.call != null) continue
            val clip = m.clip
            if (clip != null) {
                if (clip.id in live || m.id in voiced) continue
                val kept = clip.kind == ClipKind.VOICE || clip.missed || clip.text != null || (if (clip.video) keepVideo else keepVoice)
                if (!kept) continue
            }
            out.add(m)
            if (out.size == MOST) break
        }
        out.reverse()
        return out
    }

    fun fresh(message: TextMessage, now: Long): Boolean = now - message.at < FRESH_MS

    /** When the first of [shown] turns too old (ms since 1970), to look again then; null with none. */
    fun nextExpiry(shown: List<TextMessage>): Long? = shown.minOfOrNull { it.at }?.plus(FRESH_MS)

    /**
     * How tall the drawer may be, in pixels: [MAX_SHARE] of the [screen], and never lower than the keyboard's top
     * ([keyboard] tall, 0 closed) less [gap], counting from the drawer's own [top] on the screen. The keyboard doesn't
     * move the drawer; only a drawer too tall for what is left gives way.
     */
    fun mostHeight(screen: Int, top: Int, keyboard: Int, gap: Int): Int =
        minOf((screen * MAX_SHARE).toInt(), screen - top - keyboard - gap).coerceAtLeast(0)
}
