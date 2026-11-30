package com.chencohen.ptt.talk.live

import com.chencohen.ptt.calls.CallPhase
import com.chencohen.ptt.calls.CallUi
import com.chencohen.ptt.talk.HungUp
import com.chencohen.ptt.talk.OwnTalk
import com.chencohen.ptt.talk.TalkPhase
import com.chencohen.ptt.talk.TalkUiState
import com.chencohen.ptt.talk.Talker
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Refactor step 7: the rules the chat screen, home and the floating bar held themselves, in shared code. */
class BothLiveTest {
    private val me = LiveMe("hen", 1)
    private fun view(talk: TalkUiState, now: Long = 10_000L) = LiveView.of(talk, LiveInputs(me, now))

    private val theirs = Talker("testbot", 1, "b1", 1_000, handsFree = true, handsFreeSince = 1_000)
    private val mine = OwnTalk("testbot", "m1", TalkPhase.TALKING, 2_000)

    @Test
    fun bothLiveIsMeLiveAndThemTooOneToOneOrSomeoneWaiting() {
        val both = TalkUiState(talking = mapOf("testbot" to listOf(theirs)), own = mine)
        assertTrue(BothLive.of(view(both).chat("testbot"), group = false, liveWaiting = emptySet()))
        // A group: their talking isn't enough, only someone waiting live for me.
        assertFalse(BothLive.of(view(both).chat("testbot"), group = true, liveWaiting = emptySet()))
        assertTrue(BothLive.of(view(both).chat("testbot"), group = true, liveWaiting = setOf("dana")))
        // Only they talk: not both.
        val onlyThem = TalkUiState(talking = mapOf("testbot" to listOf(theirs)))
        assertFalse(BothLive.of(view(onlyThem).chat("testbot"), group = false, liveWaiting = emptySet()))
        // Only I: not both, unless someone waits for me.
        val onlyMe = TalkUiState(own = mine)
        assertFalse(BothLive.of(view(onlyMe).chat("testbot"), group = false, liveWaiting = emptySet()))
        assertTrue(BothLive.of(view(onlyMe).chat("testbot"), group = false, liveWaiting = setOf("testbot")))
        // I'm hands-free between two pushes of my run (no press of mine this moment): still live.
        val handsFree = TalkUiState(talking = mapOf("testbot" to listOf(theirs)), myHandsFreeSince = mapOf("testbot" to 2_000L))
        assertTrue(BothLive.of(view(handsFree).chat("testbot"), group = false, liveWaiting = emptySet()))
        // A muted chat open on screen: their talker still counts (onScreen), as the chat showed it.
        val muted = both.copy(dismissed = mapOf("testbot" to 999_999L))
        assertTrue(BothLive.of(view(muted).chat("testbot"), group = false, liveWaiting = emptySet()))
    }

    private fun ringing(chat: String = "testbot", video: Boolean = true, incoming: Boolean = true, phase: CallPhase = CallPhase.RINGING) =
        CallUi("c1", chat, "testbot", incoming, video, phase, startedAt = 9_000)

    @Test
    fun aVideoCallRingingFromWhereImHandsFreeIsTakenAtOnce() {
        val handsFree = view(TalkUiState(myHandsFreeSince = mapOf("testbot" to 2_000L)))
        assertTrue(BothLive.takesAtOnce(ringing(), handsFree))
        assertFalse(BothLive.takesAtOnce(ringing(video = false), handsFree), "a voice call rings as any")
        assertFalse(BothLive.takesAtOnce(ringing(incoming = false), handsFree))
        assertFalse(BothLive.takesAtOnce(ringing(phase = CallPhase.ACTIVE), handsFree))
        assertFalse(BothLive.takesAtOnce(ringing(chat = "dana"), handsFree), "another chat's call rings")
        assertFalse(BothLive.takesAtOnce(ringing(), view(TalkUiState())), "not hands-free there: it rings")
        assertFalse(BothLive.takesAtOnce(null, handsFree))
    }

    @Test
    fun theBarFollowsOnlyANewCallEndAndNotAnOldOneAtItsFirstLook() {
        val end = HungUp("testbot", 10_000)
        // First look, the end just now: followed. Seen already: not again.
        assertTrue(HungUp.follows(null, end, 11_000))
        assertFalse(HungUp.follows(end, end, 11_000))
        // First look at an end over 5 s old: history.
        assertFalse(HungUp.follows(null, end, 10_000 + HungUp.STALE_MS + 1))
        // A new end after one seen: followed, however late the bar looks.
        val next = HungUp("", 20_000)
        assertTrue(HungUp.follows(end, next, 60_000))
        // No end: nothing.
        assertFalse(HungUp.follows(end, null, 60_000))
        assertFalse(HungUp.follows(null, null, 60_000))
    }
}
