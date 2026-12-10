package com.chencohen.ptt.messaging

/**
 * A chat's sub-threads (2026-11-28, hen: "reply on a message or a specific image ... see the comment as sub thread
 * below the message"; option B): each reply is shown under the message it answers, or under the one picture of it,
 * rather than in the chat's own flow. A reply whose message isn't in [messages] (not loaded, or gone) stays in the flow.
 */
class Replies(
    messages: List<TextMessage>,
    /** Whether a push shows as a bubble of its own in this chat (ChatRows' keeps, with the chat's keep switches). */
    private val bubble: (TextMessage) -> Boolean,
) {
    /** Pushes are bubbles when their clip says so by itself ([shownAsBubble]). */
    constructor(messages: List<TextMessage>) : this(messages, ::shownAsBubble)

    /** By message id, then item ("" the whole message), its replies oldest first. */
    val threads: Map<String, Map<String, List<TextMessage>>>

    /** The replies shown in a sub-thread, so not in the chat's own flow. */
    val inThread: Set<String>

    init {
        val byId = messages.associateBy { it.id }
        val threads = LinkedHashMap<String, LinkedHashMap<String, MutableList<TextMessage>>>()
        val inThread = HashSet<String>()
        for (m in messages) {
            val ref = m.replyTo ?: continue
            val root = byId[ref.id]?.takeIf { it.replyTo == null && it.id != m.id } ?: continue
            // A picture taken out of the message since: the reply is the whole message's.
            val item = ref.item.takeIf { i -> i.isNotEmpty() && root.media?.items?.any { it.id == i } == true }.orEmpty()
            threads.getOrPut(root.id) { LinkedHashMap() }.getOrPut(item) { mutableListOf() } += m
            inThread += m.id
        }
        for (items in threads.values) for (list in items.values) list.sortBy { it.at }
        this.threads = threads
        this.inThread = inThread
    }

    /** The replies to message [id]'s item [item] ("" the whole message), oldest first. */
    fun of(id: String, item: String = ""): List<TextMessage> = threads[id]?.get(item).orEmpty()

    /** Every reply to message [id], its items' too. */
    fun count(id: String): Int = threads[id]?.values?.sumOf { it.size } ?: 0

    /** When message [id]'s thread last grew: its newest reply's time; null without replies. */
    fun lastAt(id: String): Long? = threads[id]?.values?.maxOfOrNull { list -> list.maxOf { it.at } }

    /**
     * A run of a thread's replies that came after other messages, shown on its own at the time it came (2026-11-29,
     * hen picked Fable's C, mockups/replies/v3/fable-order.png: "message stays, replies come down"). [root]: the
     * message they answer; [item]: the picture they answer ("" the whole message: each thread is one picture's or the
     * whole message's, 2026-11-29, hen: "there should be threads on image, or whole message"); [replies]: oldest first.
     */
    data class Piece(val root: String, val item: String, val replies: List<TextMessage>) {
        val at: Long get() = replies.first().at
        val key: String get() = "more@" + replies.first().id
    }

    /**
     * How [messages]' threads fall in time: the replies that came before the next message of the chat stay under the
     * message they answer ([kept]); each later run, between two messages of the chat, is a [Piece] of its own. Talk
     * ([isTalk]) between them doesn't count as a message here: it shows after the piece it fell in. The
     * chat then reads in real time, and nothing moves.
     */
    class Timeline(
        val kept: Set<String>,
        val pieces: List<Piece>,
        /** The last of my replies in each place a thread shows (under its message, and each piece): their faces' gaps. */
        val gaps: Set<String>,
    ) {
        /** Each thread's pieces, by its message and item: sorted out once, not looked for in every row drawn (2026-11-29, hen: "the scroll is janky"). */
        private val byThread: Map<Pair<String, String>, List<Piece>> = pieces.groupBy { it.root to it.item }

        /** The pieces of the thread on message [id]'s [item] ("" the whole message), oldest first. */
        fun piecesOf(id: String, item: String): List<Piece> = byThread[id to item].orEmpty()
    }

    fun timeline(messages: List<TextMessage>): Timeline {
        val byId = messages.associateBy { it.id }
        val kept = HashSet<String>()
        val pieces = ArrayList<Piece>()
        val gaps = HashSet<String>()
        for ((rootId, items) in threads) {
            val root = byId[rootId] ?: continue
            for ((item, all) in items) {
                // Everything else after the root, by time (the chat's messages and other messages' threads; not this
                // message's other threads, which show with it): each starts a new run, so all pieces read in real time.
                // Talk (pushes, hands-free runs, calls) doesn't cut a thread: its row shows after the piece it fell in
                // (2026-11-30, hen: "I want somehow that voice calls will not split threads").
                val after = messages.filter { it.id != rootId && rootOf(it) != rootId && it.at > root.at && !talk(it) }.map { it.at }
                val runs = all.groupBy { r -> after.count { it <= r.at } }.entries.sortedBy { it.key }.associate { it.key to it.value }
                for ((run, list) in runs) {
                    list.lastOrNull { it.outgoing }?.let { gaps += it.id }
                    if (run == 0) kept += list.map { it.id } else pieces += Piece(rootId, item, list)
                }
            }
        }
        pieces.sortBy { it.at }
        return Timeline(kept, pieces, gaps)
    }

    /**
     * Whether a reply to message [id]'s [item] ("" the whole message) sent now joins its thread's latest run (its
     * latest later part, or the replies kept under the message): nothing of the chat came after that run, talk aside,
     * as [timeline] has it. Otherwise it starts a later part of its own, at the chat's end.
     */
    fun joinsLatest(messages: List<TextMessage>, id: String, item: String): Boolean {
        val root = messages.firstOrNull { it.id == id } ?: return true
        val after = messages.filter { it.id != id && rootOf(it) != id && it.at > root.at && !talk(it) }
        val last = of(id, item).lastOrNull() ?: return after.isEmpty()
        return after.none { it.at > last.at }
    }

    /** A push or a call that doesn't split this chat's threads ([isTalk] with this chat's [bubble]). */
    fun talk(m: TextMessage): Boolean = isTalk(m, bubble)

    /** The message whose sub-thread holds reply [id]; null when it is in the chat's own flow. */
    fun rootOf(reply: TextMessage): String? = reply.replyTo?.id?.takeIf { reply.id in inThread }

    companion object {
        /** How many of a sub-thread's latest replies show before "N earlier replies" opens the rest. */
        const val SHOWN = 2

        /** What a sub-thread shows: all of [replies] when [open], else its last [SHOWN]. */
        fun shown(replies: List<TextMessage>, open: Boolean): List<TextMessage> = if (open) replies else replies.takeLast(SHOWN)

        /**
         * A push or a call, by the clip alone: never splits a thread into pieces. A voice message does, and so does a
         * push that shows as a bubble by itself ([shownAsBubble]).
         */
        fun isTalk(m: TextMessage): Boolean = isTalk(m, ::shownAsBubble)

        /**
         * A push or a call: never splits a thread into pieces. A push that shows as a bubble ([bubble]) does, as a
         * message does (2026-12-06, hen: "if voice message was sent as text, it should split. if the push is just
         * information line, it shouldn't split"; a reply after two such pushes sat in the thread above them, and the
         * dashed face with it).
         */
        fun isTalk(m: TextMessage, bubble: (TextMessage) -> Boolean): Boolean = m.call != null || (m.clip?.kind == ClipKind.BURST && !bubble(m))

        /**
         * A push that is a bubble whatever the chat keeps: missed here, one of mine the server kept for someone away, or
         * one written out here (a push held, not hands-free; 2026-12-08).
         */
        fun shownAsBubble(m: TextMessage): Boolean = m.clip?.let { it.missed || it.keptBlobs.isNotEmpty() || it.text != null } == true
    }
}
