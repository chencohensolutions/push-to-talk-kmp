package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.CallOutcome
import com.chencohen.ptt.messaging.TextMessage

/** The list under the Talk screen's stage: the [pinned] chats, in the order they were pinned, then [everyone] else. */
class TalkListSections(val pinned: List<String>, val everyone: List<String>)

/**
 * The Talk screen holds every contact and group (2026-12-02, hen: "remove call screen and chat screen. every contact will
 * be in talk screen"; mock talk-all-contacts, option B "and still pinned first"). The chosen chat is on the stage at the
 * top; under it the pinned chats (Quick talk on, "show on the Talk screen" on its page), in the order they were pinned,
 * then everyone else, the latest first (ChatList.rows' order). Both apps.
 */
object TalkList {
    /** Every chat in the screen's order ([latestFirst]: ChatList.rows' chats): the pinned ones first, then the rest. */
    fun order(pinned: List<String>, latestFirst: List<String>): List<String> {
        val pins = QuickTalk.pages(pinned, latestFirst.toSet())
        return pins + latestFirst.filter { it !in pins }
    }

    /**
     * The list under the stage: without [chosen] (it is on the stage), and while searching only the chats whose name
     * ([nameOf]) has [query] in it.
     */
    fun sections(pinned: List<String>, latestFirst: List<String>, chosen: String?, query: String, nameOf: (String) -> String): TalkListSections {
        val pins = QuickTalk.pages(pinned, latestFirst.toSet())
        fun keep(chat: String) = chat != chosen && matches(nameOf(chat), query)
        return TalkListSections(pins.filter(::keep), latestFirst.filter { it !in pins && keep(it) })
    }

    /** A name found by a search: [query] (trimmed, any case) in it; an empty query finds every name. */
    fun matches(name: String, query: String): Boolean = query.isBlank() || name.contains(query.trim(), ignoreCase = true)

    /** A chat's last message is a call of theirs I didn't answer: its row's line is said in red (the Calls tab is gone). */
    fun missedCall(last: TextMessage?): Boolean = last != null && !last.outgoing && last.call?.outcome == CallOutcome.MISSED
}
