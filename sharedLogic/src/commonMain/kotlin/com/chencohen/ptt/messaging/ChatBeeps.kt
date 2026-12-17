package com.chencohen.ptt.messaging

/**
 * When a chat's message notification makes its sound (2026-12-15, hen: "message in groups shouldn't beep on every
 * message, first message make a beep, and silent until 5 minutes of group idle"; one-to-one chats too since
 * 2026-12-16, hen: "i want that to one on one chat also"). The first message after the chat was quiet for [IDLE_MS]
 * beeps; every message within [IDLE_MS] of the one before it in the chat (anyone's, mine too) comes silently: still
 * in the shade, unread and counted, only without sound or vibration. Each message starts the five minutes again.
 * Urgent and quiet messages keep their own rules. A message its writer sent with "Sound for the next message"
 * ([TextMessage.sound]; 2026-12-16, hen chose C in project files silent-repeat/) beeps even in a busy chat. The
 * writer's phone shows when its messages arrive without sound ([quietUntil]): its options button carries a crossed
 * bell, and its drawer says until when. Pushes don't count (2026-12-16, hen: "push voice shouldn't trigger the silent
 * mode"): a push, and the words written out from it, neither start nor extend the five minutes ([counts]).
 */
object ChatBeeps {
    /** How long a chat must be quiet before its next message beeps again. */
    const val IDLE_MS = 5 * 60_000L

    /** Whether [message] counts toward a busy chat: not a push ([ClipKind.BURST]) nor a push's words ([TextMessage.voice]). */
    fun counts(message: TextMessage): Boolean = message.clip?.kind != ClipKind.BURST && message.voice == null

    /** When [message] reached this phone: its arrival on the server's clock (theirs), else when it was written (mine). */
    fun stamp(message: TextMessage): Long = message.arrivedAt ?: message.at

    /**
     * Whether the newest unread message of the chat [messages] (in any order) beeps: no other message of the chat
     * came within [IDLE_MS] before it. No unread message: false (nothing to notify).
     */
    fun beeps(messages: List<TextMessage>): Boolean {
        val newest = messages.filter { !it.outgoing && !it.read }.maxByOrNull(::stamp) ?: return false
        if (newest.sound) return true
        val at = stamp(newest)
        val before = messages.asSequence().filter { it.id != newest.id && counts(it) }.map(::stamp).filter { it <= at }.maxOrNull()
            ?: return true
        return at - before >= IDLE_MS
    }

    /**
     * Until when a message I send now in the chat [messages] arrives without sound on their phones, as this phone sees
     * the chat at [now]: the newest message (anyone's) plus [IDLE_MS]; null when the next one beeps. A guess: their
     * phone decides by what reached it, so messages that cross may differ.
     */
    fun quietUntil(messages: List<TextMessage>, now: Long): Long? {
        val last = messages.filter(::counts).maxOfOrNull(::stamp) ?: return null
        return (last + IDLE_MS).takeIf { it > now }
    }
}
