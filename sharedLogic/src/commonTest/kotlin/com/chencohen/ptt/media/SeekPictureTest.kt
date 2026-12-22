package com.chencohen.ptt.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SeekPictureTest {
    @Test
    fun picturesAreTwoASecondAtMostAndAbout200OverTheBar() {
        assertEquals(1_500, SeekPicture.moment(1_300, 20_000))
        assertEquals(1_000, SeekPicture.moment(1_200, 20_000))
        // Two hours: every ten seconds.
        assertEquals(610_000, SeekPicture.moment(607_000, 7_200_000))
        assertTrue((0..600_000L step 100).map { SeekPicture.moment(it, 600_000) }.toSet().size <= 202)
    }

    @Test
    fun aMomentIsInsideTheVideo() {
        assertEquals(0, SeekPicture.moment(-40, 20_000))
        assertEquals(19_999, SeekPicture.moment(20_000, 20_000))
        assertEquals(0, SeekPicture.moment(0, 0))
    }

    @Test
    fun aPictureKeepsTheVideosShape() {
        assertEquals(76, SeekPicture.size(9f / 16).let { (w, _) -> (w + 0.5f).toInt() })
        assertEquals(SeekPicture.TALL, SeekPicture.size(9f / 16).second, 0.01f)
        assertEquals(SeekPicture.WIDE, SeekPicture.size(16f / 9).first, 0.01f)
        assertEquals(74.25f, SeekPicture.size(16f / 9).second, 0.01f)
        assertEquals(SeekPicture.size(9f / 16), SeekPicture.size(0f))
    }

    @Test
    fun itFollowsTheDotAndStaysOnTheScreen() {
        assertEquals(150f, SeekPicture.left(200f, 100f, 0f, 400f))
        assertEquals(0f, SeekPicture.left(10f, 100f, 0f, 400f))
        assertEquals(300f, SeekPicture.left(395f, 100f, 0f, 400f))
        assertEquals(-20f, SeekPicture.left(10f, 100f, 0f, 60f))
    }

    @Test
    fun fifteenSecondsBackAndOn() {
        assertEquals(5_000, SeekPicture.skip(20_000, -15_000, 60_000, going = false))
        assertEquals(0, SeekPicture.skip(4_000, -15_000, 60_000, going = false))
        assertEquals(59_999, SeekPicture.skip(50_000, 15_000, 60_000, going = false))
        // A film still filmed: on past what there is is live.
        assertNull(SeekPicture.skip(50_000, 15_000, 60_000, going = true))
        assertEquals(35_000, SeekPicture.skip(50_000, -15_000, 60_000, going = true))
    }
}
