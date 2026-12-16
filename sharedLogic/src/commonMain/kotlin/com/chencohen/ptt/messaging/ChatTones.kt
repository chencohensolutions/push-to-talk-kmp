package com.chencohen.ptt.messaging

import kotlinx.serialization.Serializable

/**
 * How a message is sent (2026-12-01, hen: the options button): as always, quietly, or urgent. Also what travels in
 * [TextContent.tone]. [WHISPER] (2026-12-16, hen; mock `send-volume/`, "A") is a chat's way of sending only: it plays my
 * voice softly on their phone and never travels as a message's tone (texts go out as [NORMAL]; the voice carries its
 * level in [ClipContent.whisper], [Whisper]).
 */
object Tone {
    const val NORMAL = 0
    const val QUIET = 1
    const val URGENT = 2
    const val WHISPER = 3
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
    /** Until the next 7:00 on this phone's clock (Whisper only; 2026-12-16, hen: "for the night"). */
    const val UNTIL_SEVEN = 4
}

/** One chat's Send quietly, Whisper or Send urgent now: a [Tone] (never NORMAL: that is no entry), its [ToneLength], and for a timed one (1 or 8 hours, until 7:00) when it ends. */
@Serializable
data class ChatTone(val mode: Int, val length: Int = ToneLength.HOUR, val until: Long = 0)

/**
 * A chat's quiet or urgent sending (2026-12-01, hen: "use recommendations"): local to this phone, per chat, ending by
 * itself. The two are one choice (turning one on turns the other off), each with its durations: Quiet until turned off
 * (its start, first; 2026-12-02, hen), just the next message, 1 hour or 8 hours; Urgent only the next message (its
 * start) or 1 hour (2026-12-02, hen: Fable's menu; a ring through Do Not Disturb never stays on by itself). Whisper
 * (2026-12-16, hen; mock `send-volume/`) is the third of the one choice: until turned off (its start), the next message,
 * 1 hour or until 7:00, and it covers my voice only ([forText]). The screens draw; every rule is here, over the map in
 * [TalkSettings.tones].
 */
object ChatTones {
    const val HOUR_MS = 60 * 60_000L

    /** The durations [mode] offers, in the card's order. */
    fun lengths(mode: Int): List<Int> = when (mode) {
        Tone.URGENT -> listOf(ToneLength.NEXT, ToneLength.HOUR)
        Tone.WHISPER -> listOf(ToneLength.UNTIL_OFF, ToneLength.NEXT, ToneLength.HOUR, ToneLength.UNTIL_SEVEN)
        else -> listOf(ToneLength.UNTIL_OFF, ToneLength.NEXT, ToneLength.HOUR, ToneLength.EIGHT_HOURS)
    }

    /** The length a [mode] starts with: Quiet and Whisper until turned off, Urgent the next message. */
    fun defaultLength(mode: Int): Int = if (mode == Tone.URGENT) ToneLength.NEXT else ToneLength.UNTIL_OFF

    /** How long a timed [length] lasts (1 or 8 hours), ms; null for the next message, until turned off and until 7:00 (a clock time, [timed]). */
    fun timedMs(length: Int): Long? = when (length) {
        ToneLength.HOUR -> HOUR_MS
        ToneLength.EIGHT_HOURS -> 8 * HOUR_MS
        else -> null
    }

    /** Whether [length] ends by itself at a time ([ChatTone.until]): 1 or 8 hours, or until 7:00. */
    fun timed(length: Int): Boolean = timedMs(length) != null || length == ToneLength.UNTIL_SEVEN

    /** [chat]'s tone in [tones] at [now]: [Tone.NORMAL] when none, or its time is over. */
    fun mode(tones: Map<String, ChatTone>, chat: String, now: Long): Int {
        val t = tones[chat] ?: return Tone.NORMAL
        if (timed(t.length) && now >= t.until) return Tone.NORMAL
        return t.mode
    }

    /** [chat]'s entry while it counts (null: none or over). */
    fun active(tones: Map<String, ChatTone>, chat: String, now: Long): ChatTone? =
        tones[chat]?.takeIf { mode(tones, chat, now) != Tone.NORMAL }

    /**
     * Turns [mode] on for [chat] with its default length ([Tone.NORMAL]: off). One mode at a time. [offsetAt]: this
     * phone's time zone, the local clock's lead over UTC at an instant (ms), for until 7:00.
     */
    fun set(tones: Map<String, ChatTone>, chat: String, mode: Int, now: Long, offsetAt: (Long) -> Long = { 0L }): Map<String, ChatTone> {
        if (mode == Tone.NORMAL) return tones - chat
        return tones + (chat to made(mode, defaultLength(mode), now, offsetAt))
    }

    /** Changes the length of what is on for [chat]; nothing is on, or a length its mode doesn't offer: unchanged. */
    fun setLength(tones: Map<String, ChatTone>, chat: String, length: Int, now: Long, offsetAt: (Long) -> Long = { 0L }): Map<String, ChatTone> {
        val on = active(tones, chat, now) ?: return tones
        if (length !in lengths(on.mode)) return tones
        return tones + (chat to made(on.mode, length, now, offsetAt))
    }

    private fun made(mode: Int, length: Int, now: Long, offsetAt: (Long) -> Long) = ChatTone(
        mode, length,
        when {
            length == ToneLength.UNTIL_SEVEN -> nextSeven(now, offsetAt)
            else -> timedMs(length)?.let { now + it } ?: 0
        },
    )

    /** 7:00 on this phone's clock. */
    const val SEVEN_MS = 7 * HOUR_MS
    private const val DAY_MS = 24 * HOUR_MS

    /**
     * The next 7:00 on this phone's clock after [now] (UTC ms), [offsetAt] its time zone's lead over UTC at an instant:
     * today's when it is still before 7:00 here, else tomorrow's (at 23:40 it is 7 h 20 min away; at 6:00, one hour).
     * The offset is read again at the time found, so a clock change in the night still ends it at 7:00 by the clock.
     */
    fun nextSeven(now: Long, offsetAt: (Long) -> Long): Long {
        val local = now + offsetAt(now)
        val dayStart = local.floorDiv(DAY_MS) * DAY_MS
        var target = dayStart + SEVEN_MS
        if (target <= local) target += DAY_MS
        val guess = target - offsetAt(now)
        return target - offsetAt(guess)
    }

    /** A message or push in [chat] went with its tone: "just the next one" is over, ended timed ones are dropped. */
    fun sent(tones: Map<String, ChatTone>, chat: String, now: Long): Map<String, ChatTone> {
        val t = tones[chat] ?: return tones
        return if (t.length == ToneLength.NEXT || mode(tones, chat, now) == Tone.NORMAL) tones - chat else tones
    }

    /** When [chat]'s timed tone (1 or 8 hours, until 7:00) ends (null for the next message and until turned off, or none on). */
    fun endsAt(tones: Map<String, ChatTone>, chat: String, now: Long): Long? =
        active(tones, chat, now)?.takeIf { timed(it.length) }?.until

    /**
     * The tone a text, a face, a picture or a file goes with when the chat's way is [mode] (2026-12-16, hen: Whisper is
     * "only your voice is softer"): Whisper sends them as [Tone.NORMAL], and doesn't use up its "next message".
     */
    fun forText(mode: Int): Int = if (mode == Tone.WHISPER) Tone.NORMAL else mode

    /** A message's time as the chat shows it (2026-12-01, hen): 🌙 or 🔔 by it, on both sides, when it was sent quietly or urgent (the moon since 2026-12-02, Fable's menu). */
    fun stamp(tone: Int, time: String): String = when (tone) {
        Tone.QUIET -> "🌙 $time"
        Tone.URGENT -> "🔔 $time"
        else -> time
    }

    /**
     * A message's time as the chat shows it: [stamp], or 🔉 (a speaker with one wave) by a push or voice message sent
     * as a whisper ([Clip.whisper]; 2026-12-16, hen), on both sides.
     */
    fun stampOf(message: TextMessage, time: String): String =
        if ((message.clip?.whisper ?: 0) > 0) "🔉 $time" else stamp(message.tone, time)

    /** The tone an incoming message or push carries, as a known one: anything unknown is [Tone.NORMAL] (a newer app; Whisper never travels as a tone). */
    fun known(tone: Int): Int = if (tone == Tone.QUIET || tone == Tone.URGENT) tone else Tone.NORMAL
}
