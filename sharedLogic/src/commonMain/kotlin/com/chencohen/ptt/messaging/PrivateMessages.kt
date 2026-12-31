package com.chencohen.ptt.messaging

import kotlinx.serialization.Serializable

/**
 * A chat's Private sending while it is on (2026-12-22, hen: "a private message is hidden in chat and will be visible
 * only after fingerprint or pin", "in menu, like silent and urgent"): its [ToneLength] and, for a timed one, when it ends.
 */
@Serializable
data class PrivateSending(val length: Int = ToneLength.NEXT, val until: Long = 0)

/**
 * Private messages ([TextMessage.secret]): what I send while Private is on in a chat's options (texts, faces, pictures,
 * videos and files; not my voice) is covered in the chat, on every phone it is on, mine too, until the phone's own
 * fingerprint, face or PIN opens the chat's private messages. Private is beside the tone, not one of them: an urgent
 * message can be private too.
 *
 * A covered message ([cover]) is what the screens, the notifications, home and the floating chat are given in place of
 * the real one, which stays in the store: none of them holds the words, so none of them can show them by mistake.
 */
object PrivateMessages {
    /** The durations Private offers, in the drawer's order; the first is its start. */
    val lengths: List<Int> = listOf(ToneLength.NEXT, ToneLength.HOUR, ToneLength.UNTIL_OFF)

    /** Opened private messages are covered again when nothing touched the chat for this long. */
    const val OPEN_MS = 60_000L

    /** [chat]'s Private at [now]; null: off, or its hour is over. */
    fun active(on: Map<String, PrivateSending>, chat: String, now: Long): PrivateSending? =
        on[chat]?.takeIf { it.length != ToneLength.HOUR || now < it.until }

    /** Turns Private on for [chat], for the next message, or off. */
    fun set(all: Map<String, PrivateSending>, chat: String, on: Boolean): Map<String, PrivateSending> =
        if (on) all + (chat to PrivateSending(lengths.first())) else all - chat

    /** Changes how long Private stays on in [chat]; not on, or a length it doesn't offer: unchanged. */
    fun setLength(all: Map<String, PrivateSending>, chat: String, length: Int, now: Long): Map<String, PrivateSending> {
        if (active(all, chat, now) == null || length !in lengths) return all
        return all + (chat to PrivateSending(length, if (length == ToneLength.HOUR) now + ChatTones.HOUR_MS else 0))
    }

    /** A message went privately in [chat]: "just the next one" is over, and so is an hour that ended. */
    fun sent(all: Map<String, PrivateSending>, chat: String, now: Long): Map<String, PrivateSending> {
        val on = active(all, chat, now)
        return if (on == null || on.length == ToneLength.NEXT) all - chat else all
    }

    /**
     * [message] as it shows while covered: who sent it, when, and how far it got, with nothing of what it says. My
     * pictures whose caption I am still writing aren't covered yet: the caption is written on them.
     */
    fun cover(message: TextMessage): TextMessage {
        if (!message.secret || message.covered || message.deleted) return message
        if (message.outgoing && message.media?.quiet == true) return message
        return message.copy(body = "", face = 0, media = null, voice = null, location = null, editedAt = null, covered = true)
    }

    /** [messages] with the private ones covered; the very same list when there are none. */
    fun coverAll(messages: List<TextMessage>): List<TextMessage> = if (messages.none { it.secret }) messages else messages.map(::cover)
}

/**
 * The chats' lists as the screens get them, private messages covered in every chat but the opened ones. What didn't
 * change is handed out again as the same instance (a chat's list, and a covered message in a list that changed), since
 * the screens tell by that what to draw again.
 */
internal class PrivateCovers {
    private class Kept(val source: List<TextMessage>, val open: Boolean, val shown: List<TextMessage>, val covers: Map<String, Pair<TextMessage, TextMessage>>)

    private val kept = HashMap<String, Kept>()

    fun shown(chat: String, messages: List<TextMessage>, open: Boolean): List<TextMessage> {
        val was = kept[chat]
        if (was != null && was.source === messages && was.open == open) return was.shown
        val covers = HashMap<String, Pair<TextMessage, TextMessage>>()
        if (!open) for (m in messages) if (m.secret) {
            val before = was?.covers?.get(m.id)
            val cover = if (before?.first === m) before.second else PrivateMessages.cover(m)
            if (cover !== m) covers[m.id] = m to cover
        }
        val shown = if (covers.isEmpty()) messages else messages.map { m ->
            covers[m.id]?.second?.let { return@map unnamed(it, covers) }
            unnamed(m, covers)
        }
        kept[chat] = Kept(messages, open, shown, covers)
        return shown
    }

    /** A reply to one picture of a covered message is under the whole message while it is covered: its pictures aren't there. */
    private fun unnamed(message: TextMessage, covers: Map<String, *>): TextMessage {
        val ref = message.replyTo ?: return message
        return if (ref.item.isEmpty() || ref.id !in covers) message else message.copy(replyTo = ref.copy(item = ""))
    }
}
