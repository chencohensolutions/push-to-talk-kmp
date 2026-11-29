package com.chencohen.ptt.messaging

/**
 * A chat's sub-threads (2026-11-28, hen: "reply on a message or a specific image ... see the comment as sub thread
 * below the message"; option B): each reply is shown under the message it answers, or under the one picture of it,
 * rather than in the chat's own flow. A reply whose message isn't in [messages] (not loaded, or gone) stays in the flow.
 */
class Replies(messages: List<TextMessage>) {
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
     * Where [message] stands in the chat's real-time order (2026-11-29, hen: "if i write a comment on a message it
     * becomes the newest message"; picked Fable's A, the whole thread moves): at its newest reply, else when it was sent.
     */
    fun orderAt(message: TextMessage): Long = maxOf(message.at, lastAt(message.id) ?: message.at)

    /**
     * The chat's own flow (no replies) in real-time order, each by [orderAt]; ties keep the order of [messages].
     */
    fun flow(messages: List<TextMessage>): List<TextMessage> = messages.filter { it.id !in inThread }.sortedBy { orderAt(it) }

    /** [flow] with each message's replies right after it, oldest first: the order a reader meets them in. */
    fun timeline(messages: List<TextMessage>): List<TextMessage> = flow(messages).flatMap { m ->
        listOf(m) + threads[m.id]?.values?.flatten()?.sortedBy { it.at }.orEmpty()
    }

    /**
     * The messages whose thread moved them down, so their first place keeps a marker: another message of the flow
     * came between when they were sent and their newest reply. (One that is still last only grows.)
     */
    fun moved(messages: List<TextMessage>): Set<String> {
        val flow = messages.filter { it.id !in inThread }
        return flow.filter { root ->
            val last = lastAt(root.id) ?: return@filter false
            last > root.at && flow.any { it.id != root.id && it.at > root.at && it.at < last }
        }.mapTo(HashSet()) { it.id }
    }

    /** The message whose sub-thread holds reply [id]; null when it is in the chat's own flow. */
    fun rootOf(reply: TextMessage): String? = reply.replyTo?.id?.takeIf { reply.id in inThread }

    companion object {
        /** How many of a sub-thread's latest replies show before "N earlier replies" opens the rest. */
        const val SHOWN = 2

        /** What a sub-thread shows: all of [replies] when [open], else its last [SHOWN]. */
        fun shown(replies: List<TextMessage>, open: Boolean): List<TextMessage> = if (open) replies else replies.takeLast(SHOWN)
    }
}
