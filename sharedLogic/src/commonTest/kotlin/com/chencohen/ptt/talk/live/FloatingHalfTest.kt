package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.live.FloatingHalf.Half
import com.chencohen.ptt.talk.live.FloatingHalf.Tap
import com.chencohen.ptt.talk.live.MuteGesture.Target
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The floating chat's two-part Push: the lock half at rest, the camera half while I send hands-free. */
class FloatingHalfTest {
    private val reach = FloatingHalf.REACH_DP

    @Test
    fun theHalfIsTheNextStepUp() {
        assertEquals(Half.LOCK, FloatingHalf.of(handsFree = false, mine = null, silenced = false))
        assertEquals(Half.CAMERA_ON, FloatingHalf.of(handsFree = true, mine = Target.CAMERA_ON, silenced = false))
        assertEquals(Half.CAMERA_OFF, FloatingHalf.of(handsFree = true, mine = Target.CAMERA_OFF, silenced = false))
        // Paused, refused or carried by a call: nothing to switch.
        assertEquals(Half.DIM, FloatingHalf.of(handsFree = true, mine = null, silenced = false))
        // Silenced: Push is grey and the half does nothing.
        assertEquals(Half.DIM, FloatingHalf.of(handsFree = false, mine = null, silenced = true))
        assertTrue(FloatingHalf.teal(Half.CAMERA_OFF))
        assertFalse(FloatingHalf.teal(Half.CAMERA_ON))
    }

    @Test
    fun aTapOnTheLockHalfOnlyHints() {
        assertEquals(Tap.HINT, FloatingHalf.tap(Half.LOCK))
        assertEquals(Tap.CAMERA_ON, FloatingHalf.tap(Half.CAMERA_ON))
        assertEquals(Tap.CAMERA_OFF, FloatingHalf.tap(Half.CAMERA_OFF))
        assertEquals(Tap.NOTHING, FloatingHalf.tap(Half.DIM))
    }

    @Test
    fun holdingPushAndSlidingOntoTheHalfLocksHandsFree() {
        val g = PushGesture(FloatingHalf.PUSH)
        assertEquals(listOf<PushGesture.Step>(PushGesture.Step.Down), g.down(0L, cantHear = false, canVideo = true))
        assertEquals(emptyList(), g.move(reach - 1, 0f, 500L))
        assertEquals(listOf<PushGesture.Step>(PushGesture.Step.Target), g.move(reach, 4f, 600L))
        assertEquals(listOf<PushGesture.Step>(PushGesture.Step.Lock(LockKind.VOICE)), g.up(900L))
    }

    @Test
    fun slidingUpOrLeftDoesNothingHere() {
        val g = PushGesture(FloatingHalf.PUSH)
        g.down(0L, cantHear = false, canVideo = true)
        // No slide up to video in the floating chat: up is only a hold.
        assertEquals(emptyList(), g.move(0f, -200f, 500L))
        assertEquals(emptyList(), g.move(-200f, 0f, 600L))
        assertEquals(listOf<PushGesture.Step>(PushGesture.Step.Up(tap = false)), g.up(900L))
    }

    @Test
    fun theMicrophoneSlidSidewaysOntoTheHalfSwitchesTheCamera() {
        val on = FloatingHalf.mute()
        on.down(Target.CAMERA_ON, canCamera = true)
        assertEquals(listOf(MuteGesture.Step.Warm(true), MuteGesture.Step.Light), on.move(reach, 0f))
        assertEquals(listOf(MuteGesture.Step.Camera(true), MuteGesture.Step.Warm(false)), on.up())

        val off = FloatingHalf.mute()
        off.down(Target.CAMERA_OFF, canCamera = true)
        assertEquals(listOf<MuteGesture.Step>(MuteGesture.Step.Light), off.move(reach, 0f))
        assertEquals(listOf<MuteGesture.Step>(MuteGesture.Step.Camera(false)), off.up())
    }

    @Test
    fun theOldTargetsAreNotThereAnyMore() {
        // Up (where the camera on was) and left (where the camera off was) reach nothing; let go after a slide changes nothing.
        val g = FloatingHalf.mute()
        g.down(Target.CAMERA_ON, canCamera = true)
        assertEquals(emptyList(), g.move(0f, -200f))
        assertEquals(emptyList(), g.up())
        val h = FloatingHalf.mute()
        h.down(Target.CAMERA_OFF, canCamera = true)
        assertEquals(emptyList(), h.move(-200f, 0f))
        assertEquals(emptyList(), h.up())
        // A short tap still stops.
        val t = FloatingHalf.mute()
        t.down(Target.CAMERA_ON, canCamera = true)
        assertEquals(listOf<MuteGesture.Step>(MuteGesture.Step.Stop), t.up())
    }

    @Test
    fun overTheHalfIsSidewaysTowardIt() {
        assertTrue(FloatingHalf.over(reach, 10f))
        assertFalse(FloatingHalf.over(reach - 1, 0f))
        assertFalse(FloatingHalf.over(reach, -reach - 10))
        assertFalse(FloatingHalf.over(-reach, 0f))
    }
}
