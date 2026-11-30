package com.chencohen.ptt.talk

import kotlin.test.Test
import kotlin.test.assertEquals

class VideoShapeTest {
    @Test
    fun aTurnedFrameIsShownTheOtherWay() {
        assertEquals(0.75f, VideoShape.upright(640, 480, 90, VideoShape.UPRIGHT))
        assertEquals(640f / 480f, VideoShape.upright(640, 480, 180, VideoShape.UPRIGHT))
        assertEquals(VideoShape.UPRIGHT, VideoShape.upright(0, 0, 0, VideoShape.UPRIGHT), "no size yet: the fallback")
        assertEquals(0.75f, VideoShape.upright(VideoShape.SIDEWAYS, 270))
    }
}
