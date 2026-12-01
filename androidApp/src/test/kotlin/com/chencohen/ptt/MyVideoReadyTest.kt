package com.chencohen.ptt

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When my video box may start to grow (PR #149's rule: only when its picture is ready). */
class MyVideoReadyTest {
    @Test
    fun inARoomTheCamerasFirstFrameIsNotEnough() {
        // 2026-12-01, S25: the camera had frames before the lock; after it the camera stopped to feed the room.
        assertFalse(myVideoReady(inRoom = true, roomPicture = false, cameraFrame = true))
        assertTrue(myVideoReady(inRoom = true, roomPicture = true, cameraFrame = true))
    }

    @Test
    fun withoutARoomTheCamerasFirstFrameIs() {
        assertTrue(myVideoReady(inRoom = false, roomPicture = false, cameraFrame = true))
        assertFalse("no camera, no box", myVideoReady(inRoom = false, roomPicture = true, cameraFrame = false))
    }
}
