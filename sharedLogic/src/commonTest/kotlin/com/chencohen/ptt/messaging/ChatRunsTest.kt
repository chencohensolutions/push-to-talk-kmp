package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals

class ChatRunsTest {
    private val min = 60_000L
    private val day = 24 * 60 * min
    private val words = object : ChatWords {
        override fun dayOf(at: Long): Long = at - at % day
        override fun dayLabel(day: Long): String = "day " + day / this@ChatRunsTest.day
        override fun time(at: Long): String = "t$at"
    }
    private val family = Group.chatOf("family")

    private fun by(who: String, id: String, at: Long, chat: String = family) =
        TextMessage(id, chat, outgoing = who == "me", body = id, at = at, author = if (who == "me") "hen" else who)

    private fun rows(messages: List<TextMessage>, members: List<String>? = listOf("dana", "sharon", "avi")) = ChatRows.build(
        ChatRowsInput(
            messages = messages, window = 200, members = members, endReaders = emptySet(), predicted = emptyMap(),
            keepVoice = false, keepVideo = false, ownClip = null, ownStartedAt = null, talkerClip = null, playingClip = null, playingLive = false,
            liveElsewhere = false, drafts = emptyList(), liveEdits = emptyMap(), suggestCall = false, now = 1_000_000, unread = emptySet(),
        ),
        words, null,
    )

    /** Each message row as "id: face above below", oldest first. */
    private fun ChatRows.runs() = rows.filterIsInstance<ChatRow.Message>().reversed().map { r ->
        r.key + ":" + (if (r.bubble.showAuthor) "F" else "-") + (if (r.bubble.joinsAbove) "^" else "-") + (if (r.bubble.joinsBelow) "v" else "-")
    }

    @Test
    fun oneWritersMessagesInARowAreARunWithTheFaceOnTheFirst() {
        val chat = listOf(
            by("sharon", "s1", 1 * min), by("sharon", "s2", 2 * min), by("me", "h1", 3 * min), by("me", "h2", 4 * min),
            by("dana", "d1", 5 * min), by("avi", "a1", 6 * min), by("avi", "a2", 7 * min), by("avi", "a3", 8 * min),
        )
        assertEquals(listOf("s1:F-v", "s2:-^-", "h1:--v", "h2:-^-", "d1:F--", "a1:F-v", "a2:-^v", "a3:-^-"), rows(chat).runs())
    }

    @Test
    fun aDayLineOrAReactionEndsARun() {
        val reacted = by("dana", "d1", day - 2 * min).copy(reactions = mapOf("avi" to 1))
        val chat = listOf(reacted, by("dana", "d2", day - min), by("dana", "d3", day + min))
        assertEquals(listOf("d1:F--", "d2:F--", "d3:F--"), rows(chat).runs())
    }

    @Test
    fun oneToOneHasTheRunsWithNoFace() {
        val chat = listOf(by("dana", "d1", 1 * min, "dana"), by("dana", "d2", 2 * min, "dana"), by("me", "h1", 3 * min, "dana"))
        assertEquals(listOf("d1:--v", "d2:-^-", "h1:---"), rows(chat, members = null).runs())
    }

    @Test
    fun aLiveDraftAndTheMessageItBecameGoOnTheirWritersRun() {
        // 2026-12-19, hen: Hadar's message written with Live typing stood alone with her name, after her own message.
        fun build(messages: List<TextMessage>, drafts: List<ChatDraftLine>, previous: ChatRows?) = ChatRows.build(
            ChatRowsInput(
                messages = messages, window = 200, members = listOf("dana", "sharon", "avi"), endReaders = emptySet(), predicted = emptyMap(),
                keepVoice = false, keepVideo = false, ownClip = null, ownStartedAt = null, talkerClip = null, playingClip = null, playingLive = false,
                liveElsewhere = false, drafts = drafts, liveEdits = emptyMap(), suggestCall = false, now = 1_000_000, unread = emptySet(),
            ),
            words, previous,
        )
        val chat = listOf(by("dana", "d1", 1 * min))
        val typing = listOf(ChatDraftLine("dana", "hop", 3 to 3, null))
        val writing = build(chat, typing, null)
        val draft = writing.rows.filterIsInstance<ChatRow.LiveDraft>().single()
        // (While she writes, her own read face waits under her last message, so the draft stands apart: its own face.)
        val d1 = writing.rows.filterIsInstance<ChatRow.Message>().single()
        assertEquals(d1.bubble.joinsBelow, draft.joinsAbove)
        assertEquals(!draft.joinsAbove, draft.face)
        val landed = build(chat + by("dana", "d2", 2 * min).copy(body = "hope"), typing, writing)
        val row = landed.rows.filterIsInstance<ChatRow.Landed>().single()
        assertEquals("d2", row.message.id)
        assertEquals(true to false, row.joinsAbove to row.face)
        assertEquals(listOf("d1:F-v"), landed.runs())
        // Another writer's draft under it starts a run of its own, with its face.
        val other = build(chat + by("dana", "d2", 2 * min).copy(body = "hope"), listOf(ChatDraftLine("avi", "y", null, null)), landed)
        val avi = other.rows.filterIsInstance<ChatRow.LiveDraft>().single()
        assertEquals(false to true, avi.joinsAbove to avi.face)
        assertEquals(false, other.rows.filterIsInstance<ChatRow.Landed>().single().joinsBelow)
    }
}
