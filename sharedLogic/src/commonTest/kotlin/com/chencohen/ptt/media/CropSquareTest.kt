package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.CropContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CropSquareTest {
    private val whole = CropContent()

    @Test
    fun theLargestSquareIsInTheMiddle() {
        assertEquals(CropContent(top = 1_250, bottom = 1_250), CropSquare.largest(whole, 3000, 4000))
        assertEquals(CropContent(left = 2_500, right = 2_500), CropSquare.largest(whole, 4000, 2000))
        assertEquals(whole, CropSquare.largest(whole, 2000, 2000), "a square one loses nothing")
        // Whatever was trimmed before.
        assertEquals(CropContent(top = 1_250, bottom = 1_250), CropSquare.largest(CropContent(top = 6_000, left = 500), 3000, 4000))
    }

    @Test
    fun aPointOfInterestStaysInside() {
        val made = CropSquare.largest(CropContent(focusX = 9_000, focusY = 200, hasFocus = true), 3000, 4000)
        assertEquals(CropContent(top = 1_250, bottom = 1_250, focusX = 9_000, focusY = 1_250, hasFocus = true), made)
    }

    @Test
    fun aSquareIsKnownAsOne() {
        for ((w, h) in listOf(3000 to 4000, 4032 to 3024, 1079 to 2341)) {
            assertTrue(CropSquare.isOne(CropSquare.largest(whole, w, h), w, h), "$w x $h")
            assertTrue(CropSquare.isOne(CropSquare.dragged(CropSquare.largest(whole, w, h), w, h, 777f, byTop = true), w, h), "$w x $h, smaller")
        }
        assertFalse(CropSquare.isOne(CropContent(top = 1_000), 3000, 4000))
        assertFalse(CropSquare.isOne(whole, 2000, 2000), "nothing trimmed")
        assertFalse(CropSquare.isOne(whole, 0, 0))
    }

    @Test
    fun aDraggedLineKeepsItASquareWithTheOtherLineStill() {
        val square = CropSquare.largest(whole, 3000, 4000)
        // 500 to 3500 down; the top line dragged down until 1500 are left: 2000 to 3500, its sides 750 in from each side.
        assertEquals(CropContent(top = 5_000, bottom = 1_250, left = 2_500, right = 2_500), CropSquare.dragged(square, 3000, 4000, 1500f, byTop = true))
        assertEquals(CropContent(top = 1_250, bottom = 5_000, left = 2_500, right = 2_500), CropSquare.dragged(square, 3000, 4000, 1500f, byTop = false))
    }

    @Test
    fun itStaysInThePicture() {
        val square = CropSquare.largest(whole, 3000, 4000)
        assertEquals(3000f, CropSquare.side(CropSquare.dragged(square, 3000, 4000, 9000f, byTop = true), 3000), 1f)
        // Its bottom line at 1500: no more than that over it.
        val high = CropContent(top = 1_250, bottom = 6_250, left = 0, right = 6_667)
        val grown = CropSquare.dragged(high, 3000, 4000, 9000f, byTop = true)
        assertEquals(0, grown.top)
        assertEquals(6_250, grown.bottom)
        assertEquals(0, grown.left, "it slides aside where the picture ends")
        assertEquals(1500f, CropSquare.side(grown, 3000), 1f)
        // No smaller than a crop may be, each way.
        val least = CropSquare.dragged(square, 3000, 4000, 1f, byTop = false)
        assertEquals(least, least.clean())
        assertEquals(400f, CropSquare.side(least, 3000), 1f)
    }

    @Test
    fun theSameSquareInAnotherPicture() {
        assertEquals(CropSquare.largest(whole, 4000, 2000), CropSquare.sameIn(CropSquare.largest(whole, 3000, 4000), 3000, 4000, 4000, 2000))
        // Half as large as can be, at the top left: so in the other.
        val corner = CropContent(top = 0, bottom = 6_250, left = 0, right = 5_000)
        assertEquals(CropContent(top = 0, bottom = 5_000, left = 0, right = 7_500), CropSquare.sameIn(corner, 3000, 4000, 4000, 2000))
    }

    @Test
    fun theChatsOwnSquareIsTheSameOne() {
        // Untouched, the chat cuts a tall one to the largest square in its middle (hen); a point set by hand moves it.
        fun cutOff(crop: CropContent?): Float {
            val item = AttachmentContent(id = "a", width = 3000, height = 4000, crop = crop)
            val (x, y) = item.crop?.focusInCrop ?: (0.5f to 0.5f)
            return PictureGroups.cover(300f * ChatShape.of(item, squares = true), 300f, item.shownWidth.toFloat() / item.shownHeight, x, y).also { assertEquals(300f, it.width); assertEquals(400f, it.height) }.top
        }
        assertEquals(-50f, cutOff(null), 0.01f)
        assertEquals(0f, cutOff(CropContent(focusX = 5_000, focusY = 0, hasFocus = true)), 0.01f)
        assertEquals(-100f, cutOff(CropContent(focusX = 5_000, focusY = 10_000, hasFocus = true)), 0.01f)
    }
}
