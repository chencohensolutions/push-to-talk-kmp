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
     * faces, reactions or thread under [above], no day or other line (a row of its own). Their live draft and the
     * message it became (its row while the chat stays open) go on runs too (2026-12-19, hen: "it should be without
     * label and clustered as the same sender").
     */
    fun joins(below: ChatRow, above: ChatRow): Boolean {
        val b = writer(below) ?: return false
        val a = writer(above) ?: return false
        return a == b && closed(above) && (below !is ChatRow.Message || below.fold == null)
    }

    /** Who wrote [row]'s bubble ("" mine, else the writer, "?" one to one's other), or null: not a bubble that runs. */
    private fun writer(row: ChatRow): String? = when (row) {
        is ChatRow.Message -> row.bubble.message.takeIf { bubbled(it) }?.let { if (it.outgoing) "" else it.author ?: "?" }
        is ChatRow.Landed -> row.message.takeIf { bubbled(it) }?.let { if (it.outgoing) "" else it.author ?: "?" }
        // My own draft at the chat's end goes on my run, as the message it will be.
        is ChatRow.LiveDraft -> if (row.own) "" else if (row.mine || row.box) null else row.who ?: "?"
        else -> null
    }

    /** Nothing under [row] that would stand between it and the next bubble. */
    private fun closed(row: ChatRow): Boolean = when (row) {
        is ChatRow.Message -> row.bubble.message.reactions.isEmpty() && row.marks.isEmpty() && row.threads.isEmpty() &&
            row.keptReply == null && row.keptMarks.isEmpty() && row.live.isEmpty() && row.fold == null
        is ChatRow.Landed -> row.message.reactions.isEmpty() && !row.marked
        else -> true
    }

    private fun bubbled(m: TextMessage): Boolean = m.media == null && (m.face <= 0 || m.deleted || m.clip != null || m.call != null)

    /**
     * Marks the runs in [rows] (newest first, as [ChatRows] has them): each message row's [ChatRow.Bubble.joinsAbove]
     * and [ChatRow.Bubble.joinsBelow]; in a [group] one of theirs shows its writer's face ([ChatRow.Bubble.showAuthor])
     * only when it starts a run. A live draft or a landed message the same, in its own fields.
     */
    fun join(rows: MutableList<ChatRow>, group: Boolean) {
        val lastMessage = rows.indexOfLast { it is ChatRow.Message || it is ChatRow.MediaPart || it is ChatRow.Landed }
        for (i in rows.indices) {
            val row = rows[i]
            if (row !is ChatRow.Message && row !is ChatRow.Landed && row !is ChatRow.LiveDraft) continue
            val above = rows.getOrNull(i + 1)?.let { joins(row, it) } == true
            val below = rows.getOrNull(i - 1)?.let { joins(it, row) } == true
            when (row) {
                is ChatRow.Message -> {
                    // Named where the writer changes ([ChatRows]' own), and where something else breaks their run; the first
                    // message shown (more above, not loaded yet) isn't named for being first.
                    val named = group && !row.bubble.message.outgoing && (row.bubble.showAuthor || (!above && i < lastMessage))
                    if (above || below || named != row.bubble.showAuthor) {
                        rows[i] = row.copy(bubble = row.bubble.copy(joinsAbove = above, joinsBelow = below, showAuthor = named))
                    }
                }
                // (The same row kept when nothing changed: the screen draws it again only for a change.)
                is ChatRow.Landed -> {
                    val face = group && !row.message.outgoing && !above
                    if (above != row.joinsAbove || below != row.joinsBelow || face != row.face) rows[i] = row.copy(joinsAbove = above, joinsBelow = below, face = face)
                }
                is ChatRow.LiveDraft -> {
                    val face = group && row.who != null && !above
                    if (above != row.joinsAbove || below != row.joinsBelow || face != row.face) rows[i] = row.copy(joinsAbove = above, joinsBelow = below, face = face)
                }
                else -> {}
            }
        }
    }
}
