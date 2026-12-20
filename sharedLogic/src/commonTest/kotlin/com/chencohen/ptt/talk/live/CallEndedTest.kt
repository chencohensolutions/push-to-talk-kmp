package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.HungUp
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The call-ended pill's rule (2026-12-01, hen): when it shows and when it is over. */
class CallEndedTest {
    private val me = LiveMe("hen", 1)
    private fun view(talk: TalkUiState, now: Long) = LiveView.of(talk, LiveInputs(me, now))
    private val end = HungUp("testbot", 10_000, wasLive = true)
    private fun ended(h: HungUp = end, talking: List<Talker> = emptyList()) = TalkUiState(
        hungUp = mapOf("testbot" to h),
        talking = if (talking.isEmpty()) emptyMap() else mapOf("testbot" to talking),
    )

    private fun showing(talk: TalkUiState, now: Long, tapped: Long = 0L) = CallEnded.showing(view(talk, now).chat("testbot"), now, tapped)

    @Test
    fun theirEndOfACallIWasLiveInShowsForAMoment() {
        assertEquals(end, showing(ended(), 10_000))
        assertNotNull(showing(ended(), 10_000 + CallEnded.SHOW_MS - 1))
        assertNull(showing(ended(), 10_000 + CallEnded.SHOW_MS), "over by itself")
        assertEquals(1_500, CallEnded.left(end, 10_500))
        assertEquals(0, CallEnded.left(end, 20_000))
    }

    @Test
    fun nothingForMyOwnEndOrWhenIWasNotLive() {
        assertNull(showing(ended(HungUp("", 10_000, wasLive = true)), 10_100), "I hung up")
        assertNull(showing(ended(HungUp("testbot", 10_000, wasLive = false)), 10_100), "I only listened")
    }

    @Test
    fun aTapEndsItAndOnlyIt() {
        assertNull(showing(ended(), 10_100, tapped = 10_000))
        assertNotNull(showing(ended(), 10_100, tapped = 9_000), "an older call's tap")
    }

    @Test
    fun whatIsLeftOfTheEndedPushDoesNotEndItButANewOneDoes() {
        val left = Talker("testbot", 1, "b1", 8_000, handsFree = true)
        assertNotNull(showing(ended(talking = listOf(left)), 10_100), "their push, begun before the end")
        assertNull(showing(ended(talking = listOf(Talker("testbot", 1, "b2", 10_500))), 10_600), "their next push")
        val mine = ended().copy(runs = mapOf("testbot" to MyRun("testbot", PushState.LIVE, PushMode.HELD, false, 10_500, 0, false)))
        assertNull(showing(mine, 10_600), "my next push")
        assertNull(showing(ended(talking = listOf(Talker("testbot2", 1, "c1", 8_000))), 10_100), "someone else still talks there")
    }

    @Test
    fun theFloatingWindowShowsItOffScreenOnly() {
        val store = FloatingStore(barShown = true)
        assertEquals(EndedItem("testbot", "testbot", 10_000), store.update(view(ended(), 10_100), Front(), 10_100).ended)
        assertNull(store.update(view(ended(), 10_000 + CallEnded.SHOW_MS), Front(), 10_000 + CallEnded.SHOW_MS).ended, "only a moment")
        val open = Front(appOn = true, shown = mapOf(Surface.CHAT to "testbot"))
        assertNull(FloatingStore(barShown = true).update(view(ended(), 10_100), open, 10_100).ended, "the chat shows its own")
        val tapped = FloatingStore(barShown = true)
        tapped.update(view(ended(), 10_100), Front(), 10_100)
        tapped.tapEnded(10_000)
        assertNull(tapped.update(view(ended(), 10_200), Front(), 10_200).ended)
    }

    @Test
    fun aPushLockedOnVideoShowsNoClockOnItsVoicePill() {
        // 2026-12-01, hen: the clock was added to the pill first, and only then the video came in.
        fun mine(mode: PushMode) = MyPush.of(MyRun("testbot", PushState.LIVE, mode, false, 1_000, 2_000, mode == PushMode.HANDS_FREE_VIDEO), null, false)!!
        assertEquals(true, mine(PushMode.HANDS_FREE_VOICE).clockOnVoicePill)
        assertEquals(false, mine(PushMode.HANDS_FREE_VIDEO).clockOnVoicePill)
        assertEquals(false, mine(PushMode.HELD).clockOnVoicePill)
    }
}
