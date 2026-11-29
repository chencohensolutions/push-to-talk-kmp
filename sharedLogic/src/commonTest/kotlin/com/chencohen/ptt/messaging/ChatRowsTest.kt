package com.chencohen.ptt.messaging

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ChatRowsTest {
    private val day = 24 * 60 * 60_000L
    private val words = object : ChatWords {
        override fun dayOf(at: Long): Long = at - at % day
        override fun dayLabel(day: Long): String = "day " + day / this@ChatRowsTest.day
        override fun time(at: Long): String = "t$at"
    }

    private fun mine(id: String, at: Long, status: MessageStatus = MessageStatus.SENT) = TextMessage(id, "sharon", outgoing = true, body = id, at = at, status = status)
    private fun theirs(id: String, at: Long) = TextMessage(id, "sharon", outgoing = false, body = id, at = at)
    private fun burst(id: String, at: Long, outgoing: Boolean, video: Boolean = false, ms: Long = 2_000) =
        TextMessage(id, "sharon", outgoing = outgoing, body = "", at = at, clip = Clip(id, "key", ClipKind.BURST, durationMs = ms, video = video))

    private fun input(
        messages: List<TextMessage>,
        window: Int = 200,
        members: List<String>? = null,
        drafts: List<ChatDraftLine> = emptyList(),
        keepVideo: Boolean = false,
        ownClip: String? = null,
        suggestCall: Boolean = false,
    ) = ChatRowsInput(
        messages = messages, window = window, members = members, hiddenReaders = emptySet(), predicted = emptyMap(), keepVoice = false, keepVideo = keepVideo,
        ownClip = ownClip, ownStartedAt = null, talkerClip = null, playingClip = null, playingLive = false, liveElsewhere = false, drafts = drafts,
        suggestCall = suggestCall, now = 1_000_000,
    )

    private fun build(input: ChatRowsInput, previous: ChatRows? = null) = ChatRows.build(input, words, previous)
    private fun ChatRows.keys() = rows.map { it.key }
    private fun ChatRows.message(id: String) = assertIs<ChatRow.Message>(row(id))

    @Test
    fun everyRowHasAKeyOfItsOwn() {
        val chat = listOf(
            theirs("a", 1),
            mine("b", 2),
            theirs("r1", 3).copy(replyTo = ReplyRef("b")),
            theirs("c", 4),
            mine("r2", 5).copy(replyTo = ReplyRef("b")),
            burst("p1", 6, outgoing = false),
            burst("p2", 7, outgoing = true),
            theirs("d", day + 1),
            burst("v1", day + 2, outgoing = false, video = true, ms = 5_000),
            burst("v2", day + 3, outgoing = true, video = true, ms = 5_000),
            theirs("e", 2 * day + 1),
        )
        val rows = build(input(chat, drafts = listOf(ChatDraftLine(null, "wri", null)), keepVideo = true, suggestCall = true))
        assertEquals(rows.keys().size, rows.keys().toSet().size, "keys: ${rows.keys()}")
        rows.rows.forEachIndexed { i, row -> assertEquals(i, rows.index[row.key]) }
        assertEquals(
            listOf("suggest-call", "draft//0", "e", "day@${2 * day}", "pair@v1", "d", "day@$day", "trace@p1", "more@r2", "c", "b", "a", "day@0"),
            rows.keys(),
        )
        // The reply that came before the next message stays in its message; the later one is a piece, and in it too.
        assertEquals(listOf("r1", "r2"), rows.message("b").threads.getValue("").replies.map { it.id })
        assertEquals(listOf("more@r2"), rows.message("b").threads.getValue("").parts.map { it.key })
        val piece = assertIs<ChatRow.Piece>(rows.row("more@r2"))
        assertEquals("b", piece.earlier)
        assertEquals(1, piece.before)
        assertEquals("text+tray", rows.message("b").type)
        assertEquals("text", rows.message("a").type)
    }

    @Test
    fun aReceiptChangesOnlyTheRowsItTouches() {
        val chat = listOf(mine("m1", 1, MessageStatus.READ), theirs("t2", 2), mine("m3", 3, MessageStatus.READ), theirs("t4", 4), mine("m5", 5, MessageStatus.DELIVERED), theirs("t6", 6))
        val first = build(input(chat))
        // Nothing changed: every row is the one there was.
        val again = build(input(chat.toList()), first)
        first.rows.forEachIndexed { i, row -> assertSame(row, again.rows[i]) }
        // They read m5: its bubble's row, and the row their face leaves (m3).
        val read = chat.map { if (it.id == "m5") it.copy(status = MessageStatus.READ, readAt = 9) else it }
        val next = build(input(read), first)
        assertEquals(first.keys(), next.keys())
        for (key in first.keys()) {
            if (key == "m3" || key == "m5") assertNotSame(first.row(key), next.row(key), key) else assertSame(first.row(key), next.row(key), key)
        }
        assertTrue(next.message("m3").marks.isEmpty())
        assertEquals(listOf(true, false), next.message("m5").marks.map { it.read })
    }

    @Test
    fun showingMoreKeepsTheRowsAndAddsOlderOnes() {
        val chat = (1..10).map { i -> if (i % 2 == 0) mine("m$i", i * (day / 4)) else theirs("m$i", i * (day / 4)) }
        val first = build(input(chat, window = 4))
        assertTrue(first.more)
        assertEquals(listOf("m10", "m9", "m8", "day@${2 * day}", "m7", "day@$day"), first.keys())
        val grown = build(input(chat, window = 8), first)
        for (row in first.rows) assertSame(row, grown.row(row.key), row.key)
        assertEquals(first.keys().dropLast(1), grown.keys().take(first.rows.size - 1))
        assertEquals(listOf("m7", "m6", "m5", "m4", "day@$day", "m3", "day@0"), grown.keys().drop(4))
        assertFalse(build(input(chat, window = 10), grown).more)
    }

    @Test
    fun aReplyWhoseMessageIsAboveWhatIsShownIsNeverARowOfTheFlow() {
        val root = mine("root", 1)
        val under = theirs("under", 2).copy(replyTo = ReplyRef("root"))
        val later = theirs("later", 6).copy(replyTo = ReplyRef("root"))
        val chat = listOf(root, under, theirs("a", 3), theirs("b", 4), theirs("c", 5), later)
        fun flow(rows: ChatRows) = rows.rows.mapNotNull { (it as? ChatRow.Message)?.bubble?.message?.id ?: (it as? ChatRow.Landed)?.message?.id }
        // The window starts at the reply that stays under its message: it has no row until its message shows.
        val cut = build(input(chat, window = 5))
        assertEquals(listOf("c", "b", "a"), flow(cut))
        assertEquals(listOf("root"), assertIs<ChatRow.Piece>(cut.row("more@later")).let { listOf(it.root.id) })
        assertNull(cut.row("root"))
        // A smaller window still: only the later reply's piece, never the reply as a plain message.
        assertEquals(listOf("more@later", "day@0"), build(input(chat, window = 1)).keys())
        // Its message shown: the replies are in it, and the rows there were are the same ones.
        val whole = build(input(chat, window = 6), cut)
        assertEquals(listOf("under", "later"), whole.message("root").threads.getValue("").replies.map { it.id })
        assertEquals(listOf("c", "b", "a", "root"), flow(whole))
        for (row in cut.rows) assertSame(row, whole.row(row.key))
    }

    @Test
    fun aNewBurstKeepsItsRunsKey() {
        val chat = listOf(theirs("a", 1), burst("b1", 2, outgoing = false), burst("b2", 3, outgoing = true))
        val first = build(input(chat))
        assertEquals(listOf("trace@b1", "a", "day@0"), first.keys())
        assertEquals(listOf("b1", "b2"), assertIs<ChatRow.Trace>(first.row("trace@b1")).run.map { it.id })
        // Mine, being said: no row of its own, and the run's line stays as it is.
        val live = build(input(chat + burst("b3", 4, outgoing = true, ms = 0), ownClip = "b3"), first)
        assertSame(first.row("trace@b1"), live.row("trace@b1"))
        assertEquals(first.keys(), live.keys())
        // Said: one more in the same row.
        val said = build(input(chat + burst("b3", 4, outgoing = true)), live)
        assertEquals(first.keys(), said.keys())
        assertEquals(3, assertIs<ChatRow.Trace>(said.row("trace@b1")).run.size)
        // Ten minutes later, or after a message: a run of its own.
        val apart = build(input(chat + burst("b4", 3 + 11 * 60_000L, outgoing = false)), said)
        assertEquals(listOf("trace@b4", "trace@b1", "a", "day@0"), apart.keys())
    }

    @Test
    fun aDraftThatBecomesItsMessageKeepsOneKey() {
        val chat = listOf(mine("a", 1))
        val writing = build(input(chat, drafts = listOf(ChatDraftLine(null, "hel", 3 to 3))))
        val draft = assertIs<ChatRow.LiveDraft>(writing.rows.first())
        assertEquals("hel", draft.text)
        // The message comes while the draft is still said to be there: one row, the draft's, now the message.
        val sent = chat + theirs("b", 2).copy(body = "hello")
        val landed = build(input(sent, drafts = listOf(ChatDraftLine(null, "hel", 3 to 3))), writing)
        assertEquals(listOf(draft.key, "a", "day@0"), landed.keys())
        val row = assertIs<ChatRow.Landed>(landed.row(draft.key))
        assertEquals("b", row.message.id)
        assertEquals("hel", row.lastDraft)
        // The draft's end comes: still that row, the very one.
        val done = build(input(sent), landed)
        assertSame(row, done.row(draft.key))
        // What they write next is another row.
        val next = build(input(sent, drafts = listOf(ChatDraftLine(null, "and", null))), done)
        assertEquals(listOf("draft//1", draft.key, "a", "day@0"), next.keys())
        // A message of mine, or one with no draft before it, is a plain row.
        val plain = build(input(sent + mine("c", 3) + theirs("d", 4)), done)
        assertIs<ChatRow.Message>(plain.row("c"))
        assertIs<ChatRow.Message>(plain.row("d"))
    }

    @Test
    fun aDividerStandsAboveEachDaysFirstRow() {
        val chat = listOf(theirs("a", 10), mine("b", 20), theirs("c", day + 5), mine("d", 3 * day + 1), theirs("e", 3 * day + 2))
        val rows = build(input(chat))
        assertEquals(listOf("e", "d", "day@${3 * day}", "c", "day@$day", "b", "a", "day@0"), rows.keys())
        assertEquals("day 3", assertIs<ChatRow.Day>(rows.row("day@${3 * day}")).label)
        assertEquals("t20", rows.message("b").bubble.time)
    }

    @Test
    fun aGroupMembersNameIsOnTheFirstOfTheirRun() {
        val g = "#x"
        fun from(id: String, at: Long, who: String) = TextMessage(id, g, outgoing = false, body = id, at = at, author = who)
        val chat = listOf(from("a", 1, "dana"), from("b", 2, "dana"), from("c", 3, "noa"), TextMessage("d", g, outgoing = true, body = "d", at = 4), from("e", 5, "noa"), from("f", 6, "noa"))
        val rows = build(input(chat, members = listOf("dana", "noa")))
        assertEquals(listOf("a", "c", "e"), chat.map { it.id }.filter { rows.message(it).bubble.showAuthor })
        // The same whatever part of the chat is shown: the first row shown isn't named for being first.
        assertFalse(build(input(chat, window = 1, members = listOf("dana", "noa"))).message("f").bubble.showAuthor)
        // One to one: no names.
        assertTrue(build(input(listOf(theirs("a", 1)))).message("a").bubble.showAuthor.not())
    }

    @Test
    fun theFacesAreReadMarksOwn() {
        val one = listOf(mine("a", 1, MessageStatus.READ), theirs("b", 2), mine("c", 3, MessageStatus.DELIVERED), mine("d", 4, MessageStatus.SENT), mine("e", 5, MessageStatus.PENDING))
        val rows = build(input(one))
        val expected = ReadMarks.marks(one)
        assertEquals(expected, rows.marks)
        assertEquals(ReadMarks.reaches(one), rows.reaches)
        for (m in one) {
            val row = rows.message(m.id)
            assertEquals(if (m.outgoing) expected[m.id].orEmpty() else emptyList(), row.marks, m.id)
            assertEquals(ReadMarks.reaches(one)[m.id], row.bubble.reach, m.id)
        }
        assertNotNull(expected["a"])

        val g = "#x"
        val members = listOf("dana", "noa")
        val group = listOf(
            TextMessage("a", g, outgoing = true, body = "a", at = 1, readBy = mapOf("dana" to 10L, "noa" to 11L), deliveredTo = mapOf("dana" to 9L, "noa" to 9L)),
            TextMessage("b", g, outgoing = true, body = "b", at = 2, readBy = mapOf("dana" to 12L), deliveredTo = mapOf("noa" to 12L)),
            TextMessage("c", g, outgoing = true, body = "c", at = 3, status = MessageStatus.DELIVERED, deliveredTo = mapOf("dana" to 13L)),
        )
        val groupRows = build(input(group, members = members))
        val groupExpected = ReadMarks.marks(group, members)
        assertEquals(groupExpected, groupRows.marks)
        for (m in group) assertEquals(groupExpected[m.id].orEmpty(), groupRows.message(m.id).marks, m.id)
        assertEquals(ReadMarks.Reach.RECEIVED, groupRows.message("a").bubble.reach)
    }

    @Test
    fun theControllerOpensWithRowsAndWorksTheNextOutAway() = runTest {
        val chat = (1..500).map { theirs("m$it", it.toLong()) }
        val controller = ChatRowsController(words, input(chat), backgroundScope, StandardTestDispatcher(testScheduler))
        // At once, where it is made: the newest 200 and their day.
        val first = controller.currentState
        assertEquals(ChatRowsController.WINDOW + 1, first.rows.size)
        assertEquals("m500", first.rows.first().key)
        assertTrue(first.more)
        runCurrent()
        assertSame(first, controller.currentState)
        // A new message: nothing changes until the background has worked the rows out; then the rows there were stay.
        val seen = ArrayList<ChatRows>()
        val watching = controller.observe { seen += it }
        controller.show(input(chat + theirs("m501", 501)))
        assertSame(first, controller.currentState)
        runCurrent()
        val next = controller.currentState
        assertEquals("m501", next.rows.first().key)
        assertSame(first.row("m500"), next.row("m500"))
        assertEquals(listOf(first, next), seen)
        // Several changes before the background gets to them: only the last is worked out.
        controller.show(input(chat + theirs("m501", 501) + theirs("m502", 502)))
        controller.show(input(chat + theirs("m501", 501) + theirs("m502", 502) + theirs("m503", 503)))
        runCurrent()
        assertEquals("m503", controller.currentState.rows.first().key)
        assertEquals(3, seen.size)
        watching.cancel()
        controller.close()
        controller.show(input(chat))
        runCurrent()
        assertEquals("m503", controller.currentState.rows.first().key)
    }

    @Test
    fun showingOlderAddsRowsAboveAndKeepsEveryKey() = runTest {
        val chat = (1..500).map { theirs("m$it", it.toLong()) }
        val controller = ChatRowsController(words, input(chat), backgroundScope, StandardTestDispatcher(testScheduler))
        val first = controller.currentState
        // Asked twice before the rows are in: one step.
        controller.showOlder()
        controller.showOlder()
        runCurrent()
        val grown = controller.currentState
        assertEquals(ChatRowsController.WINDOW + ChatRowsController.STEP, grown.window)
        // What was shown is where it was, the very rows; the older ones are after them (above, in the list).
        val shown = first.rows.dropLast(1)
        assertEquals(shown.map { it.key }, grown.keys().take(shown.size))
        for (row in shown) assertSame(row, grown.row(row.key))
        assertTrue(grown.more)
        controller.showOlder()
        runCurrent()
        assertFalse(controller.currentState.more)
        val all = controller.currentState
        // Nothing older: asking changes nothing.
        controller.showOlder()
        runCurrent()
        assertSame(all, controller.currentState)
        // The window stays as the chat changes.
        controller.show(input(chat + theirs("m501", 501)))
        runCurrent()
        assertEquals(502, controller.currentState.rows.size)
    }
}
