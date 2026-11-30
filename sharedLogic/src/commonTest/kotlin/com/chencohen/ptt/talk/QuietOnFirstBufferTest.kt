package com.chencohen.ptt.talk

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QuietOnFirstBufferTest {
    @Test
    fun theFirstBufferAfterThePublishMakesItQuietOnce() {
        val q = QuietOnFirstBuffer()
        assertFalse(q.onBuffer(talking = false))
        q.arm()
        assertTrue(q.onBuffer(talking = false))
        assertFalse(q.onBuffer(talking = false))
    }

    @Test
    fun aBufferDuringAPressDoesNotUseTheTrigger() {
        val q = QuietOnFirstBuffer()
        q.arm()
        assertFalse(q.onBuffer(talking = true))
        assertTrue(q.onBuffer(talking = false))
    }

    @Test
    fun theTimerIsOnlyAFallbackAfterTheBufferAlreadyDidIt() {
        val q = QuietOnFirstBuffer()
        q.arm()
        assertTrue(q.timerDue())
        assertTrue(q.onBuffer(talking = false))
        assertFalse(q.timerDue())
        q.arm()
        assertTrue(q.timerDue())
    }

    @Test
    fun aBufferAfterTheTimerStillQuietsOnce() {
        val q = QuietOnFirstBuffer()
        q.arm()
        assertTrue(q.timerDue())
        assertTrue(q.onBuffer(talking = false))
        assertFalse(q.onBuffer(talking = false))
    }

    @Test
    fun aGoneTrackTriggersNothing() {
        val q = QuietOnFirstBuffer()
        q.arm()
        q.disarm()
        assertFalse(q.onBuffer(talking = false))
    }
}
