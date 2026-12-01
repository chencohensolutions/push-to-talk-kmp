package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.live.Joined.Kind
import com.chencohen.ptt.talk.live.Joined.Side
import kotlin.test.Test
import kotlin.test.assertEquals

/** What joins into one pill (2026-12-01, hen: only both hands-free in one pill, a push still held is its own). */
class JoinedTest {
    private fun side(video: Boolean, free: Boolean, on: Boolean = true) = Side(on, video, free)

    @Test
    fun bothHandsFreeJoinByWhatTheyAre() {
        assertEquals(Kind.VOICES, Joined.kind(side(false, true), side(false, true)))
        assertEquals(Kind.VIDEO_VOICE, Joined.kind(side(true, true), side(false, true)))
        assertEquals(Kind.VIDEO_VOICE, Joined.kind(side(false, true), side(true, true)))
        assertEquals(Kind.VIDEOS, Joined.kind(side(true, true), side(true, true)))
    }

    @Test
    fun aPushStillHeldIsItsOwnPill() {
        assertEquals(Kind.NONE, Joined.kind(side(true, true), side(false, false)))
        assertEquals(Kind.NONE, Joined.kind(side(false, false), side(true, true)))
        assertEquals(Kind.NONE, Joined.kind(side(true, false), side(true, true)))
        assertEquals(Kind.NONE, Joined.kind(side(false, true), side(false, false)))
    }

    @Test
    fun aSideThatIsNotLiveNeverJoins() {
        assertEquals(Kind.NONE, Joined.kind(side(true, true, on = false), side(true, true)))
        assertEquals(Kind.NONE, Joined.kind(side(true, true), side(false, true, on = false)))
        assertEquals(true, Joined.of(true, true))
    }
}
