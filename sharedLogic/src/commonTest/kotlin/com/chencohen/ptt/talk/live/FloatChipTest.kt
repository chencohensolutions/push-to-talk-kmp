package com.chencohen.ptt.talk.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Their pill for ten seconds after their voice, with Push to answer (2026-12-22, hen). */
class FloatChipTest {
    private fun theirs(chat: String, user: String = chat) = RowItem(chat, user, 1, false, false, false, 1_000, 0, false)
    private fun mine(chat: String) = RowItem(chat, "", 0, true, false, false, 1_000, 0, false)
    private val never: (String) -> Boolean = { false }

    @Test
    fun theirVoiceEndingLeavesAChipForTenSeconds() {
        val chips = FloatChip()
        assertNull(chips.update(listOf(theirs("testbot")), 1_000, drawer = false, inCall = never, blocked = never), "a pill while they talk")
        val chip = assertNotNull(chips.update(emptyList(), 5_000, drawer = false, inCall = never, blocked = never))
        assertEquals(ChipItem("testbot", "testbot", 5_000), chip)
        assertEquals(10_000L, FloatChip.SHOW_MS)
        assertEquals(chip, chips.update(emptyList(), 5_000 + FloatChip.SHOW_MS - 1, drawer = false, inCall = never, blocked = never))
        assertNull(chips.update(emptyList(), 5_000 + FloatChip.SHOW_MS, drawer = false, inCall = never, blocked = never), "it leaves after 10 s")
        assertNull(chips.update(emptyList(), 20_000, drawer = false, inCall = never, blocked = never), "and stays gone")
    }

    @Test
    fun aNewVoiceGrowsItBackIntoThePillAndEndsInANewChip() {
        val chips = FloatChip()
        chips.update(listOf(theirs("testbot")), 1_000, false, never, never)
        assertNotNull(chips.update(emptyList(), 2_000, false, never, never))
        assertNull(chips.update(listOf(theirs("testbot")), 3_000, false, never, never), "the pill again")
        assertEquals(6_000L, chips.update(emptyList(), 6_000, false, never, never)?.since, "a fresh 10 s")
    }

    @Test
    fun aSwipeUpPutsItAwayUntilTheirNextVoice() {
        val chips = FloatChip()
        chips.update(listOf(theirs("testbot")), 1_000, false, never, never)
        assertNotNull(chips.update(emptyList(), 2_000, false, never, never))
        chips.away()
        assertNull(chips.update(emptyList(), 3_000, false, never, never))
        chips.update(listOf(theirs("testbot")), 4_000, false, never, never)
        assertNotNull(chips.update(emptyList(), 5_000, false, never, never))
    }

    @Test
    fun notWhileTheDrawerIsOpenOrTheChatIsBlocked() {
        val chips = FloatChip()
        chips.update(listOf(theirs("testbot")), 1_000, false, never, never)
        assertNull(chips.update(emptyList(), 2_000, drawer = true, inCall = never, blocked = never), "the drawer has the chat")
        assertNull(chips.update(emptyList(), 3_000, drawer = false, inCall = never, blocked = never), "and it doesn't come back after")
        chips.update(listOf(theirs("testbot")), 4_000, false, never, never)
        assertNull(chips.update(emptyList(), 5_000, false, never) { it == "testbot" }, "on screen, swiped away or hung up")
    }

    @Test
    fun myOwnPushLeavesNoChipAndAnotherVoiceTakesItsPlace() {
        val chips = FloatChip()
        chips.update(listOf(mine("testbot")), 1_000, false, never, never)
        assertNull(chips.update(emptyList(), 2_000, false, never, never), "mine is no reply to wait for")
        chips.update(listOf(theirs("testbot")), 3_000, false, never, never)
        assertNotNull(chips.update(emptyList(), 4_000, false, never, never))
        assertNull(chips.update(listOf(theirs("testbot2")), 5_000, false, never, never), "another chat's pill takes the row")
        assertEquals("testbot2", chips.update(emptyList(), 6_000, false, never, never)?.chat, "then its own chip, the newest")
    }

    @Test
    fun myHeldAnswerStopsItsTimeAndAFreshTenSecondsFollow() {
        val chips = FloatChip()
        fun at(now: Long, row: List<RowItem> = emptyList()) = chips.update(row, now, false, never, never)
        at(1_000, listOf(theirs("testbot")))
        at(2_000)
        chips.hold(true)
        assertTrue(assertNotNull(at(11_900)).holding, "its time stands still while held")
        assertNotNull(at(30_000, listOf(mine("testbot"))), "however long I talk")
        chips.hold(false)
        assertTrue(assertNotNull(at(30_100, listOf(mine("testbot")))).holding, "my last words still go out")
        val after = assertNotNull(at(30_200))
        assertEquals(30_200L, after.since)
        assertTrue(after.sentShown(30_300))
        assertFalse(after.sentShown(30_200 + FloatChip.SENT_MS))
        assertNotNull(at(40_199))
        assertNull(at(40_200))
    }

    @Test
    fun aTapOnItsPushSaysNothingWasSent() {
        val chips = FloatChip()
        chips.update(listOf(theirs("testbot")), 1_000, false, never, never)
        chips.update(emptyList(), 2_000, false, never, never)
        chips.hold(true)
        chips.update(listOf(mine("testbot")), 3_000, false, never, never)
        chips.hold(false, send = false)
        assertEquals(0L, chips.update(emptyList(), 3_100, false, never, never)?.repliedAt)
    }

    @Test
    fun myHandsFreeTakesItsPlace() {
        val chips = FloatChip()
        chips.update(listOf(theirs("testbot")), 1_000, false, never, never)
        chips.update(emptyList(), 2_000, false, never, never)
        assertNull(chips.update(listOf(mine("testbot").copy(handsFree = true)), 3_000, false, never, never))
    }

    @Test
    fun whatTheCameraShowsByItselfDoesNotFloat() {
        val all = FloatingView.NONE.copy(row = listOf(theirs("dana"), theirs("film")), rowChat = "film", calls = listOf("film", "dana"), chip = ChipItem("film", "film", 1))
        val left = all.without("film")
        assertEquals(listOf("dana"), left.row.map { it.chat })
        assertEquals("dana", left.rowChat)
        assertEquals(listOf("dana"), left.calls)
        assertEquals(null, left.chip)
        assertEquals(all, all.without(null))
        assertEquals(false, FloatingView.NONE.copy(row = listOf(theirs("film")), rowChat = "film").without("film").showing)
    }
}
