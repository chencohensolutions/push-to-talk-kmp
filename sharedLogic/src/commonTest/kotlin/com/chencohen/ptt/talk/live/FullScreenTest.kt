package com.chencohen.ptt.talk.live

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
        // D16: Hang up is the bar's End call, and leaves me where I was, as the bar does.
        assertEquals(FullScreen.After.TO_BACK, FullScreen.afterHangUp(floating, floatingAllowed = true))
        assertEquals(FullScreen.After.CHAT, FullScreen.afterHangUp(floating, floatingAllowed = false))
        assertEquals(FullScreen.After.CHAT, FullScreen.afterHangUp(chat, floatingAllowed = true))
    }

    @Test
    fun myRunShowsAsMicrophoneAndCamera() {
        val talk = TalkUiState(myHandsFreeSince = mapOf("testbot" to 1_000L))
        // My hands-free video run: microphone and camera on.
        val on = ChatLive.of("testbot", talk.copy(runs = mapOf("testbot" to run(PushMode.HANDS_FREE_VIDEO))), LiveInputs(me, 6_000))
        assertTrue(FullScreen.microphone(on) && FullScreen.camera(on))
        // Paused for a push elsewhere: shown muted.
        val paused = talk.copy(runs = mapOf("testbot" to run(PushMode.HANDS_FREE_VOICE, PushState.PAUSED)))
        assertFalse(FullScreen.microphone(ChatLive.of("testbot", paused, LiveInputs(me, 6_000))))
    }
}
