package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.live.MuteGesture.Step
import com.chencohen.ptt.talk.live.MuteGesture.Target
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Mute's slide: the camera on and off while I send hands-free. */
class MuteGestureTest {
    private val far = MuteGesture.TARGET_DP

    private fun screen(target: Target?, canCamera: Boolean = true) =
        MuteGesture(PushAxes.SCREEN).also { assertEquals(emptyList(), it.down(target, canCamera)) }

    @Test
    fun aTapStopsSending() {
        for (target in listOf(Target.CAMERA_ON, Target.CAMERA_OFF, null)) {
            val g = screen(target)
            assertEquals(emptyList(), g.move(5f, -5f))
            assertEquals(listOf<Step>(Step.Stop), g.up())
            assertFalse(g.held)
        }
    }

    @Test
    fun voiceSlidUpAndLetGoTurnsTheCameraOn() {
        val g = screen(Target.CAMERA_ON)
        assertEquals(listOf<Step>(Step.Warm(true)), g.move(0f, -(far - 1)))
        assertFalse(g.onTarget)
        assertEquals(listOf<Step>(Step.Light), g.move(0f, -far))
        assertTrue(g.onTarget)
        assertEquals(1f, g.toTarget)
        // Nothing switches before the release.
        assertEquals(emptyList(), g.move(3f, -(far + 20)))
        assertEquals(listOf(Step.Camera(true), Step.Warm(false)), g.up())
    }

    @Test
    fun videoSlidLeftAndLetGoTurnsTheCameraOff() {
        val g = screen(Target.CAMERA_OFF)
        assertEquals(listOf<Step>(Step.Light), g.move(-far, 0f))
        assertEquals(listOf<Step>(Step.Camera(false)), g.up())
        assertEquals(LockKind.VOICE, Step.Camera(false).kind)
        assertEquals(LockKind.VIDEO, Step.Camera(true).kind)
    }

    @Test
    fun slidingOffPutsTheTargetOutAndTheReleaseChangesNothing() {
        val g = screen(Target.CAMERA_ON)
        g.move(0f, -far)
        assertEquals(listOf(Step.Warm(false), Step.Leave), g.move(0f, 0f))
        assertEquals(emptyList(), g.up())
    }

    @Test
    fun aSlideShortOfTheTargetChangesNothing() {
        val g = screen(Target.CAMERA_OFF)
        g.move(-(far - 1), 0f)
        assertEquals(emptyList(), g.up())
    }

    @Test
    fun theOtherDirectionIsNoTarget() {
        val voice = screen(Target.CAMERA_ON)
        assertEquals(emptyList(), voice.move(-far, 0f))
        assertEquals(emptyList(), voice.up())
        val video = screen(Target.CAMERA_OFF)
        assertEquals(emptyList(), video.move(0f, -far))
        // Right is no target either: never mirrored.
        assertEquals(emptyList(), video.move(far, 0f))
        assertEquals(emptyList(), video.up())
    }

    @Test
    fun moreAcrossThanAlongDoesNotLight() {
        val g = screen(Target.CAMERA_ON)
        assertEquals(emptyList(), g.move(-(far + 10), -far))
        assertFalse(g.onTarget)
    }

    @Test
    fun theCameraIsAskedOncePerPressAndNeverLights() {
        val g = screen(Target.CAMERA_ON, canCamera = false)
        assertEquals(listOf(Step.Warm(true), Step.AskCamera), g.move(0f, -far))
        assertFalse(g.onTarget)
        g.move(0f, 0f)
        assertEquals(listOf<Step>(Step.Warm(true)), g.move(0f, -far))
        assertEquals(listOf<Step>(Step.Warm(false)), g.up())
        // The next press asks again.
        g.down(Target.CAMERA_ON, false)
        assertTrue(Step.AskCamera in g.move(0f, -far))
    }

    @Test
    fun cancelAndLostChangeNothing() {
        val g = screen(Target.CAMERA_ON)
        g.move(0f, -far)
        assertEquals(listOf<Step>(Step.Warm(false)), g.cancel())
        assertEquals(emptyList(), g.up())
        g.down(Target.CAMERA_OFF, true)
        assertEquals(emptyList(), g.lost())
    }

    @Test
    fun aRunThatChangesUnderTheFingerEndsTheSlide() {
        val g = screen(Target.CAMERA_ON)
        g.move(0f, -far)
        assertEquals(listOf(Step.Leave, Step.Warm(false)), g.offers(null))
        assertEquals(emptyList(), g.move(0f, -far))
        assertEquals(emptyList(), g.up())
    }

    @Test
    fun theBarsTargetsLieWherePushsDo() {
        // Docked at the top: the camera on is down, into the screen; the camera off left.
        val top = MuteGesture(PushAxes.bar(DockEdge.TOP))
        top.down(Target.CAMERA_ON, true)
        top.move(0f, far)
        assertTrue(top.onTarget)
        // Upright on a side edge: the camera off is up.
        val left = MuteGesture(PushAxes.bar(DockEdge.LEFT))
        left.down(Target.CAMERA_OFF, true)
        left.move(0f, -far)
        assertTrue(left.onTarget)
    }

    @Test
    fun whatARunOffers() {
        assertEquals(Target.CAMERA_ON, MuteGesture.offerFor(true, PushState.LIVE, video = false, call = false))
        assertEquals(Target.CAMERA_OFF, MuteGesture.offerFor(true, PushState.RENEWING, video = true, call = false))
        assertNull(MuteGesture.offerFor(false, PushState.LIVE, video = false, call = false))
        assertNull(MuteGesture.offerFor(true, PushState.PAUSED, video = false, call = false))
        assertNull(MuteGesture.offerFor(true, PushState.LIVE, video = false, call = true))
        assertNull(MuteGesture.offerFor(true, null, video = false, call = false))
    }
}
