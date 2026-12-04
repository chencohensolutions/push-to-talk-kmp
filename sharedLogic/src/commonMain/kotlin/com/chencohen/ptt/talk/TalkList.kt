package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.CallOutcome
import com.chencohen.ptt.messaging.TextMessage

/**
 * The Talk screen holds every contact and group (2026-12-02, hen: "remove call screen and chat screen. every contact will
 * be in talk screen"). The chosen chat is on the stage at the top; under it everyone else, the latest first
 * (ChatList.rows' order). There are no pinned chats any more (2026-12-04, hen: "remove the 'show in talk screen' from
 * contact settings"): the switch that pinned them is gone, and pins kept from before are no longer read. Both apps.
 */
object TalkList {
    /**
     * The list under the stage ([latestFirst]: ChatList.rows' chats): without [chosen] (it is on the stage), and while
     * searching only the chats whose name ([nameOf]) has [query] in it.
     */
    fun rows(latestFirst: List<String>, chosen: String?, query: String, nameOf: (String) -> String): List<String> =
        latestFirst.filter { it != chosen && matches(nameOf(it), query) }

    /** A name found by a search: [query] (trimmed, any case) in it; an empty query finds every name. */
    fun matches(name: String, query: String): Boolean = query.isBlank() || name.contains(query.trim(), ignoreCase = true)

    /** A chat's last message is a call of theirs I didn't answer: its row's line is said in red (the Calls tab is gone). */
    fun missedCall(last: TextMessage?): Boolean = last != null && !last.outgoing && last.call?.outcome == CallOutcome.MISSED
}
