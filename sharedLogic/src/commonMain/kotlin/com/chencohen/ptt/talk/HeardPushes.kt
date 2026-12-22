package com.chencohen.ptt.talk

/** One push heard and not answered yet, as its chat's notification lists it ([HeardPushes]). */
data class HeardPush(
    val clip: String,
    val from: String,
    val video: Boolean,
    /** When it began (this phone's clock), and how long it was heard. */
    val at: Long,
    val ms: Long,
    /** What was said, once its words are here; null: "Voice 0:06". */
    val text: String? = null,
)

/**
 * The pushes heard outside their chat that I haven't answered, by chat, for a notification as a text's (2026-12-22, hen:
 * "i want to be able to see notification like it was text, if i replied from the pill the notification dismissed"; before,
 * since 2026-11-25, only a missed push left one). Follows what is heard ([step], at every change of the talk state): a
 * push that ends is listed, unless its chat was on screen or I was talking there meanwhile (a call, an answer). My push
 * there (longer than a quick tap, which sends nothing: [ANSWER_MS]), the chat opened, or the chat read ([clear]) takes
 * its list away. Heard pushes stay read: no badge, no sound.
 * Not thread-safe; HeardPushesTest.
 */
class HeardPushes {
    /** What is heard now: [clip] of [from] in [chat]; [handsFree]: renewed by itself every so often. */
    data class Now(val chat: String, val clip: String, val from: String, val video: Boolean, val handsFree: Boolean)

    private class Current(val now: Now, val since: Long) {
        var answered = false
        var video = now.video
        var handsFree = now.handsFree
    }

    private var current: Current? = null
    private val lists = HashMap<String, List<HeardPush>>()
    /** The last hands-free one listed by chat, and when it ended: its renewal goes on in the same line. */
    private val runs = HashMap<String, Pair<String, Long>>()
    /** Since when I push in each chat I push in now. */
    private val pushing = HashMap<String, Long>()
    private val words = LinkedHashMap<String, String>()
    private val listed = LinkedHashSet<String>()

    /** [chat]'s heard pushes not answered, oldest first. */
    fun of(chat: String): List<HeardPush> = lists[chat].orEmpty()

    /**
     * What is heard at [at] ([heard], null: nothing), the chats I push in ([mine]), the chat on the app's screen
     * ([open]) and the one the floating chat shows ([floating]: seen there, but only an answer takes its list away).
     * The chats whose list changed.
     */
    fun step(heard: Now?, mine: Set<String>, open: String?, floating: String?, at: Long): Set<String> {
        val changed = LinkedHashSet<String>()
        for (chat in mine) if (chat !in pushing) pushing[chat] = at
        // Going on, or just let go: an answer once it is longer than a tap.
        val answering = pushing.filterValues { at - it >= ANSWER_MS }.keys.toSet()
        pushing.keys.retainAll(mine)
        fun seen() = current?.let { if (it.now.chat in answering || it.now.chat == open || it.now.chat == floating) it.answered = true }
        seen()
        val was = current
        if (was?.now?.clip != heard?.clip) {
            current = heard?.let { Current(it, at) }
            seen()
            if (was != null && !was.answered) list(was, at)?.let { changed += it }
        } else if (was != null && heard != null) {
            was.video = was.video || heard.video
            was.handsFree = was.handsFree || heard.handsFree
        }
        for (chat in answering + listOfNotNull(open)) if (clear(chat)) changed += chat
        return changed
    }

    private fun list(was: Current, at: Long): String? {
        val now = was.now
        // Said here already (played again from the chat's notification or the floating chat).
        if (!listed.add(now.clip)) return null
        while (listed.size > KEEP) listed.remove(listed.first())
        val before = of(now.chat)
        val run = runs[now.chat]
        val lastOne = before.lastOrNull()
        val ms = at - was.since
        lists[now.chat] = if (was.handsFree && lastOne != null && run?.first == now.from && lastOne.from == now.from && was.since - run.second <= RUN_GAP_MS) {
            before.dropLast(1) + lastOne.copy(video = lastOne.video || was.video, ms = lastOne.ms + ms)
        } else (before + HeardPush(now.clip, now.from, was.video, was.since, ms, words[now.clip])).takeLast(LINES)
        if (was.handsFree) runs[now.chat] = now.from to at else runs.remove(now.chat)
        return now.chat
    }

    /** The words of push [clip] came ([text]); the chat whose list now shows them, or null (not listed, or not yet). */
    fun words(clip: String, text: String): String? {
        if (text.isBlank()) return null
        words[clip] = text
        while (words.size > KEEP) words.remove(words.keys.first())
        for ((chat, list) in lists) if (list.any { it.clip == clip && it.text != text }) {
            lists[chat] = list.map { if (it.clip == clip) it.copy(text = text) else it }
            return chat
        }
        return null
    }

    /** [chat] was answered, opened or read, or its notification swiped away: nothing of it is listed. True if it was. */
    fun clear(chat: String): Boolean {
        runs.remove(chat)
        return lists.remove(chat) != null
    }

    companion object {
        /** As many lines as a text notification has. */
        const val LINES = 7
        /** My push there is an answer from this long on; shorter it is a quick tap, which sends nothing (PushRuns.TAP_MS and the way to here). */
        const val ANSWER_MS = 400L
        /** A hands-free push's renewal comes within this. */
        const val RUN_GAP_MS = 8_000L
        private const val KEEP = 50
    }
}
