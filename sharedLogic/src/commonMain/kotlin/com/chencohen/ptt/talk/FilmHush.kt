package com.chencohen.ptt.talk

/**
 * Whether a push sounds while I film (2026-12-22, hen chose "Silent, tap to hear"): the phone's speaker is right beside
 * its microphone, so their voice would be in both films. Their pictures show as ever, their sound is off, and a tap on
 * them turns it on; with earphones nothing reaches the microphone, so it plays as always. The chat a film goes to live is
 * [aloud] unless I turned that off (hen, 2026-12-28: "all the users should hear it on speakers, also the streamer").
 */
class FilmHush {
    /** A film is being made now. */
    var filming = false

    /** The sound goes to earphones (or anything else that isn't the phone's own speaker). */
    var earphones = false

    /** The chat whose pushes play on the speaker though I film; null: none. */
    var aloud: String? = null

    /** The chats whose sound I turned on, and when a push of theirs last ended (0: one still goes on). */
    private val heard = mutableMapOf<String, Long>()

    /** Pushes are silent now, but for the chats in [chats]. */
    val on: Boolean get() = filming && !earphones

    val chats: Set<String> get() = heard.keys + setOfNotNull(aloud)

    /** [chat]'s pushes are silent now. */
    fun silent(chat: String): Boolean = on && chat != aloud && chat !in heard

    /** I tapped [chat]'s push: its sound is on, or off again. */
    fun hear(chat: String, on: Boolean) {
        if (on) heard[chat] = 0L else heard.remove(chat)
    }

    /** A push of [chat] begins: its sound stays on only if their last one was a moment ago (a renewal, an answer). */
    fun begins(chat: String, now: Long) {
        val ended = heard[chat] ?: return
        if (ended != 0L && now - ended > KEEP_MS) heard.remove(chat) else heard[chat] = 0L
    }

    fun ends(chat: String, now: Long) {
        if (chat in heard) heard[chat] = now
    }

    /** The film ended: the next one begins with everyone silent. */
    fun film(on: Boolean) {
        filming = on
        if (!on) heard.clear()
    }

    companion object {
        const val KEEP_MS = 10_000L
    }
}
