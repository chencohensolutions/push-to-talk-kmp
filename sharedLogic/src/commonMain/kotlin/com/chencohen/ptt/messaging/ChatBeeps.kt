package com.chencohen.ptt.messaging

/**
 * When a chat's message notification makes its sound (2026-12-15, hen: "message in groups shouldn't beep on every
 * message, first message make a beep, and silent until 5 minutes of group idle"; one-to-one chats too since
 * 2026-12-16, hen: "i want that to one on one chat also"). The first message after the chat was quiet for [IDLE_MS]
 * beeps; every message within [IDLE_MS] of the one before it in the chat (anyone's, mine too) comes silently: still
 * in the shade, unread and counted, only without sound or vibration. Each message starts the five minutes again.
 * Urgent and quiet messages keep their own rules.
 */
object ChatBeeps {
    /** How long a chat must be quiet before its next message beeps again. */
    const val IDLE_MS = 5 * 60_000L

    /** When [message] reached this phone: its arrival on the server's clock (theirs), else when it was written (mine). */
    fun stamp(message: TextMessage): Long = message.arrivedAt ?: message.at

    /**
     * Whether the newest unread message of the chat [messages] (in any order) beeps: no other message of the chat
     * came within [IDLE_MS] before it. No unread message: false (nothing to notify).
     */
    fun beeps(messages: List<TextMessage>): Boolean {
        val newest = messages.filter { !it.outgoing && !it.read }.maxByOrNull(::stamp) ?: return false
        val at = stamp(newest)
        val before = messages.asSequence().filter { it.id != newest.id }.map(::stamp).filter { it <= at }.maxOrNull()
            ?: return true
        return at - before >= IDLE_MS
    }
}
