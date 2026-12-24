package com.chencohen.ptt.talk

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MicLingerTest {
    private val linger = MicLinger()

    @Test
    fun nothingIsHeldBeforeAPush() {
        assertFalse(linger.holds(0, keepReady = false, allowed = true))
    }

    @Test
    fun aPushHoldsItTenSeconds() {
        linger.pushed(1_000)
        assertTrue(linger.holds(1_000, keepReady = false, allowed = true))
        assertTrue(linger.holds(10_999, keepReady = false, allowed = true))
        assertFalse(linger.holds(11_000, keepReady = false, allowed = true))
    }

    @Test
    fun anotherPushStartsTheTimeOver() {
        linger.pushed(1_000)
        linger.pushed(9_000)
        assertTrue(linger.holds(18_999, keepReady = false, allowed = true))
        assertFalse(linger.holds(19_000, keepReady = false, allowed = true))
    }

    @Test
    fun leavingEndsItAtOnce() {
        linger.pushed(1_000)
        assertFalse(linger.holds(2_000, keepReady = false, allowed = false))
        linger.drop()
        assertFalse(linger.holds(2_000, keepReady = false, allowed = true))
    }

    @Test
    fun theSettingHoldsItWithNoPush() {
        assertTrue(linger.holds(0, keepReady = true, allowed = false))
    }
}
