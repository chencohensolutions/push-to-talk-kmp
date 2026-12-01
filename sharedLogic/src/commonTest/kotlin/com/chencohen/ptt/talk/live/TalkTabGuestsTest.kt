package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.HungUp
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The Talk tab's guest rows: a chat that isn't on the tab, live to me. */
class TalkTabGuestsTest {
    private val me = LiveMe("hen", 1)
    private fun view(talk: TalkUiState, now: Long) = LiveView.of(talk, LiveInputs(me, now))

    private fun talking(user: String, since: Long, handsFree: Boolean = false) =
        TalkUiState(talking = mapOf(user to listOf(Talker(user, 1, "$user$since", since, handsFree = handsFree, handsFreeSince = if (handsFree) since else 0L))))

    private val tab = listOf("testbot")

    @Test
    fun aChatNotOnTheTabGetsARowWhileItIsLive() {
        val guests = TalkTabGuests()
        assertEquals(emptyList(), guests.update(view(talking("testbot", 1_000), 1_000), tab, "testbot", 1_000), "on the tab already")
        assertEquals(listOf("testbot2"), guests.update(view(talking("testbot2", 2_000), 2_000), tab, "testbot", 2_000))
        // A held push let go, never chosen: gone.
        assertEquals(emptyList(), guests.update(view(TalkUiState(), 3_000), tab, "testbot", 3_000))
    }

    @Test
    fun theChosenGuestStaysForAReplyUntilAnotherRowIsChosen() {
        val guests = TalkTabGuests()
        guests.update(view(talking("testbot2", 1_000), 1_000), tab, "testbot", 1_000)
        assertEquals(listOf("testbot2"), guests.update(view(TalkUiState(), 2_000), tab, "testbot2", 2_000))
        assertEquals(emptyList(), guests.update(view(TalkUiState(), 3_000), tab, "testbot", 3_000))
    }

    @Test
    fun aHandsFreeGuestStaysThroughARenewalsGap() {
        val guests = TalkTabGuests()
        guests.update(view(talking("testbot2", 1_000, handsFree = true), 1_000), tab, "testbot", 1_000)
        assertEquals(listOf("testbot2"), guests.update(view(TalkUiState(), 3_000), tab, "testbot", 3_000))
        assertEquals(1_000 + LiveRun.GAP_MS, guests.until)
        assertEquals(emptyList(), guests.update(view(TalkUiState(), 7_000), tab, "testbot", 7_000))
        assertNull(guests.until)
    }

    @Test
    fun hungUpTheChosenGuestGoesSilencedItStays() {
        val hungUp = talking("testbot2", 1_000).copy(hungUp = mapOf("testbot2" to HungUp("", 2_000)))
        val muted = talking("testbot2", 1_000).copy(dismissed = mapOf("testbot2" to 300_000L), dismissedClips = setOf("testbot21000"))
        val one = TalkTabGuests()
        one.update(view(talking("testbot2", 1_000), 1_000), tab, "testbot", 1_000)
        assertEquals(emptyList(), one.update(view(hungUp, 2_000), tab, "testbot2", 2_000))
        val two = TalkTabGuests()
        two.update(view(talking("testbot2", 1_000), 1_000), tab, "testbot", 1_000)
        assertEquals(listOf("testbot2"), two.update(view(muted, 2_000), tab, "testbot2", 2_000), "its Silence turns it off there")
        assertEquals(emptyList(), two.update(view(muted, 3_000), tab, "testbot", 3_000))
    }
}
