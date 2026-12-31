package com.chencohen.ptt.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StripRingTest {
    private val widths = listOf(40, 80, 60, 100)

    @Test
    fun itSlidesFromOneToTheNextTakingItsWidth() {
        assertEquals(StripRing.Span(0f, 40f), StripRing.at(0f, widths, seen = 0, seenAt = 0))
        assertEquals(StripRing.Span(20f, 60f), StripRing.at(0.5f, widths, 0, 0))
        assertEquals(StripRing.Span(40f, 80f), StripRing.at(1f, widths, 0, 0))
        assertEquals(StripRing.Span(180f, 100f), StripRing.at(3f, widths, 0, 0))
    }

    @Test
    fun itGoesWithTheScrolledStrip() {
        // Scrolled by 50, the second is the first one seen.
        assertEquals(StripRing.Span(-10f, 80f), StripRing.at(1f, widths, seen = 1, seenAt = -10))
        assertEquals(StripRing.Span(130f, 100f), StripRing.at(3f, widths, 1, -10))
        assertEquals(StripRing.Span(-50f, 40f), StripRing.at(0f, widths, 1, -10), "one scrolled out")
        assertEquals(StripRing.at(1.25f, widths, 1, -10), StripRing.at(1.25f, widths, 3, 130), "whichever one is seen")
    }

    @Test
    fun itStaysInTheStrip() {
        assertEquals(StripRing.at(0f, widths, 0, 0), StripRing.at(-0.4f, widths, 0, 0))
        assertEquals(StripRing.at(3f, widths, 0, 0), StripRing.at(3.7f, widths, 0, 0))
        assertNull(StripRing.at(0f, widths, seen = 4, seenAt = 0), "one just taken out")
        assertNull(StripRing.at(0f, emptyList(), 0, 0))
    }

    @Test
    fun inHebrewItBeginsAtTheRight() {
        assertEquals(StripRing.Span(260f, 40f), StripRing.Span(0f, 40f).mirrored(300f))
    }

    @Test
    fun aPageThatIsNotInTheStripIsPassedOver() {
        assertEquals(1.5f, StripRing.skipping(1.5f, -1))
        // Page 2 is a file: pages 0, 1, 3 are the strip's 0, 1, 2.
        assertEquals(listOf(0f, 0.5f, 1f, 1f, 1f, 1.5f, 2f), listOf(0f, 0.5f, 1f, 1.5f, 2f, 2.5f, 3f).map { StripRing.skipping(it, 2) })
    }
}
