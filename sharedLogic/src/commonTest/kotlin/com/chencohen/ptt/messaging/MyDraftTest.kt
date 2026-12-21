package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** My draft as a bubble at the chat's end, and the message it becomes in its very row (MyDraft, 2026-12-21, hen). */
class MyDraftTest {
    private val day = 24 * 60 * 60_000L
    private val words = object : ChatWords {
        override fun dayOf(at: Long): Long = at - at % day
        override fun dayLabel(day: Long): String = "day " + day / this@MyDraftTest.day
        override fun time(at: Long): String = "t$at"
    }

    private fun mine(id: String, at: Long, body: String = id) = TextMessage(id, "sharon", outgoing = true, body = body, at = at, status = MessageStatus.SENT)
    private fun theirs(id: String, at: Long, read: Boolean = false) = TextMessage(id, "sharon", outgoing = false, body = id, at = at)

    private fun input(messages: List<TextMessage>, mine: MyDraft?, drafts: List<ChatDraftLine> = emptyList(), members: List<String>? = null) = ChatRowsInput(
        messages = messages, window = 200, members = members, endReaders = emptySet(), predicted = emptyMap(), keepVoice = false, keepVideo = false,
        ownClip = null, ownStartedAt = null, talkerClip = null, playingClip = null, playingLive = false, liveElsewhere = false, drafts = drafts,
        liveEdits = emptyMap(), suggestCall = false, now = 1_000_000, mine = mine,
    )

    private fun build(input: ChatRowsInput, previous: ChatRows? = null) = ChatRows.build(input, words, previous)

    @Test
    fun anEmptyBoxIsNoBubbleTheFirstCharacterIs() {
        val chat = listOf(theirs("a", 1_000), mine("b", 2_000))
        assertFalse(build(input(chat, MyDraft(""))).rows.any { it is ChatRow.LiveDraft })
        val rows = build(input(chat, MyDraft("h", 1 to 1))).rows
        val draft = assertIs<ChatRow.LiveDraft>(rows[0])
        assertTrue(draft.own)
        assertEquals("mine/0", draft.key)
        assertEquals("h", draft.text)
        assertEquals(1 to 1, draft.caret)
        // Drawn as the text message it will be: the same kind of row.
        assertEquals("text", draft.type)
    }

    @Test
    fun anOpenEmptyDraftIsABubbleAndTheNextIsARowOfItsOwn() {
        val chat = listOf(theirs("a", 1_000), mine("b", 2_000))
        val open = build(input(chat, MyDraft("", 0 to 0, open = true)))
        val empty = assertIs<ChatRow.LiveDraft>(open.rows[0])
        assertEquals("mine/0", empty.key)
        assertEquals("", empty.text)
        // Sent: the message takes the row, and an empty draft of its own comes under it.
        val typing = build(input(chat, MyDraft("hi", 2 to 2, open = true)), open)
        val sending = build(input(chat, MyDraft("", 0 to 0, "hi", open = true)), typing)
        val landed = build(input(chat + mine("m1", 3_000, "hi"), MyDraft("", 0 to 0, "hi", open = true)), sending)
        val next = build(input(chat + mine("m1", 3_000, "hi"), MyDraft("", 0 to 0, open = true)), landed)
        assertEquals("mine/1", next.rows[0].key)
        assertEquals("mine/0", next.rows[1].key)
        assertIs<ChatRow.Message>(next.rows[1])
        // Not open and empty (the box resting in the bar): no bubble.
        assertNull(build(input(chat + mine("m1", 3_000, "hi"), MyDraft("")), next).myDraft)
    }

    @Test
    fun theirFacesStayUnderMyLastMessageWithMyDraftUnderIt() {
        val read = mine("b", 2_000).copy(status = MessageStatus.READ, readAt = 2_500)
        val chat = listOf(theirs("a", 1_000), read)
        val without = build(input(chat, null))
        val with = build(input(chat, MyDraft("", 0 to 0, open = true)), without)
        assertEquals(without.marks["b"], with.marks["b"])
        assertTrue(with.marks["b"].orEmpty().any { it.read })
        // Nothing is placed under the draft.
        assertTrue(with.marks.keys.none { it.startsWith("mine/") })
    }

    @Test
    fun theMessageItBecameTakesTheDraftsVeryRow() {
        val chat = listOf(theirs("a", 1_000), mine("b", 2_000))
        val typing = build(input(chat, MyDraft("hello", 5 to 5)))
        // Sent: the box is empty, the words are on their way; the bubble stays, without its caret.
        val sending = build(input(chat, MyDraft("", null, "hello")), typing)
        val waiting = assertIs<ChatRow.LiveDraft>(sending.rows[0])
        assertEquals("mine/0", waiting.key)
        assertNull(waiting.caret)
        // The message comes, the words still held on the screen: one row, the message's, under the draft's key.
        val landed = build(input(chat + mine("m1", 3_000, "hello"), MyDraft("", null, "hello")), sending)
        val row = assertIs<ChatRow.Message>(landed.rows[0])
        assertEquals("mine/0", row.key)
        assertEquals("m1", row.bubble.message.id)
        assertEquals(1, landed.rows.count { it.key.startsWith("mine/") })
        assertTrue(landed.mineLanded("m1"))
        assertEquals("hello", landed.myLandedWords)
        // Found by its own id too.
        assertEquals(0, landed.place("m1", ""))
        // Let go of: the next draft is a row of its own, under it.
        val next = build(input(chat + mine("m1", 3_000, "hello"), MyDraft("n", 1 to 1)), landed)
        assertEquals(listOf("mine/1", "mine/0"), next.rows.take(2).map { it.key })
    }

    @Test
    fun spacesAtTheEndsAreTheSameWords() {
        val chat = listOf(theirs("a", 1_000))
        val sending = build(input(chat, MyDraft("", null, " hi ")), build(input(chat, MyDraft(" hi "))))
        val landed = build(input(chat + mine("m", 2_000, "hi"), MyDraft("", null, " hi ")), sending)
        assertEquals("mine/0", landed.rows[0].key)
    }

    @Test
    fun anOlderMessageOfMineSayingTheSameNeverTakesIt() {
        val chat = listOf(mine("old", 1_000, "ok"), theirs("a", 2_000))
        val sending = build(input(chat, MyDraft("", null, "ok")), build(input(chat, MyDraft("ok"))))
        // Their message comes first: mine isn't here yet, the old "ok" stays its own row.
        val theirsCame = build(input(chat + theirs("b", 3_000), MyDraft("", null, "ok")), sending)
        assertEquals("old", theirsCame.rows.first { it is ChatRow.Message && it.bubble.message.id == "old" }.key)
        assertIs<ChatRow.LiveDraft>(theirsCame.rows[0])
        val landed = build(input(chat + theirs("b", 3_000) + mine("new", 4_000, "ok"), MyDraft("", null, "ok")), theirsCame)
        assertEquals("mine/0", landed.rows[0].key)
        assertTrue(landed.mineLanded("new"))
        assertFalse(landed.mineLanded("old"))
    }

    @Test
    fun aPushOrADifferentTextIsNotTheDraft() {
        assertFalse(MyDraft.becomes(mine("x", 1, "other"), "hello"))
        assertFalse(MyDraft.becomes(TextMessage("x", "s", outgoing = false, body = "hello", at = 1), "hello"))
        assertFalse(MyDraft.becomes(TextMessage("x", "s", outgoing = true, body = "", at = 1, clip = Clip("x", "k", ClipKind.BURST, durationMs = 1)), ""))
        assertTrue(MyDraft.becomes(mine("x", 1, "hello"), "hello "))
    }

    @Test
    fun theirDraftIsAboveMineAndMineIsLast() {
        val chat = listOf(theirs("a", 1_000), mine("b", 2_000))
        val rows = build(input(chat, MyDraft("me"), drafts = listOf(ChatDraftLine(null, "them", null, null)))).rows
        assertTrue(assertIs<ChatRow.LiveDraft>(rows[0]).own)
        assertFalse(assertIs<ChatRow.LiveDraft>(rows[1]).own)
    }

    @Test
    fun itJoinsMyRunOnlyWithNothingBetween() {
        val chat = listOf(theirs("a", 1_000), mine("b", 2_000))
        val alone = build(input(chat, MyDraft("me"))).rows
        assertTrue(assertIs<ChatRow.LiveDraft>(alone[0]).joinsAbove)
        // Their draft between: no run.
        val between = build(input(chat, MyDraft("me"), drafts = listOf(ChatDraftLine(null, "them", null, null)))).rows
        assertFalse(assertIs<ChatRow.LiveDraft>(between[0]).joinsAbove)
        // Under their message: no run either.
        val under = build(input(listOf(mine("b", 1_000), theirs("a", 2_000)), MyDraft("me"))).rows
        assertFalse(assertIs<ChatRow.LiveDraft>(under[0]).joinsAbove)
    }

    @Test
    fun noDraftWhereTheScreenDoesntLiftIt() {
        val rows = build(input(listOf(theirs("a", 1_000)), null)).rows
        assertFalse(rows.any { it is ChatRow.LiveDraft })
    }
}
