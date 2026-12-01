package com.chencohen.ptt.talk.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VideoGateTest {
    @Test
    fun nothingIsPublishedOrReadWhileIdle() {
        assertEquals(VideoGate(publish = false, capture = false, unmute = false), VideoGate.of(sliding = false, live = false))
        assertEquals(VideoGate.CLOSED, VideoGate.of(false, false))
    }

    @Test
    fun theSlideUpPublishesAndReadsButSendsNothing() {
        val g = VideoGate.of(sliding = true, live = false)
        assertTrue(g.publish)
        assertTrue(g.capture)
        assertFalse(g.unmute)
    }

    @Test
    fun liveVideoSendsEvenWhenTheFingerIsUp() {
        assertEquals(VideoGate(publish = true, capture = true, unmute = true), VideoGate.of(sliding = false, live = true))
        assertEquals(VideoGate(publish = true, capture = true, unmute = true), VideoGate.of(sliding = true, live = true))
    }

    @Test
    fun theWatchdogWaitsForTheTailOfAStopThenFlagsGrowth() {
        // Growing, nothing wanted, but only just stopped: the tail.
        assertFalse(VideoLeak.leaked(grew = true, now = 10_000, lastWantedAt = 9_000, wantedNow = false))
        // Past the grace: a leak.
        assertTrue(VideoLeak.leaked(grew = true, now = 10_000, lastWantedAt = 7_000, wantedNow = false))
        // Not growing, or wanted now: fine.
        assertFalse(VideoLeak.leaked(grew = false, now = 10_000, lastWantedAt = 0, wantedNow = false))
        assertFalse(VideoLeak.leaked(grew = true, now = 10_000, lastWantedAt = 0, wantedNow = true))
    }
}
