package com.chencohen.ptt.talk.live

import kotlin.test.Test
import kotlin.test.assertEquals

class LockWakeTest {
    private fun next(locked: Boolean = true, acted: Boolean = false, touched: Boolean = false, goingOn: Boolean = true) =
        LockWake.next(locked, acted, touched, goingOn)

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
    fun theBarHasHangUpAndNoMuteToggle() {
        for (main in BarButtons.Main.entries) for (side in BarButtons.Side.entries) {
            val bar = LockWake.bar(BarButtons.Shown(main, side, endCallShown = false))
            assertEquals(BarButtons.Shown(main, BarButtons.Side.NONE, endCallShown = true), bar)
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
}
