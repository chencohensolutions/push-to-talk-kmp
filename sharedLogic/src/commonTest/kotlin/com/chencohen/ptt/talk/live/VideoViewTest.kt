package com.chencohen.ptt.talk.live

import com.chencohen.ptt.calls.CallGrid
import com.chencohen.ptt.talk.RoomView
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VideoViewTest {
    private fun near(a: Float, b: Float) = assertTrue(abs(a - b) < 0.01f, "$a != $b")

    @Test
    fun theChipCyclesFaceFillFitAndADoubleTapGoesToFitAndBack() {
        assertEquals(VideoView.Mode.FILL, VideoView.next(VideoView.Mode.FACE))
        assertEquals(VideoView.Mode.FIT, VideoView.next(VideoView.Mode.FILL))
        assertEquals(VideoView.Mode.FACE, VideoView.next(VideoView.Mode.FIT))
        assertEquals(VideoView.Mode.FIT, VideoView.doubleTap(VideoView.Mode.FACE, VideoView.Mode.FACE))
        assertEquals(VideoView.Mode.FILL, VideoView.doubleTap(VideoView.Mode.FIT, VideoView.Mode.FILL))
        assertEquals(VideoView.Mode.FACE, VideoView.doubleTap(VideoView.Mode.FIT, VideoView.Mode.FIT))
    }

    @Test
    fun fitShowsTheWholePicture() {
        val p = VideoView.place(360f, 780f, 0.75f, VideoView.Mode.FIT, null)
        assertTrue(VideoView.seen(360f, 780f, 0.75f, p).whole)
    }

    @Test
    fun fillOnATallScreenShowsTheMiddleOfAThreeByFourPicture() {
        // 3:4 picture on a 360x780 screen: full height, 360/(780*0.75) = 0.615 of the width, centred.
        val s = VideoView.seen(360f, 780f, 0.75f, VideoView.place(360f, 780f, 0.75f, VideoView.Mode.FILL, null))
        near(s.top, 0f); near(s.bottom, 1f)
        near(s.right - s.left, 360f / 585f)
        near((s.left + s.right) / 2, 0.5f)
    }

    @Test
    fun faceFillsAndSlidesTowardTheFace() {
        val face = CallGrid.Face.of(0.25f, 0.4f, 0.3f)
        val s = VideoView.seen(360f, 780f, 0.75f, VideoView.place(360f, 780f, 0.75f, VideoView.Mode.FACE, face))
        // Still filling (no empty room), and the crop moved left toward the face.
        assertTrue(s.right - s.left <= 360f / 585f + 0.01f)
        assertTrue((s.left + s.right) / 2 < 0.5f)
        assertTrue(s.left <= 0.25f && s.right >= 0.25f)
        // Without a face seen, Face is Fill.
        assertEquals(VideoView.place(360f, 780f, 0.75f, VideoView.Mode.FILL, null), VideoView.place(360f, 780f, 0.75f, VideoView.Mode.FACE, null))
    }

    @Test
    fun whatEverybodySeesIsWhereTheyAllOverlap() {
        val a = RoomView.Seen(0.2f, 0f, 0.8f, 1f, 0.75f)
        val b = RoomView.Seen(0f, 0.1f, 1f, 0.9f, 0.75f)
        assertEquals(RoomView.Seen(0.2f, 0.1f, 0.8f, 0.9f, 0.75f), VideoView.common(listOf(a, b)))
        assertNull(VideoView.common(emptyList()))
        assertNull(VideoView.common(listOf(RoomView.Seen(0f, 0f, 0.3f, 1f, 0.75f), RoomView.Seen(0.5f, 0f, 1f, 1f, 0.75f))))
        val m = VideoView.mirrored(RoomView.Seen(0.3f, 0f, 0.9f, 1f, 0.75f))
        near(m.left, 0.1f); near(m.right, 0.7f); near(m.top, 0f); near(m.bottom, 1f)
    }
}
