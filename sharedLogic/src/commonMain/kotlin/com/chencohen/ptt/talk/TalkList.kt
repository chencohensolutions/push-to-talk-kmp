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
        rows(latestFirst, chosen, query, emptySet(), nameOf)

    /**
     * The same, without the chats in the archive ([archived], ChatArchive; 2026-12-16, hen): they are behind the
     * "Archive · n" pill at the list's end. A search finds them too.
     */
    fun rows(latestFirst: List<String>, chosen: String?, query: String, archived: Set<String>, nameOf: (String) -> String): List<String> =
        latestFirst.filter { it != chosen && (query.isNotBlank() || it !in archived) && matches(nameOf(it), query) }

    /**
     * The list in pairs, two faces across (2026-12-16, hen picked option A of project files chat-list-archive/, "A but
     * the main face should be bigger than the others"): [rows] two by two, the latest first, reading from the start
     * side; an odd one out alone in the last pair.
     */
    fun pairs(rows: List<String>): List<List<String>> = rows.chunked(2)

    /** A name found by a search: [query] (trimmed, any case) in it; an empty query finds every name. */
    fun matches(name: String, query: String): Boolean = query.isBlank() || name.contains(query.trim(), ignoreCase = true)

    /** A chat's last message is a call of theirs I didn't answer: its row's line is said in red (the Calls tab is gone). */
    fun missedCall(last: TextMessage?): Boolean = last != null && !last.outgoing && last.call?.outcome == CallOutcome.MISSED

    /**
     * A list row's name (2026-12-15, hen picked "B with bigger faces"): the face says who it is, so a contact with a
     * face has none; a group, or a contact still without a face (a letter circle), keeps a small one over its bubble.
     */
    fun nameShown(group: Boolean, hasFace: Boolean): Boolean = group || !hasFace

    /**
     * How a list row's time at its end is said, for a message at [at] ([startOfToday]: this phone's midnight today):
     * the clock today, the weekday within the last six days, else the date.
     */
    fun stamp(at: Long, startOfToday: Long): RowStamp = when {
        at >= startOfToday -> RowStamp.CLOCK
        at >= startOfToday - 6 * DAY -> RowStamp.WEEKDAY
        else -> RowStamp.DATE
    }

    private const val DAY = 24 * 60 * 60 * 1000L
}

/** How a Talk list row's time is said ([TalkList.stamp]). */
enum class RowStamp { CLOCK, WEEKDAY, DATE }

