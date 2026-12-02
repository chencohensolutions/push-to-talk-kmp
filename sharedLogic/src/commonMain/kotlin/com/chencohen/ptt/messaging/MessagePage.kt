package com.chencohen.ptt.messaging

/**
 * The message page (2026-12-02, hen approved; replaces ThreadPage as what a tap on a thread opens): the whole message,
 * all unfolded. Each picture full width with its own replies under it (time dividers over runs), then the caption and
 * the whole message's replies. [entries] is the page top to bottom; the UI draws each kind.
 */
class MessagePage private constructor(val root: TextMessage, val entries: List<Entry>, val pictures: Int, val replyCount: Int) {
    sealed interface Entry {
        /** The thread it belongs to: the picture's id, "" the whole message's. */
        val item: String
    }

    /** Picture [at] of the message, [item] its id. */
    data class Picture(override val item: String, val at: Int, val hasReplies: Boolean) : Entry

    /** A time divider over a run of replies (when it came) and the run, oldest first. */
    data class Run(override val item: String, val at: Long, val replies: List<TextMessage>, val pending: List<SentBox> = emptyList()) : Entry

    /** The message's words and time (a message of only text: its whole body). */
    data class Caption(override val item: String, val text: String) : Entry

    /** The header's subtitle: "our trip · 3 pictures · 7 replies" ([title] cut short, [pictures] 0 for a text message). */
    data class Header(val title: String, val pictures: Int, val replies: Int)

    val header: Header get() = Header(ReplyFold.caption(root, 24), pictures, replyCount)

    /** The index of the first entry of thread [item] ("" the whole message's: the caption); -1 when it isn't on the page. */
    fun indexOf(item: String): Int = entries.indexOfFirst { if (item.isEmpty()) it is Caption else it.item == item && it is Picture }

    /**
     * Where the writing box of a reply to thread [item] stands: after the last of its entries (so at the end of the
     * thread's replies, on my side). A picture with no replies: right under it.
     */
    fun boxIndex(item: String): Int {
        // The whole message's replies are the page's last entries.
        if (item.isEmpty()) return entries.size
        var last = indexOf(item)
        if (last < 0) return -1
        for (i in last + 1 until entries.size) if (entries[i] is Run && entries[i].item == item) last = i else break
        return last + 1
    }

    /** One place on the page, top to bottom: an entry, or the one writing box. */
    sealed interface Slot {
        data class Shown(val entry: Entry) : Slot
        data class Box(val item: String) : Slot
    }

    /**
     * The page top to bottom with the writing box of thread [boxItem] ([null]: none): exactly one box, at the end of that
     * thread's replies, however many times it was asked for (a tap where it is open only focuses it).
     */
    fun slots(boxItem: String?): List<Slot> {
        val at = boxItem?.let { boxIndex(it) } ?: -1
        val out = ArrayList<Slot>(entries.size + 1)
        entries.forEachIndexed { i, e ->
            if (at == i) out += Slot.Box(boxItem!!)
            out += Slot.Shown(e)
        }
        if (boxItem != null && at >= entries.size) out += Slot.Box(boxItem)
        return out
    }

    companion object {
        /** Page of message [rootId] from the chat's [messages]; null when it isn't there, is deleted, or is itself a reply. */
        fun of(messages: List<TextMessage>, replies: Replies, rootId: String, pending: List<SentBox> = emptyList()): MessagePage? {
            val root = messages.firstOrNull { it.id == rootId }?.takeIf { it.replyTo == null && !it.deleted } ?: return null
            val entries = ArrayList<Entry>()
            val media = root.media
            // A reply just sent from this thread's box (not landed yet) ends its last run, or is a run of its own, as it will be.
            val sending = pending.filter { it.root == rootId && it.landedIn(replies.of(rootId, it.item.takeIf { i -> i.isEmpty() || media?.items?.any { m -> m.id == i } == true }.orEmpty())) == null }
            fun runs(item: String) {
                val all = runsOf(messages, replies, root, item)
                val mine = sending.filter { it.item == item }
                val joins = mine.isNotEmpty() && all.isNotEmpty() && replies.joinsLatest(messages, rootId, item)
                all.forEachIndexed { i, run -> entries += Run(item, run.first().at, run, if (joins && i == all.lastIndex) mine else emptyList()) }
                if (mine.isNotEmpty() && !joins) entries += Run(item, mine.first().at, emptyList(), mine)
            }
            if (media != null) {
                // The message's own words on top, above its pictures (2026-12-02, hen), not after the last of them.
                entries += Caption("", media.caption)
                media.items.forEachIndexed { i, it ->
                    entries += Picture(it.id, i, replies.of(rootId, it.id).isNotEmpty())
                    runs(it.id)
                }
            } else {
                entries += Caption("", root.body)
            }
            runs("")
            return MessagePage(root, entries, media?.items?.size ?: 0, replies.count(rootId))
        }

        /** A thread's replies grouped as runs: broken by anything else that came (talk aside), as Replies.timeline has them. */
        fun runsOf(messages: List<TextMessage>, replies: Replies, root: TextMessage, item: String): List<List<TextMessage>> {
            val all = replies.of(root.id, item)
            if (all.isEmpty()) return emptyList()
            val after = messages.filter { it.id != root.id && replies.rootOf(it) != root.id && it.at > root.at && !Replies.isTalk(it) }.map { it.at }
            return all.groupBy { r -> after.count { it <= r.at } }.entries.sortedBy { it.key }.map { it.value }
        }
    }
}
