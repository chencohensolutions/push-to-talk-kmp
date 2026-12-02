package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A reply sent from a writing box: the box's chip is the reply's, under one key, so it turns into it in place. */
class ReplyBoxHandoverTest {
    private val words = object : ChatWords {
        override fun dayOf(at: Long): Long = 0
        override fun dayLabel(day: Long): String = "day"
        override fun time(at: Long): String = "t$at"
    }

    private fun theirs(id: String, at: Long) = TextMessage(id, "sharon", outgoing = false, body = id, at = at)
    private fun mine(id: String, at: Long, to: String, body: String) = TextMessage(id, "sharon", outgoing = true, body = body, at = at, replyTo = ReplyRef(to, ""))

    private fun input(messages: List<TextMessage>, sent: List<SentBox>) = ChatRowsInput(
        messages = messages, window = 200, members = null, hiddenReaders = emptySet(), predicted = emptyMap(), keepVoice = false, keepVideo = false,
        ownClip = null, ownStartedAt = null, talkerClip = null, playingClip = null, playingLive = false, liveElsewhere = false, drafts = emptyList(),
        liveEdits = emptyMap(), suggestCall = false, now = 1_000_000, sentBoxes = sent,
    )

    private val box = SentBox("box/a", "a", "", "see you", 50_000)

    @Test
    fun sentBoxShowsAsMyChipInItsThread() {
        val rows = ChatRows.build(input(listOf(theirs("a", 1_000)), listOf(box)), words, null)
        val d = rows.threadDrafts.single()
        assertEquals("box/a", d.draft.key)
        assertTrue(d.draft.mine)
        assertEquals("a", d.row)
        assertEquals("see you", d.draft.text)
        // Not hinted at as someone writing in a thread.
        assertTrue(rows.threadHints(emptySet(), null).isEmpty())
    }

    @Test
    fun theReplyTakesTheBoxsKeyAndKeepsItAfterwards() {
        val chat = listOf(theirs("a", 1_000), mine("r", 50_200, "a", "see you"))
        val landed = ChatRows.build(input(chat, listOf(box)), words, null)
        assertEquals("box/a", landed.chipKey("r"))
        assertTrue(landed.threadDrafts.isEmpty())
        // The box is let go of by the screen: the key stays.
        val after = ChatRows.build(input(chat, emptyList()), words, landed)
        assertEquals("box/a", after.chipKey("r"))
    }

    @Test
    fun otherWordsOrAnEarlierReplyDoNotTakeIt() {
        val chat = listOf(theirs("a", 1_000), mine("r0", 2_000, "a", "see you"), mine("r1", 50_200, "a", "something else"))
        val rows = ChatRows.build(input(chat, listOf(box)), words, null)
        assertEquals("r0", rows.chipKey("r0"))
        assertEquals("r1", rows.chipKey("r1"))
        assertEquals(1, rows.threadDrafts.size)
    }

    @Test
    fun aBoxThatStartsALaterPartKeepsItsRow() {
        val chat = listOf(theirs("a", 1_000), mine("r0", 1_500, "a", "first"), theirs("b", 3_000))
        val sending = ChatRows.build(input(chat, listOf(box)), words, null)
        val head = assertIs<ChatRow.Piece>(sending.row("part@box/a"))
        assertEquals(listOf("box/a"), head.live.map { it.key })
        val landedChat = chat + mine("r", 50_200, "a", "see you")
        val landed = ChatRows.build(input(landedChat, listOf(box)), words, sending)
        val part = assertNotNull(landed.timeline.pieces.firstOrNull { it.replies.first().id == "r" })
        assertEquals("part@box/a", landed.partKey(part))
        assertEquals("part@box/a", assertIs<ChatRow.Piece>(landed.row("part@box/a")).key)
        assertFalse(landed.threadDrafts.any { it.draft.key == "box/a" })
    }
}

class MessagePagePendingTest {
    private fun theirs(id: String, at: Long) = TextMessage(id, "sharon", outgoing = false, body = id, at = at)
    private fun mine(id: String, at: Long, to: String, body: String) = TextMessage(id, "sharon", outgoing = true, body = body, at = at, replyTo = ReplyRef(to, ""))
    private val box = SentBox("page/", "a", "", "see you", 50_000)

    private fun runs(chat: List<TextMessage>, pending: SentBox?) =
        MessagePage.of(chat, Replies(chat), "a", listOfNotNull(pending))!!.entries.filterIsInstance<MessagePage.Run>()

    @Test
    fun aFirstReplyIsARunOfItsOwnUntilItLandsThenInTheSameSlot() {
        val before = runs(listOf(theirs("a", 1_000)), box)
        assertEquals(1, before.size)
        assertEquals(listOf(box), before.single().pending)
        val after = runs(listOf(theirs("a", 1_000), mine("r", 50_200, "a", "see you")), box)
        assertEquals(1, after.size)
        assertEquals(emptyList(), after.single().pending)
        assertEquals(listOf("r"), after.single().replies.map { it.id })
    }

    @Test
    fun aReplyThatJoinsTheLatestRunEndsIt() {
        val chat = listOf(theirs("a", 1_000), mine("r0", 2_000, "a", "first"))
        val runs = runs(chat, box)
        assertEquals(1, runs.size)
        assertEquals(listOf(box), runs.single().pending)
        assertEquals(listOf("r0"), runs.single().replies.map { it.id })
    }

    @Test
    fun aReplyAfterOtherMessagesStartsALaterRun() {
        val chat = listOf(theirs("a", 1_000), mine("r0", 2_000, "a", "first"), theirs("b", 3_000))
        val runs = runs(chat, box)
        assertEquals(2, runs.size)
        assertEquals(emptyList(), runs[0].pending)
        assertEquals(listOf(box), runs[1].pending)
        assertTrue(runs[1].replies.isEmpty())
    }
}
