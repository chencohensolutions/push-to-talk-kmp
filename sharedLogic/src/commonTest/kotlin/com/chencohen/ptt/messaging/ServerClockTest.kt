package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals

class ServerClockTest {
    @Test
    fun anAcceptedSendSetsHowFarThisClockIsOffAndKeepsIt() {
        val store = MessagingStore(com.chencohen.ptt.store.MemoryStore())
        var now = 1_000_000L
        val clock = ServerClock(store) { now }
        assertEquals(now, clock.serverNow())
        // Asked at 1 000 000, answered 200 ms later; the server said 1 090 100: its clock is 90 s ahead.
        clock.heard(1_090_100, 1_000_000, 1_000_200)
        assertEquals(90_000L, clock.offset())
        now = 2_000_000
        assertEquals(2_090_000L, clock.serverNow())
        // A new start, offline: the kept offset still applies.
        assertEquals(90_000L, ServerClock(store) { now }.offset())
        // An answer that took too long says too little.
        clock.heard(5_000_000, 1_000_000, 1_000_000 + ServerClock.MAX_ROUND_TRIP_MS + 1)
        assertEquals(90_000L, clock.offset())
    }

    @Test
    fun theSendResultSaysTheServerTime() {
        val frame = com.chencohen.ptt.relay.SendResult(status = com.chencohen.ptt.relay.SendStatus.ACCEPTED, serverTimestamp = 1234)
        val bytes = kotlinx.serialization.protobuf.ProtoBuf.encodeToByteArray(com.chencohen.ptt.relay.SendResult.serializer(), frame)
        assertEquals(1234L, kotlinx.serialization.protobuf.ProtoBuf.decodeFromByteArray(com.chencohen.ptt.relay.SendResult.serializer(), bytes).serverTimestamp)
    }

    @Test
    fun aMessageThatReachedTheServerLateSaysWhen() {
        val sent = TextMessage("a", "sharon", outgoing = false, body = "", at = 2_400_000, sentAt = 360_000)
        assertEquals(2_400_000L, sent.lateAt)
        assertEquals(360_000L, sent.shownAt)
        // Seconds late, or not known: nothing.
        assertEquals(null, sent.copy(at = 380_000).lateAt)
        assertEquals(null, sent.copy(sentAt = null).lateAt)
    }
}
