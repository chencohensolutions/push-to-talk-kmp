package com.chencohen.ptt.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PictureReelTest {
    /** They begin at 0, 40, 120, 180 and end at 280; their centres are at 20, 80, 150, 230. */
    private val reel = PictureReel(listOf(40, 80, 60, 100))
    private val room = 300

    /** Picture [i]'s centre in the strip while [place] is chosen. */
    private fun centre(i: Int, place: Float) = reel.begins(i, reel.offset(place), room) + listOf(40, 80, 60, 100)[i] / 2f

    @Test
    fun theChosenOneIsInTheMiddleTheFirstAndTheLastToo() {
        for (i in 0..3) assertEquals(150f, centre(i, i.toFloat()))
        assertEquals(listOf(20f, 80f, 150f, 230f), (0..3).map { reel.offset(it.toFloat()) })
        // Two that would fit side by side, too.
        assertEquals(130f, PictureReel(listOf(40, 40)).run { begins(0, offset(0f), 300) })
    }

    @Test
    fun aSwipeOfTheBigOneMovesTheReelAsFarAsItWent() {
        assertEquals(50f, reel.offset(0.5f))
        assertEquals(97.5f, reel.offset(1.25f))
        // One and the next are as far from the middle on both sides of it.
        assertEquals(120f, centre(0, 0.5f))
        assertEquals(180f, centre(1, 0.5f))
        // Pulled past an end: it stays.
        assertEquals(20f, reel.offset(-0.4f))
        assertEquals(230f, reel.offset(3.7f))
    }

    @Test
    fun theRingTakesTheWidthOfWhatIsUnderIt() {
        assertEquals(listOf(40f, 80f, 60f, 100f), (0..3).map { reel.ring(it.toFloat()) })
        assertEquals(60f, reel.ring(0.5f))
        assertEquals(75f, reel.ring(1.25f))
        assertEquals(40f, reel.ring(-1f))
        assertEquals(100f, reel.ring(9f))
    }

    @Test
    fun aPlaceAndItsOffsetAreTheSameBothWays() {
        for (p in listOf(0f, 0.3f, 1f, 1.5f, 2.75f, 3f)) assertEquals(p, reel.place(reel.offset(p)), 0.0001f)
        assertEquals(0f, reel.place(-50f))
        assertEquals(3f, reel.place(900f))
    }

    @Test
    fun letGoItStopsAtTheNearest() {
        assertEquals(0, reel.stop(49f))
        assertEquals(1, reel.stop(51f))
        // Between the second's centre at 80 and the third's at 150: 115, whatever their widths.
        assertEquals(1, reel.stop(114f))
        assertEquals(2, reel.stop(116f))
        // A fling past an end.
        assertEquals(0, reel.stop(-4_000f))
        assertEquals(3, reel.stop(4_000f))
    }

    @Test
    fun aFingerMovesItWithItAndInHebrewTheOtherWay() {
        // To the left brings the next one.
        assertEquals(110f, reel.dragged(80f, -30f, mirrored = false))
        assertEquals(110f, reel.dragged(80f, 30f, mirrored = true))
        assertEquals(20f, reel.dragged(80f, 500f, mirrored = false), "the first stops in the middle")
        assertEquals(230f, reel.dragged(80f, 500f, mirrored = true), "and the last")
    }

    @Test
    fun onlyWhatShowsIsMade() {
        assertEquals(0..3, reel.seen(reel.offset(1f), room, spare = 0))
        // 100 wide with the last in the middle: it fills it; the one before it ends at the strip's edge.
        assertEquals(3..3, reel.seen(reel.offset(3f), 100, spare = 0))
        assertEquals(2..3, reel.seen(reel.offset(3f), 100, spare = 10))
        assertEquals(0..1, reel.seen(reel.offset(0f), 100, spare = 0))
    }

    @Test
    fun oneOrNoneIsStill() {
        val one = PictureReel(listOf(50))
        assertEquals(25f to 50f, one.offset(0.5f) to one.ring(0.5f))
        assertEquals(25f, one.dragged(25f, -80f, mirrored = false))
        assertEquals(0, one.stop(500f))
        val none = PictureReel(emptyList())
        assertTrue(none.isEmpty)
        assertEquals(listOf(0f, 0f, 0f), listOf(none.offset(1f), none.ring(1f), none.dragged(3f, 4f, mirrored = true)))
        assertEquals(0, none.stop(10f))
        assertTrue(none.seen(0f, 100, 0).isEmpty())
    }

    @Test
    fun aPageThatIsNotInTheStripIsPassedOver() {
        assertEquals(1.5f, PictureReel.skipping(1.5f, -1))
        // Page 2 is a file: pages 0, 1, 3 are the strip's 0, 1, 2.
        assertEquals(listOf(0f, 0.5f, 1f, 1f, 1f, 1.5f, 2f), listOf(0f, 0.5f, 1f, 1.5f, 2f, 2.5f, 3f).map { PictureReel.skipping(it, 2) })
    }

    @Test
    fun theReelTurnsTheViewerToItsPage() {
        assertEquals(listOf(0, 1, 2), (0..2).map { PictureReel.page(it, -1) })
        // Page 1 is a file.
        assertEquals(listOf(0, 2, 3), (0..2).map { PictureReel.page(it, 1) })
        for (at in 0..2) assertEquals(at.toFloat(), PictureReel.skipping(PictureReel.page(at, 1).toFloat(), 1))
    }

    @Test
    fun aDraggedReelPassesEveryPictureOnItsWay() {
        // What is shown while a finger moves it by 10 at a time, from the first to the last.
        val passed = (0..21).map { reel.stop(reel.offset(0f) + it * 10f) }.distinct()
        assertEquals(listOf(0, 1, 2, 3), passed)
    }

    @Test
    fun theBigPictureGoesAsideForTheReelWhenItFits() {
        // A screen of 800: 60 over it, 100 under it; the middle of what is left is 20 higher.
        assertEquals(-20f, PictureReel.aside(400f, 800f, before = 60f, after = 100f))
        assertEquals(-20f, PictureReel.aside(640f, 800f, 60f, 100f))
        assertEquals(0f, PictureReel.aside(641f, 800f, 60f, 100f), "it fills more than that: it stays")
    }
}
