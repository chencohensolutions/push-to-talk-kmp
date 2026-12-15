package com.chencohen.ptt.face

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HeadShapeTest {
    private val size = 384

    /** A jaw from ear to ear around FaceFrame's eyes: half as wide as [half] px, its chin [chin] px down. */
    private fun jaw(half: Float = 110f, chin: Float = 330f): List<Pt> {
        val eyeY = FaceFrame.EYE_Y * size
        return (0..12).map { i ->
            val a = PI * i / 12
            Pt(size / 2f - half * cos(a).toFloat(), eyeY + (chin - eyeY) * sin(a).toFloat())
        }
    }

    @Test
    fun theFaceAndTheHairAboveItAreInsideAndTheSidesBesideTheCheeksAreNot() {
        val m = HeadShape.mask(jaw(), size)
        fun at(x: Int, y: Int) = m[y * size + x]
        val eyeY = (FaceFrame.EYE_Y * size).toInt()
        assertEquals(1f, at(size / 2, eyeY))
        assertEquals(1f, at(size / 2, 320), "the chin")
        // The hair above the forehead, and beside the temples.
        assertEquals(1f, at(size / 2, eyeY - 130))
        assertEquals(1f, at(size / 2 + 125, eyeY - 20))
        // The ears, beside the eyes and down to under the nose.
        assertEquals(1f, at(size / 2 + 135, eyeY + 20))
        assertEquals(1f, at(size / 2 - 130, eyeY + 60))
        // Someone behind, beside the cheek, and the picture's corners.
        assertEquals(0f, at(size / 2 + 150, 300))
        assertEquals(0f, at(5, 5))
        assertEquals(0f, at(size - 5, size - 5))
        assertEquals(0f, at(size / 2, 0), "far above the hair")
    }

    @Test
    fun itsEdgeIsSoft() {
        val m = HeadShape.mask(jaw(), size)
        val row = (FaceFrame.EYE_Y * size).toInt() * size
        val between = (size / 2 until size).count { m[row + it] > 0.05f && m[row + it] < 0.95f }
        assertTrue(between in 3..20, "a soft edge of a few pixels: $between")
    }

    @Test
    fun theSixtyEightPointsBecomeTheFacesParts() {
        val points = List(FaceTurn.POINTS) { i -> Pt(i.toFloat(), i * 2f) }
        val p = HeadShape.partsOf(points)
        assertEquals(6, p.leftEye.size)
        assertEquals(Pt(36f, 72f), p.leftEye.first())
        assertEquals(Pt(48f, 96f), p.upperLip.first())
        assertEquals(Pt(54f, 108f), p.upperLip.last())
        assertEquals(17, p.outline.size)
        assertTrue(Pt(60f, 120f) !in p.upperInner && Pt(64f, 128f) !in p.lowerInner)
        assertEquals(15, HeadShape.jawOf(points).size)
    }

    @Test
    fun aFaceMadeFromThemHasExpressionsThatMove() {
        // A plausible face: the eyes where FaceFrame puts them, a mouth below.
        val eyeY = FaceFrame.EYE_Y * size
        val points = List(FaceTurn.POINTS) { i ->
            when (i) {
                in 0..16 -> { val a = PI * i / 16; Pt(size / 2f - 110f * cos(a).toFloat(), eyeY + 150f * sin(a).toFloat()) }
                in 17..21 -> Pt(120f + (i - 17) * 12f, eyeY - 30f)
                in 22..26 -> Pt(216f + (i - 22) * 12f, eyeY - 30f)
                in 27..35 -> Pt(size / 2f + (i - 31) * 4f, eyeY + (i - 27) * 7f)
                in 36..41 -> { val a = 2 * PI * (i - 36) / 6; Pt(144f + 18f * cos(a).toFloat(), eyeY + 6f * sin(a).toFloat()) }
                in 42..47 -> { val a = 2 * PI * (i - 42) / 6; Pt(240f + 18f * cos(a).toFloat(), eyeY + 6f * sin(a).toFloat()) }
                in 48..59 -> { val a = PI + 2 * PI * (i - 48) / 12; Pt(size / 2f + 40f * cos(a).toFloat(), eyeY + 100f + 12f * sin(a).toFloat()) }
                else -> { val a = PI + 2 * PI * (i - 60) / 8; Pt(size / 2f + 30f * cos(a).toFloat(), eyeY + 100f + 3f * sin(a).toFloat()) }
            }
        }
        val parts = HeadShape.partsOf(points)
        for (e in Expression.entries.filter { it != Expression.NEUTRAL }) {
            val moves = FaceMotion.moves(parts, e, size, FaceMotion.CARTOON)
            assertTrue(moves.any { kotlin.math.abs(it.from.x - it.to.x) + kotlin.math.abs(it.from.y - it.to.y) > 2f }, "$e moves the face")
        }
    }
}
