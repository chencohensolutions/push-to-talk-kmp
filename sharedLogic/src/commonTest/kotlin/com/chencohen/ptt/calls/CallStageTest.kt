package com.chencohen.ptt.calls

import com.chencohen.ptt.talk.live.RoomCall
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The one "in a call" (refactor step 6, D15): each phase of a call, and a talk room's call, as one stage. */
class CallStageTest {
    private fun call(phase: CallPhase) = CallUi("c1", "testbot", "hen", incoming = phase == CallPhase.RINGING, video = true, phase = phase, startedAt = 0)

    @Test
    fun eachPhaseIsOneStage() {
        assertEquals(CallStage.NONE, CallStage.of(null, null))
        assertEquals(CallStage.RINGING, CallStage.of(call(CallPhase.RINGING), null))
        assertEquals(CallStage.PLACING, CallStage.of(call(CallPhase.CALLING), null))
        assertEquals(CallStage.PLACING, CallStage.of(call(CallPhase.CONNECTING), null))
        assertEquals(CallStage.ON, CallStage.of(call(CallPhase.ACTIVE), null))
        assertEquals(CallStage.ENDED, CallStage.of(call(CallPhase.ENDED), null))
    }

    @Test
    fun aRoomCallIsOn() {
        val room = RoomCall("testbot", since = 5, video = false)
        assertEquals(CallStage.ON, CallStage.of(null, room))
        assertEquals(CallStage.ON, CallStage.of(call(CallPhase.ENDED), room))
    }

    @Test
    fun whatEachStageMeans() {
        // Media: placed or on (Talk.inCall). Going: ringing too (the camera is the call's). Screen: anything but none.
        assertEquals(listOf(CallStage.PLACING, CallStage.ON), CallStage.entries.filter { it.carriesMedia })
        assertEquals(listOf(CallStage.RINGING, CallStage.PLACING, CallStage.ON), CallStage.entries.filter { it.going })
        assertFalse(CallStage.NONE.screen)
        assertTrue(CallStage.ENDED.screen && !CallStage.ENDED.going)
    }
}
