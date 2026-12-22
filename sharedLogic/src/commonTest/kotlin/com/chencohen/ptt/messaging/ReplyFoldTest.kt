package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReplyFoldTest {
    private val day = 24 * 60 * 60_000L
    private val words = object : ChatWords {
        override fun dayOf(at: Long): Long = at - at % day
        override fun dayLabel(day: Long): String = "day"
        override fun time(at: Long): String = "t$at"
    }
    private val view = ReplyFold.Viewport(400, 800)

    private fun pic(id: String, w: Int = 1000, h: Int = 1000) = AttachmentContent(id = id, kind = MediaKind.IMAGE, width = w, height = h)
    private fun photos(id: String, at: Long, vararg items: String, caption: String = "our trip", outgoing: Boolean = true) =
        TextMessage(id, "sharon", outgoing = outgoing, body = caption, at = at, media = MediaContent(id = id, caption = caption, items = items.map { pic(it) }))
    private fun text(id: String, at: Long, body: String = "hello") = TextMessage(id, "sharon", outgoing = false, body = body, at = at)
    private fun reply(id: String, at: Long, to: String, item: String = "", body: String = id) =
        TextMessage(id, "sharon", outgoing = false, body = body, at = at, replyTo = ReplyRef(to, item))

    private fun input(messages: List<TextMessage>, viewport: ReplyFold.Viewport = view) = ChatRowsInput(
        messages = messages, window = 200, members = null, endReaders = emptySet(), predicted = emptyMap(), keepVoice = false, keepVideo = false,
        ownClip = null, ownStartedAt = null, talkerClip = null, playingClip = null, playingLive = false, liveElsewhere = false, drafts = emptyList(),
        liveEdits = emptyMap(), suggestCall = false, now = 10_000_000, viewport = viewport,
    )

    private fun build(messages: List<TextMessage>, viewport: ReplyFold.Viewport = view) = ChatRows.build(input(messages, viewport), words, null)

    /** A picture message, a reply to its picture "b" at once, then [between] short texts, then a later reply (a later part). */
    private fun chat(between: Int, long: Boolean = false): List<TextMessage> {
        val out = ArrayList<TextMessage>()
        out += photos("m", 1000, "a", "b", "c")
        out += reply("r1", 1100, "m", "b", body = "so nice")
        for (i in 0 until between) out += text("x$i", 1200L + i, if (long) "word ".repeat(200) else "hi")
        out += reply("r2", 2000, "m", "b", body = "again")
        return out
    }

    @Test
    fun closeLaterPartFoldsItsPicturesOwnSlot() {
        val rows = build(chat(between = 1))
        val fold = assertNotNull(rows.foldOf("m", "b"))
        assertEquals(2, fold.number)
        assertEquals(3, fold.pictures)
        assertFalse(fold.single)
        assertEquals("so nice · again", fold.words)
        assertEquals(rows.timeline.pieces.last().let { rows.partKey(it) }, fold.jump)
        // Only that picture's slot: the others stay. Its card holds its whole thread either way (G, 2026-12-07): the
        // first part shown folded, the later replies opened, and no tray rows under it.
        assertNull(rows.foldOf("m", "a"))
        val items = rows.rows.filterIsInstance<ChatRow.MediaItem>().associateBy { it.item.id }
        assertNotNull(items.getValue("b").fold)
        assertNull(items.getValue("a").fold)
        assertNull(items.getValue("c").fold)
        assertFalse(rows.rows.any { it is ChatRow.MediaTray && it.item == "b" })
        val card = assertNotNull(items.getValue("b").card)
        assertEquals(listOf("r1"), card.first.map { it.id })
        assertEquals(listOf("r2"), card.rest.map { it.id })
        assertEquals(1, card.after)
        assertEquals(fold.jump, card.later)
        assertEquals(listOf("r2"), card.parts.map { it.first })
        assertNull(items.getValue("a").card)
        // Their shadows fall on what touches them: a folded card has none.
        assertTrue(items.getValue("a").pictureAtTop)
        assertTrue(items.getValue("a").pictureAtEnd)
        assertFalse(items.getValue("b").pictureAtTop)
        assertFalse(items.getValue("b").pictureAtEnd)
    }

    @Test
    fun aVideosRowEndsWithItsControls() {
        val message = TextMessage("m", "dana", outgoing = true, body = "", at = 0, media = MediaContent(id = "m", items = listOf(pic("v").copy(kind = MediaKind.VIDEO))))
        val row = ChatRow.MediaItem(ChatRow.Bubble(message, showAuthor = false, reach = null, live = false, liveSince = null, time = ""), 0, trayBefore = false)
        assertTrue(row.pictureAtTop)
        assertFalse(row.pictureAtEnd)
    }

    @Test
    fun aFarLaterPartFoldsTheOriginalToo() {
        // Always minimized where the thread goes on, however far below (2026-12-02, hen 20:25): thirty long messages between.
        val rows = build(chat(between = 30, long = true))
        val fold = assertNotNull(rows.foldOf("m", "b"))
        assertEquals(rows.timeline.pieces.last().let { rows.partKey(it) }, fold.jump)
        val items = rows.rows.filterIsInstance<ChatRow.MediaItem>().associateBy { it.item.id }
        assertNotNull(items.getValue("b").fold)
        assertNull(items.getValue("a").fold)
        assertNotNull(items.getValue("b").card)
        // A text message the same.
        val texts = listOf(text("t", 1000, "the plan for friday"), reply("r1", 1100, "t")) +
            (0 until 40).map { text("x$it", 1200L + it, "word ".repeat(120)) } + reply("r2", 3000, "t")
        val textRows = build(texts)
        assertTrue(assertNotNull(textRows.foldOf("t", "")).text)
        // Its card: the first reply folded, the later one opened.
        val message = textRows.rows.filterIsInstance<ChatRow.Message>().first { it.bubble.message.id == "t" }
        val card = assertNotNull(message.card)
        assertEquals(listOf("r1"), card.first.map { it.id })
        assertEquals(listOf("r2"), card.rest.map { it.id })
    }

    @Test
    fun nothingFoldsWithoutAScreen() {
        val rows = build(chat(between = 1), ReplyFold.Viewport(0, 0))
        assertTrue(rows.folds.isEmpty())
    }

    @Test
    fun aThreadWithoutALaterPartDoesNotFold() {
        val rows = build(listOf(photos("m", 1000, "a", "b"), reply("r1", 1100, "m", "b")))
        assertTrue(rows.folds.isEmpty())
    }

    @Test
    fun eachPictureFoldsOnItsOwn() {
        val messages = chat(between = 1) + listOf(reply("r3", 2100, "m", "a", body = "a1")) +
            listOf(text("y", 2200), reply("r4", 2300, "m", "a", body = "a2"))
        val rows = build(messages.sortedBy { it.at })
        assertNotNull(rows.foldOf("m", "b"))
        assertNotNull(rows.foldOf("m", "a"))
        assertNull(rows.foldOf("m", "c"))
    }

    @Test
    fun aPictureShowsBigOnceWhenItsThreadAndItsMessagesBothGoOn() {
        // hen's chat of 2026-12-07: a reply to the picture, then a reply to the whole message (its words and its one
        // picture), each a later part; the picture showed big in both. Only the newest of them shows it big.
        fun parts(messages: List<TextMessage>) = build(messages).rows.filterIsInstance<ChatRow.Piece>().associateBy { it.item }
        val start = listOf(photos("m", 1000, "a", caption = "tell your mom"), reply("r1", 1100, "m", "a"), text("x", 1200))
        val wholeLast = parts(start + listOf(reply("r2", 1300, "m", "a", body = "yes"), text("y", 1400), reply("r3", 1500, "m", body = "i will")))
        assertTrue(wholeLast.getValue("a").latest)
        assertFalse(wholeLast.getValue("a").wide)
        assertTrue(wholeLast.getValue("").wide)
        val pictureLast = parts(start + listOf(reply("r3", 1300, "m", body = "i will"), text("y", 1400), reply("r2", 1500, "m", "a", body = "yes")))
        assertTrue(pictureLast.getValue("a").wide)
        assertFalse(pictureLast.getValue("").wide)
        // With one thread only, its latest part shows the picture big as before.
        assertTrue(parts(start + reply("r2", 1300, "m", "a")).getValue("a").wide)
    }

    @Test
    fun singlePictureHasItsOwnLine() {
        val messages = listOf(photos("m", 1000, "a", caption = ""), reply("r1", 1100, "m", "a"), text("x", 1200), reply("r2", 1300, "m", "a"))
        val fold = assertNotNull(build(messages).foldOf("m", "a"))
        assertTrue(fold.single)
        assertEquals("t1000", fold.time)
    }

    @Test
    fun wholeMessageCollapsesItsPicturesAndTheLatestPartStaysItsOwnRun() {
        val messages = listOf(photos("m", 1000, "a", "b", "c"), reply("r1", 1100, "m"), text("x", 1200), reply("r2", 1300, "m", body = "lovely"))
        val rows = build(messages)
        val fold = assertNotNull(rows.foldOf("m", ""))
        assertTrue(fold.whole)
        assertEquals(listOf("a", "b", "c"), fold.items)
        assertEquals("our trip", fold.caption)
        // The pictures stay rows (so opening them is one eased move), all hidden while folded: the card in the bottom
        // half's place hints at them and holds the whole message's thread (G for many pictures, 2026-12-07).
        val items = rows.rows.filterIsInstance<ChatRow.MediaItem>().sortedBy { it.at }
        assertEquals(listOf("a", "b", "c"), items.map { it.item.id })
        assertTrue(items.all { it.hidden && it.eases && it.fold == null })
        val bottom = assertIs<ChatRow.MediaBottom>(rows.row("m"))
        assertEquals(fold, bottom.fold)
        assertNull(bottom.thread)
        val card = assertNotNull(bottom.card)
        assertEquals(listOf("r1"), card.first.map { it.id })
        assertEquals(listOf("r2"), card.rest.map { it.id })
        assertEquals(1, card.after)
        // Its latest part shows the message whole, over its own run (2026-12-06, hen).
        val part = assertIs<ChatRow.Piece>(rows.row(fold.jump))
        assertTrue(part.showMessage)
        assertEquals(listOf("r2"), part.replies.map { it.id })
    }

    @Test
    fun openedFoldShowsThePictureAgainAndCanBeCollapsedAgain() {
        val messages = chat(between = 1)
        val opened = ChatRowsInput(
            messages, 200, null, emptySet(), emptyMap(), false, false, null, null, null, null, false, false, emptyList(), emptyMap(), false, 10_000_000, view,
            opened = setOf(ReplyFold.Fold.key("m", "b")),
        )
        val rows = ChatRows.build(opened, words, null)
        val item = rows.rows.filterIsInstance<ChatRow.MediaItem>().single { it.item.id == "b" }
        assertTrue(assertNotNull(item.fold).open)
        // Opened, the card starts with the picture and ends with its replies.
        assertTrue(item.pictureAtTop)
        assertFalse(item.pictureAtEnd)
        // Opened, the picture and the whole thread in time, a divider going down to the later part (2026-12-02, hen: "when
        // expanding it should show the image with all thread").
        // Its card has it all either way (G, 2026-12-07: opening is one move in place, no new rows).
        assertFalse(rows.rows.any { it is ChatRow.MediaTray && it.item == "b" })
        val card = assertNotNull(item.card)
        assertEquals(listOf("r1", "r2"), (card.first + card.rest).map { it.id })
        assertEquals(listOf("r2"), card.parts.map { it.first })
        // Folded, only its first part and the link down: the same card.
        val folded = build(messages).rows.filterIsInstance<ChatRow.MediaItem>().single { it.item.id == "b" }
        assertEquals(card, folded.card)
        assertEquals(listOf("r1"), card.first.map { it.id })
        assertEquals(1, card.after)
        assertNotNull(card.later)
        assertFalse(assertNotNull(build(messages).foldOf("m", "b")).open)
    }

    @Test
    fun foldedTrayIsTheFirstPartOnlyAndOpenedTheWholeThread() {
        // hen, 22:21: "it should show the first segment thread of the message with the image compacted, when expanding it
        // should show the image with all thread"; 22:26: "the first segment is the replies that replied right after the
        // message without messages outside the thread".
        val messages = listOf(
            text("t", 1000, "the plan"), reply("a1", 1100, "t"), reply("a2", 1110, "t"),
            text("x", 1200), reply("b1", 1300, "t"),
            text("y", 1400), reply("c1", 1500, "t"), reply("c2", 1510, "t"),
        )
        val rows = build(messages)
        assertNotNull(rows.foldOf("t", ""))
        val folded = assertNotNull(rows.trayOf("t", ""))
        assertEquals(listOf("a1", "a2"), folded.replies.map { it.id })
        assertTrue(folded.parts.isEmpty())
        // "↓ 3 more replies · when the next part came", going to it.
        assertEquals(3, folded.after)
        assertEquals(1300, folded.nextAt)
        val parts = rows.rows.filterIsInstance<ChatRow.Piece>().sortedBy { it.replies.first().at }
        assertEquals(parts.first().key, folded.later)
        // Opened: every reply in time, a divider for each later part; the parts below are the very same rows.
        val opened = ChatRows.build(
            ChatRowsInput(
                messages, 200, null, emptySet(), emptyMap(), false, false, null, null, null, null, false, false, emptyList(), emptyMap(), false, 10_000_000, view,
                opened = setOf(ReplyFold.Fold.key("t", "")),
            ),
            words, null,
        )
        val whole = assertNotNull(opened.trayOf("t", ""))
        assertEquals(listOf("a1", "a2", "b1", "c1", "c2"), whole.replies.map { it.id })
        assertEquals(listOf("b1", "c1"), whole.parts.map { it.first })
        assertNull(whole.later)
        assertEquals(parts, opened.rows.filterIsInstance<ChatRow.Piece>().sortedBy { it.replies.first().at })
        assertEquals(whole, (opened.row("t") as ChatRow.Message).threads[""])
        // No first part (the first reply came after other messages): folded, only the link.
        val late = build(listOf(text("t", 1000, "the plan"), text("x", 1100), reply("b1", 1200, "t"), text("y", 1300), reply("c1", 1400, "t")))
        val none = assertNotNull(late.trayOf("t", ""))
        assertTrue(none.replies.isEmpty())
        assertEquals(2, none.after)
    }

    @Test
    fun aFarWholeMessageFoldsAndItsPartKeepsItsOwnRun() {
        val messages = listOf(photos("m", 1000, "a"), reply("r1", 1100, "m")) +
            (0 until 40).map { text("x$it", 1200L + it, "word ".repeat(120)) } + reply("r2", 3000, "m")
        val rows = build(messages)
        assertTrue(assertNotNull(rows.foldOf("m", "")).whole)
        // One picture: the part shows it across the screen, as a picture's own thread's does (2026-12-06, hen).
        val part = rows.rows.filterIsInstance<ChatRow.Piece>().single()
        assertFalse(part.showMessage)
        assertTrue(part.wide)
        assertEquals(listOf("r2"), part.replies.map { it.id })
    }


    @Test
    fun boxLandsUnderTheMessageOrAtTheEnd() {
        val joins = build(listOf(photos("m", 1000, "a", "b"), reply("r1", 1100, "m", "a")))
        val under = assertNotNull(joins.boxPlace("m", "a"))
        assertTrue(under.joins)
        assertFalse(under.atEnd)
        assertEquals(ChatRow.trayKey("m", "a", 0), under.row)
        // Nothing yet under the other picture: its (empty) tray's place, nothing of the chat came after.
        assertTrue(assertNotNull(joins.boxPlace("m", "b")).joins)

        val later = build(listOf(photos("m", 1000, "a", "b"), reply("r1", 1100, "m", "a"), text("x", 1200)))
        val end = assertNotNull(later.boxPlace("m", "a"))
        assertFalse(end.joins)
        assertTrue(end.atEnd)
        assertNull(later.boxPlace("nobody", ""))
        assertNull(later.boxPlace("r1", ""))
    }

    @Test
    fun doubleTapKeepsEditAndSound() {
        assertEquals(DoubleTap.EDIT, DoubleTapRule.of(TextMessage("a", "s", outgoing = true, body = "mine", at = 1), false))
        assertEquals(DoubleTap.REPLY, DoubleTapRule.of(text("b", 1), false))
        assertEquals(DoubleTap.SOUND, DoubleTapRule.of(photos("v", 1, "a"), onVideo = true))
        assertEquals(DoubleTap.REPLY, DoubleTapRule.of(photos("p", 1, "a"), onVideo = false))
    }

    @Test
    fun messagePageHoldsTheWholeMessageUnfolded() {
        val messages = chat(between = 1) + reply("w1", 2500, "m", body = "all of it")
        val sorted = messages.sortedBy { it.at }
        val page = assertNotNull(MessagePage.of(sorted, Replies(sorted), "m"))
        assertEquals(MessagePage.Header("our trip", 3, 3), page.header)
        assertEquals(listOf("Caption", "Picture:a", "Picture:b", "Run:b", "Run:b", "Picture:c", "Run:"), page.entries.map {
            when (it) {
                is MessagePage.Picture -> "Picture:" + it.item
                is MessagePage.Run -> "Run:" + it.item
                is MessagePage.Caption -> "Caption"
            }
        })
        // r1 and r2 are two runs (a message came between them), each under its own time.
        assertEquals(listOf("r1"), page.entries.filterIsInstance<MessagePage.Run>().first().replies.map { it.id })
        assertEquals(2, page.indexOf("b"))
        assertEquals(5, page.boxIndex("b"))
        assertEquals(page.entries.size, page.boxIndex(""))
        assertEquals(2, page.boxIndex("a"))
        assertNull(MessagePage.of(sorted, Replies(sorted), "r1"))
    }

    @Test
    fun foldedOriginalKeepsItsEarlierRepliesUnderItAndThePartShowsOnlyItsOwn() {
        val rows = build(chat(between = 1))
        // The latest part is only its own run, as before.
        val part = rows.rows.filterIsInstance<ChatRow.Piece>().single()
        assertEquals(listOf("r2"), part.replies.map { it.id })
        assertEquals(1, part.before)
        // The picture's slot is its card, the earlier replies in it...
        val item = rows.rows.filterIsInstance<ChatRow.MediaItem>().single { it.item.id == "b" }
        val tray = assertNotNull(item.card)
        assertEquals(listOf("r1"), tray.first.map { it.id })
        // ... ending with the link down to the latest part ("↓ 1 more reply · time").
        assertEquals(1, tray.after)
        assertEquals(part.key, tray.later)
        assertEquals(rows.timeline.pieces.last().at, tray.nextAt)
        assertNotNull(item.fold)
    }

    @Test
    fun aCollapsedWholeMessageKeepsItsWordsAndTrayAndOneSlimLineForItsPictures() {
        val messages = listOf(photos("m", 1000, "a", "b"), reply("r1", 1100, "m"), text("x", 1200), reply("r2", 1300, "m"))
        val rows = build(messages)
        val items = rows.rows.filterIsInstance<ChatRow.MediaItem>().sortedBy { it.at }
        assertEquals(listOf(true, true), items.map { it.hidden })
        assertTrue(assertNotNull(assertIs<ChatRow.MediaBottom>(rows.row("m")).fold).whole)
        assertIs<ChatRow.MediaTop>(rows.row(ChatRow.topKey("m")))
        // Opened: the pictures show again over the same card, which now has the whole thread.
        val opened = ChatRows.build(
            ChatRowsInput(
                messages, 200, null, emptySet(), emptyMap(), false, false, null, null, null, null, false, false, emptyList(), emptyMap(), false, 10_000_000, view,
                opened = setOf(ReplyFold.Fold.key("m", "")),
            ),
            words, null,
        )
        assertEquals(listOf(false, false), opened.rows.filterIsInstance<ChatRow.MediaItem>().map { it.hidden })
        val bottom = assertIs<ChatRow.MediaBottom>(opened.row("m"))
        assertTrue(assertNotNull(bottom.fold).open)
        assertEquals(assertIs<ChatRow.MediaBottom>(rows.row("m")).card, bottom.card)
    }

    @Test
    fun aSinglePictureMessageWholeFoldKeepsItsLine() {
        val messages = listOf(photos("m", 1000, "a"), reply("r1", 1100, "m"), text("x", 1200), reply("r2", 1300, "m"))
        val rows = build(messages)
        val bottom = assertIs<ChatRow.MediaBottom>(rows.row("m"))
        assertNull(bottom.card)
        assertNotNull(bottom.thread)
        assertTrue(assertNotNull(rows.rows.filterIsInstance<ChatRow.MediaItem>().single().fold).whole)
    }

    @Test
    fun theOpenBoxIsAChipInTheTrayWhereItsReplyWillLand() {
        val open = SentBox("chat/m/b", "m", "b", "", 0)
        val inTray = ChatRows.build(input(listOf(photos("m", 1000, "a", "b"), reply("r1", 1100, "m", "b")), view).let { withBox(it, open) }, words, null)
        val d = inTray.threadDrafts.single().draft
        assertTrue(d.box)
        assertEquals(ChatRow.trayKey("m", "b", 0), inTray.rowOfDraft("chat/m/b"))
        // Nothing yet under the picture: a tray of only the box.
        val empty = ChatRows.build(withBox(input(listOf(photos("m", 1000, "a", "b")), view), open), words, null)
        assertEquals(ChatRow.trayKey("m", "b", 0), empty.rowOfDraft("chat/m/b"))
        // Other messages came after: the box starts a later part at the chat's end.
        val later = ChatRows.build(withBox(input(listOf(photos("m", 1000, "a", "b"), reply("r1", 1100, "m", "b"), text("x", 1200)), view), open), words, null)
        assertEquals("part@chat/m/b", later.rowOfDraft("chat/m/b"))
        assertTrue(assertIs<ChatRow.Piece>(later.row("part@chat/m/b")).live.single().box)
    }

    private fun withBox(i: ChatRowsInput, box: SentBox) = ChatRowsInput(
        i.messages, i.window, i.members, i.endReaders, i.predicted, i.keepVoice, i.keepVideo, i.ownClip, i.ownStartedAt, i.talkerClip, i.playingClip,
        i.playingLive, i.liveElsewhere, i.drafts, i.liveEdits, i.suggestCall, i.now, i.viewport, i.sentBoxes, box,
    )

    @Test
    fun theMessagePageHasOneBoxHoweverOftenItIsAskedFor() {
        val messages = (chat(between = 1) + reply("w1", 2500, "m", body = "all")).sortedBy { it.at }
        val page = assertNotNull(MessagePage.of(messages, Replies(messages), "m"))
        for (item in listOf("a", "b", "c", "")) {
            repeat(3) {
                val slots = page.slots(item)
                assertEquals(1, slots.count { it is MessagePage.Slot.Box }, "item $item")
                assertEquals(page.entries.size + 1, slots.size)
            }
        }
        // At the end of its thread's replies; the whole message's at the very end (the case that was drawn twice).
        assertEquals(page.boxIndex("b"), page.slots("b").indexOfFirst { it is MessagePage.Slot.Box })
        assertTrue(page.slots("").last() is MessagePage.Slot.Box)
        assertEquals(page.entries.size, page.slots(null).size)
    }

    @Test
    fun textMessageFoldsToACompactLineAndItsLatestPartShowsItWhole() {
        // 2026-12-02, hen: "make the original message compact and the last segment thread of that message with the full message and not ellipsis".
        val long = "Yes hen, all good. testbot typing a long answer that would be cut short on one line"
        val messages = listOf(text("m", 1000, long), reply("r1", 1100, "m"), text("x", 1200), reply("r2", 1300, "m", body = "again"))
        val rows = build(messages)
        val fold = assertNotNull(rows.foldOf("m", ""))
        assertTrue(fold.text)
        assertEquals(rows.timeline.pieces.last().let { rows.partKey(it) }, fold.jump)
        val message = rows.rows.filterIsInstance<ChatRow.Message>().single { it.bubble.message.id == "m" }
        assertEquals(fold, message.fold)
        val part = assertIs<ChatRow.Piece>(rows.row(fold.jump))
        assertTrue(part.fullText)
        assertEquals(listOf("r2"), part.replies.map { it.id })
        // Opened in place: the message is whole again; nothing else changes.
        val opened = ChatRowsInput(
            messages, 200, null, emptySet(), emptyMap(), false, false, null, null, null, null, false, false, emptyList(), emptyMap(), false, 10_000_000, view,
            opened = setOf(ReplyFold.Fold.key("m", "")),
        )
        val open = ChatRows.build(opened, words, null)
        assertTrue(assertNotNull(open.rows.filterIsInstance<ChatRow.Message>().single { it.bubble.message.id == "m" }.fold).open)
        // Opened in place, the latest part far below stays as it was: its words whole.
        assertTrue(assertIs<ChatRow.Piece>(open.row(fold.jump)).fullText)
        assertEquals(listOf("r1", "r2"), assertNotNull(open.trayOf("m", "")).replies.map { it.id })
    }

    @Test
    fun textMessageFarAboveItsLatestPartFoldsToo() {
        val messages = listOf(text("m", 1000), reply("r1", 1100, "m")) +
            (0 until 40).map { text("x$it", 1200L + it, "word ".repeat(120)) } + reply("r2", 3000, "m")
        val rows = build(messages)
        assertTrue(assertNotNull(rows.foldOf("m", "")).text)
        // Far above too, the message is its compact line, and its latest part has its words whole (as a picture's shows its picture).
        assertTrue(rows.rows.filterIsInstance<ChatRow.Piece>().single().fullText)
    }

    @Test
    fun voiceMessageKeepsItsHead() {
        val voice = TextMessage("m", "sharon", outgoing = false, body = "", at = 1000, clip = Clip("c", "k", ClipKind.VOICE))
        assertFalse(ReplyFold.foldsAsText(voice))
        assertTrue(ReplyFold.foldsAsText(text("t", 1)))
    }
}
