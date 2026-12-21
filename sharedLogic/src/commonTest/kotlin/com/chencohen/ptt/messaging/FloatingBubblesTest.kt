package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FloatingBubblesTest {
    private val now = 10_000_000L

    private fun message(id: String, ago: Long = 0, mine: Boolean = false, deleted: Boolean = false, clip: Clip? = null) =
        TextMessage(id = id, user = "testbot", outgoing = mine, body = id, at = now - ago, deleted = deleted, clip = clip)

    private fun ids(messages: List<TextMessage>, live: Set<String> = emptySet(), keepVoice: Boolean = false) =
        FloatingBubbles.shown(messages, now, keepVoice, keepVideo = false, live = live).map { it.id }

    @Test
    fun everythingFromTheLastFifteenMinutesMineAndTheirsOldestFirst() {
        val all = (1..6).map { message("m$it", ago = (10 - it) * 1_000L, mine = it % 2 == 0) }
        assertEquals(listOf("m1", "m2", "m3", "m4", "m5", "m6"), ids(all))
    }

    @Test
    fun theListKeepsTheNewestThirty() {
        val all = (1..40).map { message("m$it", ago = (50 - it) * 1_000L) }
        assertEquals((11..40).map { "m$it" }, ids(all))
    }

    @Test
    fun nothingFifteenMinutesOld() {
        val all = listOf(message("old", ago = 16 * 60_000L), message("edge", ago = FloatingBubbles.FRESH_MS), message("young", ago = FloatingBubbles.FRESH_MS - 1))
        assertEquals(listOf("young"), ids(all))
        assertEquals(emptyList(), ids(all.take(2)))
    }

    @Test
    fun oneTurningTooOldDropsOutThen() {
        val all = listOf(message("a", ago = 14 * 60_000L), message("b"))
        val shown = FloatingBubbles.shown(all, now, false, false, emptySet())
        val expiry = FloatingBubbles.nextExpiry(shown)!!
        assertEquals(now + 60_000L, expiry)
        assertEquals(listOf("b"), FloatingBubbles.shown(all, expiry, false, false, emptySet()).map { it.id })
        assertNull(FloatingBubbles.nextExpiry(emptyList()))
    }

    @Test
    fun deletedLiveAndUnkeptPushesAreNotBubbles() {
        val burst = Clip(id = "burst", key = "k", kind = ClipKind.BURST)
        val voice = Clip(id = "voice", key = "k", kind = ClipKind.VOICE)
        val missed = Clip(id = "missed", key = "k", kind = ClipKind.BURST, missed = true)
        val all = listOf(message("gone", deleted = true), message("b", clip = burst), message("v", clip = voice), message("x", clip = missed), message("t"))
        assertEquals(listOf("v", "x", "t"), ids(all))
        assertEquals(listOf("b", "v", "x", "t"), ids(all, keepVoice = true))
        assertEquals(listOf("b", "x", "t"), ids(all, live = setOf("voice"), keepVoice = true))
    }

    @Test
    fun theDrawerIsAtMostAShareOfTheScreenAndKeepsClearOfTheKeyboard() {
        assertEquals(1_320, FloatingBubbles.mostHeight(screen = 2_400, top = 0, keyboard = 0, gap = 24))
        assertEquals(2_400 - 0 - 1_100 - 24, FloatingBubbles.mostHeight(2_400, 0, 1_100, 24))
        assertEquals(1_320, FloatingBubbles.mostHeight(2_400, 0, 900, 24))
        assertEquals(0, FloatingBubbles.mostHeight(100, 90, 50, 24))
    }

    @Test
    fun blurClosesItOnlyWhileNotHoldingPushOrWriting() {
        assertTrue(QuickReply.closesOnBlur("", talking = false))
        assertTrue(QuickReply.closesOnBlur("  ", talking = false))
        assertFalse(QuickReply.closesOnBlur("hi", talking = false))
        assertFalse(QuickReply.closesOnBlur("", talking = true))
    }

    @Test
    fun aTouchOutsideIsTakenOnlyWhenItClosesTheDrawer() {
        // 2026-12-20, hen: "tapping outside the chat will hide the chat without passing the tap".
        assertTrue(QuickReply.outsideEats("", talking = false))
        assertFalse(QuickReply.outsideEats("half a sentence", talking = false), "written: the touch passes, it stays")
        assertFalse(QuickReply.outsideEats("", talking = true), "Push held: the touch passes")
    }

    @Test
    fun theFloatingChatCountsWhatItDidntReveal() {
        // 2026-12-10 (hen, option A): half a bubble in the list is revealed; the rest of theirs unread is the pill's.
        assertTrue(FloatingReads.shows(start = 0, end = 100, top = 50, bottom = 500))
        assertFalse(FloatingReads.shows(start = 0, end = 100, top = 51, bottom = 500))
        val m = (1..5).map { TextMessage("m$it", "dana", outgoing = false, body = "$it", at = it.toLong()) } + TextMessage("mine", "dana", outgoing = true, body = "x", at = 6)
        val unseen = FloatingReads.unseen(m, revealed = setOf("m4", "m5"))
        assertEquals(listOf("m1", "m2", "m3"), unseen.map { it.id })
        assertEquals(FloatingReads.Jump.ToItem(1), FloatingReads.jump(unseen, listed = listOf("m0", "m1", "m2")))
        assertEquals(FloatingReads.Jump.OpenChat, FloatingReads.jump(unseen, listed = listOf("m4", "m5")))
    }

    @Test
    fun closedTheDrawerListsTheNewestThreeOpenedAll() {
        val shown = (1..6).map { message("m$it", ago = (10 - it) * 1_000L) }
        assertEquals(listOf("m4", "m5", "m6"), FloatingBubbles.listed(shown, opened = false).map { it.id })
        assertEquals(3, FloatingBubbles.hidden(shown, opened = false))
        assertEquals(shown, FloatingBubbles.listed(shown, opened = true))
        assertEquals(0, FloatingBubbles.hidden(shown, opened = true))
    }

    @Test
    fun closedWithMyDraftItIsOneOfTheThree() {
        val shown = (1..6).map { message("m$it", ago = (10 - it) * 1_000L) }
        assertEquals(listOf("m5", "m6"), FloatingBubbles.listed(shown, opened = false, drafting = true).map { it.id })
        assertEquals(4, FloatingBubbles.hidden(shown, opened = false, drafting = true))
        // Sent, the message is one of the three and the draft gone: still three, nothing moves.
        assertEquals(listOf("m4", "m5", "m6"), FloatingBubbles.listed(shown, opened = false, drafting = false).map { it.id })
        assertEquals(shown, FloatingBubbles.listed(shown, opened = true, drafting = true))
        assertEquals(0, FloatingBubbles.hidden(shown, opened = true, drafting = true))
    }

    @Test
    fun threeOrFewerHideNothing() {
        val shown = (1..2).map { message("m$it") }
        assertEquals(shown, FloatingBubbles.listed(shown, opened = false))
        assertEquals(0, FloatingBubbles.hidden(shown, opened = false))
    }
}
