package com.chencohen.ptt.talk.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Leaving a chat while hands-free (2026-11-27, hen: it goes on, in the floating window). */
class HandsFreeLeaveTest {
    private fun of(floatingChat: Boolean = false, mayShow: Boolean = false, appLeft: Boolean = false, handsFree: Boolean = true, held: Boolean = true) =
        HandsFreeLeave.of(handsFree, held, floatingChat, mayShow, appLeft)

    @Test
    fun theFloatingChatOpeningTheFullChatKeepsTheRun() {
        // 2026-11-30 on the S25: the floating chat's Open went "app left: goes on here", then "chat left: ends".
        assertEquals(HandsFreeLeave.GOES_ON, of(floatingChat = true, appLeft = true))
        assertEquals(HandsFreeLeave.GOES_ON, of(floatingChat = true, appLeft = false))
        assertEquals(HandsFreeLeave.GOES_ON, of(floatingChat = true, mayShow = false))
    }

    @Test
    fun theAppsChatHandsItToTheFloatingWindowWhenItMayShow() {
        assertEquals(HandsFreeLeave.GOES_ON, of(mayShow = true, appLeft = true))
        assertEquals(HandsFreeLeave.GOES_ON, of(mayShow = true))
    }

    @Test
    fun withoutTheFloatingWindowTheAppGoingStaysAndTheChatClosingGoesOnInTheApp() {
        assertEquals(HandsFreeLeave.STAYS_HERE, of(appLeft = true))
        // 2026-12-09, hen: the call stays on over the app's other screens (CallOfLive draws it at the top).
        assertEquals(HandsFreeLeave.GOES_ON, of())
    }

    @Test
    fun nothingToDecideWithoutAHandsFreeRunHeldHere() {
        assertNull(of(handsFree = false))
        assertNull(of(held = false, floatingChat = true))
    }
}
