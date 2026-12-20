package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.CallStarts
import com.chencohen.ptt.talk.OwnTalk
import com.chencohen.ptt.talk.TalkPhase
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the merged floating bar holds (FloatingView.merged), from the bar's chat's own items. */
class MergedTopTest {
    private val me = LiveMe("hen", 1)

    private fun merged(talk: TalkUiState, video: Boolean = false, arriving: Set<String> = emptySet()): MergedTop {
        val live = LiveView.of(talk, LiveInputs(me, 5_000, arriving, pushVideo = { video }))
        return assertNotNull(FloatingStore(barShown = true).update(live, Front(), 5_000).merged)
    }

    private fun her(since: Long, handsFreeSince: Long) =
        Talker("testbot", 1, "b1", since, handsFree = handsFreeSince > 0, handsFreeSince = handsFreeSince)

    @Test
    fun bothOnVideoShowBothAndTheCallsTime() {
        val talk = TalkUiState(
            talking = mapOf("testbot" to listOf(her(3_000, 3_000))),
            own = OwnTalk("testbot", "m1", TalkPhase.TALKING, 4_000, video = true),
            runs = mapOf("testbot" to MyRun("testbot", PushState.LIVE, PushMode.HANDS_FREE_VIDEO, false, 4_000, 4_000, true)),
            myHandsFreeSince = mapOf("testbot" to 4_000L),
            callSince = mapOf("testbot" to 1_000L),
        )
        val m = merged(talk, arriving = setOf("testbot.1"))
        assertEquals(SideState.VIDEO to SideState.VIDEO, m.her to m.me)
        assertEquals("testbot", m.videoHers?.user)
        assertTrue(m.videoMine!!.mine)
        assertEquals(1_000L, m.timerSince)
        assertEquals(BarButtons.Tap.STOP, m.buttons.tap)
    }

    @Test
    fun herHandsFreeAloneCountsFromHerHandsFreeStart() {
        // The call's own time is for both of us; one side alone counts from its hands-free start.
        val talk = TalkUiState(talking = mapOf("testbot" to listOf(her(3_000, 2_500))), callSince = mapOf("testbot" to 1_000L))
        val m = merged(talk)
        assertEquals(SideState.HANDS_FREE to SideState.QUIET, m.her to m.me)
        assertEquals(2_500L, m.timerSince)
        assertNull(m.videoHers)
        assertNull(m.videoMine)
    }

    @Test
    fun aConnectingHeldPushIsHeld() {
        val m = merged(TalkUiState(own = OwnTalk("testbot", "", TalkPhase.REQUESTING, 4_000)))
        assertEquals(SideState.QUIET to SideState.HOLD, m.her to m.me)
        assertEquals(0L, m.timerSince)
        assertEquals(false, m.sending)
    }

    @Test
    fun herHandsFreeSideStaysThroughARenewalsGap() {
        val hold = HerHold()
        fun at(t: Long, now: SideState, inCall: Boolean = true, justTalked: Boolean = false, chat: String = "testbot") =
            hold.of(chat, now, inCall, justTalked, t)
        assertEquals(SideState.VIDEO, at(0, SideState.VIDEO))
        // The gap: quiet, then her next push before it says hands-free, then hands-free before its video.
        assertEquals(SideState.VIDEO, at(1_000, SideState.QUIET))
        assertEquals(SideState.VIDEO, at(3_500, SideState.HOLD))
        assertEquals(SideState.VIDEO, at(4_000, SideState.HANDS_FREE))
        assertEquals(SideState.VIDEO, at(4_500, SideState.VIDEO))
        // Voice again, as she switches: at once.
        assertEquals(SideState.HANDS_FREE, at(5_000, SideState.HANDS_FREE))
        // She stopped while my own hands-free keeps the call on: held the grace, no longer.
        assertEquals(SideState.HANDS_FREE, at(10_000, SideState.QUIET))
        assertEquals(SideState.HANDS_FREE, at(10_000 + CallStarts.GRACE_MS, SideState.QUIET))
        assertEquals(SideState.QUIET, at(10_001 + CallStarts.GRACE_MS, SideState.QUIET))
    }

    @Test
    fun theHoldEndsWithTheCallAndStaysWithItsChat() {
        val hold = HerHold()
        assertEquals(SideState.HANDS_FREE, hold.of("testbot", SideState.HANDS_FREE, true, false, 0))
        assertEquals(SideState.QUIET, hold.of("testbot", SideState.QUIET, false, false, 100), "hung up: no call time")
        assertEquals(SideState.HOLD, hold.of("testbot", SideState.HOLD, false, false, 200))
        assertEquals(SideState.HOLD, hold.of("testbot", SideState.QUIET, false, true, 300), "her held push just ended")
        assertEquals(SideState.QUIET, hold.of("testbot", SideState.QUIET, false, false, 1_400))
        hold.of("testbot", SideState.HANDS_FREE, true, false, 2_000)
        assertEquals(SideState.QUIET, hold.of("dana", SideState.QUIET, true, false, 2_100), "another chat on the card")
    }

    @Test
    fun noBarNoCard() {
        assertNull(FloatingStore(barShown = true).update(LiveView.of(TalkUiState(), LiveInputs(me, 5_000)), Front(), 5_000).merged)
    }
}
