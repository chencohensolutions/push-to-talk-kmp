package com.chencohen.ptt.messaging

/**
 * "Wrote from here" lines (2026-12-07, hen: "when server back on and messages delivered to clients, i want some kind of
 * indication that a message was sent before receiving and reading the previous messages ... for specific user that
 * went offline also"; the mock in project files crossed-messages/, hen chose B).
 *
 * Every message carries the newest message its writer's phone had in the chat as they sent it ([TextMessage.seen]).
 * Here, the messages of others between that one and it are those its writer hadn't seen. When there are such, and one
 * of them is at least [CROSSED_MS] older than the message (two people writing at the same moment cross by seconds all
 * the time), a line goes over the oldest of them with the writer's dashed face: "Avi wrote from here". It doesn't
 * matter why the message was late, the server or the writer's phone offline. A writer whose several messages start
 * from the same place has one face there; writers from the same place share one line.
 */
object WroteFrom {
    /** How much older than a message one it missed must be for a line (less is two people writing at once). */
    const val CROSSED_MS = 60_000L

    /** What a phone that has [chat] (oldest first) has of it as it sends message [id]: its newest other message. */
    fun seenIn(chat: List<TextMessage>, id: String): Seen? =
        chat.lastOrNull { it.id != id && it.call == null }?.let { Seen(it.id, it.at) }

    /** Who wrote [message]: "" this user, else its author in a group, else the other user of a one-to-one chat. */
    fun writerOf(message: TextMessage): String = if (message.outgoing) "" else message.author ?: message.user

    /**
     * The messages of [chat] (oldest first) that the writer of [chat]'s message at [at] hadn't seen as they wrote it,
     * oldest first; empty when they had everything above it, or what they missed is only seconds older.
     */
    fun missed(chat: List<TextMessage>, at: Int): List<TextMessage> {
        val message = chat[at]
        val seen = message.seen ?: return emptyList()
        if (message.call != null || message.deleted) return emptyList()
        val writer = writerOf(message)
        // After the message they had; one this phone doesn't have (history not here): what is newer than its time.
        val from = chat.indexOfFirst { it.id == seen.id }
        // The message they had may sort after this one (the phones' clocks differ, or this one's time is when it was
        // sent from an offline queue): then they had everything above it. subList(from + 1, at) threw there and
        // crashed the app at every start while that chat was in the list (Sharon, 2026-12-15).
        if (from >= at) return emptyList()
        val between = if (from >= 0) chat.subList(from + 1, at) else chat.subList(0, at).filter { it.at > seen.at }
        val missed = between.filter { it.call == null && !it.deleted && writerOf(it) != writer }
        return if (missed.any { message.at - it.at >= CROSSED_MS }) missed else emptyList()
    }

    /** Puts a "wrote from here" line ([ChatRow.WroteFrom]) over the oldest message each writer missed, in [rows] (newest first), in place. */
    fun insert(rows: MutableList<ChatRow>, chat: List<TextMessage>) {
        // The messages missed, by who missed them (writers in the order of their messages).
        val missedBy = LinkedHashMap<String, MutableSet<String>>()
        for (i in chat.indices) {
            if (chat[i].seen == null) continue
            val missed = missed(chat, i)
            if (missed.isEmpty()) continue
            val writer = writerOf(chat[i])
            // Each message of a writer starts from where they were then; the oldest place holds their face.
            missedBy.getOrPut("$writer\u0000${missed.first().id}") { HashSet() }.addAll(missed.map { it.id })
        }
        if (missedBy.isEmpty()) return
        val inParts = HashSet<String>()
        for (row in rows) if (row is ChatRow.Piece || row is ChatRow.PieceTray) UnreadLines.messagesOf(row).mapTo(inParts) { it.id }
        // Each (writer, place)'s oldest group of rows holding something it missed: the row index under which its line goes.
        val under = HashMap<String, Int>()
        var i = 0
        while (i < rows.size) {
            val group = rows[i].group
            var end = i
            val shown = HashSet<String>()
            while (end < rows.size && rows[end].group == group) {
                UnreadLines.messagesOf(rows[end]).filter { it.id !in inParts || rows[end] is ChatRow.Piece || rows[end] is ChatRow.PieceTray }.mapTo(shown) { it.id }
                end++
            }
            if (shown.isNotEmpty()) for ((key, ids) in missedBy) if (ids.any { it in shown }) under[key] = end - 1
            i = end
        }
        // Writers whose lines fall at one place share it, in the order of their messages.
        val lines = LinkedHashMap<Int, MutableList<String>>()
        for (key in missedBy.keys) {
            val at = under[key] ?: continue
            val writer = key.substringBefore('\u0000')
            val writers = lines.getOrPut(at) { ArrayList() }
            if (writer !in writers) writers += writer
        }
        // From the oldest, so each place is still where it was found. Right over its message: an unread line there
        // stays over both.
        for ((at, writers) in lines.entries.sortedByDescending { it.key }) rows.add(at + 1, ChatRow.WroteFrom(rows[at].group, writers))
    }
}
