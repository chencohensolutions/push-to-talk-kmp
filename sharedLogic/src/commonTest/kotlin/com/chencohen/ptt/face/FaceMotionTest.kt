package com.chencohen.ptt.face

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FaceMotionTest {
    /** A plain face in a 384 px picture: eyes at y 170, the mouth at y 260. */
    private fun face(): FaceParts {
        fun row(x0: Float, x1: Float, y: Float, n: Int, bend: Float = 0f) = (0 until n).map { i ->
            val t = i / (n - 1f)
            Pt(x0 + (x1 - x0) * t, y + bend * (1 - 4 * (t - 0.5f) * (t - 0.5f)))
        }
        fun eye(cx: Float) = row(cx - 20, cx + 20, 166f, 8, -6f) + row(cx - 18, cx + 18, 174f, 8, 5f)
        return FaceParts(
            upperLip = row(152f, 232f, 252f, 11, -6f), lowerLip = row(154f, 230f, 268f, 9, 8f),
            upperInner = row(158f, 226f, 259f, 9), lowerInner = row(158f, 226f, 261f, 9),
            leftEye = eye(144f), rightEye = eye(240f),
            leftBrow = row(116f, 170f, 140f, 5, -6f), rightBrow = row(214f, 268f, 140f, 5, -6f),
            nose = row(186f, 198f, 220f, 4), outline = row(90f, 294f, 330f, 12, 30f),
        )
    }

    private fun corner(moves: List<FaceMotion.Move>, left: Boolean) =
        moves.filter { it.from.y in 240f..280f && it.from.x in 140f..244f && it.from.x < 160f == left && (it.from.x < 160f || it.from.x > 224f) }
            .let { m -> if (left) m.minBy { it.from.x } else m.maxBy { it.from.x } }

    @Test
    fun aSmileLiftsTheCornersAndTheLowerLidsAndKeepsTheNose() {
        val moves = FaceMotion.moves(face(), Expression.SMILE, 384, FaceMotion.CARTOON)
        val l = corner(moves, left = true)
        val r = corner(moves, left = false)
        assertTrue(l.to.y < l.from.y - 5 && r.to.y < r.from.y - 5, "the corners up")
        assertTrue(l.to.x < l.from.x && r.to.x > r.from.x, "and out")
        val lowerLid = moves.filter { it.from.y == 174f + 5f * (1 - 4 * 0f) || it.from.y > 176f && it.from.y < 180f }
        assertTrue(lowerLid.isNotEmpty() && lowerLid.all { it.to.y <= it.from.y }, "the lower lids up")
        moves.filter { it.from.y == 220f }.forEach { assertEquals(it.from, it.to, "the nose stays") }
        assertTrue(FaceMotion.moves(face(), Expression.NEUTRAL, 384, FaceMotion.CARTOON).isEmpty())
    }

    @Test
    fun aSmileThatIsThereAlreadyIsAddedToLess() {
        val plain = corner(FaceMotion.moves(face(), Expression.SMILE, 384, FaceMotion.CARTOON), left = true)
        val smiling = corner(FaceMotion.moves(face().copy(smiling = 1f), Expression.SMILE, 384, FaceMotion.CARTOON), left = true)
        assertTrue(smiling.from.y - smiling.to.y < (plain.from.y - plain.to.y) * 0.6f)
    }

    @Test
    fun theSliderMovesTheFaceMoreOrLess() {
        fun lift(strength: Float) = corner(FaceMotion.moves(face(), Expression.SMILE, 384, strength), left = true).let { it.from.y - it.to.y }
        assertTrue(lift(FaceMotion.LEAST) < lift(FaceMotion.CARTOON) && lift(FaceMotion.CARTOON) < lift(FaceMotion.MOST))
        assertEquals(lift(FaceMotion.MOST), lift(FaceMotion.MOST * 3), "kept within the slider's ends")
    }

    @Test
    fun laughingAndSurpriseOpenTheMouthAndSadTurnsTheCornersDown() {
        for (e in listOf(Expression.LAUGH, Expression.SURPRISED)) {
            val moves = FaceMotion.moves(face(), e, 384, FaceMotion.CARTOON)
            val lowerMiddle = moves.first { it.from == Pt(192f, 276f) || (abs(it.from.x - 192f) < 1f && it.from.y > 264f) }
            assertTrue(lowerMiddle.to.y - lowerMiddle.from.y > 15f, "$e: the jaw down")
        }
        val sad = corner(FaceMotion.moves(face(), Expression.SAD, 384, FaceMotion.CARTOON), left = true)
        assertTrue(sad.to.y > sad.from.y, "sad: the corners down")
        val angry = FaceMotion.moves(face(), Expression.ANGRY, 384, FaceMotion.CARTOON).filter { it.from.y < 146f && it.from.x in 160f..176f }
        assertTrue(angry.isNotEmpty() && angry.all { it.to.y > it.from.y }, "angry: the inner brows down")
    }

    @Test
    fun theSplineGoesThroughItsPointsAndKeepsAStillPicture() {
        val from = listOf(Pt(0f, 0f), Pt(100f, 0f), Pt(0f, 100f), Pt(100f, 100f), Pt(50f, 50f))
        val to = from.map { if (it == Pt(50f, 50f)) Pt(55f, 45f) else it }
        val tps = Tps(from, to)
        for ((a, b) in from.zip(to)) {
            val p = tps.map(a.x, a.y)
            assertTrue(abs(p.x - b.x) < 0.2f && abs(p.y - b.y) < 0.2f, "$a goes to $b, not $p")
        }
        // Nothing moves: the same picture.
        val pixels = IntArray(64 * 64) { (it * 2654435761L).toInt() }
        val still = FaceMotion.warp(pixels, 64, listOf(Pt(0f, 0f), Pt(63f, 0f), Pt(0f, 63f), Pt(63f, 63f)).map { FaceMotion.Move(it, it) })
        assertTrue(pixels.contentEquals(still))
    }

    @Test
    fun theEyesLandAtTheSamePlaceLevelAndTheSameDistanceApart() {
        // A tilted face: the right eye lower.
        val frame = FaceFrame.fromEyes(400f, 300f, 300f, 260f, 384)
        val (lx, ly) = frame.map(300f, 260f)
        val (rx, ry) = frame.map(400f, 300f)
        assertTrue(abs(ly - ry) < 0.01f, "level")
        assertTrue(abs((rx - lx) - FaceFrame.EYE_DIST * 384) < 0.1f, "the same distance apart")
        assertTrue(abs((lx + rx) / 2 - 192f) < 0.1f && abs(ly - FaceFrame.EYE_Y * 384) < 0.1f, "in the middle, at the same height")
        // A tap picks the nearest face it is on.
        val boxes = listOf(listOf(0f, 0f, 100f, 100f), listOf(90f, 0f, 100f, 100f), listOf(400f, 400f, 50f, 50f))
        assertEquals(1, FaceFrame.hit(boxes, 150f, 50f))
        assertEquals(0, FaceFrame.hit(boxes, 20f, 50f))
        assertEquals(-1, FaceFrame.hit(boxes, 300f, 300f))
    }
}
