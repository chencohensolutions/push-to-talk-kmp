package com.chencohen.ptt.messaging

/**
 * Where the unread lines go in a chat's rows (2026-12-07, hen: "when i enter the chat i will see some hint that there
 * was messages or replies i didn't read and tapping on it will scroll to the first message i didn't read ... if there
 * is a gap i already read and more unread message down there will be a hint for next unread messages"; the mock in
 * project files unread-jump/, hen: "implement this").
 *
 * The rows are walked newest first, a message at a time (the rows of one picture message, or of one later part of a
 * thread, are one: their [ChatRow.group]). A message or part that shows something unread as the chat opened is in a
 * run; one that shows only what was read (mine, or theirs read before) ends it; rows that show no message (a day's
 * line, a live draft, a push's quiet line) neither. Each run gets one line, over its oldest message, under that
 * message's day line. A later run of replies comes down where it came ([Replies.Piece]), so unread replies make runs
 * of their own in time, as messages do.
 */
object UnreadLines {
    /** Puts an unread line over each run of [unread] messages in [rows] (newest first), in place. */
    fun insert(rows: MutableList<ChatRow>, unread: Set<String>) {
        if (unread.isEmpty()) return
        // A reply that came later is in its part, where it came; the thread under its message shows it too (whole, in
        // time), but it counts only where it came.
        val inParts = HashSet<String>()
        for (row in rows) if (row is ChatRow.Piece || row is ChatRow.PieceTray) messagesOf(row).mapTo(inParts) { it.id }
        // (row index under which a line goes, the line), newest first.
        val lines = ArrayList<Pair<Int, ChatRow.UnreadLine>>()
        var runOldest = -1
        var runFirst: String? = null
        var count = 0
        var allReplies = true
        fun close() {
            val first = runFirst
            if (runOldest >= 0 && first != null) lines += runOldest to ChatRow.UnreadLine(first, count, allReplies)
            runOldest = -1
            runFirst = null
            count = 0
            allReplies = true
        }
        var i = 0
        while (i < rows.size) {
            val group = rows[i].group
            var end = i
            val shown = ArrayList<TextMessage>()
            while (end < rows.size && rows[end].group == group) {
                messagesOf(rows[end]).filterTo(shown) { it.id !in inParts || rows[end] is ChatRow.Piece || rows[end] is ChatRow.PieceTray }
                end++
            }
            if (shown.isNotEmpty()) {
                val news = shown.filter { it.id in unread }.distinctBy { it.id }
                if (news.isEmpty()) close()
                else {
                    runOldest = end - 1
                    runFirst = news.minByOrNull { it.at }!!.id
                    count += news.size
                    if (news.any { it.replyTo == null }) allReplies = false
                }
            }
            i = end
        }
        close()
        // From the oldest, so each place is still where it was found.
        for ((under, line) in lines.asReversed()) rows.add(under + 1, line)
    }

    /** The messages a row shows (its replies too), for whether it holds something unread. */
    internal fun messagesOf(row: ChatRow): List<TextMessage> = when (row) {
        is ChatRow.Message -> listOf(row.bubble.message) + row.threads.values.flatMap { it.replies }
        is ChatRow.MediaTop -> listOf(row.bubble.message)
        is ChatRow.MediaItem -> listOf(row.bubble.message) + row.card?.let { c -> c.first + (if (row.fold?.open == true) c.rest else emptyList()) }.orEmpty()
        is ChatRow.MediaFolded -> listOf(row.bubble.message)
        is ChatRow.MediaTray -> row.replies
        is ChatRow.MediaBottom -> listOf(row.bubble.message) + row.thread?.replies.orEmpty() +
            row.card?.let { c -> c.first + (if (row.fold?.open == true) c.rest else emptyList()) }.orEmpty()
        is ChatRow.Paired -> listOf(row.earlier.message, row.later.message)
        is ChatRow.Landed -> listOf(row.message)
        is ChatRow.Piece -> row.replies
        is ChatRow.PieceTray -> row.replies
        else -> emptyList()
    }
}
