package com.chencohen.ptt.messaging

import com.chencohen.ptt.talk.HeardStatus

/**
 * How far the other user read (2026-11-23, hen, from the approved mockups): no "Read" word; under this phone's newest
 * messages a clock while sending, one tick sent, two ticks delivered; their small circle sits right after the last
 * message of mine they read (at the very end when they read everything); messages before it count as read.
 */
object ReadMarks {
    enum class Tick { NONE, SENDING, SENT, DELIVERED, FAILED }

    /** The last message of mine they read; null: none read (or they don't send read receipts). */
    fun lastRead(messages: List<TextMessage>): TextMessage? = messages.lastOrNull { it.outgoing && it.status == MessageStatus.READ }

    /** Their circle is at the very end: the last thing in the chat is the message they read last. */
    fun atEnd(messages: List<TextMessage>): Boolean {
        val read = lastRead(messages) ?: return false
        return messages.lastOrNull()?.id == read.id
    }

    /** Every message's mark at once (one pass for the whole chat). */
    fun ticks(messages: List<TextMessage>): Map<String, Tick> {
        val read = lastRead(messages)
        return messages.associate { m ->
            m.id to when {
                !m.outgoing -> Tick.NONE
                read != null && m.at <= read.at -> Tick.NONE
                else -> when (m.status) {
                    MessageStatus.PENDING -> Tick.SENDING
                    MessageStatus.SENT -> Tick.SENT
                    MessageStatus.DELIVERED -> Tick.DELIVERED
                    MessageStatus.READ -> Tick.NONE
                    MessageStatus.FAILED -> Tick.FAILED
                }
            }
        }
    }

    /** The mark under [message]: nothing once read (it or a later one), else how far it got. */
    fun tick(messages: List<TextMessage>, message: TextMessage): Tick {
        if (!message.outgoing) return Tick.NONE
        val read = lastRead(messages)
        if (read != null && message.at <= read.at) return Tick.NONE
        return when (message.status) {
            MessageStatus.PENDING -> Tick.SENDING
            MessageStatus.SENT -> Tick.SENT
            MessageStatus.DELIVERED -> Tick.DELIVERED
            MessageStatus.READ -> Tick.NONE
            MessageStatus.FAILED -> Tick.FAILED
        }
    }

    /**
     * In a group: where each member's circle sits, by message id: the last message of mine each has read, with who
     * and when, newest reader first ([hidden]: members whose circle isn't shown).
     */
    fun groupReaders(messages: List<TextMessage>, hidden: Set<String> = emptySet()): Map<String, List<Pair<String, Long>>> {
        val last = HashMap<String, Pair<TextMessage, Long>>()
        for (m in messages) {
            if (!m.outgoing) continue
            for ((who, at) in m.readBy) if (who !in hidden) last[who] = m to at
        }
        return last.entries.groupBy({ it.value.first.id }, { it.key to it.value.second }).mapValues { (_, v) -> v.sortedByDescending { it.second } }
    }

    /** A group message of mine counts as read once anyone read it or a later one. */
    fun groupTick(messages: List<TextMessage>, message: TextMessage): Tick {
        if (!message.outgoing) return Tick.NONE
        val lastReadAt = messages.lastOrNull { it.outgoing && it.readBy.isNotEmpty() }?.at
        if (lastReadAt != null && message.at <= lastReadAt) return Tick.NONE
        return tick(messages.filter { it.status != MessageStatus.READ }, message)
    }

    /**
     * How far a message of mine got, as its bubble shows it (2026-11-26, hen): a dashed outline until the server has
     * it, a solid outline on the server, filled once every participant's phone has it.
     */
    enum class Reach { SENDING, ON_SERVER, RECEIVED, FAILED }

    /**
     * One person's face in the gap under a message of mine: [read] the ringed face after the last one they read, else
     * the dashed circle under the last one their phone has. [at]: when, by this phone's clock (null: not known).
     * [under]: a dashed circle at the very place of the same person's ringed face, which covers it.
     */
    data class Mark(val who: String, val read: Boolean, val at: Long?, val under: Boolean = false)

    /**
     * How far each participant got in [messages] (their places in it; -1: nowhere). [skipped]: the last message they
     * passed over without reading in their last reading (below).
     */
    private class Progress(val received: Map<String, Int>, val read: Map<String, Int>, val skipped: Map<String, Int> = emptyMap())

    /**
     * Messages someone passed over (2026-12-10, hen: the floating chat reads only what it revealed, "so that if there
     * are many messages that opt out up of the window ... he know that he missed messages"): their last read receipt
     * named later messages but not some before them. Only between that receipt's first message and the last one they
     * had read before it, so a message never told read long ago (a burst heard live, a time with Show I've read off)
     * isn't taken for one. By participant, the last of them. [readAt]: when [who] read message i (null: not told);
     * [owes]: message i is one [who] would read (not theirs, with a gap of its own).
     */
    private fun skipped(size: Int, who: Collection<String>, readAt: (String, Int) -> Long?, owes: (String, Int) -> Boolean): Map<String, Int> {
        val out = HashMap<String, Int>()
        for (w in who) {
            val last = (size - 1 downTo 0).firstOrNull { readAt(w, it) != null } ?: continue
            val at = readAt(w, last)!!
            val before = (last - 1 downTo 0).firstOrNull { j -> readAt(w, j)?.let { it < at } == true } ?: continue
            val hole = (last - 1 downTo before + 1).firstOrNull { j -> readAt(w, j) == null && owes(w, j) } ?: continue
            out[w] = hole
        }
        return out
    }

    /**
     * [members]: a group's other members; null: one to one, the participant is each message's `user`. What was read
     * was received, and whoever has a later message has the ones before it. [anchor]: the messages the chat shows with
     * a gap of their own; one it doesn't show (a push-to-talk burst it doesn't keep) never stands between a message and
     * the one its writer read before writing it.
     */
    private fun progress(messages: List<TextMessage>, members: Collection<String>?, anchor: (TextMessage) -> Boolean = { true }): Progress {
        val received = HashMap<String, Int>()
        val read = HashMap<String, Int>()
        messages.forEachIndexed { i, m ->
            // In a group a member's phone having and reading others' messages count too (2026-12-05, hen).
            if (!m.outgoing) {
                if (members != null) {
                    // Writing a message counts as reading it, and so all before it, but only when they had read the
                    // last one before it that isn't theirs (2026-12-06, hen: "only if they read and received the previous
                    // message from other member ... it is possible to send a message without receiving someone else's
                    // message yet"). Otherwise their face stays where their receipts put it.
                    m.author?.takeIf { it in members }?.let { who ->
                        // 2026-12-06 (hen's S25, Bed and breakfast: Sharon's text after a talk burst nobody keeps
                        // left her face up on mine): a burst the chat doesn't show isn't one they must have read first
                        // (one heard with the chat closed only ever gets a delivered receipt).
                        val before = (i - 1 downTo 0).firstOrNull { j -> (messages[j].outgoing || messages[j].author != who) && anchor(messages[j]) } ?: -1
                        if (before < 0 || (read[who] ?: -1) >= before) {
                            received[who] = i
                            read[who] = i
                        } else if ((received[who] ?: -1) >= before) {
                            // 2026-12-07 (hen, Bed and breakfast: Yakov's "ok" after my picture, his dashed circle up
                            // on the picture): their phone had what came before, so it has all up to their own
                            // message; the dashed circle goes down to it ("should be on the final line").
                            received[who] = i
                        }
                    }
                    for (who in m.deliveredTo.keys) if (who in members) received[who] = i
                    for (who in m.readBy.keys) if (who in members) {
                        received[who] = i
                        read[who] = i
                    }
                } else {
                    // One to one the same (2026-12-06, hen: "make in one on one chat the same logic"): their message
                    // counts as read by them when they had read my last one before it.
                    val before = (i - 1 downTo 0).firstOrNull { j -> messages[j].outgoing && anchor(messages[j]) } ?: -1
                    if (before >= 0 && (read[m.user] ?: -1) >= before) {
                        received[m.user] = i
                        read[m.user] = i
                    }
                }
                return@forEachIndexed
            }
            if (members == null) {
                if (m.status == MessageStatus.DELIVERED || m.status == MessageStatus.READ) received[m.user] = i
                if (m.status == MessageStatus.READ) read[m.user] = i
            } else {
                for (who in m.deliveredTo.keys) if (who in members) received[who] = i
                for (who in m.readBy.keys) if (who in members) {
                    received[who] = i
                    read[who] = i
                }
            }
        }
        val who = members ?: messages.mapTo(HashSet()) { it.user }
        val skipped = skipped(
            messages.size, who,
            readAt = { w, i ->
                val m = messages[i]
                if (members != null) m.readBy[w] else if (m.outgoing && m.user == w && m.status == MessageStatus.READ) (m.readAt ?: 0L) else null
            },
            owes = { w, i ->
                val m = messages[i]
                // Mine only once it reached the server (one still sending or failed was never theirs to read).
                val went = !m.outgoing || (m.status != MessageStatus.PENDING && m.status != MessageStatus.FAILED)
                // A push of mine they heard isn't one they passed over (2026-12-21, hen: "why the dashed face before
                // solid face?" under pushes marked "✓ Heard"): heard live, it only ever gets a delivered receipt.
                val heard = m.outgoing && m.clip?.heardBy?.get(w)?.let(HeardStatus::heard) == true
                anchor(m) && went && !heard && (if (members != null) m.outgoing || m.author != w else m.outgoing && m.user == w)
            },
        )
        return Progress(received, read, skipped)
    }

    /**
     * Every message of mine's [Reach], by id (one pass for the whole chat). One to one ([members] null): received once
     * their phone has it. In a group: once every one of [members] (the others) has it; a group of me alone has no one
     * to wait for.
     */
    fun reaches(messages: List<TextMessage>, members: Collection<String>? = null): Map<String, Reach> {
        val progress = progress(messages, members)
        val out = HashMap<String, Reach>()
        messages.forEachIndexed { i, m ->
            if (!m.outgoing) return@forEachIndexed
            val everyone = members ?: listOf(m.user)
            out[m.id] = when {
                m.status == MessageStatus.PENDING -> Reach.SENDING
                m.status == MessageStatus.FAILED -> Reach.FAILED
                everyone.all { (progress.received[it] ?: -1) >= i } -> Reach.RECEIVED
                else -> Reach.ON_SERVER
            }
        }
        return out
    }

    /** One face and the gap it is in: under the message of mine [host] (its id). */
    data class Place(val who: String, val read: Boolean, val at: Long?, val host: String)

    /**
     * Every face and its gap: for each participant a ringed face after the last message of mine they read (in a group,
     * the last message they read, whoever wrote it; not for
     * [hiddenReaders]: they don't show how far they read) and a dashed circle under the last one their phone has.
     * [anchor]: the messages that have a gap of their own on screen; a face whose message has none sits under the last
     * one before it that has.
     */
    fun places(
        messages: List<TextMessage>,
        members: Collection<String>? = null,
        hiddenReaders: Set<String> = emptySet(),
        anchor: (TextMessage) -> Boolean = { true },
    ): List<Place> {
        val progress = progress(messages, members, anchor)
        // The last message of mine with a gap at or before each place.
        val gapAt = arrayOfNulls<TextMessage>(messages.size)
        var last: TextMessage? = null
        messages.forEachIndexed { i, m ->
            // In a group every message has a gap: a face sits after the last one they read, whoever wrote it.
            if (anchor(m)) last = m
            gapAt[i] = last
        }
        val out = ArrayList<Place>()
        for (who in progress.received.keys + progress.read.keys) {
            val receivedAt = progress.received[who]
            val readAt = progress.read[who]?.takeIf { who !in hiddenReaders }
            readAt?.let { gapAt[it] }?.let { gap ->
                val m = messages[readAt]
                out += Place(who, read = true, at = if (members == null) (if (m.outgoing) m.readAt else m.at) else m.readBy[who] ?: m.at.takeIf { m.author == who }, host = gap.id)
            }
            // Passed over in their last reading: their dashed circle stays under the last one they skipped (it is on
            // their phone, not read), in place of the one for how far their phone has (one dashed circle each).
            val skippedAt = progress.skipped[who]?.takeIf { who !in hiddenReaders && readAt != null && it < readAt }
            if (skippedAt != null) {
                gapAt[skippedAt]?.let { gap -> out += Place(who, read = false, at = null, host = gap.id) }
                continue
            }
            // Read past it (a group's later message of someone else's): their phone has it all, no dashed circle up there.
            if (readAt != null && receivedAt != null && readAt > receivedAt) continue
            receivedAt?.let { gapAt[it] }?.let { gap ->
                val m = messages[receivedAt]
                out += Place(who, read = false, at = if (members == null) (if (m.outgoing) m.deliveredAt ?: m.readAt else m.at) else m.deliveredTo[who] ?: m.readBy[who] ?: m.at.takeIf { m.author == who }, host = gap.id)
            }
        }
        return out
    }

    /**
     * Their face at the chat's end (2026-12-05, hen: "if the recipient read all messages and I see that he is online,
     * show its avatar in the last row"): one to one, when the chat's last message is theirs ([end], shown in the chat's
     * flow), a reader in [online] who read my last message with a gap ([lastMine]) has their faces under [end] instead.
     */
    fun toEnd(places: List<Place>, lastMine: String?, end: TextMessage?, online: Set<String>): List<Place> {
        if (end == null || end.outgoing || lastMine == null || online.isEmpty()) return places
        val atEnd = places.filter { it.read && it.host == lastMine && it.who in online }.mapTo(HashSet()) { it.who }
        if (atEnd.isEmpty()) return places
        return places.map { if (it.who in atEnd) it.copy(host = end.id) else it }
    }

    /**
     * Faces in threads (2026-12-06, hen, thread-receipts mocks: two faces stacked under a picture, "read" for the
     * picture and "got" for a reply on it, didn't say which was which). The chat's messages and the replies are one
     * line in time, so each person still has one ringed face and one dashed circle, now in the thread where they stop:
     * after a reply ([places]' host is the reply), or under the message inside its tray when they stopped at the
     * message itself, before its replies ([threadTop] of its first reply kept under it). Where they stop at the last
     * reply of a place a thread shows (the replies kept under the message, or a later part), the face is outside the
     * thread, in the gap after it ([foot] of the message, or of the part by its first reply): once someone has, or
     * read, all of a thread, its tray has no faces ("if someone received all replies and messages the dashed circle
     * should be outside the thread", "if she read everything remove the faces from the thread").
     */
    fun inThreads(places: List<Place>, replies: Replies, timeline: Replies.Timeline): List<Place> {
        if (replies.threads.isEmpty()) return places
        val moved = HashMap<String, String>()
        for ((root, items) in replies.threads) {
            val kept = items.values.flatten().filter { it.id in timeline.kept }.sortedBy { it.at }
            if (kept.isEmpty()) continue
            moved[root] = threadTop(kept.first().id)
            moved[kept.last().id] = foot(root)
        }
        for (piece in timeline.pieces) moved[piece.replies.last().id] = foot(piece.replies.first().id)
        return places.map { p -> moved[p.host]?.let { p.copy(host = it) } ?: p }
    }

    /** The gap after a thread's place: after the replies kept under message [id], or after the later part whose first reply is [id]. */
    fun foot(id: String): String = "foot@$id"

    /** The gap inside a tray over its first reply [id]: who stopped at the message itself, before its replies. */
    fun threadTop(id: String): String = "top@$id"

    /** The message or reply a gap ([foot], [threadTop], or a message's own id) belongs to. */
    fun hostMessage(host: String): String = host.substringAfter('@')

    /**
     * The faces of each gap, by its message's id: ringed faces first, then dashed circles, each by name (a steady
     * order: nothing shuffles as others move); a dashed circle in the gap of the same person's ringed face is
     * [Mark.under] it.
     */
    fun gaps(places: List<Place>): Map<String, List<Mark>> = places.groupBy { it.host }.mapValues { (_, here) ->
        val readers = here.filter { it.read }.map { it.who }.toSet()
        here.map { Mark(it.who, it.read, it.at, under = !it.read && it.who in readers) }.sortedWith(compareBy({ !it.read }, { it.who }))
    }

    /** The faces in the gaps, by the id of the message of mine each gap is under ([places], then [gaps]). */
    fun marks(
        messages: List<TextMessage>,
        members: Collection<String>? = null,
        hiddenReaders: Set<String> = emptySet(),
        anchor: (TextMessage) -> Boolean = { true },
    ): Map<String, List<Mark>> = gaps(places(messages, members, hiddenReaders, anchor))

    /**
     * Where each face of a gap stands, counted from my side inward: the ringed faces and the dashed circles that show,
     * in order; a dashed circle [Mark.under] its ringed face shares its place. With more than [most] places: the first
     * [most] - 1, and the rest together in the last place ("+N").
     */
    fun slots(marks: List<Mark>, most: Int): Map<Mark, Int> {
        val shown = marks.filter { !it.under }
        val last = (most - 1).coerceAtLeast(0)
        val place = shown.withIndex().associate { (i, mark) -> mark to if (shown.size > most) minOf(i, last) else i }
        return marks.associateWith { mark -> if (mark.under) place.entries.firstOrNull { it.key.read && it.key.who == mark.who }?.value ?: 0 else place.getValue(mark) }
    }

    /** How many faces of a gap don't show on their own ("+N"); 0: all show. */
    fun more(marks: List<Mark>, most: Int): Int = marks.count { !it.under }.let { if (it > most) it - (most - 1).coerceAtLeast(0) else 0 }

    /**
     * Two video bursts that overlap in time, one each side (2026-11-23, hen: "show them side by side"): by the later
     * one's id, the earlier one's. A burst still going ([now], its length unknown) runs until now.
     */
    fun overlappingVideos(messages: List<TextMessage>, now: Long): Map<String, String> {
        val videos = messages.filter { it.clip?.video == true }.sortedBy { it.at }
        val pairs = HashMap<String, String>()
        val used = HashSet<String>()
        for (i in videos.indices) {
            val a = videos[i]
            if (a.id in used) continue
            val aEnd = a.at + (a.clip?.durationMs?.takeIf { it > 0 } ?: (now - a.at).coerceAtLeast(0))
            val b = videos.drop(i + 1).firstOrNull { it.id !in used && it.outgoing != a.outgoing && it.at < aEnd } ?: continue
            pairs[b.id] = a.id
            used += a.id
            used += b.id
        }
        return pairs
    }
}
