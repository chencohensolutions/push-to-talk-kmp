package com.chencohen.ptt.talk.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Voice call and Video call on a contact's page: hands-free in the chat, Full screen for video, nothing rings. */
class ContactTalkTest {
    private fun run(mode: PushMode, state: PushState = PushState.LIVE, video: Boolean = false) =
        MyRun("testbot", state, mode, urgent = false, since = 1_000, handsFreeSince = if (mode == PushMode.HELD) 0 else 1_000, video = video)

    @Test
    fun voiceCallGoesHandsFreeInTheChat() {
        val start = ContactTalk.start("testbot", null, video = false)
        assertFalse(start.fullScreen)
        assertEquals(listOf(PushEvent.PushDown("testbot", false), PushEvent.Lock(LockKind.VOICE)), start.events)
    }

    @Test
    fun videoCallGoesHandsFreeWithTheCameraInFullScreen() {
        val start = ContactTalk.start("testbot", null, video = true)
        assertTrue(start.fullScreen)
        assertEquals(listOf(PushEvent.PushDown("testbot", true), PushEvent.Lock(LockKind.VIDEO)), start.events)
    }

    @Test
    fun aRunAlreadyHandsFreeIsTheSameRunSwitched() {
        // Hands-free voice already: Video call turns the camera on in the same run, no second press.
        assertEquals(listOf<PushEvent>(PushEvent.Lock(LockKind.VIDEO)), ContactTalk.start("testbot", run(PushMode.HANDS_FREE_VOICE), video = true).events)
        // Paused for a push elsewhere: a new press, as Full screen's microphone does.
        assertEquals(
            listOf(PushEvent.PushDown("testbot", false), PushEvent.Lock(LockKind.VOICE)),
            ContactTalk.start("testbot", run(PushMode.HANDS_FREE_VOICE, PushState.PAUSED), video = false).events,
        )
    }
}
