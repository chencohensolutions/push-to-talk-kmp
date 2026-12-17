package com.chencohen.ptt.talk.live

/**
 * The Talk tab's chosen row (refactor step 8, second sweep: Android's QuickTalkHome decided it in the screen; iOS's
 * Talk tab is next). One chat is chosen: the one someone just started talking to me in, unless my push runs anywhere
 * (then the chosen row stays); else the one asked for (tapped, or the tab opened on); else the first.
 */
object TalkTabChoice {
    /** My push runs in some chat (held, asking, waiting, or between hands-free renewals): the chosen row stays. */
    fun busy(view: LiveView): Boolean = view.chats.values.any { it.mine != null }

    /** The chats someone else talks to me in now (not my other phone, not a muted chat's: [ChatLive.talkers]). */
    fun talkingTo(view: LiveView, me: String): Set<String> =
        view.live.keys.filter { c -> view.chat(c).talkers.any { it.user != me } }.toSet()

    /** Of [talkingTo] now, the chat that wasn't in [before]: someone just started there; null when none did. */
    fun started(talkingTo: Set<String>, before: Set<String>): String? = talkingTo.firstOrNull { it !in before }

    /** The chosen row among [chats] (the tab's, in order); null for an empty tab. */
    fun chosen(chats: List<String>, busy: Boolean, started: String?, asked: String?): String? = chosen(chats, busy, started, asked, emptySet())

    /**
     * The same with the Talk screen's archive ([archived], ChatArchive; 2026-12-16, hen): who just started talking is
     * put on the stage even from the archive, and so is the one asked for (opened from the archive's page); only the
     * latest, when nothing else says, is the latest not in the archive.
     */
    fun chosen(chats: List<String>, busy: Boolean, started: String?, asked: String?, archived: Set<String>): String? = when {
        chats.isEmpty() -> null
        !busy && started != null && started in chats -> started
        asked != null && asked in chats -> asked
        else -> chats.firstOrNull { it !in archived } ?: chats.first()
    }

    /** A row's tap: it is asked for, unless my push runs (the chosen row stays); null: no change. */
    fun tap(chat: String, busy: Boolean): String? = if (busy) null else chat

    /**
     * A row's face's ring: 2 while that chat is on screen somewhere ([viewing]); 1 while this phone is in its talk room
     * ([room]) with someone there ([present]: anyone, in a group; the contact, one to one); else 0.
     */
    fun ring(chat: String, group: Boolean, viewing: Boolean, room: String?, present: Set<String>): Int = when {
        viewing -> 2
        room == chat && (if (group) present.isNotEmpty() else chat in present) -> 1
        else -> 0
    }
}
