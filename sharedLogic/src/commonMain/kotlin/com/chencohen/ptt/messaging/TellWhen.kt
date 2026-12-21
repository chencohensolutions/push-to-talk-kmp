package com.chencohen.ptt.messaging

import kotlinx.serialization.Serializable

/**
 * "Tell me when" (2026-12-17, hen: "i want to be notified somehow when the recipient read the messages or when the
 * recipient becomes available if it phone was offline ... maybe add the features in the quick menu"; the approved mock
 * `notify-read/`, "A" with B's "Tell me" chip): two one-time asks per chat. They fire on the delivered and read
 * receipts this phone gets. Receipts wake no one (2026-12-06), so the asks are told to the other phones too
 * (TellAskContent; 2026-12-17, hen: "how come the client know when message arrives or read? the server need to notify
 * no?"): the receipt that answers one comes with a wake-up for this phone ([TellWakes]). Their user is shown nothing.
 */
enum class TellKind {
    /** "It arrives": my messages reached their phone (a group: every member's). */
    ARRIVES,

    /** "Dana reads": their read receipt covers my latest message (a group: the first member who reads it). */
    READS,
}

/**
 * One ask: it covers my messages after [after] (the id of the last one of mine already done when it was asked; null:
 * from the chat's start), and the next one I send when nothing was waiting. [afterAt]: that message's time, for when
 * it is no longer in the chat (deleted for everyone).
 */
@Serializable
data class TellAsk(val after: String? = null, val afterAt: Long = 0)

/**
 * An ask that fired: [count] of my messages it covered, the newest of them [last], who read it ([reader]: a group's
 * first reader; null one to one and for [TellKind.ARRIVES]), and whether the chat is open and in view now ([inView]: a
 * soft buzz only, no notification).
 */
data class TellNotice(val chat: String, val kind: TellKind, val count: Int, val last: TextMessage, val reader: String?, val inView: Boolean)

/** What the chip under my latest message shows (mock B's "Tell me", the only part of B that was chosen). */
enum class TellChip {
    NONE,

    /** "Tell me": my latest message hasn't reached their phone a minute after it was sent. */
    OFFER,

    /** "I'll tell you when it arrives" (teal): It arrives is on and it hasn't arrived yet. */
    ON,
}

object TellWhen {
    /** How long after sending my latest message waits before the chip offers "Tell me". */
    const val CHIP_AFTER_MS = 60_000L

    /** A message of mine an ask covers: one that went (not failed), not a call's line, not deleted. */
    fun counts(m: TextMessage): Boolean = m.outgoing && !m.deleted && m.call == null && m.status != MessageStatus.FAILED

    /** Read: one to one their receipt said so; in a group ([members] not null) someone's did. */
    private fun read(m: TextMessage, members: Collection<String>?): Boolean =
        if (members == null) m.status == MessageStatus.READ else m.readBy.keys.any { it in members }

    /**
     * The ask for [kind] made now in a chat of [messages] ([members]: a group's other members; null one to one): it
     * covers what of mine is waiting (not arrived, or not read), or the next one I send when nothing is. For reading, a
     * message of theirs after mine closes what came before it, so an old unread one (they never show reading) isn't
     * counted again and again.
     */
    fun ask(kind: TellKind, messages: List<TextMessage>, members: Collection<String>?): TellAsk {
        val reaches = if (kind == TellKind.ARRIVES) ReadMarks.reaches(messages, members) else emptyMap()
        // Arrival goes in order (a phone that has a later one has those before it), so what is after the last arrived
        // one is what waits; when that is my last one, the ask waits for the next I send.
        val boundary = messages.lastOrNull { m ->
            when {
                !m.outgoing -> kind == TellKind.READS
                !counts(m) -> false
                kind == TellKind.ARRIVES -> reaches[m.id] == ReadMarks.Reach.RECEIVED
                else -> read(m, members)
            }
        }
        return TellAsk(boundary?.id, boundary?.at ?: 0L)
    }

    /** My messages [ask] covers, oldest first. */
    fun covered(ask: TellAsk, messages: List<TextMessage>): List<TextMessage> {
        val from = ask.after?.let { id -> messages.indexOfFirst { it.id == id } } ?: -1
        val after = if (from >= 0 || ask.after == null) messages.drop(from + 1) else messages.filter { it.at > ask.afterAt }
        return after.filter(::counts)
    }

    /**
     * Whether [ask] of [kind] fires now: what it covers is there and its newest has arrived (a group: at every one of
     * [members]) or was read (a group: by anyone). Null: not yet. The notice's [TellNotice.inView] is false here; the
     * caller knows what is on screen.
     */
    fun due(chat: String, kind: TellKind, ask: TellAsk, messages: List<TextMessage>, members: Collection<String>?): TellNotice? {
        val covered = covered(ask, messages)
        val last = covered.lastOrNull() ?: return null
        return when (kind) {
            TellKind.ARRIVES -> {
                if (ReadMarks.reaches(messages, members)[last.id] != ReadMarks.Reach.RECEIVED) return null
                TellNotice(chat, kind, covered.size, last, null, false)
            }
            TellKind.READS -> {
                if (!read(last, members)) return null
                val reader = if (members == null) null else last.readBy.filterKeys { it in members }.minByOrNull { it.value }?.key
                TellNotice(chat, kind, covered.size, last, reader, false)
            }
        }
    }

    /**
     * The asks of every chat that fire now ([arrives] and [reads], by chat), with [conversations] and [membersOf] (a
     * group's other members; null one to one). Each fired ask turns itself off; [toTell] says which are told.
     */
    fun dueAll(
        arrives: Map<String, TellAsk>,
        reads: Map<String, TellAsk>,
        conversations: Map<String, List<TextMessage>>,
        membersOf: (String) -> Collection<String>?,
    ): List<TellNotice> {
        val out = ArrayList<TellNotice>()
        for (chat in arrives.keys + reads.keys) {
            val messages = conversations[chat].orEmpty()
            val members = membersOf(chat)
            arrives[chat]?.let { due(chat, TellKind.ARRIVES, it, messages, members) }?.let { out += it }
            reads[chat]?.let { due(chat, TellKind.READS, it, messages, members) }?.let { out += it }
        }
        return out
    }

    /** Of [fired], what is told: both of one chat at once (it was read, so it arrived), only the reading. */
    fun toTell(fired: List<TellNotice>): List<TellNotice> {
        val read = fired.filter { it.kind == TellKind.READS }.mapTo(HashSet()) { it.chat }
        return fired.filter { it.kind == TellKind.READS || it.chat !in read }
    }

    /** [asks] with [chat]'s ask turned [on] (made by [ask] from what is there now) or off. */
    fun with(asks: Map<String, TellAsk>, chat: String, on: Boolean, made: () -> TellAsk): Map<String, TellAsk> =
        if (on) asks + (chat to made()) else asks - chat

    /**
     * The chip under my latest message ([last], as far as it got: [reach]) at [now]: [TellChip.ON] while It arrives
     * is on ([asked]) and it hasn't arrived; [TellChip.OFFER] once it has waited [CHIP_AFTER_MS] on the way (on the
     * server, or still on this phone); else nothing.
     */
    fun chip(last: TextMessage?, reach: ReadMarks.Reach?, asked: Boolean, now: Long): TellChip {
        if (last == null || !counts(last)) return TellChip.NONE
        if (reach == ReadMarks.Reach.RECEIVED || reach == ReadMarks.Reach.FAILED || reach == null) return TellChip.NONE
        if (asked) return TellChip.ON
        return if (now - last.at >= CHIP_AFTER_MS) TellChip.OFFER else TellChip.NONE
    }

    /**
     * Which of my messages has the chip ([mine], oldest first, as far as each got: [reach]): the newest that has been on
     * its way [CHIP_AFTER_MS], going back only over ones still on the way, so a new one (sent a moment ago) leaves the
     * chip and its row under the one before, and a minute later the one row moves to it (2026-12-21, hen: "i want less
     * movements between editing and sending"). With It arrives on ([asked]) too: nothing opens as I send.
     */
    fun chipOn(mine: List<TextMessage>, reach: (String) -> ReadMarks.Reach?, asked: Boolean, now: Long): TextMessage? {
        for (m in mine.asReversed()) {
            if (!counts(m)) continue
            val r = reach(m.id)
            if (r == ReadMarks.Reach.RECEIVED || r == ReadMarks.Reach.FAILED || r == null) return null
            if (now - m.at >= CHIP_AFTER_MS) return m.takeIf { chip(it, r, asked, now) != TellChip.NONE }
        }
        return null
    }

    /** When [chipOn] would next change by the clock alone: my newest message on its way has waited the minute. */
    fun chipOnChangesAt(mine: List<TextMessage>, reach: (String) -> ReadMarks.Reach?, now: Long): Long? {
        val m = mine.lastOrNull { counts(it) } ?: return null
        val r = reach(m.id)
        if (r == ReadMarks.Reach.RECEIVED || r == ReadMarks.Reach.FAILED || r == null) return null
        return (m.at + CHIP_AFTER_MS).takeIf { it > now }
    }

    /** When [chip] would next change by the clock alone (the minute is up); null: not by the clock. */
    fun chipChangesAt(last: TextMessage?, reach: ReadMarks.Reach?, asked: Boolean, now: Long): Long? {
        if (last == null || asked || !counts(last)) return null
        if (reach == ReadMarks.Reach.RECEIVED || reach == ReadMarks.Reach.FAILED || reach == null) return null
        return (last.at + CHIP_AFTER_MS).takeIf { it > now }
    }
}

/**
 * A "Tell me when" › reads ask of the other side that this phone answers: the newest of the asker's messages it covers
 * ([id], sent at [at]). The next read receipt that names it, or a later message of the asker's, wakes them.
 */
@Serializable
data class TellWake(val id: String, val at: Long = 0)

/** The rules of the other side's asks on this phone (Messaging.takeTellAsk, Messaging.sendReceipt). */
object TellWakes {
    /**
     * The asker's messages named in an ask that this phone holds, oldest first: of [messages] (the chat's), those in
     * [ids] that came from [asker] ([group]: a group's chat, where the author says who wrote it).
     */
    fun held(ids: List<String>, messages: List<TextMessage>, asker: String, group: Boolean): List<TextMessage> {
        val named = ids.toHashSet()
        return messages.filter { it.id in named && from(it, asker, group) }
    }

    /** Whether [m] is a message of [asker]'s in its chat (one to one: any of theirs; a group: its author). */
    fun from(m: TextMessage, asker: String, group: Boolean): Boolean = !m.outgoing && (!group || m.author == asker)

    /**
     * Whether a read receipt naming [ids] answers [wake] of [asker]: it names the newest message the ask covers, or a
     * later one of theirs ([messageOf]: what this phone holds by id).
     */
    fun answers(wake: TellWake, ids: Collection<String>, asker: String, group: Boolean, messageOf: (String) -> TextMessage?): Boolean =
        ids.any { id -> id == wake.id || messageOf(id)?.let { from(it, asker, group) && it.at > wake.at } == true }
}
