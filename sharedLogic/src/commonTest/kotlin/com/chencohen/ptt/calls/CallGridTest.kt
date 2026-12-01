package com.chencohen.ptt.calls

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CallGridTest {
    private val portrait = 1080f to 2340f
    private val landscape = 2340f to 1080f

    private fun shape(count: Int, screen: Pair<Float, Float>) = CallGrid.shape(count, screen.first, screen.second)

    @Test
    fun theGridGivesTheBiggestEqualTilesForTheScreen() {
        assertEquals(CallGrid.Shape(1, 1), shape(1, portrait))
        assertEquals(CallGrid.Shape(1, 2), shape(2, portrait))
        assertEquals(CallGrid.Shape(2, 1), shape(2, landscape))
        assertEquals(CallGrid.Shape(2, 2), shape(4, portrait))
        assertEquals(CallGrid.Shape(2, 3), shape(6, portrait))
        assertEquals(CallGrid.Shape(3, 2), shape(6, landscape))
        assertEquals(CallGrid.Shape(1, 3), shape(3, portrait), "3 on a tall phone: three wide tiles beat two rows of two")
        assertEquals(CallGrid.Shape(3, 1), shape(3, landscape))
        // A squarer phone (a foldable open) still gets equal tiles.
        assertEquals(CallGrid.Shape(2, 2), CallGrid.shape(4, 1800f, 2100f))
    }

    @Test
    fun aCentredFaceNeedsNoMove() {
        // A 3:4 picture covering a 540×780 tile, the face in its middle at the head-and-shoulders size already.
        val (cw, ch) = CallGrid.content(540f, 780f, 0.75f, cover = true)
        val p = CallGrid.place(540f, 780f, cw, ch, faceX = 0.5f, faceY = 0.45f, faceHeight = 0.45f * 780f / ch, maxZoom = 2f)
        assertEquals(1f, p.scale, 0.01f)
        assertEquals(0f, p.x + (540f - cw) / 2 * 0f, 1f)
    }

    @Test
    fun anOffCentreFaceIsBroughtToTheMiddleAtTheSameScaleInEveryTile() {
        val tiles = listOf(540f to 780f, 360f to 1170f, 720f to 540f)
        for ((tw, th) in tiles) {
            val (cw, ch) = CallGrid.content(tw, th, 0.75f, cover = true)
            val faceH = 0.15f
            val p = CallGrid.place(tw, th, cw, ch, faceX = 0.3f, faceY = 0.3f, faceHeight = faceH, maxZoom = 2f)
            val ox = (tw - cw) / 2
            val oy = (th - ch) / 2
            // Where the face lands, and how tall it is, in the tile.
            val fx = ox + 0.3f * cw * p.scale + p.x
            val fy = oy + 0.3f * ch * p.scale + p.y
            val shownFace = faceH * ch * p.scale / th
            if (p.scale < 2f) assertEquals(0.45f, shownFace, 0.01f, "the same head-and-shoulders scale in a ${tw}x$th tile")
            // The tile stays covered: no empty edge.
            assertTrue(ox + p.x <= 0.5f && ox + cw * p.scale + p.x >= tw - 0.5f, "covered across in ${tw}x$th")
            assertTrue(oy + p.y <= 0.5f && oy + ch * p.scale + p.y >= th - 0.5f, "covered down in ${tw}x$th")
            // As near the middle as the picture allows.
            assertTrue(fx <= tw / 2 + 1f, "face brought toward the middle across in ${tw}x$th")
            assertTrue(fy <= th * 0.45f + 1f, "face brought toward the middle down in ${tw}x$th")
        }
    }

    @Test
    fun zoomIsCappedAndNeverBelowOne() {
        val (cw, ch) = CallGrid.content(540f, 780f, 0.75f, cover = true)
        assertEquals(2f, CallGrid.place(540f, 780f, cw, ch, 0.5f, 0.5f, faceHeight = 0.02f, maxZoom = 2f).scale)
        assertEquals(1f, CallGrid.place(540f, 780f, cw, ch, 0.5f, 0.5f, faceHeight = 0.9f, maxZoom = 2f).scale)
    }

    @Test
    fun aFittedPictureNeverShowsMoreThanItHad() {
        // Normal: the picture fits the tile exactly; following only zooms in and stays inside it.
        val p = CallGrid.place(540f, 720f, 540f, 720f, faceX = 0.9f, faceY = 0.1f, faceHeight = 0.2f, maxZoom = 1.8f)
        assertTrue(p.x <= 0f && 540f * p.scale + p.x >= 540f)
        assertTrue(p.y <= 0f && 720f * p.scale + p.y >= 720f)
    }

    @Test
    fun normalGivesThisPhonesVideoAllTheRoomLeft() {
        // hen's landscape screen: theirs 4:3 at full height, this phone's 4:3 as big as the rest allows.
        val (theirs, mine) = CallGrid.normal(2000f, 815f, 4f / 3f, 4f / 3f, landscape = true)
        assertEquals(1086.7f, theirs.width, 0.5f)
        assertEquals(815f, theirs.height)
        assertEquals(913.3f, mine.width, 0.5f)
        assertEquals(685f, mine.height, 0.5f)
        // Upright: theirs 3:4 full width, this phone's 3:4 in the whole height left.
        val (t2, m2) = CallGrid.normal(1080f, 2340f, 3f / 4f, 3f / 4f, landscape = false)
        assertEquals(1440f, t2.height, 0.5f)
        assertEquals(900f, m2.height, 0.5f)
        assertEquals(675f, m2.width, 0.5f)
        // Too little left for this phone's: both shrink together, both whole, side by side across the screen.
        val (t3, m3) = CallGrid.normal(1600f, 900f, 16f / 9f, 4f / 3f, landscape = true)
        assertEquals(1600f, t3.width + m3.width, 0.5f)
        assertEquals(t3.height, m3.height, 0.01f)
    }

    @Test
    fun aPinchedZoomIsKeptAndTheFaceStillCentred() {
        val p = CallGrid.place(540f, 960f, 540f, 720f, faceX = 0.4f, faceY = 0.5f, faceHeight = 0.1f, maxZoom = 3f, targetX = 0.5f, targetY = 0.5f, fixedZoom = 1.3f)
        assertEquals(1.3f, p.scale)
        // the face moved toward the middle (from 54 px left of it)
        assertTrue(kotlin.math.abs(p.x) > 0f)
        assertEquals(1f, CallGrid.place(540f, 960f, 540f, 720f, 0.5f, 0.5f, 0.1f, 3f, fixedZoom = 0.5f).scale)
    }

    @Test
    fun theFaceStaysWhereChosenWhenTheWindowIsElsewhere() {
        val window = CallGrid.Area(0.6f, 0.75f, 0.96f, 0.95f)
        assertEquals(0.33f, CallGrid.faceClearOf(0.33f, 0.25f, 0.3f, window))
        assertEquals(0.33f, CallGrid.faceClearOf(0.33f, 0.25f, 0.3f, null))
    }

    @Test
    fun aWindowOverTheFaceMovesItJustBelow() {
        // This phone's window at the top centre, where the face would be.
        val window = CallGrid.Area(0.3f, 0.05f, 0.7f, 0.3f)
        val at = CallGrid.faceClearOf(0.33f, 0.25f, 0.3f, window)
        assertEquals(0.3f + 0.02f + 0.15f, at, 0.001f)
    }

    @Test
    fun aWindowBelowTheChosenPlaceMovesTheFaceAboveIt() {
        val window = CallGrid.Area(0.3f, 0.6f, 0.7f, 0.85f)
        val at = CallGrid.faceClearOf(0.7f, 0.25f, 0.3f, window)
        assertEquals(0.6f - 0.02f - 0.15f, at, 0.001f)
    }

    @Test
    fun theNearestSlotIsPicked() {
        val slots = listOf(0f to 0f, 100f to 0f, 200f to 0f, 0f to 500f, 100f to 500f, 200f to 500f)
        assertEquals(5, CallGrid.nearest(slots, 180f, 420f))
        assertEquals(1, CallGrid.nearest(slots, 90f, 60f))
    }

    @Test
    fun contentCoversOrFitsAndCropShareIsTheMiddle() {
        assertEquals(1000f to 1333.3334f, CallGrid.content(1000f, 1000f, 0.75f, cover = true))
        assertEquals(750f to 1000f, CallGrid.content(1000f, 1000f, 0.75f, cover = false))
        assertEquals(0.75f to 1f, CallGrid.cropShare(1f, 0.75f), "a square picture in a 3:4 tile: its middle three quarters across")
        assertEquals(1f to 0.75f, CallGrid.cropShare(0.75f, 1f))
        assertEquals(CallGrid.Face(0.5f, 0.4f, 0.15f, 0.2f), CallGrid.Face.of(0.5f, 0.4f, 0.2f))
    }
}
