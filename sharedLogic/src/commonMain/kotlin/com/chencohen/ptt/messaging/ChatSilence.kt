package com.chencohen.ptt.messaging

import com.chencohen.ptt.talk.CanHearRules

/** How long a chat's silence lasts (the options card's "When <name> sends to me", 2026-12-02, hen: Fable's menu). */
object SilenceLength {
    /** Five minutes, as Dismiss · 5 min. */
    const val FIVE_MIN = 0
    /** One hour. */
    const val HOUR = 1
    /** Until the user turns it off (where it starts, 2026-12-02, hen): a mute of a year ([ChatSilences.UNTIL_OFF_MS]). */
    const val UNTIL_OFF = 2
    /** Eight hours (2026-12-02, hen). A new value: the others keep theirs. */
    const val EIGHT_HOURS = 3
}

/**
 * One chat's silence now, as the card's half "When <name> sends to me" sees it: until when (ms; 0: off) their voice is
 * muted here (Talk.dismiss) and their messages come without sound ([TalkSettings.silencedMessages]), and the one
 * duration both share.
 */
data class ChatSilence(val voiceUntil: Long, val messagesUntil: Long, val length: Int)

/**
 * A chat's silence (2026-12-02, hen: Fable's menu). Two tiles, either or both on: Voice (their pushes are saved to
 * listen later: the chat's voice mute, [com.chencohen.ptt.talk.Talk.dismiss]) and Messages (their notifications come
 * without sound), with one duration for both: until turned off (its start, first), 5 minutes, 1 hour, 8 hours. Turning a tile on, or changing the
 * duration, starts the time again for every tile that is on; a tile turned off leaves the other's time as it was. An
 * urgent push or text from them is still heard. The screens draw; every rule is here.
 */
object ChatSilences {
    /** "Until I turn it off": a year, which no talker's word outlasts (MuteLength.heard keeps theirs to an hour). */
    const val UNTIL_OFF_MS = 365L * 24 * 60 * 60_000L

    /** More left than this reads as "until turned off" (∞) on the options button. */
    const val FOREVER_AFTER_MS = 24 * 60 * 60_000L

    /** The durations, in the card's order. */
    val lengths = listOf(SilenceLength.UNTIL_OFF, SilenceLength.FIVE_MIN, SilenceLength.HOUR, SilenceLength.EIGHT_HOURS)

    /** The duration a chat's silence starts with until one is chosen. */
    const val DEFAULT_LENGTH = SilenceLength.UNTIL_OFF

    fun ms(length: Int): Long = when (length) {
        SilenceLength.HOUR -> ChatTones.HOUR_MS
        SilenceLength.EIGHT_HOURS -> 8 * ChatTones.HOUR_MS
        SilenceLength.UNTIL_OFF -> UNTIL_OFF_MS
        else -> CanHearRules.DISMISS_MS
    }

    /** [chat]'s chosen duration (until turned off, until one is chosen). */
    fun lengthOf(talk: TalkSettings, chat: String): Int = talk.silenceLengths[chat]?.takeIf { it in lengths } ?: DEFAULT_LENGTH

    /** [chat]'s messages come without sound now. */
    fun messagesSilenced(talk: TalkSettings, chat: String, now: Long): Boolean = (talk.silencedMessages[chat] ?: 0L) > now

    /** [chat]'s silence now, its voice mute until [voiceUntil] (Talk's; 0: none). */
    fun of(talk: TalkSettings, chat: String, voiceUntil: Long, now: Long): ChatSilence = ChatSilence(
        voiceUntil = voiceUntil.takeIf { it > now } ?: 0L,
        messagesUntil = talk.silencedMessages[chat]?.takeIf { it > now } ?: 0L,
        length = lengthOf(talk, chat),
    )

    /**
     * The silence asked for in the card: [voice] and [messages] on or off with [length], from [current] at [now].
     * A tile turned on or a new duration: every tile that is on runs from now; only a tile turned off: the other keeps
     * its time; both off: nothing is silenced (the duration stays chosen).
     */
    fun change(current: ChatSilence, voice: Boolean, messages: Boolean, length: Int, now: Long): ChatSilence {
        val len = length.takeIf { it in lengths } ?: current.length
        if (!voice && !messages) return ChatSilence(0L, 0L, len)
        val wasVoice = current.voiceUntil > now
        val wasMessages = current.messagesUntil > now
        val restart = len != current.length || (voice && !wasVoice) || (messages && !wasMessages)
        val until = now + ms(len)
        return ChatSilence(
            voiceUntil = if (!voice) 0L else if (restart) until else current.voiceUntil,
            messagesUntil = if (!messages) 0L else if (restart) until else current.messagesUntil,
            length = len,
        )
    }

    /**
     * How a text's notification sounds ([Tone]), from the [tone] it was sent with in [chat] ([from] its writer): an
     * urgent one only where this user lets [chat] or [from] through Do Not Disturb (else ordinary), and never quieted
     * by the silence; anything else quiet while [chat]'s messages are silenced, or while its voice is ([voiceUntil],
     * Talk's mute: Silence beside Push, Dismiss · 5 min, Mute 1 h, the Voice tile). 2026-12-10, hen: "when hadar set
     * me on silent for 5 minutes she still see my messages as notifications, i want that to be silent notification
     * also": a silenced talker's texts are silent too, still listed in the shade.
     */
    fun noticeTone(talk: TalkSettings, chat: String, from: String, tone: Int, voiceUntil: Long, now: Long): Int {
        if (tone == Tone.URGENT) return if (chat in talk.urgentThroughDnd || from in talk.urgentThroughDnd) Tone.URGENT else Tone.NORMAL
        if (messagesSilenced(talk, chat, now) || voiceUntil > now) return Tone.QUIET
        return ChatTones.known(tone)
    }

    /**
     * Whether [chat]'s contact lets my urgent pushes through their Do Not Disturb (AboutContent.urgentOk): false only
     * when their phone said no; a group, or a contact whose app hasn't said (an older one), counts as yes.
     */
    fun urgentAllowed(talk: TalkSettings, chat: String): Boolean = Group.idOf(chat) != null || talk.urgentFrom[chat] != false
}
