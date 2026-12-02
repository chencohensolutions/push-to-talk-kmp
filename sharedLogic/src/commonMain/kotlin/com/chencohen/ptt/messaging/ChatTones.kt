package com.chencohen.ptt.messaging

import kotlinx.serialization.Serializable

/** How a message is sent (2026-12-01, hen: the options button): as always, quietly, or urgent. Also what travels in [TextContent.tone]. */
object Tone {
    const val NORMAL = 0
    const val QUIET = 1
    const val URGENT = 2
}

/** How long a chat's Send quietly or Send urgent lasts. */
object ToneLength {
    /** Just the next message (or push). */
    const val NEXT = 0
    /** One hour from when it was turned on. */
    const val HOUR = 1
    /** Until the user turns it off (Quiet only: urgent never stays on by itself, [ChatTones.lengths]). */
    const val UNTIL_OFF = 2
    /** Eight hours from when it was turned on (Quiet only; 2026-12-02, hen). A new value: the others keep theirs. */
    const val EIGHT_HOURS = 3
}

/** One chat's Send quietly or Send urgent now: a [Tone] (never NORMAL: that is no entry), its [ToneLength], and for a timed one (1 or 8 hours) when it ends. */
@Serializable
data class ChatTone(val mode: Int, val length: Int = ToneLength.HOUR, val until: Long = 0)

/**
 * A chat's quiet or urgent sending (2026-12-01, hen: "use recommendations"): local to this phone, per chat, ending by
 * itself. The two are one choice (turning one on turns the other off), each with its durations: Quiet until turned off
 * (its start, first; 2026-12-02, hen), just the next message, 1 hour or 8 hours; Urgent only the next message (its
 * start) or 1 hour (2026-12-02, hen: Fable's menu; a ring through Do Not Disturb never stays on by itself). The screens draw; every rule is here, over the
 * map in [TalkSettings.tones].
 */
object ChatTones {
    const val HOUR_MS = 60 * 60_000L

    /** The durations [mode] offers, in the card's order. */
    fun lengths(mode: Int): List<Int> =
        if (mode == Tone.URGENT) listOf(ToneLength.NEXT, ToneLength.HOUR)
        else listOf(ToneLength.UNTIL_OFF, ToneLength.NEXT, ToneLength.HOUR, ToneLength.EIGHT_HOURS)

    /** The length a [mode] starts with: Quiet until turned off, Urgent the next message. */
    fun defaultLength(mode: Int): Int = if (mode == Tone.URGENT) ToneLength.NEXT else ToneLength.UNTIL_OFF

    /** How long a timed [length] lasts (1 or 8 hours), ms; null for the next message and until turned off. */
    fun timedMs(length: Int): Long? = when (length) {
        ToneLength.HOUR -> HOUR_MS
        ToneLength.EIGHT_HOURS -> 8 * HOUR_MS
        else -> null
    }

    /** [chat]'s tone in [tones] at [now]: [Tone.NORMAL] when none, or its time is over. */
    fun mode(tones: Map<String, ChatTone>, chat: String, now: Long): Int {
        val t = tones[chat] ?: return Tone.NORMAL
        if (timedMs(t.length) != null && now >= t.until) return Tone.NORMAL
        return t.mode
    }

    /** [chat]'s entry while it counts (null: none or over). */
    fun active(tones: Map<String, ChatTone>, chat: String, now: Long): ChatTone? =
        tones[chat]?.takeIf { mode(tones, chat, now) != Tone.NORMAL }

    /** Turns [mode] on for [chat] with its default length ([Tone.NORMAL]: off). One mode at a time. */
    fun set(tones: Map<String, ChatTone>, chat: String, mode: Int, now: Long): Map<String, ChatTone> {
        if (mode == Tone.NORMAL) return tones - chat
        return tones + (chat to made(mode, defaultLength(mode), now))
    }

    /** Changes the length of what is on for [chat]; nothing is on, or a length its mode doesn't offer: unchanged. */
    fun setLength(tones: Map<String, ChatTone>, chat: String, length: Int, now: Long): Map<String, ChatTone> {
        val on = active(tones, chat, now) ?: return tones
        if (length !in lengths(on.mode)) return tones
        return tones + (chat to made(on.mode, length, now))
    }

    private fun made(mode: Int, length: Int, now: Long) = ChatTone(mode, length, timedMs(length)?.let { now + it } ?: 0)

    /** A message or push in [chat] went with its tone: "just the next one" is over, ended timed ones are dropped. */
    fun sent(tones: Map<String, ChatTone>, chat: String, now: Long): Map<String, ChatTone> {
        val t = tones[chat] ?: return tones
        return if (t.length == ToneLength.NEXT || mode(tones, chat, now) == Tone.NORMAL) tones - chat else tones
    }

    /** When [chat]'s timed tone (1 or 8 hours) ends (null for the next message and until turned off, or none on). */
    fun endsAt(tones: Map<String, ChatTone>, chat: String, now: Long): Long? =
        active(tones, chat, now)?.takeIf { timedMs(it.length) != null }?.until

    /** A message's time as the chat shows it (2026-12-01, hen): 🌙 or 🔔 by it, on both sides, when it was sent quietly or urgent (the moon since 2026-12-02, Fable's menu). */
    fun stamp(tone: Int, time: String): String = when (tone) {
        Tone.QUIET -> "🌙 $time"
        Tone.URGENT -> "🔔 $time"
        else -> time
    }

    /** The tone an incoming message or push carries, as a known one: anything unknown is [Tone.NORMAL] (a newer app). */
    fun known(tone: Int): Int = if (tone == Tone.QUIET || tone == Tone.URGENT) tone else Tone.NORMAL
}
