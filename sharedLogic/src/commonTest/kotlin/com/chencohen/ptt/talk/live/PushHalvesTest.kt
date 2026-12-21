package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.live.MuteGesture.Target
import com.chencohen.ptt.talk.live.PushHalves.Left
import com.chencohen.ptt.talk.live.PushHalves.Look
import com.chencohen.ptt.talk.live.PushHalves.Right
import com.chencohen.ptt.talk.live.PushHalves.Tap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Push with two halves: the camera on the left, the lock on the right. */
class PushHalvesTest {
    private val reach = PushHalves.REACH_DP

    @Test
    fun atRestTheCameraIsLeftAndTheLockRight() {
        assertEquals(Look(Left.CAMERA, Right.LOCK, false), PushHalves.of(false, null, silenced = false, cantHear = false))
        // Someone can't hear: the right half is the bell.
        assertEquals(Look(Left.CAMERA, Right.BELL, false), PushHalves.of(false, null, silenced = false, cantHear = true))
        // Silenced: both dimmed.
        assertEquals(Look(Left.DIM, Right.DIM, false), PushHalves.of(false, null, silenced = true, cantHear = false))
    }

    @Test
    fun handsFreeTheCameraSwitchesAndTheLockIsLit() {
        val voice = PushHalves.of(true, Target.CAMERA_ON, silenced = false, cantHear = false)
        assertEquals(Look(Left.CAMERA, Right.ON, true), voice)
        assertFalse(voice.teal)
        val video = PushHalves.of(true, Target.CAMERA_OFF, silenced = false, cantHear = true)
        assertEquals(Look(Left.CAMERA_OFF, Right.ON, true), video)
        assertTrue(video.teal)
        // Paused, refused or carried by a call: nothing to switch.
        assertEquals(Look(Left.DIM, Right.DIM, true), PushHalves.of(true, null, silenced = false, cantHear = false))
    }

    @Test
    fun aTapOnAHalfAtRestOnlyHints() {
        val rest = PushHalves.of(false, null, false, false)
        assertEquals(Tap.HINT, PushHalves.tapLeft(rest))
        assertEquals(Tap.HINT, PushHalves.tapRight(rest))
        assertEquals(Tap.HINT, PushHalves.tapRight(PushHalves.of(false, null, false, true)))
        val voice = PushHalves.of(true, Target.CAMERA_ON, false, false)
        assertEquals(Tap.CAMERA_ON, PushHalves.tapLeft(voice))
        assertEquals(Tap.NOTHING, PushHalves.tapRight(voice))
        assertEquals(Tap.CAMERA_OFF, PushHalves.tapLeft(PushHalves.of(true, Target.CAMERA_OFF, false, false)))
        val dim = PushHalves.of(false, null, true, false)
        assertEquals(Tap.NOTHING, PushHalves.tapLeft(dim))
        assertEquals(Tap.NOTHING, PushHalves.tapRight(dim))
    }

    @Test
    fun slidingRightAndLettingGoIsHandsFreeVoice() {
        val g = PushGesture(PushHalves.PUSH)
        g.down(0L, cantHear = false, canVideo = true)
        assertEquals(emptyList(), g.move(reach - 1, 0f, 500L))
        assertEquals(listOf<PushGesture.Step>(PushGesture.Step.Target), g.move(reach, 4f, 600L))
        assertEquals(listOf<PushGesture.Step>(PushGesture.Step.Lock(LockKind.VOICE)), g.up(900L))
    }

    @Test
    fun onTheBellItIsUrgent() {
        val g = PushGesture(PushHalves.PUSH)
        g.down(0L, cantHear = true, canVideo = true)
        g.move(reach + 5, 0f, 600L)
        assertEquals(listOf<PushGesture.Step>(PushGesture.Step.Lock(LockKind.URGENT)), g.up(900L))
    }

    @Test
    fun slidingLeftAndLettingGoIsHandsFreeVideo() {
        val g = PushGesture(PushHalves.PUSH)
        g.down(0L, cantHear = false, canVideo = true)
        val steps = g.move(-reach, 0f, 600L)
        assertTrue(PushGesture.Step.LockTarget in steps)
        assertTrue(g.onLock)
        assertTrue(PushGesture.Step.Lock(LockKind.VIDEO) in g.up(900L))
    }

    @Test
    fun withoutTheCameraTheLeftHalfAsksOnce() {
        val g = PushGesture(PushHalves.PUSH)
        g.down(0L, cantHear = false, canVideo = false)
        assertTrue(PushGesture.Step.AskCamera in g.move(-reach, 0f, 600L))
        assertFalse(PushGesture.Step.AskCamera in g.move(-reach - 5, 0f, 700L))
        assertFalse(g.onLock)
    }

    @Test
    fun slidingBackOffAHalfPutsItOutAndLettingGoIsAPlainPush() {
        val g = PushGesture(PushHalves.PUSH)
        g.down(0L, cantHear = false, canVideo = true)
        g.move(reach, 0f, 600L)
        assertEquals(listOf<PushGesture.Step>(PushGesture.Step.Leave), g.move(10f, 0f, 700L))
        assertEquals(listOf<PushGesture.Step>(PushGesture.Step.Up(false)), g.up(1_500L))
    }

    @Test
    fun upAndDownDoNotReachAHalf() {
        val g = PushGesture(PushHalves.PUSH)
        g.down(0L, cantHear = false, canVideo = true)
        g.move(0f, -200f, 600L)
        assertFalse(g.onLock || g.onTarget)
    }

    @Test
    fun handsFreeTheMicrophonesSlideLeftSwitchesTheCamera() {
        val m = PushHalves.mute()
        m.down(Target.CAMERA_ON, canCamera = true)
        assertEquals(listOf<MuteGesture.Step>(MuteGesture.Step.Light), m.move(-reach, 0f).filter { it !is MuteGesture.Step.Warm })
        assertEquals(MuteGesture.Step.Camera(true), m.up().first())
        // To the right: nothing.
        m.down(Target.CAMERA_OFF, canCamera = true)
        m.move(reach * 2, 0f)
        assertTrue(m.up().isEmpty())
    }

    @Test
    fun theCircleTravelsWithTheThumbThenARubberBand() {
        val c = PushHalves.centre(60f)
        assertEquals(48f, c)
        assertEquals(20f, PushHalves.travel(20f, c, left = true, right = true, docked = false))
        assertEquals(-48f, PushHalves.travel(-48f, c, left = true, right = true, docked = false))
        // Past the middle, a quarter of the finger's way, at most 12 dp.
        assertEquals(52f, PushHalves.travel(64f, c, left = true, right = true, docked = false))
        assertEquals(60f, PushHalves.travel(200f, c, left = true, right = true, docked = false))
        // Docked on the half it reached: at its middle.
        assertEquals(c, PushHalves.travel(reach, c, left = true, right = true, docked = true))
        // Not toward a half that takes no slide.
        assertEquals(0f, PushHalves.travel(40f, c, left = true, right = false, docked = false))
    }

    @Test
    fun theNearHalfGrowsAndTheOtherFades() {
        assertEquals(0.5f, PushHalves.near(reach / 2, reached = false))
        assertEquals(0.99f, PushHalves.near(reach * 2, reached = false))
        assertEquals(1f, PushHalves.near(0f, reached = true))
        assertEquals(1.15f, PushHalves.scale(1f), 0.0001f)
        assertEquals(0.4f, PushHalves.otherAlpha(1f), 0.0001f)
        assertEquals(1f, PushHalves.otherAlpha(0f))
    }
}
