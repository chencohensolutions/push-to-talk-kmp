package com.chencohen.ptt.messaging

/** The switches of a chat's options card ("This chat only"; 2026-12-01, hen). */
enum class ChatOption { LIVE_TYPING, QUIET, URGENT, SHOW_READ, QUICK }

/**
 * What the options card and its button show for one chat ([ChatOptions.view]): the switches, the duration line shared
 * by Quiet and Urgent, and how the button looks.
 */
data class ChatOptionsView(
    val liveTyping: Boolean,
    /** [Tone.QUIET], [Tone.URGENT] or [Tone.NORMAL]: never both. */
    val tone: Int,
    /** [ToneLength] of the tone that is on. */
    val length: Int,
    /** When an hour ends, ms; null for the next message and until turned off. */
    val endsAt: Long?,
    val showRead: Boolean,
    val quick: Boolean,
    val look: ChatTones.Look,
) {
    val quiet get() = tone == Tone.QUIET
    val urgent get() = tone == Tone.URGENT
}

/**
 * The options card's rules (2026-12-01, hen: "a smart options button"): Live typing per chat (falling back to
 * Settings), Send quietly, Send urgent (one choice, [ChatTones]), Show I've read, Quick chat. The button shows a dot
 * while another switch isn't what a new chat has.
 */
object ChatOptions {
    fun view(talk: TalkSettings, chat: String, now: Long): ChatOptionsView {
        val mode = ChatTones.mode(talk.tones, chat, now)
        val tone = ChatTones.active(talk.tones, chat, now)
        val liveTyping = talk.liveTypingTo(chat)
        val showRead = chat !in talk.hideRead
        val quick = chat in talk.quickTalk
        // Different from a chat nobody changed: Live typing unlike Settings', read receipts hidden.
        // Quick talk doesn't count (2026-12-01, hen: "this blue dot is always on": her chats are on the Talk tab on purpose).
        val differs = (talk.liveTypingFor[chat]?.let { it != talk.liveTyping } ?: false) || !showRead
        return ChatOptionsView(
            liveTyping = liveTyping, tone = mode, length = tone?.length ?: ChatTones.defaultLength(Tone.QUIET),
            endsAt = ChatTones.endsAt(talk.tones, chat, now), showRead = showRead, quick = quick,
            look = ChatTones.look(mode, differs),
        )
    }

    /** [talk] with [option] of [chat] turned [on] or off; Quiet and Urgent turn each other off. */
    fun set(talk: TalkSettings, chat: String, option: ChatOption, on: Boolean, now: Long): TalkSettings = when (option) {
        ChatOption.LIVE_TYPING -> ChatSwitches.withLiveTyping(talk, chat, on)
        ChatOption.QUIET -> talk.copy(tones = ChatTones.set(talk.tones, chat, if (on) Tone.QUIET else Tone.NORMAL, now))
        ChatOption.URGENT -> talk.copy(tones = ChatTones.set(talk.tones, chat, if (on) Tone.URGENT else Tone.NORMAL, now))
        ChatOption.SHOW_READ -> talk.copy(hideRead = if (on) talk.hideRead - chat else talk.hideRead + chat)
        ChatOption.QUICK -> talk.copy(quickTalk = com.chencohen.ptt.talk.QuickTalk.set(talk.quickTalk, chat, on))
    }

    /** [talk] with the duration of what is on for [chat] changed ([ToneLength]). */
    fun setLength(talk: TalkSettings, chat: String, length: Int, now: Long): TalkSettings =
        talk.copy(tones = ChatTones.setLength(talk.tones, chat, length, now))
}
