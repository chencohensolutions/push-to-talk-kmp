package com.chencohen.ptt.talk.live

import kotlin.test.Test
import kotlin.test.assertEquals

class LockWakeTest {
    private fun next(
        locked: Boolean = true, acted: Boolean = false, touched: Boolean = false, goingOn: Boolean = true,
        quietMs: Long = LiveRun.GAP_MS, video: Boolean = false,
    ) = LockWake.next(locked, acted, touched, goingOn, quietMs, video)

    @Test
    fun voiceThatEndsWaitsForItsVideo() {
        // The gap between the voice burst and the video one it turns into.
        assertEquals(LockWake.Next.STAY, next(goingOn = false, quietMs = 0))
        assertEquals(LockWake.Next.STAY, next(goingOn = false, quietMs = 2_100))
        assertEquals(LockWake.Next.CLOSE, next(goingOn = false, quietMs = LiveRun.GAP_MS))
        assertEquals(LockWake.Next.CLOSE, next(acted = true, goingOn = false, quietMs = 0), "Dismiss doesn't wait")
    }

    @Test
    fun videoThatEndsClosesAtOnce() {
        assertEquals(LockWake.Next.CLOSE, next(goingOn = false, quietMs = 0, video = true))
    }

    @Test
    fun staysWhileThePushGoesOnAndClosesAtItsEnd() {
        assertEquals(LockWake.Next.STAY, next())
        assertEquals(LockWake.Next.CLOSE, next(goingOn = false))
    }

    @Test
    fun touchedItStaysAfterThePush() {
        assertEquals(LockWake.Next.STAY, next(touched = true, goingOn = false))
    }

    @Test
    fun dismissOrHangUpCloseAtOnceThoughTouched() {
        assertEquals(LockWake.Next.CLOSE, next(acted = true, touched = true))
    }

    @Test
    fun unlockedTheAppTakesOver() {
        assertEquals(LockWake.Next.UNLOCKED, next(locked = false))
        assertEquals(LockWake.Next.UNLOCKED, next(locked = false, acted = true, goingOn = false))
    }

    @Test
    fun theBarHasNoSilence() {
        for (main in BarButtons.Main.entries) for (silence in BarButtons.Silence.entries) {
            assertEquals(BarButtons.Shown(main, BarButtons.Silence.HIDDEN), LockWake.bar(BarButtons.Shown(main, silence)))
        }
    }

    @Test
    fun behindTheLockViewNoChatIsOnScreen() {
        val open = Front(appOn = true)
            .with(FrontEvent.Showing(Surface.CHAT, "dana"))
            .with(FrontEvent.Showing(Surface.FLOATING_CHAT, "noa"))
        assertEquals("dana", open.chatInFront)
        val locked = open.with(FrontEvent.LockView(true))
        assertEquals(null, locked.chatInFront)
        assertEquals(null, locked.chatScreen)
        assertEquals(null, locked.floatingChat)
        assertEquals(false, locked.onScreen("dana"))
        assertEquals(open, locked.with(FrontEvent.LockView(false)))
    }

    private fun talker(user: String, since: Long, handsFree: Boolean = false, handsFreeSince: Long = 0, video: Boolean = false) =
        LiveTalker(user, 1, "c-$user", since, handsFree, handsFreeSince, urgent = false, video = video)

    @Test
    fun theMiddleSaysWhoTalksAndHow() {
        assertEquals(null, LockWake.centre(emptyList(), null, null, "hen"))
        assertEquals(
            LockWake.Centre(listOf("testbot"), false, LockWake.State.TALKING, 100, false),
            LockWake.centre(listOf(talker("testbot", 100)), null, null, "hen"),
        )
        assertEquals(
            LockWake.Centre(listOf("testbot"), false, LockWake.State.HANDS_FREE, 150, true),
            LockWake.centre(listOf(talker("testbot", 100, handsFree = true, handsFreeSince = 150, video = true)), null, null, "hen"),
        )
    }

    @Test
    fun joiningMakesItACall() {
        val them = talker("testbot", 100, handsFree = true, handsFreeSince = 150)
        assertEquals(LockWake.Centre(listOf("testbot"), true, LockWake.State.CALL, 120, false), LockWake.centre(listOf(them), 200, 120, "hen"))
        // Without a call time, from the first of us to go hands-free.
        assertEquals(150L, LockWake.centre(listOf(them), 200, null, "hen")?.since)
        // They only hold Push while I am hands-free: not a call.
        assertEquals(LockWake.State.TALKING, LockWake.centre(listOf(talker("testbot", 300)), 200, null, "hen")?.state)
    }

    @Test
    fun myOtherPhoneIsNotSomeoneTalkingToMe() {
        assertEquals(null, LockWake.centre(listOf(talker("hen", 100)), null, null, "hen"))
        assertEquals(LockWake.Centre(emptyList(), true, LockWake.State.MINE, 200, false), LockWake.centre(listOf(talker("hen", 100)), 200, null, "hen"))
    }

    @Test
    fun severalPeopleInTheOrderTheyStarted() {
        val c = LockWake.centre(listOf(talker("a", 100), talker("b", 110, handsFree = true, handsFreeSince = 120), talker("a", 130)), null, null, "hen")
        assertEquals(listOf("a", "b"), c?.people)
        assertEquals(LockWake.State.HANDS_FREE, c?.state)
        assertEquals(120L, c?.since)
    }

    @Test
    fun aSlideAnswersOnlyNearItsEnd() {
        assertEquals(false, LockWake.answers(0f))
        assertEquals(false, LockWake.answers(0.79f))
        assertEquals(true, LockWake.answers(LockWake.ANSWER_AT))
        assertEquals(true, LockWake.answers(1f))
    }
}
