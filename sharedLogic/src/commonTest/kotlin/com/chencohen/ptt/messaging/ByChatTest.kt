package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals

/** Refactor step 8: one chat's part of the "chat" and "chat/user" maps (Android's home held it, iOS its typing). */
class ByChatTest {
    private val g = Group.chatOf("g1")

    @Test
    fun viewingAndTypingUntilTheirTime() {
        val viewing = mapOf("dana" to 2_000L, "$g/dana" to 2_000L, "$g/omer" to 500L, "#g2/zoe" to 2_000L)
        assertEquals(setOf("dana"), ByChat.viewing(viewing, "dana", 1_000, group = false))
        assertEquals(emptySet(), ByChat.viewing(viewing, "dana", 2_000, group = false))
        assertEquals(setOf("dana"), ByChat.viewing(viewing, g, 1_000, group = true))
        assertEquals(listOf("dana"), ByChat.typing(viewing, g, 1_000, group = true))
        assertEquals(listOf("dana"), ByChat.typing(viewing, "dana", 1_000, group = false))
    }

    @Test
    fun draftsWhileFreshCaretsAndReplies() {
        val reply = ReplyRef("m1")
        val drafts = mapOf(
            "dana" to Draft("hi", 1_000, 1, 2, reply),
            "$g/dana" to Draft("yo", 1_000),
            "$g/omer" to Draft("old", 1_000 - Draft.FRESH_MS, 0, 3, reply),
        )
        assertEquals(listOf<Pair<String?, String>>(null to "hi"), ByChat.drafts(drafts, "dana", 2_000, group = false))
        assertEquals(emptyList(), ByChat.drafts(drafts, "dana", 1_000 + Draft.FRESH_MS, group = false))
        assertEquals(listOf<Pair<String?, String>>("dana" to "yo"), ByChat.drafts(drafts, g, 2_000, group = true))
        assertEquals(mapOf("" to (1 to 2)), ByChat.carets(drafts, "dana", group = false))
        assertEquals(mapOf("omer" to (0 to 3)), ByChat.carets(drafts, g, group = true))
        assertEquals(mapOf("" to reply), ByChat.replies(drafts, "dana", group = false))
        assertEquals(mapOf("omer" to reply), ByChat.replies(drafts, g, group = true))
    }
}
