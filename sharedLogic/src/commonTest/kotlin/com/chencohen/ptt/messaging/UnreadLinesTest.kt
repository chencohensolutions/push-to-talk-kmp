package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UnreadLinesTest {
    private val day = 24 * 60 * 60_000L
    private val words = object : ChatWords {
        override fun dayOf(at: Long): Long = at - at % day
        override fun dayLabel(day: Long): String = "day " + day / this@UnreadLinesTest.day
        override fun time(at: Long): String = "t$at"
    }

    private fun mine(id: String, at: Long) = TextMessage(id, "sharon", outgoing = true, body = id, at = at)
    private fun theirs(id: String, at: Long) = TextMessage(id, "sharon", outgoing = false, body = id, at = at)

    private fun rows(messages: List<TextMessage>, unread: Set<String>) = ChatRows.build(
        ChatRowsInput(
            messages = messages, window = 200, members = null, endReaders = emptySet(), predicted = emptyMap(), keepVoice = false, keepVideo = false,
            ownClip = null, ownStartedAt = null, talkerClip = null, playingClip = null, playingLive = false, liveElsewhere = false, drafts = emptyList(),
            liveEdits = emptyMap(), suggestCall = false, now = 1_000_000, unread = unread,
        ),
        words, null,
    )

    private fun ChatRows.keys() = rows.map { it.key }

    @Test
    fun oneLineOverTheFirstUnread() {
        val chat = listOf(mine("a", 1), theirs("b", 2), theirs("c", 3), theirs("d", 4))
        val rows = rows(chat, setOf("c", "d"))
        assertEquals(listOf("d", "c", "unread@c", "b", "a", "day@0"), rows.keys())
        assertEquals(ChatRow.UnreadLine("c", 2, replies = false), rows.row("unread@c"))
        assertEquals(2, rows.firstUnread)
        rows.rows.forEachIndexed { i, row -> assertEquals(i, rows.index[row.key]) }
    }

    @Test
    fun nothingUnreadNoLine() {
        val rows = rows(listOf(mine("a", 1), theirs("b", 2)), emptySet())
        assertTrue(rows.unreadLines.isEmpty())
        assertNull(rows.firstUnread)
        assertNull(rows.nextUnread(10))
    }

    @Test
    fun aReadGapSplitsRuns() {
        // b c unread, my reply and their read one between, then e f unread.
        val chat = listOf(theirs("a", 1), theirs("b", 2), theirs("c", 3), mine("x", 4), theirs("y", 5), theirs("e", 6), theirs("f", 7))
        val rows = rows(chat, setOf("b", "c", "e", "f"))
        assertEquals(listOf("f", "e", "unread@e", "y", "x", "c", "b", "unread@b", "a", "day@0"), rows.keys())
        assertEquals(listOf(2 to ChatRow.UnreadLine("e", 2, false), 7 to ChatRow.UnreadLine("b", 2, false)), rows.unreadLines)
        assertEquals(7, rows.firstUnread)
        // Reading the first run (its lowest row in view is c, at 5), the next is e's line, two below.
        assertEquals(2, rows.nextUnread(5)?.first)
        assertEquals(2, rows.unreadBelow(5))
        // Past it, none.
        assertNull(rows.nextUnread(1))
    }

    @Test
    fun aDayLineStaysOverTheUnreadLine() {
        val chat = listOf(theirs("a", 1), theirs("b", day + 1), theirs("c", day + 2))
        val rows = rows(chat, setOf("b", "c"))
        assertEquals(listOf("c", "b", "unread@b", "day@$day", "a", "day@0"), rows.keys())
    }

    @Test
    fun unreadRepliesThatCameLaterAreARunOfReplies() {
        // My message a, their reply right after it (read), then c, then two replies to a that came later: a part of
        // their own at the chat's end.
        val chat = listOf(
            mine("a", 1), theirs("r1", 2).copy(replyTo = ReplyRef("a")), mine("c", 3),
            theirs("r2", 4).copy(replyTo = ReplyRef("a")), theirs("r3", 5).copy(replyTo = ReplyRef("a")),
        )
        val rows = rows(chat, setOf("r2", "r3"))
        val line = rows.unreadLines.single()
        assertEquals(ChatRow.UnreadLine("r2", 2, replies = true), line.second)
        // Over the part, under c.
        assertEquals("c", rows.rows[line.first + 1].key)
        assertTrue(rows.rows[line.first - 1] is ChatRow.Piece)
    }

    @Test
    fun aPictureMessageIsOneMessage() {
        val pics = MediaContent(id = "m", items = listOf(AttachmentContent(id = "p1", kind = MediaKind.IMAGE), AttachmentContent(id = "p2", kind = MediaKind.IMAGE)))
        val chat = listOf(mine("a", 1), theirs("m", 2).copy(media = pics))
        val rows = rows(chat, setOf("m"))
        // The line is over its top half, not between its rows.
        val at = rows.firstUnread!!
        assertEquals(ChatRow.topKey("m"), rows.rows[at - 1].key)
        assertEquals("a", rows.rows[at + 1].key)
    }
}
