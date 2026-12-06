package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RepliesTest {
    private fun text(id: String, at: Long, reply: ReplyRef? = null, media: MediaContent? = null) =
        TextMessage(id, "dana", outgoing = false, body = id, at = at, replyTo = reply, media = media)

    @Test
    fun repliesGoUnderTheirMessageOrPicture() {
        val pictures = MediaContent("m", 1, "", listOf(AttachmentContent(id = "p1", kind = MediaKind.IMAGE), AttachmentContent(id = "p2", kind = MediaKind.IMAGE)))
        val messages = listOf(
            text("m", 1, media = pictures),
            text("a", 2, ReplyRef("m", "p2")),
            text("b", 3, ReplyRef("m")),
            text("c", 4, ReplyRef("m", "p2")),
            // A picture taken out since: the whole message's.
            text("d", 5, ReplyRef("m", "gone")),
            // Its message isn't here (not loaded): in the flow.
            text("e", 6, ReplyRef("old")),
        )
        val replies = Replies(messages)
        assertEquals(listOf("a", "c"), replies.of("m", "p2").map { it.id })
        assertEquals(listOf("b", "d"), replies.of("m").map { it.id })
        assertEquals(4, replies.count("m"))
        assertEquals(setOf("a", "b", "c", "d"), replies.inThread)
        assertNull(replies.rootOf(messages.last()))
        assertEquals("m", replies.rootOf(messages[1]))
        assertEquals(listOf("a", "c"), Replies.shown(replies.of("m", "p2"), open = false).map { it.id })
        val many = (1..5).map { text("r$it", 10L + it, ReplyRef("m")) }
        assertEquals(listOf("r4", "r5"), Replies.shown(many, open = false).map { it.id })
        assertEquals(5, Replies.shown(many, open = true).size)
        assertTrue(Replies(listOf(text("x", 1, ReplyRef("x")))).inThread.isEmpty(), "a message can't answer itself")
    }

    @Test
    fun talkInTheMiddleOfAThreadDoesntSplitIt() {
        // 2026-11-30, hen: "I want somehow that voice calls will not split threads".
        fun push(id: String, at: Long) = TextMessage(id, "dana", outgoing = true, body = "", at = at, clip = Clip(id, "key", ClipKind.BURST, durationMs = 2_000))
        fun voice(id: String, at: Long) = TextMessage(id, "dana", outgoing = true, body = "", at = at, clip = Clip(id, "key", ClipKind.VOICE, durationMs = 2_000))
        val messages = listOf(
            text("old", 1),
            text("r0", 2, ReplyRef("old")),
            push("p1", 3),
            text("r1", 4, ReplyRef("old")),
            text("a", 5),
            text("r2", 6, ReplyRef("old")),
            push("p2", 7),
            push("p3", 8),
            text("r3", 9, ReplyRef("old")),
            voice("v", 10),
            text("r4", 11, ReplyRef("old")),
        )
        val t = Replies(messages).timeline(messages)
        // The pushes are passed over: r0 and r1 stay under their message, r2 and r3 are one piece; a voice message
        // still starts a new one.
        assertEquals(setOf("r0", "r1"), t.kept)
        assertEquals(listOf(listOf("r2", "r3"), listOf("r4")), t.pieces.map { p -> p.replies.map { it.id } })
    }

    @Test
    fun laterRepliesComeDownAsPieces() {
        val messages = listOf(
            text("old", 1),
            text("r0", 2, ReplyRef("old")),
            text("a", 3),
            text("r1", 4, ReplyRef("old")),
            text("r2", 5, ReplyRef("old")),
            text("b", 6),
            text("r3", 7, ReplyRef("old")),
        )
        val t = Replies(messages).timeline(messages)
        assertEquals(setOf("r0"), t.kept)
        assertEquals(listOf(listOf("r1", "r2"), listOf("r3")), t.pieces.map { p -> p.replies.map { it.id } })
        assertEquals(listOf(4L, 7L), t.pieces.map { it.at })
        assertEquals(2, t.piecesOf("old", "").size)
    }

    @Test
    fun twoThreadsInterleave() {
        val messages = listOf(
            text("x", 1),
            text("y", 2),
            text("z", 3),
            text("x1", 4, ReplyRef("x")),
            text("y1", 5, ReplyRef("y")),
            text("y2", 6, ReplyRef("y")),
            text("x2", 7, ReplyRef("x")),
        )
        val t = Replies(messages).timeline(messages)
        assertEquals(listOf(listOf("x1"), listOf("y1", "y2"), listOf("x2")), t.pieces.map { p -> p.replies.map { it.id } })
    }

    @Test
    fun aPicturesThreadIsItsOwn() {
        val messages = listOf(
            text("m", 1, media = MediaContent("m", 1, "", listOf(AttachmentContent(id = "p1", kind = MediaKind.IMAGE), AttachmentContent(id = "p2", kind = MediaKind.IMAGE)))),
            text("w1", 2, ReplyRef("m")),
            text("p1a", 3, ReplyRef("m", "p1")),
            text("x", 4),
            text("w2", 5, ReplyRef("m")),
            text("p1b", 6, ReplyRef("m", "p1")),
        )
        val t = Replies(messages).timeline(messages)
        // The whole message's thread and the picture's each get their own piece.
        assertEquals(setOf("w1", "p1a"), t.kept)
        assertEquals(listOf("w2"), t.piecesOf("m", "").flatMap { p -> p.replies.map { it.id } })
        assertEquals(listOf("p1b"), t.piecesOf("m", "p1").flatMap { p -> p.replies.map { it.id } })
        assertEquals(listOf("", "p1"), t.pieces.map { it.item })
    }

    @Test
    fun aReplyJoinsItsThreadsLatestRunOnlyWhenNothingCameAfterIt() {
        // Nothing after the message: under it. A message after it: a later part of its own.
        val alone = listOf(text("m", 1))
        assertTrue(Replies(alone).joinsLatest(alone, "m", ""))
        val after = alone + text("x", 2)
        assertFalse(Replies(after).joinsLatest(after, "m", ""))
        // Its replies' run is the last thing: joins it (another thread's or other picture's replies count as after).
        val run = after + text("r1", 3, ReplyRef("m"))
        assertTrue(Replies(run).joinsLatest(run, "m", ""))
        val other = run + text("o", 4, ReplyRef("x"))
        assertFalse(Replies(other).joinsLatest(other, "m", ""))
        // Talk after it doesn't cut the thread.
        val talk = run + TextMessage("p", "dana", outgoing = false, body = "", at = 5, clip = Clip("p", "key", ClipKind.BURST, durationMs = 2_000))
        assertTrue(Replies(talk).joinsLatest(talk, "m", ""))
    }

    @Test
    fun aPushShownAsABubbleSplitsAThreadAsAMessageDoes() {
        // hen's chat with Sharon (2026-12-06): a reply, two pushes of hen's kept for Sharon (bubbles), a reply.
        fun kept(id: String, at: Long) = TextMessage(id, "sharon", outgoing = true, body = "", at = at, status = MessageStatus.DELIVERED, clip = Clip(id, "key", ClipKind.BURST, durationMs = 2_000, kept = true, keptBlobs = listOf("b$id")))
        fun mine(id: String, at: Long, reply: ReplyRef? = null) = TextMessage(id, "sharon", outgoing = true, body = id, at = at, status = MessageStatus.DELIVERED, replyTo = reply)
        val messages = listOf(mine("m", 1), mine("r1", 2, ReplyRef("m")), kept("p1", 3), kept("p2", 4), mine("r2", 5, ReplyRef("m")))
        val replies = Replies(messages)
        val t = replies.timeline(messages)
        assertEquals(setOf("r1"), t.kept)
        assertEquals(listOf("r2"), t.pieces.flatMap { p -> p.replies.map { it.id } })
        // Before r2, a reply sent then starts a later part, below the pushes.
        val before = messages.dropLast(1)
        assertFalse(Replies(before).joinsLatest(before, "m", ""))
        // Her phone has everything: the dashed face is after the later part, the chat's end, below the pushes.
        val places = ReadMarks.inThreads(ReadMarks.places(messages), replies, t)
        assertEquals(listOf(ReadMarks.foot("r2")), places.filter { !it.read }.map { it.host })
        // A missed push of theirs splits too; a push heard live (a line, not a bubble) still doesn't.
        val missed = TextMessage("p", "sharon", outgoing = false, body = "", at = 3, clip = Clip("p", "key", ClipKind.BURST, durationMs = 2_000, missed = true))
        assertFalse(Replies.isTalk(missed))
        assertTrue(Replies.isTalk(missed.copy(clip = missed.clip!!.copy(missed = false))))
        // A push kept by the chat's keep switch is a bubble too: it splits where the chat says so.
        val heard = listOf(mine("m", 1), mine("r1", 2, ReplyRef("m")), missed.copy(clip = missed.clip!!.copy(missed = false)), mine("r2", 4, ReplyRef("m")))
        assertTrue(Replies(heard).timeline(heard).pieces.isEmpty())
        assertEquals(listOf("r2"), Replies(heard) { it.clip != null }.timeline(heard).pieces.flatMap { p -> p.replies.map { it.id } })
    }
}
