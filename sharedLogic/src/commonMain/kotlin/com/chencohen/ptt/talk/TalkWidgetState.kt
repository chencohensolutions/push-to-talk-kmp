package com.chencohen.ptt.talk

/**
 * What a home-screen talk widget for one conversation shows (docs/screens/widget.md): a widget can't be held, so a
 * tap starts talking and a second tap sends.
 */
sealed interface TalkWidgetView {
    /** "Tap to talk". */
    data object Idle : TalkWidgetView

    /** This phone talks there: "Talking 0:03 · tap to send", teal; ✕ cancels. */
    data class Talking(val seconds: Long) : TalkWidgetView

    /** Someone else holds the floor there: "Dana is talking", the circle muted. */
    data class Incoming(val user: String) : TalkWidgetView

    /** A press found the floor taken. */
    data class Busy(val user: String) : TalkWidgetView

    companion object {
        /**
         * For [chat] from Talk's state, its live side read from the live view (ChatLive: refactor step 1, so a muted
         * chat's push shows here as it does everywhere else: not at all); [me] this phone's user, whose other phones
         * talking aren't "incoming".
         */
        fun of(chat: String, talk: TalkUiState, me: String, now: Long): TalkWidgetView {
            val own = talk.own?.takeIf { it.chat == chat }
            if (own?.phase == TalkPhase.BUSY) return Busy(own.busyWith.orEmpty())
            val live = com.chencohen.ptt.talk.live.ChatLive.of(chat, talk, com.chencohen.ptt.talk.live.LiveInputs(com.chencohen.ptt.talk.live.LiveMe(me, -1), now))
            live.mine?.let { return Talking(((now - (it.since.takeIf { s -> s > 0 } ?: now)) / 1000).coerceAtLeast(0)) }
            if (own != null) return Idle
            live.talkers.lastOrNull { it.user != me }?.let { return Incoming(it.user) }
            live.playing?.takeIf { it.from != me }?.let { return Incoming(it.from) }
            return Idle
        }
    }
}

/** The chats a widget may be set up for: Quick talk ones first in their order, then the rest by name. */
object TalkWidgetChoices {
    fun order(available: List<Pair<String, String>>, quickTalk: List<String>): List<Pair<String, String>> {
        val byChat = available.toMap()
        val quick = quickTalk.filter { it in byChat }.map { it to byChat.getValue(it) }
        val rest = available.filter { it.first !in quickTalk }.sortedBy { it.second.lowercase() }
        return quick + rest
    }
}

/**
 * The car's talking screen (Android Auto, "Talking to Family · 0:03"): its clock counts from my push's start in the
 * store (the live view's, kept through a run's renewals), as the widget, the floating bar, the chat and iOS do; it
 * counted from when its own screen started. Null while the push isn't live yet (connecting: "0:00").
 */
object CarTalkClock {
    fun since(chat: String, talk: TalkUiState, me: String, now: Long): Long? =
        com.chencohen.ptt.talk.live.ChatLive.of(chat, talk, com.chencohen.ptt.talk.live.LiveInputs(com.chencohen.ptt.talk.live.LiveMe(me, -1), now))
            .mine?.takeIf { it.live && it.since > 0 }?.since
}
