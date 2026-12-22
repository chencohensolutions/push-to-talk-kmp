package com.chencohen.ptt.talk.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The frames of what floats over other apps, with the display's frames and without them (OwnTime). */
class OwnTimeTest {
    private var systemAsks = 0
    private val ownIn = ArrayList<Long>()
    private var drops = 0
    private val time = OwnTime({ systemAsks++ }, { ownIn += it }, { drops++ }, { 8L })
    private val frames = ArrayList<Pair<Long, Boolean>>()

    /** A move of [n] frames: each asks for the next. */
    private fun move(n: Int) {
        if (n > 0) time.post { t, own -> frames += t to own; move(n - 1) }
    }

    @Test
    fun theDisplaysFramesAreUsedWhileTheyCome() {
        move(3)
        for (t in listOf(100L, 200L, 300L)) time.system(t)
        assertEquals(listOf(100L to false, 200L to false, 300L to false), frames)
        assertFalse(time.stopped)
        // Our own was only ever kept ready, never used, and none is left.
        assertEquals(List(3) { OwnTime.LATE_MS }, ownIn)
        assertEquals(3, drops)
    }

    @Test
    fun aMoveGoesOnWhenTheDisplaysFramesStop() {
        move(4)
        time.system(100)
        // Samsung stops them here: ours come, the first a moment late, then one a period.
        time.own(200)
        time.own(300)
        time.own(400)
        assertEquals(listOf(100L to false, 200L to true, 300L to true, 400L to true), frames)
        assertTrue(time.stopped)
        assertEquals(listOf(OwnTime.LATE_MS, OwnTime.LATE_MS, 8L, 8L), ownIn)
        // The display's frame was asked for once and still is.
        assertEquals(2, systemAsks)
    }

    @Test
    fun theDisplaysFramesAreUsedAgainOnceTheyComeBack() {
        move(3)
        time.own(100)
        time.system(200)
        assertFalse(time.stopped)
        assertEquals(OwnTime.LATE_MS, ownIn.last())
        time.system(300)
        assertEquals(listOf(100L to true, 200L to false, 300L to false), frames)
    }

    @Test
    fun aDroppedAskIsAskedAgain() {
        move(OwnTime.ASK_AGAIN + 5)
        repeat(OwnTime.ASK_AGAIN) { time.own(it * 10L) }
        assertEquals(2, systemAsks)
    }

    @Test
    fun timeNeverGoesBackAndNothingRunsWithNobodyWaiting() {
        move(2)
        time.own(500)
        time.system(400)
        assertEquals(listOf(500L to true, 501L to false), frames)
        val asked = ownIn.size
        time.own(600)
        time.system(700)
        assertEquals(asked, ownIn.size)
        assertEquals(2, frames.size)
    }

    @Test
    fun everyoneWaitingGetsTheSameFrame() {
        val got = ArrayList<String>()
        time.post { t, _ -> got += "a$t" }
        time.post { t, _ -> got += "b$t" }
        time.own(9)
        assertEquals(listOf("a9", "b9"), got)
        assertEquals(1, systemAsks)
        assertEquals(1, ownIn.size)
    }
}
