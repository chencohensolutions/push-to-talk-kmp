package com.chencohen.ptt.messaging

/** What the rows say that only the phone knows: where its days start, and how it writes a day and a time. */
interface ChatWords {
    /** The start of [at]'s day in the phone's time zone (ms since 1970). */
    fun dayOf(at: Long): Long

    /** A day's divider, for the day starting at [day]: "Today", "Yesterday", "Sunday", "3 November". */
    fun dayLabel(day: Long): String

    /** A message's time as its bubble shows it ("21:40"). */
    fun time(at: Long): String
}

/**
 * One row of a chat's list, worked out whole before the screen sees it (2026-11-29, hen: "I think it's architecture";
 * the screen worked out, while it was being drawn, what each row is and what is in it, from a dozen lists that each
 * changed a frame apart). [key] is the row's own for as long as it is in the chat: it doesn't change as the chat grows,
 * as more of its history is shown, or as what the row shows changes (a draft that becomes its message, a run of pushes
 * that gets one more). [type]: its kind, by which the list hands a row that left the screen to one coming in. Two rows
 * that show the same are equal, and [ChatRows.build] then keeps the one there was.
 */
sealed interface ChatRow {
    val key: String
    val type: String

    /** A quiet divider where the day changes, above the day's first row. */
    data class Day(val day: Long, val label: String) : ChatRow {
        override val key: String get() = "day@$day"
        override val type: String get() = "day"
    }

    /** Both kept pushing at once: a video call may suit them. */
    data object SuggestCall : ChatRow {
        override val key: String get() = "suggest-call"
        override val type: String get() = "suggest"
    }

    /** What someone is writing now, live ([who]: null one to one), and where their caret is. */
    data class LiveDraft(override val key: String, val who: String?, val text: String, val caret: Pair<Int, Int>?) : ChatRow {
        override val type: String get() = "live"
    }

    /** The message a live draft became, in the draft's own row ([key] is the draft's): [lastDraft] is what the draft said last. */
    data class Landed(override val key: String, val message: TextMessage, val who: String?, val lastDraft: String?) : ChatRow {
        override val type: String get() = "live"
    }

    /**
     * A message as its bubble shows it: whether the sender's name is over it (a group: the first of their run), how
     * far mine got, whether it is being said now (a burst: [liveSince] when this phone's own started), and its time.
     */
    data class Bubble(val message: TextMessage, val showAuthor: Boolean, val reach: ReadMarks.Reach?, val live: Boolean, val liveSince: Long?, val time: String)

    /** One thread as its tray shows it: the replies to a message's [item] ("" the whole message), oldest first, and its later [parts]. */
    data class Thread(val item: String, val replies: List<TextMessage>, val parts: List<Part>)

    /** A later part of a thread (a [Piece] row): its row's key, when it came, and its first reply. */
    data class Part(val key: String, val at: Long, val first: String)

    /**
     * A message of the chat's own flow. [marks]: the faces in the gap under it (mine). [threads]: its threads by item
     * ("" the whole message's). [keptReply]: my last reply that stayed under it, with the faces of its gap ([keptMarks]).
     */
    data class Message(
        val bubble: Bubble,
        val marks: List<ReadMarks.Mark>,
        val threads: Map<String, Thread>,
        val keptReply: String?,
        val keptMarks: List<ReadMarks.Mark>,
    ) : ChatRow {
        override val key: String get() = bubble.message.id
        override val type: String get() = typeOf(bubble.message, threads.isNotEmpty())
    }

    /** Two video bursts that overlap in time, side by side; [mine]: the one of them the faces' gap is under (its id), with [marks]. */
    data class Paired(val earlier: Bubble, val later: Bubble, val mine: String?, val marks: List<ReadMarks.Mark>) : ChatRow {
        override val key: String get() = "pair@" + earlier.message.id
        override val type: String get() = "pair"
    }

    /**
     * Push-to-talk the chat doesn't keep: one burst's muted line, or a run of them (both sides, nothing else between,
     * ten minutes apart at most) as one line. [key] is the run's first burst's, so a burst joining the run changes
     * nothing but what the line says.
     */
    data class Trace(val run: List<TextMessage>) : ChatRow {
        override val key: String get() = "trace@" + run.first().id
        override val type: String get() = "trace"
    }

    /**
     * Replies that came after other messages, where they came (Replies.Piece): what they answer ([root], its [item]),
     * the replies, this part's place in its thread ([before] it and [after] it; [latest]: the last part; [nextAt]: when
     * the next came, 0 for none), the rows a tap goes to ([earlier]: the part before, or the message; [later]: the
     * next part), whether it shows its picture across the screen ([wide]), and my last reply here with its gap's faces.
     */
    data class Piece(
        override val key: String,
        val root: TextMessage,
        val item: String,
        val replies: List<TextMessage>,
        val latest: Boolean,
        val before: Int,
        val after: Int,
        val nextAt: Long,
        val earlier: String,
        val later: String?,
        val wide: Boolean,
        val mineLast: String?,
        val marks: List<ReadMarks.Mark>,
    ) : ChatRow {
        override val type: String get() = if (wide) "piece+picture" else "piece"
    }

    companion object {
        /** A message row's kind: one with replies in it is a kind of its own (its tray is a lot to make). */
        fun typeOf(message: TextMessage, tray: Boolean): String = when {
            message.media != null -> if (tray) "media+tray" else "media"
            message.clip != null -> "clip"
            message.call != null -> "call"
            else -> if (tray) "text+tray" else "text"
        }
    }
}

/** Someone's live draft as it stands ([who]: null one to one), with their caret (start to end) when they said. */
data class ChatDraftLine(val who: String?, val text: String, val caret: Pair<Int, Int>?)

/** What a chat's rows are worked out from. */
class ChatRowsInput(
    /** The whole chat, oldest first. */
    val messages: List<TextMessage>,
    /** How many of its newest messages are shown. */
    val window: Int,
    /** A group's other members; null: one to one. */
    val members: List<String>?,
    /** Who shows no read face (their presence is hidden). */
    val hiddenReaders: Set<String>,
    /** Messages of mine taken as read by those who had the chat in view as they were sent, by message id. */
    val predicted: Map<String, Set<String>>,
    /** Push-to-talk kept here as messages: voice bursts, video bursts (voice messages always stay). */
    val keepVoice: Boolean,
    val keepVideo: Boolean,
    /** This phone's own burst now (its clip, when it started), the chat's talker's, and what plays (and whether live). */
    val ownClip: String?,
    val ownStartedAt: Long?,
    val talkerClip: String?,
    val playingClip: String?,
    val playingLive: Boolean,
    /** The live row is drawn elsewhere (the floating chat): a burst has no row here while it is live. */
    val liveElsewhere: Boolean,
    /** Their live drafts as they stand. */
    val drafts: List<ChatDraftLine>,
    val suggestCall: Boolean,
    val now: Long,
) {
    /** The same, showing the newest [window] messages. */
    fun showing(window: Int): ChatRowsInput = if (window == this.window) this else ChatRowsInput(
        messages, window, members, hiddenReaders, predicted, keepVoice, keepVideo, ownClip, ownStartedAt, talkerClip, playingClip, playingLive,
        liveElsewhere, drafts, suggestCall, now,
    )
}

/**
 * A chat's rows, newest first (the list is upside down: [rows]`[0]` is at its end), with what the screen needs beside
 * them. Worked out in one go by [build], away from the main thread, from the whole chat: who replied to what, how far
 * each message got, where the faces sit, which videos pair and which pushes run together are found over all of it, and
 * only then the newest [ChatRowsInput.window] messages' rows are made. So a row is the same (its key, what it shows)
 * however much of the history is shown, and showing more only adds rows above (2026-11-29, hen: "I think it's
 * architecture"; worked out over the shown part only, the rows at its edge changed under the finger as it grew).
 */
class ChatRows private constructor(
    val rows: List<ChatRow>,
    /** Where each row is in [rows], by its key. */
    val index: Map<String, Int>,
    /** The whole chat these rows were worked out from, oldest first, and how many of its newest messages are shown. */
    val messages: List<TextMessage>,
    val window: Int,
    /** Older messages than the ones shown exist. */
    val more: Boolean,
    /** The chat as the faces see it: [messages] with what is taken as read (ChatRowsInput.predicted) read. */
    val readers: List<TextMessage>,
    /** Their live drafts' rows (the first of [rows], after a suggested call). */
    val drafts: List<ChatRow.LiveDraft>,
    /** How far each message of mine got, by id. */
    val reaches: Map<String, ReadMarks.Reach>,
    /** Every face and the gap it is in, and the faces of each gap by its message's id. */
    val places: List<ReadMarks.Place>,
    val marks: Map<String, List<ReadMarks.Mark>>,
    /** The chat's threads and how they fall in time. */
    val replies: Replies,
    val timeline: Replies.Timeline,
    private val live: Live,
) {
    /** The live drafts' part, carried from one build to the next: which draft a message was, so it keeps the draft's row. */
    internal class Live(
        val lastNewest: String?,
        val generation: Map<String, Int>,
        /** Messages that were drafts on screen: their row's key, and what the draft said last. */
        val landedKey: Map<String, String>,
        val landedText: Map<String, String>,
        val lastDrafts: List<ChatDraftLine>,
        /** The draft just turned into a message, until the draft itself is gone: not shown twice. */
        val guard: Map<String, Set<String>>,
    )

    companion object {
        private const val RUN_GAP_MS = 10 * 60_000L
        private const val SHORT_MS = 500L

        /**
         * The rows of [input]. [previous]: the rows there were (null: none yet): a row equal to the one there was under
         * its key is that very one, so whoever draws the rows has nothing to do for it; and a draft that was showing
         * gives its row to the message it became.
         */
        fun build(input: ChatRowsInput, words: ChatWords, previous: ChatRows?): ChatRows {
            val messages = input.messages
            val members = input.members
            fun keeps(m: TextMessage): Boolean = m.clip?.let { it.kind == ClipKind.VOICE || (if (it.video) input.keepVideo else input.keepVoice) } ?: true
            val byId = messages.associateBy { it.id }
            val place = HashMap<String, Int>(messages.size * 2)
            messages.forEachIndexed { i, m -> place[m.id] = i }

            // Over the whole chat: threads, how far each got, the faces, pairs, runs, names.
            val replies = Replies(messages)
            val timeline = replies.timeline(messages)
            val reaches = ReadMarks.reaches(messages, members)
            val predicted = input.predicted
            val readerMessages = if (predicted.isEmpty()) messages else messages.map { m ->
                val who = predicted[m.id] ?: return@map m
                if (members == null) {
                    if (m.status != MessageStatus.READ) m.copy(status = MessageStatus.READ, readAt = m.readAt ?: m.at) else m
                } else {
                    m.copy(readBy = who.associateWith { m.at } + m.readBy)
                }
            }
            val places = ReadMarks.places(readerMessages, members, input.hiddenReaders) {
                (it.clip == null || it.deleted || keeps(it)) && (it.id !in replies.inThread || it.id in timeline.gaps)
            }
            val marks = ReadMarks.gaps(places)
            val pairs = ReadMarks.overlappingVideos(messages.filter { keeps(it) }, input.now)
            val pairedEarlier = pairs.values.toSet()
            val runs = traceRuns(messages, ::keeps, input.ownClip, input.talkerClip)
            val named = if (members == null) emptySet() else buildSet {
                var prev: TextMessage? = null
                for (m in messages) {
                    if (!m.outgoing && (prev == null || prev.outgoing || prev.author != m.author)) add(m.id)
                    prev = m
                }
            }

            // The live drafts, and the draft the newest message was.
            val newest = messages.lastOrNull()
            val was = previous?.live ?: Live(newest?.id, emptyMap(), emptyMap(), emptyMap(), emptyList(), emptyMap())
            var lastNewest = was.lastNewest
            var generation = was.generation
            var landedKey = was.landedKey
            var landedText = was.landedText
            var guard = was.guard
            fun draftKey(who: String?) = "draft/" + (who ?: "") + "/" + (generation[who ?: ""] ?: 0)
            if (newest != null && newest.id != lastNewest) {
                lastNewest = newest.id
                val from = if (newest.outgoing || newest.clip != null || newest.call != null) null else was.lastDrafts.firstOrNull { it.who == null || it.who == newest.author }
                if (from != null) {
                    val who = from.who ?: ""
                    landedKey = landedKey + (newest.id to draftKey(from.who))
                    landedText = landedText + (newest.id to from.text)
                    generation = generation + (who to (generation[who] ?: 0) + 1)
                    guard = guard + (who to setOf(from.text, newest.body))
                }
            }
            val shownDrafts = input.drafts.filter { it.text !in guard[it.who ?: ""].orEmpty() }
            val live = Live(
                lastNewest, generation, landedKey, landedText, input.drafts,
                guard.filter { (who, texts) -> input.drafts.any { (it.who ?: "") == who && it.text in texts } },
            )

            fun bubble(m: TextMessage) = ChatRow.Bubble(
                m, showAuthor = m.id in named, reach = reaches[m.id], live = input.talkerClip == m.id || input.ownClip == m.id,
                liveSince = input.ownStartedAt?.takeIf { input.ownClip == m.id }, time = words.time(m.at),
            )
            fun liveNow(m: TextMessage) = input.talkerClip == m.id || input.ownClip == m.id || (input.playingClip == m.id && input.playingLive)

            // The rows of the newest messages, newest first.
            val start = (messages.size - input.window).coerceAtLeast(0)
            val flow = ArrayList<Pair<Long, Any>>()
            for (i in start until messages.size) messages[i].let { if (it.id !in replies.inThread) flow += it.at to it }
            for (piece in timeline.pieces) if ((place[piece.replies.first().id] ?: -1) >= start) flow += piece.at to piece
            flow.sortBy { it.first }

            val rows = ArrayList<ChatRow>(flow.size + 8)
            if (input.suggestCall) rows += ChatRow.SuggestCall
            if (members == null) {
                shownDrafts.firstOrNull()?.let { rows += ChatRow.LiveDraft(draftKey(null), null, it.text, it.caret) }
            } else {
                shownDrafts.forEach { rows += ChatRow.LiveDraft(draftKey(it.who), it.who, it.text, it.caret) }
            }
            var newerDay: Long? = null
            fun divider(day: Long) {
                rows += ChatRow.Day(day, words.dayLabel(day))
            }
            for (n in flow.indices.reversed()) {
                val (at, entry) = flow[n]
                val day = words.dayOf(at)
                newerDay?.let { if (it != day) divider(it) }
                newerDay = day
                if (entry is Replies.Piece) {
                    val root = byId[entry.root] ?: continue
                    val parts = timeline.piecesOf(root.id, entry.item)
                    val at0 = parts.indexOfFirst { it === entry }
                    val later = parts.drop(at0 + 1)
                    val mineLast = entry.replies.lastOrNull { it.outgoing }
                    rows += ChatRow.Piece(
                        key = entry.key,
                        root = root,
                        item = entry.item,
                        replies = entry.replies,
                        latest = parts.lastOrNull() === entry,
                        before = replies.of(root.id, entry.item).count { it.at < entry.at },
                        after = later.sumOf { it.replies.size },
                        nextAt = later.firstOrNull()?.at ?: 0L,
                        earlier = parts.getOrNull(at0 - 1)?.key ?: root.id,
                        later = later.firstOrNull()?.key,
                        wide = entry.item.isNotEmpty() && parts.lastOrNull() === entry &&
                            root.media?.items?.firstOrNull { it.id == entry.item }?.let { it.kind != MediaKind.FILE } == true,
                        mineLast = mineLast?.id,
                        marks = mineLast?.let { marks[it.id] }.orEmpty(),
                    )
                    continue
                }
                val message = entry as TextMessage
                val earlier = pairs[message.id]?.let { byId[it] }
                if (earlier != null) {
                    val mine = if (earlier.outgoing) earlier else message
                    rows += ChatRow.Paired(bubble(earlier), bubble(message), mine.id.takeIf { mine.outgoing }, marks[mine.id].orEmpty())
                    continue
                }
                if (message.id in pairedEarlier) continue
                val clip = message.clip
                // A burst the chat doesn't keep: nothing while it is live or still being recorded, then a muted line,
                // at the last burst of its run.
                if (clip != null && !message.deleted && !keeps(message)) {
                    if (clip.durationMs >= SHORT_MS && !liveNow(message) && message.id !in runs.second) rows += ChatRow.Trace(runs.first[message.id] ?: listOf(message))
                    continue
                }
                if (input.liveElsewhere && clip != null && !message.deleted && liveNow(message)) continue
                val landed = landedKey[message.id]
                if (landed != null) {
                    rows += ChatRow.Landed(landed, message, if (members != null) message.author else null, landedText[message.id])
                    continue
                }
                val keptReply = replies.threads[message.id]?.values?.flatten()?.filter { it.id in timeline.kept && it.outgoing }?.maxByOrNull { it.at }
                rows += ChatRow.Message(
                    bubble = bubble(message),
                    marks = if (message.outgoing) marks[message.id].orEmpty() else emptyList(),
                    threads = replies.threads[message.id]?.mapValues { (item, thread) ->
                        ChatRow.Thread(item, thread, timeline.piecesOf(message.id, item).map { ChatRow.Part(it.key, it.at, it.replies.first().id) })
                    }.orEmpty(),
                    keptReply = keptReply?.id,
                    keptMarks = keptReply?.let { marks[it.id] }.orEmpty(),
                )
            }
            newerDay?.let { divider(it) }

            // The rows there were stay the ones they were, where nothing of theirs changed.
            val before = previous?.byKey
            val kept = if (before == null) rows else rows.map { row -> before[row.key]?.takeIf { it == row } ?: row }
            val index = HashMap<String, Int>(kept.size * 2)
            kept.forEachIndexed { i, row -> index[row.key] = i }
            return ChatRows(
                kept, index, messages = messages, window = input.window, more = start > 0, readers = readerMessages,
                drafts = kept.filterIsInstance<ChatRow.LiveDraft>(), reaches = reaches, places = places, marks = marks, replies = replies, timeline = timeline, live = live,
            )
        }

        /**
         * Push-to-talk runs (both sides, nothing else between, ten minutes apart at most): by the last burst of each
         * run the whole run, and the bursts folded into another's line. A burst still live isn't in one yet.
         */
        private fun traceRuns(messages: List<TextMessage>, keeps: (TextMessage) -> Boolean, ownClip: String?, talkerClip: String?): Pair<Map<String, List<TextMessage>>, Set<String>> {
            val shownAt = HashMap<String, List<TextMessage>>()
            val hidden = HashSet<String>()
            var run = ArrayList<TextMessage>()
            fun close() {
                if (run.isEmpty()) return
                shownAt[run.last().id] = run
                for (i in 0 until run.size - 1) hidden += run[i].id
                run = ArrayList()
            }
            for (m in messages) {
                val c = m.clip
                val trace = c != null && !m.deleted && !keeps(m) && c.durationMs >= SHORT_MS && ownClip != m.id && talkerClip != m.id
                if (!trace) {
                    if (c == null || keeps(m) || m.deleted) close()
                    continue
                }
                val prev = run.lastOrNull()
                if (prev != null && m.at - prev.at > RUN_GAP_MS) close()
                run += m
            }
            close()
            return shownAt to hidden
        }
    }

    private val byKey: Map<String, ChatRow> = rows.associateBy { it.key }

    /** The row with [key]; null when it isn't shown. */
    fun row(key: String): ChatRow? = byKey[key]

    /** Whether message [id] was a live draft on screen and has the draft's row (a [ChatRow.Landed]). */
    fun landed(id: String): Boolean = id in live.landedKey
}
