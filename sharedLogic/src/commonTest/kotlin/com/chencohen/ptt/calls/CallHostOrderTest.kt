package com.chencohen.ptt.calls

import kotlin.test.Test
import kotlin.test.assertEquals

/** The host's callbacks in order (refactor step 6, P9): nothing rings or shows as ongoing after its call ended. */
class CallHostOrderTest {
    private fun call(id: String, phase: CallPhase = CallPhase.RINGING) = CallUi(id, "testbot", "testbot", incoming = true, video = false, phase = phase, startedAt = 0)

    private fun admitted(vararg events: CallHostEvent): List<CallHostEvent> {
        val order = CallHostOrder()
        return events.filter { order.admit(it) }
    }

    @Test
    fun aRingThenItsAnswerThenItsEndAllGoThrough() {
        val events = listOf(
            CallHostEvent.Ring(call("a")),
            CallHostEvent.Ongoing(call("a", CallPhase.CONNECTING)),
            CallHostEvent.Ended(call("a", CallPhase.ENDED)),
        )
        assertEquals(events, admitted(*events.toTypedArray()))
    }

    @Test
    fun nothingOfACallComesAfterItsEnd() {
        val end = CallHostEvent.Ended(call("a", CallPhase.ENDED))
        val missed = CallHostEvent.Missed("testbot", "testbot", false)
        val next = CallHostEvent.Ring(call("b"))
        assertEquals(
            listOf(end, missed, next),
            admitted(end, CallHostEvent.Ring(call("a")), CallHostEvent.Ongoing(call("a", CallPhase.ACTIVE)), end, missed, next),
        )
    }
}
