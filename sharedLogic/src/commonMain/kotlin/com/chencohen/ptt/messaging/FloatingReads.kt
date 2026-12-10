package com.chencohen.ptt.messaging

/**
 * What the floating chat counts as seen, and what it left unseen (2026-12-10, hen: "mark only the revealed messages on
 * screen as read so that if there are many messages that opt out up of the window that somehow he know that he missed
 * messages"; Fable's option A, project files floating-read/). Looking alone reads nothing: sending, a push or live
 * typing from the floating chat or the bar's face reads only what was revealed (Messaging.floatingRevealed); the rest
 * stays unread everywhere, and a pill at the top of its list counts it ("↑ 6 unread above").
 */
object FloatingReads {
    /** A bubble is revealed once at least this share of it was inside the list... */
    const val SHARE = 0.5f

    /** ...for this long, with the window landed and the screen on. */
    const val MS = 500L

    /** Whether an item from [start] to [end] (px) shows at least [SHARE] of itself in a list from [top] to [bottom]. */
    fun shows(start: Int, end: Int, top: Int, bottom: Int): Boolean {
        val size = end - start
        if (size <= 0) return false
        val inside = minOf(end, bottom) - maxOf(start, top)
        return inside >= size * SHARE
    }

    /**
     * Of [messages] (the chat's, oldest first), theirs still unread that the floating chat hasn't [revealed], oldest
     * first: what its pill counts.
     */
    fun unseen(messages: List<TextMessage>, revealed: Set<String>): List<TextMessage> =
        messages.filter { !it.outgoing && !it.read && it.id !in revealed }

    /** Where a tap on the pill goes: the first unseen one when the floating chat lists it ([listed], its ids), else the chat. */
    sealed class Jump {
        data class ToItem(val index: Int) : Jump()
        data object OpenChat : Jump()
    }

    fun jump(unseen: List<TextMessage>, listed: List<String>): Jump {
        val first = unseen.firstOrNull() ?: return Jump.OpenChat
        val at = listed.indexOf(first.id)
        return if (at >= 0) Jump.ToItem(at) else Jump.OpenChat
    }
}
