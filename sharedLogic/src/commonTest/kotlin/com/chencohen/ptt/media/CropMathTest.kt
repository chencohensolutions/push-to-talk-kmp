package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.CropContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CropMathTest {
    // A 400x800 area, a 2:1 landscape picture of 4000x2000 pixels.
    private fun math() = CropMath(400f, 800f, 2f, 4000, 2000).also { it.reset(CropContent()) }

    @Test fun wholePictureFillsTheWidthAndSitsInTheMiddle() {
        val m = math()
        assertEquals(400f, m.frameW)
        assertEquals(200f, m.frameH(CropContent()))
        assertEquals(300f, m.frameTop)
        assertEquals(CropMath.Drag.TOP, m.hit(310f, CropContent()))
        assertEquals(CropMath.Drag.BOTTOM, m.hit(490f, CropContent()))
        assertEquals(CropMath.Drag.MOVE, m.hit(400f, CropContent()))
    }

    @Test fun draggingTheTopLineTrimsAndTheFrameGlidesBackToTheMiddle() {
        val m = math()
        var c = CropContent()
        c = m.drag(CropMath.Drag.TOP, c, 0f, 50f)
        assertEquals(2500, c.top)
        assertEquals(350f, m.frameTop)
        val to = m.glideTarget(c)!!
        assertEquals(400f, to[0])
        // The kept part is 150 high on screen, so its top is 325 in the middle of 800.
        assertEquals(325f, to[1])
    }

    @Test fun trimIsLimitedToWhatStays() {
        val m = math()
        val c = m.drag(CropMath.Drag.TOP, CropContent(bottom = 5000), 0f, 10_000f)
        assertTrue(c.top + c.bottom <= CropContent.WHOLE - CropContent.MIN_KEPT)
    }

    @Test fun pinchZoomsInAroundTheFingersKeepingTheFrame() {
        val m = math()
        val c = m.pinch(CropContent(), 2f, 200f, 400f, 0f, 0f)
        assertEquals(5000, c.keptWidth)
        // Zoomed in the middle: the same amount trimmed from both sides.
        assertEquals(c.left, c.right)
    }

    @Test fun tapSetsTheFocusInsideTheKeptPart() {
        val m = math()
        val c = m.tap(CropContent(), 100f, 400f)
        assertTrue(c.hasFocus)
        assertEquals(2500, c.focusX)
        assertEquals(5000, c.focusY)
    }

    @Test fun sharpnessNamesTheWidestScreenItFills() {
        val m = math()
        assertEquals(2880, m.fills(CropContent()))
        assertEquals(false, m.blurry(CropContent()))
        // Half the width of a 4000 px picture is 2000: fills 1440 but not 2160.
        val half = CropContent(left = 2500, right = 2500)
        assertEquals(1440, m.fills(half))
        // A tenth: 400 px, below 1080.
        val tiny = CropContent(left = 4500, right = 4500)
        assertEquals(0, m.fills(tiny))
        assertTrue(m.blurry(tiny))
    }
}
