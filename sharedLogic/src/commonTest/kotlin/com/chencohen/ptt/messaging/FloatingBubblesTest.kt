package com.chencohen.ptt.messaging

import com.chencohen.ptt.messaging.FloatingBubbles.Piece
import com.chencohen.ptt.messaging.FloatingBubbles.Pose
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
    fun theLastFourMineAndTheirsOldestFirst() {
        val all = (1..6).map { message("m$it", ago = (10 - it) * 1_000L, mine = it % 2 == 0) }
        assertEquals(listOf("m3", "m4", "m5", "m6"), ids(all))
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
    fun aLeftOutOneLeavesRoomForAnOlderOne() {
        val all = listOf(message("a"), message("b"), message("c"), message("d"), message("e", deleted = true))
        assertEquals(listOf("a", "b", "c", "d"), ids(all))
    }

    @Test
    fun mineAtTheEndSideOfTheChatWhicheverWayItRuns() {
        assertTrue(FloatingBubbles.onRight(mine = true, rtl = false))
        assertFalse(FloatingBubbles.onRight(mine = false, rtl = false))
        assertFalse(FloatingBubbles.onRight(mine = true, rtl = true))
        assertTrue(FloatingBubbles.onRight(mine = false, rtl = true))
    }

    private val pieces = listOf(Piece("pill", 40), Piece("a", 50), Piece("b", 60), Piece("c", 70))

    @Test
    fun theyRestFromTheTopAGapApart() {
        val rest = FloatingBubbles.rest(pieces, top = 100, gap = 8, bottom = 1_000)
        assertEquals(listOf("pill" to 100, "a" to 148, "b" to 206, "c" to 274), rest.map { it.first.key to it.second })
    }

    @Test
    fun withTooLittleRoomTheOldestGiveWayAndThePillStays() {
        assertEquals(listOf("pill", "b", "c"), FloatingBubbles.rest(pieces, top = 100, gap = 8, bottom = 300).map { it.first.key }.also { })
        assertEquals(listOf("pill"), FloatingBubbles.rest(pieces, top = 100, gap = 8, bottom = 150).map { it.first.key })
        assertEquals(emptyList(), FloatingBubbles.rest(emptyList(), 100, 8, 1_000))
    }

    @Test
    fun aFifthShiftsTheOthersUpAndTheOldestOnlyFades() {
        val before = FloatingBubbles.rest(pieces, 100, 8, 1_000).associate { it.first.key to Pose(it.second.toFloat(), 1f) }
        val after = FloatingBubbles.rest(listOf(pieces[0], pieces[2], pieces[3], Piece("d", 40)), 100, 8, 1_000)
        val moves = FloatingBubbles.move(before, after, enter = 24f).associateBy { it.key }
        val a = moves.getValue("a")
        assertTrue(a.leaves)
        assertEquals(a.from.y, a.to.y)
        assertEquals(0f, a.to.alpha)
        assertEquals(206f to 148f, moves.getValue("b").let { it.from.y to it.to.y })
        val d = moves.getValue("d")
        assertEquals(Pose(d.to.y - 24f, 0f), d.from)
        assertEquals(1f, d.to.alpha)
        assertEquals(Pose(d.to.y - 12f, 0.5f), d.at(0.5f))
        assertFalse(moves.getValue("pill").leaves)
    }
}
