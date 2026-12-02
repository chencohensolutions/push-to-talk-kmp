package com.chencohen.ptt.messaging

import kotlin.math.ceil

/**
 * Never the same picture twice on one screen (2026-12-02, hen approved "P", mocks `mockups/reply-once/`). A thread's
 * latest later part shows its picture big; when that part lands less than one screen below its message, the message's
 * own copy of the picture (or, for a reply to the whole message, the whole message) folds to one dashed line that jumps
 * to the part. Decided when the rows are worked out ([ChatRows.build]), never while scrolling, from the heights
 * estimated here (picture aspect at the chat's width, text lines, row kinds), not from what was measured.
 */
object ReplyFold {
    /** The chat's screen as the rows are worked out for it, in dp; 0 height: nothing folds (tests, an unknown screen). */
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

    // The estimate's numbers, dp, as the chat draws things now (no more than a guess: a screen of difference is not close).
    const val DAY_LINE = 36f
    const val OTHER_ROW = 56f
    const val TRACE_ROW = 28f
    const val BUBBLE_PAD = 34f
    const val LINE = 22f
    const val CHIP = 36f
    const val TRAY_PAD = 14f
    const val HEAD = 30f
    const val LINK_ROW = 30f
    const val ROW_GAP = 6f

    /** A picture's height at chat width [width] (its kept part and shape: the aspect of what the chat shows, kept between 0.4 and 1.5). */
    fun pictureHeight(item: AttachmentContent, width: Float): Float {
        if (item.kind == MediaKind.FILE) return 64f
        val w = item.shownWidth
        val h = item.shownHeight
        val aspect = if (w > 0 && h > 0) h.toFloat() / w else 0.75f
        return width * aspect.coerceIn(0.4f, 1.5f)
    }

    /** How many lines [text] takes in a bubble at chat width [width]. */
    fun lines(text: String, width: Float): Int {
        if (text.isEmpty()) return 0
        val perLine = ((width * 0.8f - 28f) / 7.5f).toInt().coerceAtLeast(8)
        return text.split('\n').sumOf { ceil(it.length.coerceAtLeast(1).toFloat() / perLine).toInt() }
    }

    /** The height of a tray of [replies] (words only). */
    fun trayHeight(replies: List<TextMessage>, width: Float): Float =
        if (replies.isEmpty()) 0f else TRAY_PAD + replies.sumOf { (CHIP + (lines(it.body, width * 0.8f) - 1).coerceAtLeast(0) * LINE).toDouble() }.toFloat()

    /** What a message takes in the chat, with its trays ([threads]: its replies by item, "" the whole message). */
    fun messageHeight(m: TextMessage, threads: Map<String, List<TextMessage>>, width: Float): Float {
        val media = m.media?.takeIf { !m.deleted }
        if (media == null) {
            val base = when {
                m.clip != null || m.call != null -> OTHER_ROW
                else -> BUBBLE_PAD + lines(m.body, width) * LINE
            }
            return base + ROW_GAP + trayHeight(threads[""].orEmpty(), width)
        }
        var h = BUBBLE_PAD + ROW_GAP
        for (item in media.items) h += pictureHeight(item, width) + trayHeight(threads[item.id].orEmpty(), width)
        h += BUBBLE_PAD + lines(media.caption, width) * LINE + trayHeight(threads[""].orEmpty(), width)
        return h
    }

    /** What a later part takes: its head, its picture across the screen when [wide], its replies, its links. */
    fun partHeight(part: Replies.Piece, root: TextMessage, wide: Boolean, width: Float): Float {
        val picture = if (wide) root.media?.items?.firstOrNull { it.id == part.item }?.let { pictureHeight(it, width) } ?: 0f else 0f
        return HEAD + picture + trayHeight(part.replies, width) + LINK_ROW * 2 + ROW_GAP
    }

    /** The replies' words in one line, [max] characters at most, cut with an ellipsis. */
    fun words(replies: List<TextMessage>, max: Int = 40): String {
        val all = replies.map { it.body.replace('\n', ' ').trim() }.filter { it.isNotEmpty() }.joinToString(" · ")
        return if (all.length <= max) all else all.take(max - 1).trimEnd() + "…"
    }

    /** Whether a message without pictures folds as text: words of its own, not a voice clip, a call or a face. */
    fun foldsAsText(m: TextMessage): Boolean = m.media == null && m.clip == null && m.call == null && m.face == 0 && m.body.isNotBlank()

    /** The message's words cut short for a folded line. */
    fun caption(m: TextMessage, max: Int = 28): String {
        val text = (m.media?.caption?.takeIf { it.isNotBlank() } ?: m.body).replace('\n', ' ').trim()
        return if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"
    }

    /**
     * The folds of a chat: [flow] is what the rows are made from, oldest first (a message of the chat's own flow or a
     * later [Replies.Piece]), each with its [dayOf]. For each thread whose latest part is in [flow], the distance from
     * its picture's place in its message to that part's head is estimated; under one screen it folds. [partKey] gives a
     * part's row key, [time] a message's time.
     */
    fun decide(
        flow: List<Pair<Long, Any>>,
        replies: Replies,
        timeline: Replies.Timeline,
        view: Viewport,
        dayOf: (Long) -> Long,
        partKey: (Replies.Piece) -> String,
        time: (TextMessage) -> String,
        opened: Set<String> = emptySet(),
    ): Map<Pair<String, String>, Fold> {
        if (!view.known) return emptyMap()
        val width = view.widthDp.toFloat()
        val tall = view.heightDp.toFloat()
        val out = HashMap<Pair<String, String>, Fold>()
        // Heights of the flow's entries, and running sums so a distance is two lookups.
        val heights = FloatArray(flow.size)
        val at = HashMap<Any, Int>()
        var prevDay: Long? = null
        flow.forEachIndexed { i, (t, entry) ->
            val day = dayOf(t)
            val line = if (prevDay != null && prevDay != day) DAY_LINE else 0f
            prevDay = day
            heights[i] = line + when (entry) {
                is TextMessage -> messageHeight(entry, replies.threads[entry.id]?.mapValues { (_, l) -> l.filter { it.id in timeline.kept } }.orEmpty(), width)
                is Replies.Piece -> {
                    val root = flow.firstNotNullOfOrNull { (it.second as? TextMessage)?.takeIf { m -> m.id == entry.root } }
                    val wide = entry.item.isNotEmpty() && timeline.piecesOf(entry.root, entry.item).lastOrNull() === entry
                    if (root != null) partHeight(entry, root, wide, width) else HEAD + trayHeight(entry.replies, width)
                }
                else -> OTHER_ROW
            }
            at[if (entry is Replies.Piece) entry else (entry as TextMessage).id] = i
        }
        val sum = FloatArray(flow.size + 1)
        for (i in flow.indices) sum[i + 1] = sum[i] + heights[i]

        for ((rootId, items) in replies.threads) {
            val i = at[rootId] ?: continue
            val root = flow[i].second as? TextMessage ?: continue
            if (root.deleted) continue
            val media = root.media
            if (media == null) {
                // A text message (2026-12-02, hen: "when replying on a message, can you make the original message compact and
                // the last segment thread of that message with the full message and not ellipsis?"), by the pictures' rule: its
                // words fold to one compact line where its latest later part lands close below, and that part shows them whole.
                // A voice or call message keeps its own head.
                if (!foldsAsText(root)) continue
                val latest = timeline.piecesOf(rootId, "").lastOrNull() ?: continue
                val j = at[latest] ?: continue
                val distance = sum[j] - sum[i + 1] + HEAD
                if (distance >= tall) continue
                out[rootId to ""] = Fold(
                    root = rootId, item = "", number = 0, single = false, time = time(root), words = words(replies.of(rootId, "")),
                    pictures = 0, items = emptyList(), caption = caption(root), jump = partKey(latest), open = Fold.key(rootId, "") in opened,
                )
                continue
            }
            if (media.quiet) continue
            for (item in items.keys) {
                val latest = timeline.piecesOf(rootId, item).lastOrNull() ?: continue
                val j = at[latest] ?: continue
                if (item.isNotEmpty() && media.items.none { it.id == item && it.kind != MediaKind.FILE }) continue
                // Under the picture's place: the rest of the message, then everything up to the part's head.
                var below = 0f
                if (item.isNotEmpty()) {
                    val n = media.items.indexOfFirst { it.id == item }
                    for (k in n + 1 until media.items.size) below += pictureHeight(media.items[k], width) + trayHeight(replies.of(rootId, media.items[k].id).filter { it.id in timeline.kept }, width)
                    below += BUBBLE_PAD + lines(media.caption, width) * LINE + trayHeight(replies.of(rootId, "").filter { it.id in timeline.kept }, width)
                }
                val between = sum[j] - sum[i + 1]
                val distance = below + between + HEAD
                if (distance >= tall) continue
                val words = words(replies.of(rootId, item))
                val number = if (item.isEmpty()) 0 else media.items.indexOfFirst { it.id == item } + 1
                out[rootId to item] = Fold(
                    root = rootId, item = item, number = number, single = media.items.size == 1, time = time(root), words = words,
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
        m.outgoing && !m.deleted && m.clip == null && m.call == null && m.media == null && m.body.isNotEmpty() -> DoubleTap.EDIT
        else -> DoubleTap.REPLY
    }
}
