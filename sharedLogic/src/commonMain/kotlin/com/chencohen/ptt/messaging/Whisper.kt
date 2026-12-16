package com.chencohen.ptt.messaging

import com.chencohen.ptt.talk.HeardStatus

/**
 * Whisper (2026-12-16, hen: "choose how softly my push plays on the other phone before sending, late at night"; the
 * approved mock `send-volume/`, "A"): a third way to send in a chat's options drawer, between Normal and Quiet. My voice
 * (pushes, live and their clips, and voice messages) plays on their phone at most at [level] percent of its full
 * loudness, never louder than their phone already is; texts, faces, pictures and files go out as Normal
 * ([ChatTones.forText]). It needs no permission from them, since it can only make me quieter.
 *
 * The level travels end to end in the voice's clip start ([ClipContent.whisper]); their app turns my voice down inside
 * itself ([gain]) and never touches their phone's volume. They tell back the volume it played at, after the gain, and
 * that it was a whisper ([TalkHeardContent.whisper]): "✓ Heard as a whisper at 20%" ([heardLine]). An older app ignores
 * the field and plays it normally, and its report reads "✓ Heard at 40%" as before.
 */
object Whisper {
    /** The three levels the drawer offers, percent of their phone's full loudness. */
    val LEVELS = listOf(10, 20, 30)

    /** The level a chat starts with. */
    const val DEFAULT_LEVEL = 20

    /** [chat]'s chosen level (remembered per chat, [TalkSettings.whisperLevels]); [DEFAULT_LEVEL] when none. */
    fun levelOf(levels: Map<String, Int>, chat: String): Int = levels[chat]?.takeIf { it in LEVELS } ?: DEFAULT_LEVEL

    /** [levels] with [chat]'s level set to [level]; one the drawer doesn't offer: unchanged; the default: no entry. */
    fun withLevel(levels: Map<String, Int>, chat: String, level: Int): Map<String, Int> = when {
        level !in LEVELS -> levels
        level == DEFAULT_LEVEL -> levels - chat
        else -> levels + (chat to level)
    }

    /** The level my push or voice message in [chat] goes with at [now]: the chat's level while Whisper is on, else 0. */
    fun levelNow(talk: TalkSettings, chat: String, now: Long): Int =
        if (ChatTones.mode(talk.tones, chat, now) == Tone.WHISPER) levelOf(talk.whisperLevels, chat) else 0

    /** A level that came in a clip start, as a known one: 1 to 99 percent; anything else is no whisper (0). */
    fun known(level: Int): Int = if (level in 1..99) level else 0

    /**
     * What I will be heard at on their phone, percent: the lower of their volume ([theirPercent], the header's, when
     * known) and my [level]; my level alone when theirs isn't known. The header reads it in teal while Whisper is on, and
     * the drawer's line says it.
     */
    fun heardAt(level: Int, theirPercent: Int?): Int =
        if (theirPercent == null || theirPercent <= 0) level else minOf(level, theirPercent)

    /**
     * The gain their app puts on my voice (0 to 1): [level] of the phone's full loudness, never louder than it plays
     * now. [share] is the share of its most the volume talk plays on is at now (TalkVolume.playingShare); not known, it
     * is taken as full, so my voice is never louder than [level] of whatever it is.
     */
    fun gain(level: Int, share: Double?): Double {
        val l = level.coerceIn(0, 100) / 100.0
        val s = share?.takeIf { !it.isNaN() && it > 0.0 }?.coerceAtMost(1.0) ?: 1.0
        return minOf(1.0, l / s)
    }

    /**
     * The volume a whisper played at there, told back to the talker (TalkHeardContent.volume): [share] after the gain,
     * the lower of the two, as 1 to 100; 0 when the volume talk plays on isn't known.
     */
    fun heardPercent(level: Int, share: Double?): Int {
        val s = share?.takeIf { !it.isNaN() } ?: return 0
        return TalkHeardContent.percent(s.coerceIn(0.0, 1.0) * gain(level, s))
    }

    /** What the drawer's teal line says under the levels: their volume known (and lower or not), or "up to". */
    enum class Line { KNOWN, UP_TO }

    /** The drawer's line: [Line.KNOWN] with their volume ("Sharon's phone is at 40% now. She will hear you at 20%."), else up to. */
    fun line(theirPercent: Int?): Line = if (theirPercent != null && theirPercent > 0) Line.KNOWN else Line.UP_TO
}

/** The words under my push for one listener ([heardLine]). */
enum class HeardLine {
    /** Only what the status says (HearParts.heardLabel), nothing for a plain push heard. */
    STATUS,
    /** "✓ Heard at 40%". */
    AT,
    /** "URGENT ✓ Heard at 100%". */
    URGENT_AT,
    /** The status's words with " · 40%". */
    STATUS_AT,
    /** "✓ Heard as a whisper at 20%" (2026-12-16, hen). */
    WHISPER_AT,
    /** "✓ Heard as a whisper": played softly, the volume there not known. */
    WHISPER,
}

/**
 * Which words go under my push for a listener who told [status], the volume [at] (1 to 100, null not told) and
 * whether they played it as a whisper ([whisper]: their app knows Whisper; an older one says nothing of it and its
 * label is the plain one).
 */
fun heardLine(status: Int, urgent: Boolean, at: Int?, whisper: Boolean): HeardLine = when {
    whisper && status == HeardStatus.HEARING -> if (at != null) HeardLine.WHISPER_AT else HeardLine.WHISPER
    at == null -> HeardLine.STATUS
    status == HeardStatus.HEARING -> if (urgent) HeardLine.URGENT_AT else HeardLine.AT
    else -> HeardLine.STATUS_AT
}
