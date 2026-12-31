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
        liveEdits: Map<String, LiveEdit> = emptyMap(),
        now: Long = 1_000_000,
        box: SentBox? = null,
    ) = ChatRowsInput(
        messages = messages, window = window, members = members, endReaders = emptySet(), predicted = emptyMap(), keepVoice = false, keepVideo = keepVideo,
        ownClip = ownClip, ownStartedAt = null, talkerClip = null, playingClip = null, playingLive = false, liveElsewhere = false, drafts = drafts,
        liveEdits = liveEdits, suggestCall = suggestCall, now = now, box = box,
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
        val rows = build(input(chat, drafts = listOf(ChatDraftLine(null, "wri", null, null)), keepVideo = true, suggestCall = true))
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
    fun aMessageOfSeveralRowsLeavesTheChatAtItsEnd() {
        val chat = listOf(theirs("a", 1), mine("b", 2), theirs("c", 3))
        val was = build(input(chat))
        // The next day's video: its own row and the day's over it, both under the lowest row in view.
        val now = build(input(chat + theirs("v", day + 1)), was)
        assertEquals(2, now.index["c"])
        assertFalse(now.atEnd("c", 2), "by the new rows alone it looks scrolled up")
        assertTrue(was.atEnd("c", 2), "it was at the end as they came")
        assertTrue(was.atEnd("b", 3), "or a row from it")
        assertFalse(was.atEnd("a", 4), "scrolled up")
        assertTrue(was.atEnd("gone", 1), "a row that isn't there any more: by its place")
    }

    @Test
    fun aReceiptChangesOnlyTheRowsItTouches() {
        val chat = listOf(mine("m1", 1, MessageStatus.READ), theirs("t2", 2), mine("m3", 3, MessageStatus.READ), theirs("t4", 4), mine("m5", 5, MessageStatus.DELIVERED), theirs("t6", 6))
        val first = build(input(chat))
        // Nothing changed: every row is the one there was.
        val again = build(input(chat.toList()), first)
        first.rows.forEachIndexed { i, row -> assertSame(row, again.rows[i]) }
        // They read m3 and answered: their face sits under their answer (t4); m5 only got to their phone.
        assertEquals(listOf(true), first.message("t4").marks.map { it.read })
        assertEquals(listOf(false), first.message("m5").marks.map { it.read })
        // They read m5: its bubble's row, the rows their face leaves (t4, m5), and their answer after it (t6).
        val read = chat.map { if (it.id == "m5") it.copy(status = MessageStatus.READ, readAt = 9) else it }
        val next = build(input(read), first)
        assertEquals(first.keys(), next.keys())
        for (key in first.keys()) {
            if (key in setOf("t4", "m5", "t6")) assertNotSame(first.row(key), next.row(key), key) else assertSame(first.row(key), next.row(key), key)
        }
        assertTrue(next.message("t4").marks.isEmpty())
        assertTrue(next.message("m5").marks.isEmpty())
        assertEquals(listOf(true, false), next.message("t6").marks.map { it.read })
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
    fun pushesInsideAThreadShowAfterItsPieceAsOneRow() {
        // 2026-11-30, hen: "I want somehow that voice calls will not split threads".
        val chat = listOf(
            theirs("pic", 1),
            theirs("x", 2),
            mine("r1", 3).copy(replyTo = ReplyRef("pic")),
            burst("b1", 4, outgoing = true),
            theirs("r2", 5).copy(replyTo = ReplyRef("pic")),
            burst("b2", 6, outgoing = false),
            mine("r3", 7).copy(replyTo = ReplyRef("pic")),
        )
        val rows = build(input(chat))
        val pieces = rows.timeline.pieces
        assertEquals(listOf(listOf("r1", "r2", "r3")), pieces.map { p -> p.replies.map { it.id } })
        // One run of both pushes, its row right after (below) the piece: newest first, so before it in the list.
        val trace = rows.keys().indexOf("trace@b1")
        assertEquals(listOf("b1", "b2"), assertIs<ChatRow.Trace>(rows.row("trace@b1")).run.map { it.id })
        val piece = rows.keys().indexOf(pieces.single().key)
        assertTrue(piece >= 0, "the piece shows: " + rows.keys())
        assertTrue(trace in 0 until piece, "the pushes' row comes after the piece: " + rows.keys())
        assertTrue(rows.keys().none { it == "trace@b2" })
    }

    @Test
    fun aDraftThatBecomesItsMessageKeepsOneKey() {
        val chat = listOf(mine("a", 1))
        val writing = build(input(chat, drafts = listOf(ChatDraftLine(null, "hel", 3 to 3, null))))
        val draft = assertIs<ChatRow.LiveDraft>(writing.rows.first())
        assertEquals("hel", draft.text)
        // The message comes while the draft is still said to be there: one row, the draft's, now the message.
        val sent = chat + theirs("b", 2).copy(body = "hello")
        val landed = build(input(sent, drafts = listOf(ChatDraftLine(null, "hel", 3 to 3, null))), writing)
        assertEquals(listOf(draft.key, "a", "day@0"), landed.keys())
        val row = assertIs<ChatRow.Landed>(landed.row(draft.key))
        assertEquals("b", row.message.id)
        assertEquals("hel", row.lastDraft)
        // The draft's end comes: still that row, the very one.
        val done = build(input(sent), landed)
        assertSame(row, done.row(draft.key))
        // What they write next is another row.
        val next = build(input(sent, drafts = listOf(ChatDraftLine(null, "and", null, null))), done)
        assertEquals(listOf("draft//1", draft.key, "a", "day@0"), next.keys())
        // A message of mine, or one with no draft before it, is a plain row.
        val plain = build(input(sent + mine("c", 3) + theirs("d", 4)), done)
        assertIs<ChatRow.Message>(plain.row("c"))
        assertIs<ChatRow.Message>(plain.row("d"))
    }

    @Test
    fun aMessageThatLandedFromADraftTakesTheWritingBoxUnderIt() {
        // 2026-12-14, hen: "when someone live typing i still can't response on the previous message".
        val chat = listOf(mine("a", 1))
        val writing = build(input(chat, drafts = listOf(ChatDraftLine(null, "hel", 3 to 3, null))))
        val draft = assertIs<ChatRow.LiveDraft>(writing.rows.first())
        val sent = chat + theirs("b", 2).copy(body = "hello")
        val landed = build(input(sent, drafts = listOf(ChatDraftLine(null, "hel", 3 to 3, null))), writing)
        assertIs<ChatRow.Landed>(landed.row(draft.key))
        // They write on (a new draft) while I open the writing box on it: it is the message's own row now, with the box under it.
        val box = SentBox("chat/b/#1", "b", "", "", 0)
        val answering = build(input(sent, drafts = listOf(ChatDraftLine(null, "and", null, null)), box = box), landed)
        assertNull(answering.row(draft.key))
        assertEquals("b", answering.rowOfDraft(box.key))
        assertEquals(listOf(box.key), answering.message("b").live.map { it.key })
        assertEquals("b", answering.boxPlace("b", "")?.row)
        // And stays so once the box has closed (no row that turns back and forth).
        val closed = build(input(sent, drafts = listOf(ChatDraftLine(null, "and", null, null))), answering)
        assertIs<ChatRow.Message>(closed.row("b"))
        // One that came without a box stays the draft's row.
        val other = build(input(sent, drafts = listOf(ChatDraftLine(null, "and", null, null))), landed)
        assertIs<ChatRow.Landed>(other.row(draft.key))
    }

    @Test
    fun aLiveDraftShowsTheClockNowAndItsMessageItsOwnTime() {
        val chat = listOf(mine("a", 1))
        // As a message's time is written: the clock's now (the input's), under their text and caret.
        val writing = build(input(chat, drafts = listOf(ChatDraftLine(null, "hel", 3 to 3, null))))
        val draft = assertIs<ChatRow.LiveDraft>(writing.rows.first())
        assertEquals("t1000000", draft.time)
        assertEquals(3 to 3, draft.caret)
        // Landed, the same row shows the message's own time, written the same way.
        val landed = build(input(chat + theirs("b", 2).copy(body = "hello"), drafts = listOf(ChatDraftLine(null, "hel", 3 to 3, null))), writing)
        assertEquals("t2", assertIs<ChatRow.Landed>(landed.row(draft.key)).time)
    }

    @Test
    fun theNextMinuteIsWhenTheClockTurns() {
        assertEquals(60_000L, ChatRows.nextMinute(0))
        assertEquals(60_000L, ChatRows.nextMinute(59_999))
        assertEquals(120_000L, ChatRows.nextMinute(60_000))
    }

    @Test
    fun aLiveDraftsTimeMovesOnAsTheMinuteTurns() = runTest {
        val chat = listOf(mine("a", 1))
        val writing = input(chat, drafts = listOf(ChatDraftLine(null, "hel", null, null)))
        // The clock starts at the input's now, 1 000 000: the minute turns at 1 020 000.
        val controller = ChatRowsController(words, writing, backgroundScope, StandardTestDispatcher(testScheduler)) { 1_000_000 + testScheduler.currentTime }
        runCurrent()
        val first = controller.currentState
        val draft = assertIs<ChatRow.LiveDraft>(first.rows.first())
        assertEquals("t1000000", draft.time)
        testScheduler.advanceTimeBy(19_999)
        runCurrent()
        assertSame(first, controller.currentState)
        testScheduler.advanceTimeBy(1)
        runCurrent()
        // Worked out again with nothing else changed: the same row (its key), the new minute; the message rows the very ones.
        val turned = controller.currentState
        val now = assertIs<ChatRow.LiveDraft>(turned.rows.first())
        assertEquals(draft.key, now.key)
        assertEquals("t1020000", now.time)
        assertSame(first.row("a"), turned.row("a"))
        // A newer input whose now is older than the turn keeps the turned time.
        controller.show(input(chat, drafts = listOf(ChatDraftLine(null, "hell", null, null))))
        runCurrent()
        assertEquals("t1020000", assertIs<ChatRow.LiveDraft>(controller.currentState.rows.first()).time)
        // And a minute on again.
        testScheduler.advanceTimeBy(60_000)
        runCurrent()
        assertEquals("t1080000", assertIs<ChatRow.LiveDraft>(controller.currentState.rows.first()).time)
        // No draft: no more turns are worked out.
        controller.show(input(chat))
        runCurrent()
        val still = controller.currentState
        testScheduler.advanceTimeBy(120_000)
        runCurrent()
        assertSame(still, controller.currentState)
        controller.close()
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
            assertEquals(expected[m.id].orEmpty(), row.marks, m.id)
            assertEquals(ReadMarks.reaches(one)[m.id], row.bubble.reach, m.id)
        }
        assertNotNull(expected["b"], "they read a and answered: their face is under b")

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
        // Mine and theirs in turn: no runs (ChatRuns), whose corners would change with the row above or below.
        val chat = (1..500).map { if (it % 2 == 0) mine("m$it", it.toLong()) else theirs("m$it", it.toLong()) }
        val controller = ChatRowsController(words, input(chat), backgroundScope, StandardTestDispatcher(testScheduler)) { 1_000_000 + testScheduler.currentTime }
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
    fun aJumpToAMessageNotShownYetShowsTheHistoryBackToIt() = runTest {
        // A message from days ago, 500 messages since, and replies to it today: a later part at the chat's end whose
        // head goes up to a message older than the newest 200 (2026-12-02, hen: the tap did nothing).
        val chat = listOf(mine("root", 1)) + (1..500).map { theirs("m$it", 10L + it) } +
            listOf(theirs("r1", 1_000).copy(replyTo = ReplyRef("root")), mine("r2", 1_001).copy(replyTo = ReplyRef("root")))
        val controller = ChatRowsController(words, input(chat), backgroundScope, StandardTestDispatcher(testScheduler)) { 1_000_000 + testScheduler.currentTime }
        val first = controller.currentState
        val part = first.rows.filterIsInstance<ChatRow.Piece>().single()
        assertEquals("root", part.up)
        assertNull(first.index[part.up])
        // The whole chat counts back to it: its own key, its top half's, one of its pictures', a part's.
        assertEquals(chat.size, first.windowFor("root"))
        assertEquals(chat.size, first.windowFor(ChatRow.topKey("root")))
        assertEquals(chat.size, first.windowFor(ChatRow.itemKey("root", "p1")))
        assertEquals(2, first.windowFor(part.key))
        assertNull(first.windowFor("nowhere"))
        assertTrue(controller.showThrough(part.up))
        runCurrent()
        val shown = controller.currentState
        assertNotNull(shown.index[part.up])
        // What was shown keeps its rows and keys; older ones only joined above.
        assertEquals(first.keys().dropLast(1), shown.keys().take(first.rows.size - 1))
        // Shown already: nothing changes; a key of no message: nothing to show.
        assertTrue(controller.showThrough(part.up))
        assertFalse(controller.showThrough("nowhere"))
        runCurrent()
        assertSame(shown, controller.currentState)
    }

    @Test
    fun showingOlderAddsRowsAboveAndKeepsEveryKey() = runTest {
        // Mine and theirs in turn: no runs (ChatRuns), whose corners would change with the row above or below.
        val chat = (1..500).map { if (it % 2 == 0) mine("m$it", it.toLong()) else theirs("m$it", it.toLong()) }
        val controller = ChatRowsController(words, input(chat), backgroundScope, StandardTestDispatcher(testScheduler)) { 1_000_000 + testScheduler.currentTime }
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

    @Test
    fun aDraftWrittenInAThreadShowsInItsThread() {
        // Nothing came after the message: its reply will stay under it, so the draft is at its tray's end (a tray of
        // its own with no replies yet).
        val chat = listOf(theirs("b", 1), mine("a", 2))
        fun writing(to: String, item: String = "", who: String? = null) = listOf(ChatDraftLine(who, "su", null, ReplyRef(to, item)))
        val first = build(input(chat, drafts = writing("a")))
        assertEquals(listOf("a", "b", "day@0"), first.keys(), "not at the chat's end")
        assertTrue(first.drafts.isEmpty())
        val live = first.message("a").live.single()
        assertEquals("su", live.text)
        assertEquals(ThreadDraft(live, "a", "", "a"), first.threadDrafts.single())
        assertTrue(first.message("b").live.isEmpty())
        // With a later part: at the end of the latest part, not under the message; a reply's reply is the same thread.
        val parts = listOf(mine("a", 1), theirs("b", 2)) + reply("r1", 3, "a") + theirs("c", 4) + reply("r2", 5, "a")
        val later = build(input(parts, drafts = writing("r1")))
        assertTrue(later.message("a").live.isEmpty())
        assertEquals("su", assertIs<ChatRow.Piece>(later.row("more@r2")).live.single().text)
        assertEquals("more@r2", later.threadDrafts.single().row)
        // A long latest part: its last row.
        val long = parts + (6..14).map { reply("x$it", it.toLong(), "a") }
        val longRows = build(input(long, drafts = writing("a")))
        assertTrue(assertIs<ChatRow.Piece>(longRows.row("more@r2")).live.isEmpty())
        assertEquals(1, assertIs<ChatRow.PieceTray>(longRows.row("more@r2/1")).live.size)
        // What it answers isn't in the chat, or its row isn't shown: at the chat's end, as before.
        val away = build(input(chat, drafts = writing("gone")))
        assertEquals("draft//0", away.rows.first().key)
        assertTrue(away.threadDrafts.isEmpty())
        val older = listOf(theirs("o1", 1)) + (2..5).map { reply("o$it", it.toLong(), "o1") }
        val unshown = build(input(older, window = 2, drafts = writing("o1")))
        assertEquals("draft//0", unshown.rows.first().key)
        assertNull(unshown.threadDrafts.single().row)
        assertEquals(listOf("su"), unshown.draftsIn("o1", "").map { it.text }, "its page still shows it")
        // A group: each in their own place.
        val group = build(input(chat, members = listOf("dana", "noa"), drafts = writing("a", who = "dana") + ChatDraftLine("noa", "hi", null, null)))
        assertEquals("draft/noa/0", group.rows.first().key)
        assertEquals("dana", group.message("a").live.single().who)
    }

    @Test
    fun aDraftOnAPictureShowsUnderThatPicture() {
        val chat = listOf(pictures("m", 1, "p1", "p2"))
        val rows = build(input(chat, drafts = listOf(ChatDraftLine(null, "nice", null, ReplyRef("m", "p1")))))
        // No replies yet: a tray of the draft alone under the picture, which the next picture's top meets.
        val tray = assertIs<ChatRow.MediaTray>(rows.row(ChatRow.trayKey("m", "p1", 0)))
        assertTrue(tray.replies.isEmpty())
        assertEquals("nice", tray.live.single().text)
        assertTrue(assertIs<ChatRow.MediaItem>(rows.row(ChatRow.itemKey("m", "p2"))).trayBefore)
        assertEquals(listOf("m", ChatRow.itemKey("m", "p2"), ChatRow.trayKey("m", "p1", 0), ChatRow.itemKey("m", "p1"), ChatRow.topKey("m"), "day@0"), rows.keys())
        // The whole message's: in its bottom half.
        val whole = build(input(chat, drafts = listOf(ChatDraftLine(null, "nice", null, ReplyRef("m", "")))))
        assertEquals(1, assertIs<ChatRow.MediaBottom>(whole.row("m")).live.size)
        // With replies: at the end of the tray's last row, which keeps its key as the reply comes.
        val replied = chat + reply("r1", 2, "m", "p1")
        val more = build(input(replied, drafts = listOf(ChatDraftLine(null, "and", null, ReplyRef("m", "p1")))))
        assertEquals(1, assertIs<ChatRow.MediaTray>(more.row(ChatRow.trayKey("m", "p1", 0))).live.size)
    }

    @Test
    fun aDraftInAThreadLandsInTheThread() {
        val chat = listOf(mine("a", 1))
        val writing = build(input(chat, drafts = listOf(ChatDraftLine(null, "sure", null, ReplyRef("a")))))
        assertEquals(1, writing.message("a").live.size)
        // The reply comes while the draft is still said: it is in the thread, the draft no more; no row at the chat's end.
        val sent = chat + reply("r", 2, "a").copy(body = "sure")
        val landed = build(input(sent, drafts = listOf(ChatDraftLine(null, "sure", null, ReplyRef("a")))), writing)
        assertFalse(landed.landed("r"))
        assertEquals(listOf("a", "day@0"), landed.keys())
        assertTrue(landed.message("a").live.isEmpty())
        assertEquals(listOf("r"), landed.message("a").threads.getValue("").replies.map { it.id })
    }

    @Test
    fun aDraftWhoseReplyStartsALaterPartIsThatPartAtTheChatsEnd() {
        // Messages came after the thread: its reply will be a later part of its own at the chat's end, so the draft is
        // that part there (its head, then the draft), not under the message.
        val chat = listOf(mine("a", 1), theirs("b", 2))
        fun writing(text: String = "su") = listOf(ChatDraftLine(null, text, null, ReplyRef("a")))
        val writing = build(input(chat, drafts = writing()))
        assertEquals(listOf("part@draft//0", "b", "a", "day@0"), writing.keys())
        assertTrue(writing.message("a").live.isEmpty())
        val part = assertIs<ChatRow.Piece>(writing.row("part@draft//0"))
        assertTrue(part.replies.isEmpty())
        assertEquals("su", part.live.single().text)
        assertTrue(part.latest)
        assertEquals("a", part.earlier)
        assertEquals(0, part.before)
        assertEquals("part@draft//0", writing.threadDrafts.single().row)
        // Talk after it doesn't count: its reply would stay under the message.
        val talk = build(input(listOf(mine("a", 1), burst("p", 2, outgoing = false)), drafts = writing()))
        assertEquals(1, talk.message("a").live.size)
        // It lands: the part keeps the draft's row, and the reply's chip the draft's key.
        val sent = chat + reply("r", 3, "a").copy(body = "sure")
        val landed = build(input(sent, drafts = writing()), writing)
        assertEquals(listOf("part@draft//0", "b", "a", "day@0"), landed.keys())
        val piece = assertIs<ChatRow.Piece>(landed.row("part@draft//0"))
        assertEquals(listOf("r"), piece.replies.map { it.id })
        assertTrue(piece.live.isEmpty())
        assertEquals("draft//0", landed.chipKey("r"))
        assertEquals("part@draft//0", landed.partKey(landed.timeline.pieces.single()))
        // The message's own tray links down to it by that key.
        assertEquals(listOf("part@draft//0"), landed.message("a").threads.getValue("").parts.map { it.key })
        // The next reply written now joins that part: at its end.
        val next = build(input(sent, drafts = writing("and")), build(input(sent), landed))
        assertEquals(1, assertIs<ChatRow.Piece>(next.row("part@draft//0")).live.size)
        assertEquals("part@draft//0", next.threadDrafts.single().row)
    }

    @Test
    fun aDraftPartAfterAnEarlierDayHasTodaysLineOverIt() {
        // The chat's newest is from yesterday (the input's now is 1 000 000, on day 0): today's line over the draft
        // part, the very row its reply's part has under it when it lands.
        val now = 1_000_000L + day
        fun at(i: ChatRowsInput) = i.at(now)
        val chat = listOf(mine("a", 1), theirs("b", 2))
        val drafts = listOf(ChatDraftLine(null, "su", null, ReplyRef("a")))
        val writing = build(at(input(chat, drafts = drafts)))
        assertEquals(listOf("part@draft//0", "day@$day", "b", "a", "day@0"), writing.keys())
        assertEquals("day 1", assertIs<ChatRow.Day>(writing.row("day@$day")).label)
        val landed = build(at(input(chat + reply("r", day + 5, "a").copy(body = "su"), drafts = drafts)), writing)
        assertEquals(listOf("part@draft//0", "day@$day", "b", "a", "day@0"), landed.keys())
        assertSame(writing.row("day@$day"), landed.row("day@$day"))
        // The same day: no line.
        assertEquals(listOf("part@draft//0", "b", "a", "day@0"), build(input(chat, drafts = drafts)).keys())
    }

    @Test
    fun aReplyThatWasTheirDraftHereDoesntLookUnread() {
        val chat = listOf(mine("a", 1))
        val drafts = listOf(ChatDraftLine(null, "sure", null, ReplyRef("a")))
        val writing = build(input(chat, drafts = drafts))
        val r = reply("r", 2, "a").copy(body = "sure")
        val landed = build(input(chat + r, drafts = drafts), writing)
        assertFalse(r.read)
        assertFalse(landed.looksUnread(r), "watched as it was written: not bold")
        // One that wasn't a draft here does, until it is read; mine never does.
        val other = reply("o", 3, "a")
        val done = build(input(chat + r), landed)
        val more = build(input(chat + r + other), done)
        assertTrue(more.looksUnread(other))
        assertFalse(more.looksUnread(other.copy(read = true)))
        assertFalse(more.looksUnread(reply("m", 4, "a", outgoing = true)))
        assertFalse(more.looksUnread(r))
    }

    @Test
    fun aLaterPartThatADraftStartsIsTheThreadsLatest() {
        // An earlier part with a picture's thread: while a draft starts the next part, that one is the latest (it has
        // the picture), as it will be when the reply comes.
        val chat = listOf(pictures("m", 1, "p1"), theirs("b", 2), reply("r1", 3, "m", "p1"), theirs("c", 4))
        val before = build(input(chat))
        assertTrue(assertIs<ChatRow.Piece>(before.row("more@r1")).wide)
        val rows = build(input(chat, drafts = listOf(ChatDraftLine(null, "su", null, ReplyRef("m", "p1")))), before)
        val old = assertIs<ChatRow.Piece>(rows.row("more@r1"))
        assertFalse(old.latest)
        assertFalse(old.wide)
        val part = assertIs<ChatRow.Piece>(rows.row("part@draft//0"))
        assertTrue(part.wide)
        assertEquals("more@r1", part.earlier)
        assertEquals(1, part.before)
        assertEquals(ChatRow.itemKey("m", "p1"), part.up)
    }

    @Test
    fun aDraftJoiningATrayLandsAsItsChip() {
        // Kept under the message: the reply's chip keeps the draft's key; no part of its own.
        val chat = listOf(mine("a", 1))
        val writing = build(input(chat, drafts = listOf(ChatDraftLine(null, "sure", null, ReplyRef("a")))))
        val key = writing.message("a").live.single().key
        val landed = build(input(chat + reply("r", 2, "a").copy(body = "sure"), drafts = listOf(ChatDraftLine(null, "sure", null, ReplyRef("a")))), writing)
        assertEquals(key, landed.chipKey("r"))
        assertTrue(landed.timeline.pieces.isEmpty())
        // A reply that wasn't a draft here keeps its own id.
        assertEquals("x", landed.chipKey("x"))
        // A reply in a thread other than the draft's: no key of the draft's.
        val elsewhere = build(input(listOf(mine("a", 1), mine("z", 2)), drafts = listOf(ChatDraftLine(null, "sure", null, ReplyRef("z")))))
        val other = build(input(listOf(mine("a", 1), mine("z", 2), reply("r", 3, "a").copy(body = "sure"))), elsewhere)
        assertEquals("r", other.chipKey("r"))
    }

    @Test
    fun theChatsBottomHintsAtADraftInAThreadOutOfView() {
        val chat = listOf(theirs("b", 1), mine("a", 2))
        val rows = build(input(chat, drafts = listOf(ChatDraftLine(null, "su", null, ReplyRef("a")))))
        assertEquals(listOf("a"), rows.threadHints(setOf("b"), null).map { it.row })
        assertTrue(rows.threadHints(setOf("a", "b"), null).isEmpty(), "in view: no hint")
        assertTrue(rows.threadHints(emptySet(), ReplyRef("a", "")).isEmpty(), "its page is open: it is there")
        assertEquals(1, rows.threadHints(emptySet(), ReplyRef("b", "")).size)
        assertEquals(listOf("su"), rows.draftsIn("a", "").map { it.text })
        assertTrue(rows.draftsIn("b", "").isEmpty())
        // A plain draft is at the end: never hinted at.
        assertTrue(build(input(chat, drafts = listOf(ChatDraftLine(null, "su", null, null)))).threadHints(emptySet(), null).isEmpty())
    }

    @Test
    fun aDraftInAThreadKeepsTheMinuteTurning() = runTest {
        val chat = listOf(mine("a", 1))
        val controller = ChatRowsController(words, input(chat, drafts = listOf(ChatDraftLine(null, "su", null, ReplyRef("a")))), backgroundScope, StandardTestDispatcher(testScheduler)) { 1_000_000 + testScheduler.currentTime }
        runCurrent()
        assertEquals("t1000000", controller.currentState.message("a").live.single().time)
        testScheduler.advanceTimeBy(20_000)
        runCurrent()
        assertEquals("t1020000", controller.currentState.message("a").live.single().time)
        controller.close()
    }

    private fun pictures(id: String, at: Long, vararg items: String) =
        TextMessage(id, "sharon", outgoing = true, body = "", at = at, media = MediaContent(id = id, items = items.map { AttachmentContent(id = it, kind = MediaKind.IMAGE) }))
    private fun reply(id: String, at: Long, to: String, item: String = "", outgoing: Boolean = false) =
        TextMessage(id, "sharon", outgoing = outgoing, body = id, at = at).copy(replyTo = ReplyRef(to, item))

    /**
     * What was on screen is still there, in the same order: the list keeps its place by the first row in view's key.
     * (The rows are of the newest messages, a set number of them: as new ones come, the oldest shown give way, far
     * above what is in view, where older ones are asked for long before the scroll gets there.)
     */
    private fun assertKeepsPlace(before: ChatRows, after: ChatRows) {
        val were = before.keys().toSet()
        val still = after.keys().toSet()
        assertEquals(before.keys().filter { it in still }, after.keys().filter { it in were })
        val gone = before.keys().filter { it !in still }
        assertTrue(gone.all { before.index.getValue(it) >= before.rows.size - 8 }, "gone: $gone")
    }

    /** Pictures of one message, each with the second it was taken at (0: not known). */
    private fun taken(id: String, at: Long, vararg pictures: Pair<String, Long>, mainAt: Map<String, Long> = emptyMap()) =
        pictures(id, at, *pictures.map { it.first }.toTypedArray()).let { m ->
            m.copy(media = m.media!!.copy(items = m.media.items.mapIndexed { i, item -> item.copy(takenAt = pictures[i].second * 1_000, mainAt = mainAt[item.id] ?: 0) }))
        }

    @Test
    fun picturesTakenCloseTogetherAreOneRow() {
        // Two groups with one alone between them; replies to one of each group's.
        val chat = listOf(
            taken("pics", 1, "a" to 100, "b" to 160, "c" to 220, "d" to 5_000, "e" to 9_000, "f" to 9_100, mainAt = mapOf("f" to 7)),
            reply("r1", 2, "pics", "b"), reply("r2", 3, "pics", "e"),
            theirs("z", 20),
            reply("r3", 30, "pics", "b"),
        )
        val rows = build(input(chat))
        assertEquals(
            listOf("more@r3", "z", "pics", "pics/tray/e/0", "pics/item/e", "pics/item/d", "pics/tray/b/0", "pics/item/a", "pics/top", "day@0"),
            rows.keys(),
        )
        rows.rows.forEachIndexed { i, row -> assertEquals(i, rows.index[row.key]) }
        val first = assertIs<ChatRow.MediaItem>(rows.row("pics/item/a"))
        assertEquals(com.chencohen.ptt.media.PictureGroup(0, 2, 0), first.pictures)
        assertEquals(listOf("a", "b", "c"), first.items.map { it.id })
        assertEquals(setOf("b"), first.replied)
        assertEquals("media/group", first.type)
        assertFalse(first.pictureAtEnd, "its strip is under it")
        val alone = assertIs<ChatRow.MediaItem>(rows.row("pics/item/d"))
        assertNull(alone.pictures)
        assertTrue(alone.trayBefore, "the strip over it reaches it")
        val last = assertIs<ChatRow.MediaItem>(rows.row("pics/item/e"))
        assertEquals(5, last.pictures?.main)
        // Each picture leads to the row it is in, and a jump says which one must be the big one there.
        assertSame(first, rows.row("pics/item/c"))
        assertEquals(rows.index["pics/item/a"], rows.place("pics", "c"))
        assertEquals("pics/item/b", assertIs<ChatRow.Piece>(rows.row("more@r3")).up)
        assertEquals("pics/item/a" to "b", rows.pictureIn("pics/item/b")?.let { it.first.key to it.second })
        assertEquals("pics/item/e" to "e", rows.pictureIn("pics/tray/e/0")?.let { it.first.key to it.second })
        assertNull(rows.pictureIn("pics/item/d"))
        assertNull(rows.pictureIn("pics"))
        assertNull(rows.pictureIn("nowhere"))

        // Another main picture: only that group's row is a new one, under the key it had.
        val message = chat[0]
        val chosen = message.copy(media = message.media!!.copy(items = message.media.items.map { if (it.id == "c") it.copy(mainAt = 9) else it }))
        val after = build(input(listOf(chosen) + chat.drop(1)), rows)
        assertEquals(rows.keys(), after.keys())
        assertEquals(2, assertIs<ChatRow.MediaItem>(after.row("pics/item/a")).pictures?.main)
    }

    @Test
    fun aPictureOfAGroupDoesntFoldByItself() {
        val chat = listOf(taken("pics", 1, "a" to 100, "b" to 160, "c" to 9_000), reply("r1", 2, "pics", "b"), reply("r2", 3, "pics", "c"), theirs("z", 20), reply("r3", 30, "pics", "b"), reply("r4", 31, "pics", "c"))
        val rows = build(ChatRowsInput(
            messages = chat, window = 200, members = null, endReaders = emptySet(), predicted = emptyMap(), keepVoice = false, keepVideo = false,
            ownClip = null, ownStartedAt = null, talkerClip = null, playingClip = null, playingLive = false, liveElsewhere = false, drafts = emptyList(),
            liveEdits = emptyMap(), suggestCall = false, now = 1_000_000, viewport = ReplyFold.Viewport(400, 800),
        ))
        assertNull(rows.foldOf("pics", "b"))
        assertNull(assertIs<ChatRow.MediaItem>(rows.row("pics/item/b")).card)
        // Its whole thread is under the group, as an opened one's is; the one alone folds as always.
        assertEquals(listOf("r1", "r3"), assertIs<ChatRow.MediaTray>(rows.row("pics/tray/b/0")).replies.map { it.id })
        assertNotNull(rows.foldOf("pics", "c"))
        assertNotNull(assertIs<ChatRow.MediaItem>(rows.row("pics/item/c")).card)
    }

    @Test
    fun aPictureMessageIsARowForEachPart() {
        val chat = listOf(theirs("a", 1), pictures("pics", 2, "p1", "p2")) +
            (1..8).map { reply("r$it", 2L + it, "pics", "p1") } +
            reply("w1", 11, "pics") +
            theirs("z", 20) +
            reply("r9", 30, "pics", "p1")
        val rows = build(input(chat))
        assertEquals(
            listOf("more@r9", "z", "pics", "pics/item/p2", "pics/tray/p1/1", "pics/tray/p1/0", "pics/item/p1", "pics/top", "a", "day@0"),
            rows.keys(),
        )
        assertEquals(rows.keys().size, rows.keys().toSet().size)
        rows.rows.forEachIndexed { i, row -> assertEquals(i, rows.index[row.key]) }
        // One message: its rows share it, and only its top has room above it.
        val parts = rows.rows.filterIsInstance<ChatRow.MediaPart>()
        assertEquals(6, parts.size)
        assertTrue(parts.all { it.group == "pics" })
        assertEquals(listOf("pics/top"), parts.filter { it.spaceAbove }.map { it.key })
        assertTrue(rows.rows.filter { it !is ChatRow.MediaPart }.all { it.spaceAbove && it.group == it.key })
        // The replies to a picture, six to a row, oldest first; the later part's divider is in the row its first reply is in.
        val first = assertIs<ChatRow.MediaTray>(rows.row("pics/tray/p1/0"))
        val second = assertIs<ChatRow.MediaTray>(rows.row("pics/tray/p1/1"))
        assertEquals((1..6).map { "r$it" }, first.replies.map { it.id })
        assertEquals(listOf("r7", "r8", "r9"), second.replies.map { it.id })
        assertTrue(first.opens && !first.closes && !second.opens && second.closes)
        assertTrue(first.parts.isEmpty())
        assertEquals(listOf("more@r9"), second.parts.map { it.key })
        // The picture after one with replies starts where they end.
        assertFalse(assertIs<ChatRow.MediaItem>(rows.row("pics/item/p1")).trayBefore)
        assertTrue(assertIs<ChatRow.MediaItem>(rows.row("pics/item/p2")).trayBefore)
        assertEquals("p2", assertIs<ChatRow.MediaItem>(rows.row("pics/item/p2")).item.id)
        // The whole message's thread is in its bottom half, whose key is the message's.
        val bottom = assertIs<ChatRow.MediaBottom>(rows.row("pics"))
        assertEquals(listOf("w1"), bottom.thread?.replies?.map { it.id })
        assertEquals("media/bottom+tray", bottom.type)
        // A jump from the later part goes to the picture's own row; a reply's pill too.
        val piece = assertIs<ChatRow.Piece>(rows.row("more@r9"))
        assertEquals("pics/item/p1", piece.up)
        assertEquals("pics/item/p1", piece.earlier)
        assertEquals(rows.index["pics/item/p1"], rows.place("pics", "p1"))
        assertEquals(rows.index["pics"], rows.place("pics", ""))
        assertEquals(rows.index["a"], rows.place("a", ""))
        assertNull(rows.place("gone", ""))
        // Deleted, it is one plain row again.
        val deleted = build(input(chat.map { if (it.id == "pics") it.copy(deleted = true) else it }), rows)
        assertIs<ChatRow.Message>(deleted.row("pics"))
        assertNull(deleted.row("pics/top"))
    }

    @Test
    fun aReplyToAPictureChangesOnlyItsTraysLastRow() {
        val chat = listOf(pictures("pics", 2, "p1", "p2")) + (1..7).map { reply("r$it", 2L + it, "pics", "p1") } + theirs("z", 20)
        val first = build(input(chat))
        // One more reply, under the picture (before the next message came): the tray's last row has it.
        val more = chat.dropLast(1) + reply("r8", 10, "pics", "p1") + chat.last()
        val next = build(input(more), first)
        assertEquals(first.keys(), next.keys())
        for (key in first.keys()) {
            if (key == "pics/tray/p1/1") assertNotSame(first.row(key), next.row(key), key) else assertSame(first.row(key), next.row(key), key)
        }
        // The row fills, then another comes under it: every row there was keeps its key and its place.
        val full = more.dropLast(1) + (9..13).map { reply("r$it", 2L + it, "pics", "p1") } + more.last()
        val filled = build(input(full), next)
        assertKeepsPlace(next, filled)
        assertEquals(listOf("z", "pics", "pics/item/p2", "pics/tray/p1/2", "pics/tray/p1/1", "pics/tray/p1/0", "pics/item/p1", "pics/top", "day@0"), filled.keys())
        assertSame(first.row("pics/tray/p1/0"), filled.row("pics/tray/p1/0"))
        // A receipt: the rows are the message's, so all of them, and no other.
        val read = build(input(full.map { if (it.id == "pics") it.copy(status = MessageStatus.READ, readAt = 50) else it }), filled)
        assertEquals(filled.keys(), read.keys())
        for (key in filled.keys()) {
            // z too: they read the picture, then wrote z, so their face moves under z.
            if (key.startsWith("pics") || key == "z") assertNotSame(filled.row(key), read.row(key), key) else assertSame(filled.row(key), read.row(key), key)
        }
    }

    @Test
    fun aLongLaterPartIsSeveralRows() {
        val chat = listOf(mine("root", 1), theirs("a", 2)) + (1..14).map { reply("r$it", 10L + it, "root", outgoing = it == 13) } + theirs("z", 40) + reply("s1", 50, "root")
        val rows = build(input(chat))
        assertEquals(listOf("more@s1", "z", "more@r1/2", "more@r1/1", "more@r1", "a", "root", "day@0"), rows.keys())
        val head = assertIs<ChatRow.Piece>(rows.row("more@r1"))
        val middle = assertIs<ChatRow.PieceTray>(rows.row("more@r1/1"))
        val last = assertIs<ChatRow.PieceTray>(rows.row("more@r1/2"))
        assertEquals((1..6).map { "r$it" }, head.replies.map { it.id })
        assertEquals((7..12).map { "r$it" }, middle.replies.map { it.id })
        assertEquals(listOf("r13", "r14"), last.replies.map { it.id })
        assertTrue(head.more && head.spaceAbove && !middle.spaceAbove && !last.spaceAbove)
        assertEquals(listOf("more@r1", "more@r1", "more@r1"), listOf(head.group, middle.group, last.group))
        // What ends the part is on its last row: the link to the thread's later replies, and my last reply's faces.
        assertTrue(last.closes && !middle.closes)
        assertEquals(1, last.after)
        assertEquals("more@s1", last.later)
        assertEquals(0, middle.after)
        assertNull(head.mineLast)
        assertNull(middle.mineLast)
        assertEquals("r13", last.mineLast)
        // A short one is one row, as it was.
        val short = assertIs<ChatRow.Piece>(rows.row("more@s1"))
        assertFalse(short.more)
        assertEquals(listOf("s1"), short.replies.map { it.id })
        assertEquals("root", short.up)
        assertEquals("more@r1", short.earlier)
    }

    @Test
    fun nothingOnScreenChangesPlaceAsTheChatGrows() {
        val old = (1..300).map { i -> if (i % 3 == 0) mine("m$i", i * 1_000L) else theirs("m$i", i * 1_000L) }
        val chat = old + pictures("pics", 400_000, "p1", "p2") + reply("r1", 400_001, "pics", "p1") + theirs("n1", 401_000) + mine("n2", 402_000, MessageStatus.DELIVERED)
        val first = build(input(chat, window = 50))
        assertTrue(first.more)
        // Older history joins: above, nothing between the rows there were.
        val grown = build(input(chat, window = 250), first)
        assertKeepsPlace(first, grown)
        assertEquals(first.keys().dropLast(1), grown.keys().take(first.rows.size - 1), "grown")
        for (row in first.rows) assertSame(row, grown.row(row.key), row.key)
        // A receipt: no key changes.
        val read = build(input(chat.map { if (it.id == "n2") it.copy(status = MessageStatus.READ, readAt = 403_000) else it }, window = 250), grown)
        assertEquals(grown.keys(), read.keys())
        // A reply to an old message comes down as a part of its own, and one to a picture as another: rows are added, none moves.
        val replied = chat + reply("x1", 403_000, "m200") + reply("x2", 404_000, "pics", "p1")
        val pieces = build(input(replied, window = 250), read)
        assertKeepsPlace(read, pieces)
        assertEquals(listOf("more@x2", "more@x1"), pieces.keys().take(2))
        assertEquals(setOf("more@x2", "more@x1"), pieces.keys().toSet() - read.keys().toSet())
        // The same with less history shown, where the old message has no row: the window counts messages, so the
        // newest of the rows there were give way at its far end only.
        assertKeepsPlace(first, build(input(replied, window = 50), first))
        // A new message at the end: one row more, before all the others.
        val sent = build(input(replied + mine("n3", 405_000), window = 250), pieces)
        assertKeepsPlace(pieces, sent)
        assertEquals("n3", sent.keys().first())
        // A push-to-talk run that gets one more burst keeps its row.
        val talk = replied + burst("b1", 406_000, outgoing = false)
        val one = build(input(talk, window = 250), pieces)
        val two = build(input(talk + burst("b2", 407_000, outgoing = true), window = 250), one)
        assertKeepsPlace(one, two)
        assertEquals("trace@b1", two.keys().first())
        assertEquals(one.keys().take(20), two.keys().take(20))
    }

    @Test
    fun theOldestRowShownStaysAsNewMessagesCome() = runTest {
        val chat = (1..500).map { theirs("m$it", it.toLong()) }
        val controller = ChatRowsController(words, input(chat), backgroundScope, StandardTestDispatcher(testScheduler)) { 1_000_000 + testScheduler.currentTime }
        val first = controller.currentState
        val oldest = first.keys().dropLast(1).last()
        var all = chat
        var before = first
        // New messages, a reply that comes down as a part of its own, a receipt: each row there was is still there, in
        // its order, the oldest too.
        val steps = listOf<(List<TextMessage>) -> List<TextMessage>>(
            { it + theirs("n1", 501) },
            { it + mine("n2", 502) + theirs("n3", 503) },
            { it + reply("x1", 504, "m450") },
            { list -> list.map { m -> if (m.id == "n2") m.copy(status = MessageStatus.READ, readAt = 505) else m } },
            { it + reply("x2", 506, "m450") },
        )
        for (step in steps) {
            all = step(all)
            controller.show(input(all))
            runCurrent()
            val after = controller.currentState
            assertNotSame(before, after)
            val still = after.keys().toSet()
            assertTrue(before.keys().all { it in still }, "gone: ${before.keys().filter { it !in still }}")
            assertEquals(before.keys(), after.keys().filter { it in before.keys().toSet() })
            assertNotNull(after.row(oldest))
            before = after
        }
        assertEquals(listOf("more@x1", "n3", "n2", "n1", "m500"), before.keys().take(5))
        assertEquals(listOf("x1", "x2"), assertIs<ChatRow.Piece>(before.row("more@x1")).replies.map { it.id })
        // Older ones asked for after that: a whole step more, above.
        controller.showOlder()
        runCurrent()
        assertKeepsPlace(before, controller.currentState)
        assertEquals(before.rows.size + ChatRowsController.STEP, controller.currentState.rows.size)
    }

    /** Sharon's pictures, sent before their caption (MediaContent.quiet), at [at]. */
    private fun firstPictures(id: String, at: Long) =
        TextMessage(id, "sharon", outgoing = false, body = "📷", at = at, media = MediaContent(id = id, items = listOf(AttachmentContent(id = "p", kind = MediaKind.IMAGE)), quiet = true))

    private fun ChatRows.bottom(id: String) = assertIs<ChatRow.MediaBottom>(row(id))

    @Test
    fun theirOpenCaptionIsALiveDraftWithTheTimeNow() {
        val chat = listOf(theirs("a", 1), firstPictures("pics", 1_000_000))
        // Open, nothing written yet: a caret and the clock's time, no word of "writing".
        val open = build(input(chat, now = 1_030_000))
        val caption = assertNotNull(open.bottom("pics").caption)
        assertEquals("", caption.text)
        assertNull(caption.caret)
        assertEquals("t1030000", caption.time)
        assertEquals(true, open.bottom("pics").bubble.message.media?.quiet)
        assertEquals(1_120_000L, open.captionClosesAt)
        // Their words as they write them, with their caret; the box stays open two minutes from the last.
        val writing = build(input(chat, liveEdits = mapOf("pics" to LiveEdit("the s", 1_100_000, 5, 5)), now = 1_150_000))
        val words = assertNotNull(writing.bottom("pics").caption)
        assertEquals("the s", words.text)
        assertEquals(5 to 5, words.caret)
        assertEquals("t1150000", words.time)
        assertEquals(1_220_000L, writing.captionClosesAt)
        // Their caption came: a message, no live draft.
        val came = chat.map { if (it.id == "pics") it.copy(media = it.media!!.copy(quiet = false, caption = "the sea"), body = "the sea") else it }
        assertNull(build(input(came, now = 1_030_000)).bottom("pics").caption)
    }

    @Test
    fun theirCaptionBoxClosesTwoMinutesAfterItsLastSign() {
        // Sharon's phone never ended it (hen's S25, 2026-11-30): two minutes on from the pictures, they are a message.
        val chat = listOf(firstPictures("pics", 1_000_000))
        val later = build(input(chat, now = 1_120_000))
        assertNull(later.bottom("pics").caption, "no box, no typing")
        assertEquals(false, later.bottom("pics").bubble.message.media?.quiet, "solid, as any message of theirs")
        assertEquals(false, later.messages.single().media?.quiet)
        assertNull(later.captionClosesAt)
        // Hours later, after a restart (nothing but the kept message): the same.
        assertEquals(false, build(input(chat, now = 1_000_000 + 5 * 60 * 60_000L)).bottom("pics").bubble.message.media?.quiet)
        // With words that came, kept with their time: open two minutes from those, then closed with them.
        val written = listOf(chat.single().copy(media = chat.single().media!!.copy(caption = "the sea"), captionAt = 1_100_000))
        assertNotNull(build(input(written, now = 1_150_000)).bottom("pics").caption)
        val closed = build(input(written, now = 1_220_000)).bottom("pics").bubble.message
        assertEquals(false, closed.media?.quiet)
        assertEquals("the sea", closed.media?.caption)
        assertEquals("the sea", closed.body)
    }

    @Test
    fun myOwnOpenCaptionBoxIsNeverClosedByTheClock() {
        val mineHere = firstPictures("pics", 1_000_000).copy(outgoing = true, captionHere = true)
        val rows = build(input(listOf(mineHere), now = 1_000_000 + 60 * 60_000L))
        assertEquals(true, rows.bottom("pics").bubble.message.media?.quiet, "this phone's own box ends it")
        assertNull(rows.bottom("pics").caption)
        assertNull(rows.captionClosesAt)
    }

    @Test
    fun anOpenCaptionsTimeMovesOnAndItClosesByItself() = runTest {
        val chat = listOf(firstPictures("pics", 1_000_000))
        val controller = ChatRowsController(words, input(chat), backgroundScope, StandardTestDispatcher(testScheduler)) { 1_000_000 + testScheduler.currentTime }
        runCurrent()
        assertEquals("t1000000", assertNotNull(controller.currentState.bottom("pics").caption).time)
        testScheduler.advanceTimeBy(20_000)
        runCurrent()
        assertEquals("t1020000", assertNotNull(controller.currentState.bottom("pics").caption).time, "the minute turned")
        // Nothing else comes: at two minutes the box closes on its own.
        testScheduler.advanceTimeBy(100_000)
        runCurrent()
        val closed = controller.currentState.bottom("pics")
        assertNull(closed.caption)
        assertEquals(false, closed.bubble.message.media?.quiet)
        controller.close()
    }

    /** Faces in threads (ReadMarks.inThreads, hen's thread-receipts mocks of 2026-12-06). */
    @Test
    fun facesInAThreadSitWhereTheyStop() {
        // Her case: she read my picture; my reply on it reached her phone, unread.
        val photo = pictures("p", 10, "i1").copy(status = MessageStatus.READ, readAt = 11)
        val one = build(input(listOf(photo, reply("r1", 20, "p", "i1", outgoing = true).copy(status = MessageStatus.DELIVERED, deliveredAt = 21))))
        // Not two faces under the bubble: the ringed one inside the tray over the reply, the dashed one after the thread.
        assertNull(one.marks["p"])
        assertEquals(listOf(true), one.marks[ReadMarks.threadTop("r1")]?.filter { !it.under }?.map { it.read })
        assertEquals(listOf(false), one.marks[ReadMarks.foot("p")]?.filter { !it.under }?.map { it.read })
        assertEquals(listOf(false), assertIs<ChatRow.MediaBottom>(one.row("p")).keptMarks.filter { !it.under }.map { it.read })

        // Two replies, she read the first: ringed after it in the tray, dashed after the thread.
        val two = build(input(listOf(
            photo,
            reply("r1", 20, "p", "i1", outgoing = true).copy(status = MessageStatus.READ, readAt = 30),
            reply("r2", 25, "p", "i1", outgoing = true).copy(status = MessageStatus.DELIVERED, deliveredAt = 26),
        )))
        assertEquals(listOf(true), two.marks["r1"]?.filter { !it.under }?.map { it.read })
        assertNull(two.marks[ReadMarks.threadTop("r1")])
        assertEquals(listOf(false), two.marks[ReadMarks.foot("p")]?.filter { !it.under }?.map { it.read })

        // Read it all: the thread has no faces, one ringed face after it.
        val all = build(input(listOf(
            photo,
            reply("r1", 20, "p", "i1", outgoing = true).copy(status = MessageStatus.READ, readAt = 30),
            reply("r2", 25, "p", "i1", outgoing = true).copy(status = MessageStatus.READ, readAt = 31),
        )))
        assertEquals(setOf(ReadMarks.foot("p")), all.marks.keys)
        assertEquals(listOf(true), all.marks.getValue(ReadMarks.foot("p")).filter { !it.under }.map { it.read })

        // Then a new message, which reached her too: ringed over the replies, dashed under the new message.
        val after = build(input(listOf(
            photo,
            reply("r1", 20, "p", "i1", outgoing = true).copy(status = MessageStatus.DELIVERED, deliveredAt = 30),
            mine("m", 40, MessageStatus.DELIVERED).copy(deliveredAt = 41),
        )))
        assertEquals(listOf(true), after.marks[ReadMarks.threadTop("r1")]?.filter { !it.under }?.map { it.read })
        assertEquals(listOf(false), after.marks["m"]?.filter { !it.under }?.map { it.read })
        assertNull(after.marks[ReadMarks.foot("p")])
    }

    @Test
    fun aLaterPartsFacesAreAfterItOrAfterAReplyInIt() {
        val chat = listOf(
            mine("a", 10, MessageStatus.READ).copy(readAt = 11),
            theirs("b", 20),
            reply("r1", 30, "a", outgoing = true).copy(status = MessageStatus.READ, readAt = 40),
            reply("r2", 35, "a", outgoing = true).copy(status = MessageStatus.DELIVERED, deliveredAt = 36),
        )
        val rows = build(input(chat))
        val piece = assertIs<ChatRow.Piece>(rows.row("more@r1"))
        assertEquals(ReadMarks.foot("r1"), piece.foot)
        assertEquals(listOf(false), piece.marks.filter { !it.under }.map { it.read })
        assertEquals(listOf(true), rows.marks["r1"]?.filter { !it.under }?.map { it.read })
    }

    @Test
    fun inAGroupEveryReplyIsAPlace() {
        val members = listOf("dana", "noa", "tal")
        val photo = pictures("p", 10, "i1").copy(readBy = mapOf("noa" to 11, "tal" to 11, "dana" to 11), deliveredTo = mapOf("noa" to 11, "tal" to 11, "dana" to 11))
        val chat = listOf(
            photo,
            reply("r1", 20, "p", "i1", outgoing = true).copy(readBy = mapOf("tal" to 30, "dana" to 30), deliveredTo = mapOf("noa" to 21, "tal" to 21, "dana" to 21)),
            reply("r2", 25, "p", "i1").copy(author = "dana"),
            reply("r3", 27, "p", "i1", outgoing = true).copy(readBy = mapOf("dana" to 31), deliveredTo = mapOf("noa" to 28, "dana" to 28)),
        )
        val rows = build(input(chat, members = members))
        // Noa saw the picture only, and has it all; Tal read my first reply; Dana read it all.
        assertEquals(listOf("noa" to true), rows.marks[ReadMarks.threadTop("r1")]?.map { it.who to it.read })
        assertEquals(listOf("tal" to true), rows.marks["r1"]?.filter { !it.under }?.map { it.who to it.read })
        assertEquals(setOf("dana" to true, "noa" to false), rows.marks[ReadMarks.foot("p")]?.filter { !it.under }?.map { it.who to it.read }?.toSet())
    }

    @Test
    fun aSharesLinesStandAtTheirTimes() {
        val shared = com.chencohen.ptt.location.SharedLocation(
            com.chencohen.ptt.location.Place(32.0, 34.8), until = 60, since = 10, endedAt = 45, why = com.chencohen.ptt.location.StopWhy.MET, close = mapOf("sharon" to 25L),
        )
        val chat = listOf(mine("l", 10).copy(location = shared), theirs("a", 20), theirs("b", 30), theirs("c", 50))
        val rows = build(input(chat))
        // Newest first: it ended between b and c, she came close between a and b.
        assertEquals(listOf("c", "location@l/", "b", "location@l/sharon", "a", "l"), rows.keys().filter { !it.startsWith("day@") })
        assertEquals("location", rows.row("l")?.type)
        // A line stands between two bubbles: they don't run through it.
        assertFalse(rows.message("c").bubble.joinsAbove)
        assertFalse(rows.message("a").bubble.joinsAbove, "a location doesn't run")
        // Live, nothing of its end; deleted, nothing.
        assertEquals(listOf("location@l/sharon"), build(input(listOf(chat[0].copy(location = shared.copy(endedAt = 0))))).keys().filter { it.startsWith("location@") })
        assertEquals(emptyList(), build(input(listOf(chat[0].copy(deleted = true)))).keys().filter { it.startsWith("location@") })
    }

    @Test
    fun aSharesLineAsTheNewestTakesAListAtItsEndDown() {
        val shared = com.chencohen.ptt.location.SharedLocation(com.chencohen.ptt.location.Place(32.0, 34.8), until = 60, since = 10)
        fun chat(location: com.chencohen.ptt.location.SharedLocation, vararg more: com.chencohen.ptt.messaging.TextMessage) = listOf(mine("l", 10).copy(location = location), theirs("a", 20)) + more
        val before = build(input(chat(shared)))
        val close = build(input(chat(shared.copy(close = mapOf("sharon" to 25L)))), before)
        assertEquals(before.messages.last().id, close.messages.last().id, "no new message says so")
        assertEquals("location@l/sharon", close.lineCame(before))
        assertTrue(before.atEnd(before.rows.first().key, 0))
        assertNull(build(input(chat(shared.copy(close = mapOf("sharon" to 25L)))), close).lineCame(close), "it was there")
        // Then it ends, while they write: the draft under the line doesn't hide it.
        val over = shared.copy(close = mapOf("sharon" to 25L), endedAt = 30)
        assertEquals("location@l/", build(input(chat(over), drafts = listOf(ChatDraftLine(null, "hi", null, null))), close).lineCame(close))
        // One that belongs further up, under which more was said, moves nothing; nor does a message.
        val more = build(input(chat(shared, theirs("b", 40))), before)
        assertNull(more.lineCame(before))
        assertNull(build(input(chat(over, theirs("b", 40))), more).lineCame(more))
    }
}
