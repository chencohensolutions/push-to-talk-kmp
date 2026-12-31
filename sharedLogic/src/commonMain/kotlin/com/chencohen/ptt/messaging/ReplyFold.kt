package com.chencohen.ptt.messaging

/**
 * The original is always minimized where its thread goes on (2026-12-02, hen 20:25: "i want always that the original
 * will look minimized"; before, only where the latest part landed less than one screen below, by an estimate of
 * heights, so the same thread was folded one day and whole the next, hen 20:15: "i don't understand when"). A thread's
 * latest later part shows its picture big, or its message's words whole; wherever a thread has a later part, the
 * message's own copy of that picture (or, for a reply to the whole message, the whole message; a text message, its
 * words) folds to one slim line that jumps to the part, however far below the part is. A thread with no later part
 * (its replies only under the message) folds nothing. Decided when the rows are worked out ([ChatRows.build]).
 */
object ReplyFold {
    /** The chat's screen as the rows are worked out for it, in dp; not known (tests, a screen not measured yet): nothing folds. */
    data class Viewport(val widthDp: Int, val heightDp: Int) {
        val known: Boolean get() = widthDp > 0 && heightDp > 0
    }

    /**
     * One folded place: picture [item] of message [root] ("" the whole message), standing in for its latest later part
     * [jump] (that row's key). [number]: the picture's place among the message's pictures, 1 and on; [single]: the
     * message has one picture ("Your picture · 02:31 · words"). [words]: its replies' words cut short; [time]: the
     * message's time. [pictures]: all the message's pictures, [items] their ids (a whole fold's small thumbnails).
     * [caption]: the message's words, cut short (a whole fold's "our trip · 3 pictures").
     */
    data class Fold(
        val root: String,
        val item: String,
        val number: Int,
        val single: Boolean,
        val time: String,
        val words: String,
        val pictures: Int,
        val items: List<String>,
        val caption: String,
        val jump: String,
        /** The reader opened it in place (kept per phone, [key]): the picture shows as it was, with a way to collapse it again. */
        val open: Boolean = false,
    ) {
        val whole: Boolean get() = item.isEmpty()

        /** A text message's fold (2026-12-02, hen): its words, compact on one line; its latest part shows them whole. */
        val text: Boolean get() = whole && pictures == 0

        companion object {
            /** The key of a thread's fold in the set of those opened ([ChatRowsInput.opened]). */
            fun key(root: String, item: String): String = "$root|$item"
        }
    }

    /** The replies' words in one line, [max] characters at most, cut with an ellipsis. */
    fun words(replies: List<TextMessage>, max: Int = 40): String {
        val all = replies.map { it.body.replace('\n', ' ').trim() }.filter { it.isNotEmpty() }.joinToString(" · ")
        return if (all.length <= max) all else all.take(max - 1).trimEnd() + "…"
    }

    /** Whether a message without pictures folds as text: words of its own, not a voice clip, a call or a face. */
    fun foldsAsText(m: TextMessage): Boolean = m.media == null && m.clip == null && m.call == null && m.location == null && m.face == 0 && m.body.isNotBlank()

    /** The message's words cut short for a folded line. */
    fun caption(m: TextMessage, max: Int = 28): String {
        val text = (m.media?.caption?.takeIf { it.isNotBlank() } ?: m.body).replace('\n', ' ').trim()
        return if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"
    }

    /**
     * The folds of a chat: [flow] is what the rows are made from, oldest first (a message of the chat's own flow or a
     * later [Replies.Piece]). Every thread whose latest later part is in [flow], with its message, folds. [partKey] gives
     * a part's row key, [time] a message's time; [opened]: those the reader opened in place. [view] not known (tests, a
     * screen not measured yet): nothing folds.
     */
    fun decide(
        flow: List<Pair<Long, Any>>,
        replies: Replies,
        timeline: Replies.Timeline,
        view: Viewport,
        partKey: (Replies.Piece) -> String,
        time: (TextMessage) -> String,
        opened: Set<String>,
    ): Map<Pair<String, String>, Fold> {
        if (!view.known) return emptyMap()
        val out = HashMap<Pair<String, String>, Fold>()
        val shown = HashSet<Any>()
        val messages = HashMap<String, TextMessage>()
        for ((_, entry) in flow) {
            if (entry is Replies.Piece) shown += entry
            if (entry is TextMessage) messages[entry.id] = entry
        }
        for ((rootId, items) in replies.threads) {
            val root = messages[rootId] ?: continue
            if (root.deleted) continue
            val media = root.media
            if (media == null) {
                // A text message (2026-12-02, hen: "when replying on a message, can you make the original message compact and
                // the last segment thread of that message with the full message and not ellipsis?"): its words fold to one
                // compact line, and its latest later part shows them whole. A voice or call message keeps its own head.
                if (!foldsAsText(root)) continue
                val latest = timeline.piecesOf(rootId, "").lastOrNull()?.takeIf { it in shown } ?: continue
                out[rootId to ""] = Fold(
                    root = rootId, item = "", number = 0, single = false, time = time(root), words = words(replies.of(rootId, "")),
                    pictures = 0, items = emptyList(), caption = caption(root), jump = partKey(latest), open = Fold.key(rootId, "") in opened,
                )
                continue
            }
            if (media.quiet) continue
            for (item in items.keys) {
                val latest = timeline.piecesOf(rootId, item).lastOrNull()?.takeIf { it in shown } ?: continue
                if (item.isNotEmpty() && media.items.none { it.id == item && it.kind != MediaKind.FILE }) continue
                val number = if (item.isEmpty()) 0 else media.items.indexOfFirst { it.id == item } + 1
                out[rootId to item] = Fold(
                    root = rootId, item = item, number = number, single = media.items.size == 1, time = time(root), words = words(replies.of(rootId, item)),
                    pictures = media.items.size, items = media.items.map { it.id }, caption = caption(root), jump = partKey(latest), open = Fold.key(rootId, item) in opened,
                )
            }
        }
        return out
    }
}

/**
 * Where the writing box of a reply in place stands (2026-12-02, hen): the thread on message [root]'s [item] ("" the
 * whole message); [joins]: the reply will join the thread's latest run, so the box is in [row] (the row that holds the
 * replies there; null while that row isn't among those shown, then the chat's end); not [joins]: at the chat's end, as
 * the start of the later part the reply will be (its slim head, and per [ReplyFold] the picture or message with it).
 */
data class ReplyBoxPlace(val root: String, val item: String, val joins: Boolean, val row: String?) {
    /** Whether the box is at the chat's end. */
    val atEnd: Boolean get() = !joins || row == null
}

/** What a double tap on a message does (2026-12-02, hen: edit on my own words, sound on a video, everywhere else reply in place). */
enum class DoubleTap { EDIT, SOUND, REPLY }

object DoubleTapRule {
    fun of(m: TextMessage, onVideo: Boolean): DoubleTap = when {
        onVideo || m.clip?.video == true -> DoubleTap.SOUND
        m.outgoing && !m.deleted && m.clip == null && m.call == null && m.media == null && m.location == null && m.body.isNotEmpty() -> DoubleTap.EDIT
        else -> DoubleTap.REPLY
    }
}
