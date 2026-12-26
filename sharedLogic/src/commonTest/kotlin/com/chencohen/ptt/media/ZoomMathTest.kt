package com.chencohen.ptt.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ZoomMathTest {
    // A 400x800 screen, a landscape 2:1 picture of 3000 px: fitted 400x200, fills at 4x, its own pixels at 7.5x.
    private val zoom = ZoomMath(400f, 800f, 2f, 3000)

    @Test fun fitsAndFills() {
        assertEquals(400f, zoom.fittedW)
        assertEquals(200f, zoom.fittedH)
        assertEquals(4f, zoom.fill)
        assertEquals(15f, zoom.maxScale)
        assertEquals(listOf(1f, 4f, 15f / 2), zoom.levels)
    }

    @Test fun doubleTapFillsThenReturns() {
        assertEquals(4f, zoom.doubleTapScale(1f))
        assertEquals(1f, zoom.doubleTapScale(4f))
        // A picture that already fills the screen has nothing to zoom to.
        assertEquals(1f, ZoomMath(400f, 800f, 0.5f, 3000).doubleTapScale(1f))
    }

    @Test fun clampKeepsCentredAndInside() {
        assertEquals(0f, zoom.clampX(50f, 1f))
        assertEquals(0f, zoom.clampY(50f, 1f))
        // At 4x the picture is 1600 wide: 600 each way; 800 high, as tall as the screen: centred.
        assertEquals(600f, zoom.clampX(900f, 4f))
        assertEquals(0f, zoom.clampY(30f, 4f))
    }

    @Test fun pinchSnapsWithinFifteenPercent() {
        assertEquals(1f, zoom.settleScale(0.8f))
        assertEquals(4f, zoom.settleScale(3.7f))
        assertNull(zoom.settleScale(2.2f))
        assertNull(zoom.settleScale(4f))
    }

    @Test fun transformZoomsAroundTheFocus() {
        val next = zoom.transform(1f, 0f, 0f, 100f, 0f, 4f, 0f, 0f)
        assertEquals(4f, next.scale)
        // The point under the finger stays under it: 100 - (100 - 0) * 4 = -300.
        assertEquals(-300f, next.x)
    }

    @Test fun visiblePartAtFittedIsAllOfIt() {
        val part = assertNotNull(zoom.visible(1f, 0f, 0f, 0f))
        assertEquals(0f, part[0]); assertEquals(1f, part[2])
        assertTrue(part[1] == 0f && part[3] == 1f)
    }
}
