package com.chencohen.ptt.talk.live

import com.chencohen.ptt.calls.CallPhase
import com.chencohen.ptt.talk.Talker
import com.chencohen.ptt.talk.TalkUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Full screen as a view of my hands-free run (refactor step 6): what it opens on, what its buttons do, what it shows. */
class FullScreenTest {
    private val me = LiveMe("hen", 1)
    private fun run(mode: PushMode, state: PushState = PushState.LIVE, video: Boolean = false) =
        MyRun("testbot", state, mode, urgent = false, since = 1_000, handsFreeSince = if (mode == PushMode.HELD) 0 else 1_000, video = video)

    @Test
    fun aHeldPressGoesOnHandsFreeAsItWas() {
        assertEquals(LockKind.VOICE, FullScreen.lockAtOpen(run(PushMode.HELD)))
        assertEquals(LockKind.VIDEO, FullScreen.lockAtOpen(run(PushMode.HELD, video = true)))
        assertNull(FullScreen.lockAtOpen(run(PushMode.HANDS_FREE_VOICE)), "already hands-free")
        assertNull(FullScreen.lockAtOpen(run(PushMode.HELD, PushState.PAUSED)))
        assertNull(FullScreen.lockAtOpen(null))
    }

    @Test
    fun itsButtonsAreMyRunsEvents() {
        assertEquals(listOf<PushEvent>(PushEvent.Stop("testbot")), FullScreen.media("testbot", run(PushMode.HANDS_FREE_VOICE), false, false))
        assertEquals(listOf<PushEvent>(PushEvent.Lock(LockKind.VIDEO)), FullScreen.media("testbot", run(PushMode.HANDS_FREE_VOICE), true, true))
        assertEquals(
            listOf(PushEvent.PushDown("testbot", false), PushEvent.Lock(LockKind.VOICE)),
            FullScreen.media("testbot", null, true, false),
        )
    }

    @Test
    fun leavingAndHangingUpGoBackToWhereItCameFrom() {
        val floating = FullScreenOpen("testbot", fromFloating = true, openedAt = 0)
        val chat = floating.copy(fromFloating = false)
        assertTrue(FullScreen.keepsRun(floating, floatingAllowed = true))
        assertFalse(FullScreen.keepsRun(floating, floatingAllowed = false))
        assertFalse(FullScreen.keepsRun(chat, floatingAllowed = true))
        // D16: Hang up is the bar's End call, and leaves me where I was, as the bar does.
        assertEquals(FullScreen.After.TO_BACK, FullScreen.afterHangUp(floating, floatingAllowed = true))
        assertEquals(FullScreen.After.CHAT, FullScreen.afterHangUp(floating, floatingAllowed = false))
        assertEquals(FullScreen.After.CHAT, FullScreen.afterHangUp(chat, floatingAllowed = true))
    }

    @Test
    fun itDrawsMyRunAsTheCallScreensCall() {
        val open = FullScreenOpen("testbot", fromFloating = false, openedAt = 5_000)
        // Muted there (nothing of mine): the time from when it opened, the chat as the other.
        val quiet = ChatLive.of("testbot", TalkUiState(), LiveInputs(me, 6_000))
        val q = FullScreen.view(open, quiet, "hen", emptyList(), 0.75f)
        assertEquals(CallPhase.ACTIVE, q.phase)
        assertEquals(5_000L, q.startedAt)
        assertEquals(listOf("testbot"), q.others)
        assertFalse(q.microphone || q.camera)
        // My hands-free video run, their hands-free since 2 s: the chat's call time, mine on.
        val talk = TalkUiState(
            talking = mapOf("testbot" to listOf(Talker("testbot", 1, "b1", 2_000, handsFree = true, handsFreeSince = 2_000))),
            runs = mapOf("testbot" to run(PushMode.HANDS_FREE_VIDEO)),
            myHandsFreeSince = mapOf("testbot" to 1_000L),
            callSince = mapOf("testbot" to 1_000L),
        )
        val v = FullScreen.view(open, ChatLive.of("testbot", talk, LiveInputs(me, 6_000)), "hen", listOf("testbot", "testbot"), 0.75f)
        assertEquals(1_000L, v.startedAt)
        assertEquals(listOf("testbot"), v.others)
        assertTrue(v.microphone && v.camera)
        // Paused for a push elsewhere: shown muted.
        val paused = talk.copy(runs = mapOf("testbot" to run(PushMode.HANDS_FREE_VOICE, PushState.PAUSED)))
        assertFalse(FullScreen.microphone(ChatLive.of("testbot", paused, LiveInputs(me, 6_000))))
    }
}
