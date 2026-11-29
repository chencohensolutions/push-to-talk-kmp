package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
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
    fun aThreadStandsAtItsNewestReply() {
        val messages = listOf(
            text("old", 1),
            text("a", 2),
            text("b", 3),
            text("r1", 4, ReplyRef("old")),
            text("last", 5),
            text("r2", 6, ReplyRef("last")),
        )
        val replies = Replies(messages)
        assertEquals(listOf("a", "b", "old", "last"), replies.flow(messages).map { it.id })
        assertEquals(listOf("a", "b", "old", "r1", "last", "r2"), replies.timeline(messages).map { it.id })
        // "old" moved past a and b; "last" was still last, so it only grew.
        assertEquals(setOf("old"), replies.moved(messages))
        assertEquals(4L, replies.orderAt(messages[0]))
        assertEquals(2L, replies.orderAt(messages[1]))
    }
}
