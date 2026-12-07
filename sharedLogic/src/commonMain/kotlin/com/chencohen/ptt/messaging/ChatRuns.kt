package com.chencohen.ptt.messaging

/**
 * Runs of one writer's bubbles (2026-12-07, hen picked "face by the first message", the project's group-bubbles/
 * mocks): messages one person sends one after another sit close together, their corners on the writer's side squared
 * where they meet. In a group the writer's face shows once, beside the run's first bubble (in place of the name); one
 * to one the same runs, with no face ("it will also look the same in one on one chat but without the face").
 */
object ChatRuns {
    /**
     * Whether [below] goes on the run of [above], the row right over it: both text, voice or call bubbles (a picture
     * message or a sent face has no bubble), by the same writer (mine with mine), with nothing between them: no read
     * faces, reactions or thread under [above], no day or other line (a row of its own).
     */
    fun joins(below: ChatRow, above: ChatRow): Boolean {
        if (below !is ChatRow.Message || above !is ChatRow.Message) return false
        val m = below.bubble.message
        val p = above.bubble.message
        if (m.outgoing != p.outgoing || (!m.outgoing && m.author != p.author)) return false
        if (!bubbled(m) || !bubbled(p) || p.reactions.isNotEmpty()) return false
        return above.marks.isEmpty() && above.threads.isEmpty() && above.keptReply == null && above.keptMarks.isEmpty() &&
            above.live.isEmpty() && below.fold == null && above.fold == null
    }

    private fun bubbled(m: TextMessage): Boolean = m.media == null && (m.face <= 0 || m.deleted || m.clip != null || m.call != null)

    /**
     * Marks the runs in [rows] (newest first, as [ChatRows] has them): each message row's [ChatRow.Bubble.joinsAbove]
     * and [ChatRow.Bubble.joinsBelow]; in a [group] one of theirs shows its writer's face ([ChatRow.Bubble.showAuthor])
     * only when it starts a run.
     */
    fun join(rows: MutableList<ChatRow>, group: Boolean) {
        val lastMessage = rows.indexOfLast { it is ChatRow.Message || it is ChatRow.MediaPart }
        for (i in rows.indices) {
            val row = rows[i] as? ChatRow.Message ?: continue
            val above = rows.getOrNull(i + 1)?.let { joins(row, it) } == true
            val below = rows.getOrNull(i - 1)?.let { joins(it, row) } == true
            // Named where the writer changes ([ChatRows]' own), and where something else breaks their run; the first
            // message shown (more above, not loaded yet) isn't named for being first.
            val named = group && !row.bubble.message.outgoing && (row.bubble.showAuthor || (!above && i < lastMessage))
            if (above || below || named != row.bubble.showAuthor) {
                rows[i] = row.copy(bubble = row.bubble.copy(joinsAbove = above, joinsBelow = below, showAuthor = named))
            }
        }
    }
}
