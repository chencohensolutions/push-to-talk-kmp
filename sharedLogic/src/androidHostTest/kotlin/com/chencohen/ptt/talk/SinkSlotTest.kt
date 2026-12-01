package com.chencohen.ptt.talk

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SinkSlotTest {
    private val calls = mutableListOf<String>()
    private val slot = SinkSlot<String>(add = { calls += "add $it" }, remove = { calls += "remove $it" })

    @Test
    fun movingToAnotherTrackLeavesTheOldOne() {
        val a = "a"
        slot.attach(a)
        slot.attach(a)
        slot.attach("b")
        assertEquals(listOf("add a", "remove a", "add b"), calls)
    }

    @Test
    fun anotherTracksEndLeavesTheSinkWhereItIs() {
        val a = "a"
        slot.attach(a)
        slot.detach(only = "old")
        assertEquals(listOf("add a"), calls)
        slot.detach(only = a)
        slot.detach()
        assertEquals(listOf("add a", "remove a"), calls)
    }

    @Test
    fun theDataCallbackRunsWhileATrackIsBeingLeft() {
        // As WebRTC does it: removing a sink waits until the audio thread is out of the sink's callback.
        val dataLock = Any()
        var delivered = false
        val moving = SinkSlot<String>(add = {}, remove = {
            val out = CountDownLatch(1)
            thread(isDaemon = true) {
                synchronized(dataLock) {}
                out.countDown()
            }
            delivered = out.await(2, TimeUnit.SECONDS)
        })
        moving.attach("a")
        moving.attach("b")
        assertTrue(delivered)
    }

    @Test
    fun theVoiceComesFromTheUnmutedTrackElseTheNewest() {
        assertEquals("live", voiceTrack(listOf("old" to true, "live" to false, "newer" to true)))
        assertEquals("newer", voiceTrack(listOf("old" to true, "newer" to true)))
        assertNull(voiceTrack(emptyList<Pair<String, Boolean>>()))
    }
}
