package com.chencohen.ptt.calls

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Refactor step 8, second sweep: the call screen's layout choice, as Android's CallParts made it. */
class CallLayoutTest {
    @Test
    fun groupNormalSoloOrPlain() {
        assertEquals(CallLayout.GROUP, CallLayout.of(CallPhase.ACTIVE, others = 2, maximized = true))
        assertEquals(CallLayout.NORMAL, CallLayout.of(CallPhase.CONNECTING, others = 2, maximized = false), "not on yet: no tiles")
        assertEquals(CallLayout.NORMAL, CallLayout.of(CallPhase.ACTIVE, others = 1, maximized = false))
        assertEquals(CallLayout.SOLO, CallLayout.of(CallPhase.ACTIVE, others = 1, maximized = true))
        assertEquals(CallLayout.PLAIN, CallLayout.of(CallPhase.ACTIVE, others = 0, maximized = false))
        assertEquals(CallLayout.PLAIN, CallLayout.of(CallPhase.CONNECTING, others = 2, maximized = true))
    }

    @Test
    fun controlsHideOnlyOverVideo() {
        assertFalse(CallLayout.videoOn(CallPhase.RINGING, others = 1, own = true))
        assertTrue(CallLayout.videoOn(CallPhase.ACTIVE, others = 0, own = true))
        assertTrue(CallLayout.controlsShown(controls = false, videoOn = false))
        assertFalse(CallLayout.controlsShown(controls = false, videoOn = true))
        assertEquals(3f / 4f, CallLayout.defaultShape(landscape = false))
    }

    @Test
    fun micOffTurnsTheCameraOffAndTheCameraTurnsTheMicOn() {
        assertEquals(MicCamera(false, false), MicCamera.microphone(false, camera = true))
        assertEquals(MicCamera(true, true), MicCamera.microphone(true, camera = true))
        assertEquals(MicCamera(true, false), MicCamera.microphone(true, camera = false))
        assertEquals(MicCamera(true, true), MicCamera.camera(true))
        assertEquals(MicCamera(true, false), MicCamera.camera(false))
    }
}
