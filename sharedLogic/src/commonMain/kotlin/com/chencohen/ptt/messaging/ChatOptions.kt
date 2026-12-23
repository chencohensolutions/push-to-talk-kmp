package com.chencohen.ptt.messaging

/** The switches of a chat's options card ("This chat only"; 2026-12-01, hen). */
enum class ChatOption { LIVE_TYPING, QUIET, URGENT, WHISPER, SHOW_READ, TELL_MUTED, SHOW_PUSH, FLOATING_OWN, SHARE_HOME, SHARE_DRIVING, PUSH_WORDS, PRIVATE }

/**
 * What one part of the options button shows while it is on (2026-12-02, hen: the state pill, option B). The two
 * "Tell me when" asks (2026-12-17, hen; [TellWhen]) come last: the bell with "when it arrives" or "when read".
 */
enum class OptionChipKind { QUIET, URGENT, SILENCE, WHISPER, TELL_ARRIVES, TELL_READS }

/**
 * One part of the options button's pill: what is on, its length ([ToneLength] for Quiet and Urgent, [SilenceLength]
 * for the silence) and when it ends (ms; null: the next message, or until turned off).
 */
data class OptionChip(val kind: OptionChipKind, val length: Int, val endsAt: Long?)

/**
 * What the options card and its button show for one chat ([ChatOptions.view]): how my messages go to them (the tone
 * and its length), how theirs come to me (the silence), and the switches.
 */
data class ChatOptionsView(
    val liveTyping: Boolean,
    /** [Tone.QUIET], [Tone.WHISPER], [Tone.URGENT] or [Tone.NORMAL]: one at a time. */
    val tone: Int,
    /** [ToneLength] of the tone that is on. */
    val length: Int,
    /** When a timed one (1 or 8 hours) ends, ms; null for the next message and until turned off. */
    val endsAt: Long?,
    val showRead: Boolean,
    /** Show talk button (on by default; off: no Push in this chat, TalkSettings.hidePush). */
    val showPush: Boolean,
    /** Whether this chat's messages open the floating chat ([TalkSettings.quickReplyIn]). */
    val floatingChat: Boolean,
    /** Settings › Talk › Quick reply window, what the first choice, "As in Settings", says. */
    val floatingInSettings: Boolean,
    /** The second choice is picked: the chat's own, the opposite of Settings (2026-12-04, hen). */
    val floatingOwn: Boolean,
    /** The contact lets my urgent through their Do Not Disturb (or hasn't said; a group: yes): else Urgent is greyed. */
    val urgentAllowed: Boolean,
    /** Their voice is muted here now (their pushes saved to listen later). */
    val voiceSilenced: Boolean,
    /** Their messages come without sound now. */
    val messagesSilenced: Boolean,
    /** [SilenceLength] of the silence, the one duration of both tiles. */
    val silenceLength: Int,
    /** Whether they are told when I silence their voice (TalkSettings.tellsMuted). */
    val tellMuted: Boolean,
    /** Share when I'm home and Share when I'm driving with this contact (2026-12-05, hen; Status.kt); a group: never. */
    val shareHome: Boolean,
    val shareDriving: Boolean,
    /** My pushes go to them as words too (2026-12-10, hen: on the sender, on by default; [TalkSettings.pushWordsTo]). */
    val pushWords: Boolean = true,
    /** The button's pill: empty at Normal (the round button), my tone first, then the silence, then the Tell me when asks. */
    val chips: List<OptionChip>,
    /** Whisper's level for this chat, percent of their phone's full loudness (remembered while Whisper is off too; [Whisper]). */
    val whisperLevel: Int = Whisper.DEFAULT_LEVEL,
    /**
     * Until when what I send now arrives without sound on their phones (2026-12-16, hen chose C in project files
     * silent-repeat/; [ChatBeeps.quietUntil]); null when it beeps, or Quiet, Whisper or Urgent is on (their own signs).
     */
    val quietUntil: Long? = null,
    /** "Sound for the next message" is on ([MessagingState.soundNext]), while the chat is busy. */
    val soundNext: Boolean = false,
    /** "Tell me when" › It arrives is on (2026-12-17, hen; [TalkSettings.tellArrives], [TellWhen]). */
    val tellArrives: Boolean = false,
    /** "Tell me when" › Dana reads is on ([TalkSettings.tellReads]). */
    val tellReads: Boolean = false,
    /** What I send now is private (2026-12-22, hen; [PrivateMessages]): beside the tone, whatever it is. */
    val privateOn: Boolean = false,
    /** [ToneLength] of Private while it is on, and when its hour ends (ms). */
    val privateLength: Int = ToneLength.NEXT,
    val privateEndsAt: Long? = null,
) {
    val quiet get() = tone == Tone.QUIET
    val urgent get() = tone == Tone.URGENT
    val whisper get() = tone == Tone.WHISPER
}

/**
 * The options card's rules (2026-12-01, hen: "a smart options button"; 2026-12-02, Fable's menu): how my messages go
 * to them (Normal, Quiet or Urgent, one choice, [ChatTones]), how theirs come to me (the silence, [ChatSilences]),
 * Live typing per chat (falling back to Settings), Show I've read, Show talk button, Floating chat (Settings or its opposite). The button is round at Normal, without a dot, and
 * a pill with what is on and when it ends otherwise ([chips]).
 */
object ChatOptions {
    /** [chat]'s card and button at [now], its voice muted here until [voiceUntil] (Talk's dismissed; 0: not). */
    fun view(talk: TalkSettings, chat: String, now: Long, voiceUntil: Long): ChatOptionsView = view(talk, chat, now, voiceUntil, null, false)

    /**
     * [view], with the chat busy until [busyUntil] ([ChatBeeps.quietUntil]; null: the next message beeps) and "Sound
     * for the next message" [soundNext]: both shown only at Normal, while the chat is busy.
     */
    fun view(talk: TalkSettings, chat: String, now: Long, voiceUntil: Long, busyUntil: Long?, soundNext: Boolean): ChatOptionsView {
        val mode = ChatTones.mode(talk.tones, chat, now)
        val tone = ChatTones.active(talk.tones, chat, now)
        val silence = ChatSilences.of(talk, chat, voiceUntil, now)
        val privately = PrivateMessages.active(talk.privates, chat, now)
        val length = tone?.length ?: ChatTones.defaultLength(Tone.QUIET)
        val endsAt = ChatTones.endsAt(talk.tones, chat, now)
        return ChatOptionsView(
            liveTyping = talk.liveTypingTo(chat), tone = mode, length = length,
            endsAt = endsAt, showRead = talk.showsReadTo(chat), showPush = chat !in talk.hidePush,
            floatingChat = talk.quickReplyIn(chat), floatingInSettings = talk.quickReply,
            // A choice kept from before Settings flipped, now the same as Settings, reads as "As in Settings".
            floatingOwn = talk.quickReplyIn(chat) != talk.quickReply,
            urgentAllowed = ChatSilences.urgentAllowed(talk, chat),
            voiceSilenced = silence.voiceUntil > 0, messagesSilenced = silence.messagesUntil > 0,
            silenceLength = silence.length, tellMuted = talk.tellsMuted(chat),
            shareHome = chat in talk.homeShare, shareDriving = chat in talk.drivingShare,
            pushWords = talk.pushWordsTo(chat),
            chips = chips(mode, length, endsAt, silence, now) + tellChips(chat in talk.tellArrives, chat in talk.tellReads),
            whisperLevel = Whisper.levelOf(talk.whisperLevels, chat),
            quietUntil = busyUntil?.takeIf { mode == Tone.NORMAL && it > now },
            soundNext = soundNext && mode == Tone.NORMAL && busyUntil != null && busyUntil > now,
            tellArrives = chat in talk.tellArrives,
            tellReads = chat in talk.tellReads,
            privateOn = privately != null,
            privateLength = privately?.length ?: ToneLength.NEXT,
            privateEndsAt = privately?.until?.takeIf { it > 0 },
        )
    }

    /**
     * The "Tell me when" asks on the button (2026-12-17, hen: "the options button's pill shows that one is on, the way
     * it already does for Quiet"), after my tone and the silence: It arrives, then Dana reads. They have no end time.
     */
    fun tellChips(arrives: Boolean, reads: Boolean): List<OptionChip> =
        listOfNotNull(
            OptionChip(OptionChipKind.TELL_ARRIVES, 0, null).takeIf { arrives },
            OptionChip(OptionChipKind.TELL_READS, 0, null).takeIf { reads },
        )

    /**
     * The button's pill: my tone (if any) first, then the silence (if any). The silence's time is the later of its
     * tiles', and reads as until turned off when more than a day is left; else its length is guessed from the time left
     * (8 hours, 1 hour or 5 minutes, each showing its end time; a mute from elsewhere keeps its own time).
     */
    fun chips(mode: Int, length: Int, endsAt: Long?, silence: ChatSilence, now: Long): List<OptionChip> {
        val out = mutableListOf<OptionChip>()
        when (mode) {
            Tone.QUIET -> out += OptionChip(OptionChipKind.QUIET, length, endsAt)
            Tone.URGENT -> out += OptionChip(OptionChipKind.URGENT, length, endsAt)
            Tone.WHISPER -> out += OptionChip(OptionChipKind.WHISPER, length, endsAt)
        }
        val until = maxOf(silence.voiceUntil, silence.messagesUntil)
        if (until > now) {
            val left = until - now
            out += when {
                left > ChatSilences.FOREVER_AFTER_MS -> OptionChip(OptionChipKind.SILENCE, SilenceLength.UNTIL_OFF, null)
                left > ChatSilences.ms(SilenceLength.HOUR) -> OptionChip(OptionChipKind.SILENCE, SilenceLength.EIGHT_HOURS, until)
                left > ChatSilences.ms(SilenceLength.FIVE_MIN) -> OptionChip(OptionChipKind.SILENCE, SilenceLength.HOUR, until)
                else -> OptionChip(OptionChipKind.SILENCE, SilenceLength.FIVE_MIN, until)
            }
        }
        return out
    }

    /**
     * [talk] with [option] of [chat] turned [on] or off; Quiet, Whisper and Urgent turn each other off. Tell them: back
     * to what Settings says, the chat's own choice is removed (it follows Settings again). [offsetAt]: this phone's time
     * zone (ChatTones.set), for until 7:00.
     */
    fun set(talk: TalkSettings, chat: String, option: ChatOption, on: Boolean, now: Long, offsetAt: (Long) -> Long = { 0L }): TalkSettings = when (option) {
        ChatOption.LIVE_TYPING -> ChatSwitches.withLiveTyping(talk, chat, on)
        ChatOption.QUIET -> talk.copy(tones = ChatTones.set(talk.tones, chat, if (on) Tone.QUIET else Tone.NORMAL, now, offsetAt))
        ChatOption.URGENT -> talk.copy(tones = ChatTones.set(talk.tones, chat, if (on) Tone.URGENT else Tone.NORMAL, now, offsetAt))
        ChatOption.WHISPER -> talk.copy(tones = ChatTones.set(talk.tones, chat, if (on) Tone.WHISPER else Tone.NORMAL, now, offsetAt))
        ChatOption.PRIVATE -> talk.copy(privates = PrivateMessages.set(talk.privates, chat, on))
        ChatOption.SHOW_READ -> ChatSwitches.withShowRead(talk, chat, on)
        // The same as Settings: the chat follows Settings again (its page then says "As in Settings").
        ChatOption.PUSH_WORDS -> ChatSwitches.withPushWords(talk, chat, on.takeIf { it != talk.pushWords })
        ChatOption.SHOW_PUSH -> talk.copy(hidePush = if (on) talk.hidePush - chat else talk.hidePush + chat)
        // On: the second choice, the opposite of Settings now; off: back to "As in Settings".
        ChatOption.FLOATING_OWN -> talk.copy(quickReplyFor = if (on) talk.quickReplyFor + (chat to !talk.quickReply) else talk.quickReplyFor - chat)
        // The same switches as the contact's page (2026-12-05, hen: "it could be disabled from quick menu in chat").
        ChatOption.SHARE_HOME -> if (Group.idOf(chat) != null) talk else talk.copy(homeShare = if (on) talk.homeShare + chat else talk.homeShare - chat)
        ChatOption.SHARE_DRIVING -> if (Group.idOf(chat) != null) talk else talk.copy(drivingShare = if (on) talk.drivingShare + chat else talk.drivingShare - chat)
        ChatOption.TELL_MUTED -> talk.copy(tellMutedFor = if (on == talk.tellMuted) talk.tellMutedFor - chat else talk.tellMutedFor + (chat to on))
    }

    /** [talk] with the duration of what is on for [chat] changed ([ToneLength]; one its mode doesn't offer: unchanged). */
    fun setLength(talk: TalkSettings, chat: String, length: Int, now: Long, offsetAt: (Long) -> Long = { 0L }): TalkSettings =
        talk.copy(tones = ChatTones.setLength(talk.tones, chat, length, now, offsetAt))

    /** [talk] with [chat]'s Whisper level set (10, 20 or 30 percent; [Whisper.withLevel]), whether Whisper is on or not. */
    fun setWhisperLevel(talk: TalkSettings, chat: String, level: Int): TalkSettings =
        talk.copy(whisperLevels = Whisper.withLevel(talk.whisperLevels, chat, level))

    /**
     * [talk] with [chat]'s messages silence and duration as [silence] says (ChatSilences.change; the voice half is
     * Talk's mute), ended ones dropped.
     */
    fun withSilence(talk: TalkSettings, chat: String, silence: ChatSilence, now: Long): TalkSettings {
        val kept = talk.silencedMessages.filterValues { it > now } - chat
        return talk.copy(
            silencedMessages = if (silence.messagesUntil > now) kept + (chat to silence.messagesUntil) else kept,
            silenceLengths = talk.silenceLengths + (chat to silence.length),
        )
    }
}
