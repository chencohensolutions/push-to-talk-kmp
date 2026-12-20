package com.chencohen.ptt.talk.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The chip after their voice, without the floating bar (2026-12-19, hen chose "C, no bar"). */
class FloatChipTest {
    private fun theirs(chat: String, user: String = chat) = RowItem(chat, user, 1, false, false, false, 1_000, 0, false)
    private fun mine(chat: String) = RowItem(chat, "", 0, true, false, false, 1_000, 0, false)
    private val never: (String) -> Boolean = { false }

    @Test
    fun theirVoiceEndingLeavesAChipForThirtySeconds() {
        val chips = FloatChip()
        assertNull(chips.update(listOf(theirs("testbot")), 1_000, drawer = false, blocked = never), "a pill while they talk")
        val chip = assertNotNull(chips.update(emptyList(), 5_000, drawer = false, blocked = never))
        assertEquals(ChipItem("testbot", "testbot", 5_000), chip)
        assertEquals(30_000L, FloatChip.SHOW_MS)
        assertEquals(chip, chips.update(emptyList(), 5_000 + FloatChip.SHOW_MS - 1, drawer = false, blocked = never))
        assertNull(chips.update(emptyList(), 5_000 + FloatChip.SHOW_MS, drawer = false, blocked = never), "it leaves after 30 s")
        assertNull(chips.update(emptyList(), 40_000, drawer = false, blocked = never), "and stays gone")
    }

    @Test
    fun aNewVoiceGrowsItBackIntoThePillAndEndsInANewChip() {
        val chips = FloatChip()
        chips.update(listOf(theirs("testbot")), 1_000, false, never)
        assertNotNull(chips.update(emptyList(), 2_000, false, never))
        assertNull(chips.update(listOf(theirs("testbot")), 3_000, false, never), "the pill again")
        assertEquals(6_000L, chips.update(emptyList(), 6_000, false, never)?.since, "a fresh 30 s")
    }

    @Test
    fun aSwipeUpPutsItAwayUntilTheirNextVoice() {
        val chips = FloatChip()
        chips.update(listOf(theirs("testbot")), 1_000, false, never)
        assertNotNull(chips.update(emptyList(), 2_000, false, never))
        chips.away()
        assertNull(chips.update(emptyList(), 3_000, false, never))
        chips.update(listOf(theirs("testbot")), 4_000, false, never)
        assertNotNull(chips.update(emptyList(), 5_000, false, never))
    }

    @Test
    fun notWhileTheDrawerIsOpenOrTheChatIsBlocked() {
        val chips = FloatChip()
        chips.update(listOf(theirs("testbot")), 1_000, false, never)
        assertNull(chips.update(emptyList(), 2_000, drawer = true, blocked = never), "the drawer has the chat")
        assertNull(chips.update(emptyList(), 3_000, drawer = false, blocked = never), "and it doesn't come back after")
        chips.update(listOf(theirs("testbot")), 4_000, false, never)
        assertNull(chips.update(emptyList(), 5_000, false) { it == "testbot" }, "on screen, swiped away or in a call")
    }

    @Test
    fun myOwnPushLeavesNoChipAndAnotherVoiceTakesItsPlace() {
        val chips = FloatChip()
        chips.update(listOf(mine("testbot")), 1_000, false, never)
        assertNull(chips.update(emptyList(), 2_000, false, never), "mine is no reply to wait for")
        chips.update(listOf(theirs("testbot")), 3_000, false, never)
        assertNotNull(chips.update(emptyList(), 4_000, false, never))
        assertNull(chips.update(listOf(theirs("testbot2")), 5_000, false, never), "another chat's pill takes the row")
        assertEquals("testbot2", chips.update(emptyList(), 6_000, false, never)?.chat, "then its own chip, the newest")
    }
}
