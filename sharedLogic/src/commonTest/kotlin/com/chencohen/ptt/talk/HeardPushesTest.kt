package com.chencohen.ptt.talk

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A heard push stays in the shade as a text would, until I answer (2026-12-22, hen). */
class HeardPushesTest {
    private fun push(clip: String, chat: String = "dana", handsFree: Boolean = false, video: Boolean = false) =
        HeardPushes.Now(chat, clip, chat, video, handsFree)

    private fun HeardPushes.at(now: Long, heard: HeardPushes.Now? = null, mine: Set<String> = emptySet(), open: String? = null, floating: String? = null) =
        step(heard, mine, open, floating, now)

    @Test
    fun aHeardPushIsListedOnceItEnds() {
        val h = HeardPushes()
        assertTrue(h.at(1_000, push("a")).isEmpty(), "not while it plays")
        assertEquals(setOf("dana"), h.at(7_000))
        assertEquals(listOf(HeardPush("a", "dana", false, 1_000, 6_000)), h.of("dana"))
        h.at(8_000, push("b"))
        h.at(9_000, push("c", chat = "yoav"))
        assertEquals(listOf("a", "b"), h.of("dana").map { it.clip }, "one straight after another too")
    }

    @Test
    fun myAnswerTakesItAway() {
        val h = HeardPushes()
        h.at(1_000, push("a"))
        h.at(2_000)
        assertTrue(h.at(3_000, mine = setOf("dana")).isEmpty(), "maybe only a tap")
        assertEquals(setOf("dana"), h.at(5_000), "let go: answered")
        assertTrue(h.of("dana").isEmpty())
        h.at(6_000, push("b"))
        h.at(7_000)
        h.at(8_000, mine = setOf("dana"))
        assertEquals(setOf("dana"), h.at(8_500, mine = setOf("dana")), "or while it goes on")
    }

    @Test
    fun aQuickTapOnPushAnswersNothing() {
        // The emulator check of 2026-12-22: a tap on the pill's Push sent nothing, yet its notification went.
        val h = HeardPushes()
        h.at(1_000, push("a"))
        h.at(2_000)
        h.at(3_000, mine = setOf("dana"))
        assertTrue(h.at(3_100).isEmpty())
        h.at(9_000, mine = setOf("dana"))
        assertTrue(h.at(9_100).isEmpty(), "a second tap later neither")
        assertEquals(1, h.of("dana").size)
    }

    @Test
    fun notWhenTheChatWasOpenOrWeBothTalked() {
        val h = HeardPushes()
        h.at(1_000, push("a"), open = "dana")
        assertTrue(h.at(2_000).isEmpty())
        h.at(3_000, push("b"))
        h.at(4_000, push("b"), mine = setOf("dana"))
        assertTrue(h.at(5_000).isEmpty())
        h.at(6_000, push("c"), floating = "dana")
        assertTrue(h.at(7_000).isEmpty())
        assertTrue(h.of("dana").isEmpty())
    }

    @Test
    fun theFloatingChatAloneTakesNothingAway() {
        val h = HeardPushes()
        h.at(1_000, push("a"))
        h.at(2_000)
        assertTrue(h.at(3_000, floating = "dana").isEmpty())
        assertEquals(1, h.of("dana").size)
        assertEquals(setOf("dana"), h.at(4_000, open = "dana"))
    }

    @Test
    fun itsWordsWheneverTheyCome() {
        val h = HeardPushes()
        h.at(1_000, push("a"))
        assertEquals(null, h.words("a", "on my way"), "before it ended")
        h.at(2_000, push("b"))
        assertEquals("on my way", h.of("dana").single().text)
        h.at(3_000)
        assertEquals("dana", h.words("b", "ten minutes"))
        assertEquals(listOf("on my way", "ten minutes"), h.of("dana").map { it.text })
    }

    @Test
    fun handsFreeRenewalsAreOneLine() {
        val h = HeardPushes()
        h.at(0, push("a", handsFree = true))
        h.at(55_000)
        h.at(57_000, push("b", handsFree = true, video = true))
        h.at(60_000)
        assertEquals(listOf(HeardPush("a", "dana", true, 0, 58_000)), h.of("dana"))
        h.at(90_000, push("c", handsFree = true))
        h.at(91_000)
        assertEquals(2, h.of("dana").size, "a later one is its own")
    }

    @Test
    fun playedAgainIsNotAnotherPush() {
        val h = HeardPushes()
        h.at(1_000, push("a"))
        h.at(2_000)
        h.clear("dana")
        h.at(3_000, push("a"))
        assertTrue(h.at(4_000).isEmpty())
    }
}
