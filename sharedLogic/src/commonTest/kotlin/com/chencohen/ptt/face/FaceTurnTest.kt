package com.chencohen.ptt.face

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FaceTurnTest {
    /** A made-up face in the model's space (y up): a jaw, two eyes, a nose that sticks out; the rest near the middle. */
    private val face: List<FloatArray> = List(FaceTurn.POINTS) { i ->
        when (i) {
            in 0..16 -> { val a = PI * (i / 16.0); floatArrayOf(-cos(a).toFloat(), -0.2f - 0.8f * sin(a).toFloat(), -0.3f) }
            in 36..41 -> { val a = 2 * PI * (i - 36) / 6; floatArrayOf(-0.4f + 0.12f * cos(a).toFloat(), 0.3f + 0.05f * sin(a).toFloat(), 0.1f) }
            in 42..47 -> { val a = 2 * PI * (i - 42) / 6; floatArrayOf(0.4f + 0.12f * cos(a).toFloat(), 0.3f + 0.05f * sin(a).toFloat(), 0.1f) }
            30 -> floatArrayOf(0f, -0.1f, 0.5f)
            else -> floatArrayOf(0.3f * sin(i.toFloat()), -0.4f + 0.3f * cos(i * 1.7f), 0.2f)
        }
    }

    /** Bases whose shape and expression are zero, and a mean that is the pose: [yaw] degrees, 40 px a unit, centred. */
    private fun bases(yaw: Double): FaceTurn.Bases {
        val a = yaw * PI / 180
        val s = 40f
        // A turn about the vertical axis.
        val rot = arrayOf(floatArrayOf(cos(a).toFloat(), 0f, sin(a).toFloat()), floatArrayOf(0f, 1f, 0f), floatArrayOf(-sin(a).toFloat(), 0f, cos(a).toFloat()))
        val mean = FloatArray(62)
        for (i in 0 until 3) { for (j in 0 until 3) mean[i * 4 + j] = s * rot[i][j]; mean[i * 4 + 3] = if (i < 2) 60f else 0f }
        val u = FloatArray(FaceTurn.POINTS * 3) { face[it / 3][it % 3] }
        return FaceTurn.Bases(mean, FloatArray(62) { 1f }, u, FloatArray(FaceTurn.POINTS * 3 * 40), FloatArray(FaceTurn.POINTS * 3 * 10))
    }

    private val roi = floatArrayOf(0f, 0f, 120f, 120f)

    @Test
    fun aStraightFaceStaysAsItIs() {
        val pose = FaceTurn.pose(FloatArray(62), bases(0.0), roi)
        assertTrue(abs(pose.yaw) < 0.1f && abs(pose.pitch) < 0.1f && abs(pose.roll) < 0.1f, "no turn: $pose")
        for ((a, b) in pose.posed.zip(pose.front)) assertTrue(abs(a.x - b.x) < 0.01f && abs(a.y - b.y) < 0.01f)
        assertTrue(FaceTurn.moves(pose, 384).isEmpty())
        // The model's y is up: the eyes are above the jaw's bottom in the picture.
        assertTrue(pose.posed[36].y < pose.posed[8].y)
    }

    @Test
    fun aTurnedFaceIsFoundTurnedAndItsStraightEyesAreFurtherApart() {
        val pose = FaceTurn.pose(FloatArray(62), bases(30.0), roi)
        assertEquals(30f, abs(pose.yaw), 0.5f)
        assertTrue(!pose.tooTurned && FaceTurn.pose(FloatArray(62), bases(50.0), roi).tooTurned)
        fun eyeGap(p: List<Pt>) = abs(p.subList(42, 48).map { it.x }.average() - p.subList(36, 42).map { it.x }.average())
        assertTrue(eyeGap(pose.front) > eyeGap(pose.posed) * 1.1, "turned eyes look closer together")
        // Straight, the nose is between the eyes again.
        val nose = pose.front[30].x
        val mid = (pose.front.subList(36, 42).map { it.x }.average() + pose.front.subList(42, 48).map { it.x }.average()) / 2
        assertTrue(abs(nose - mid) < 0.5, "the nose in the middle: $nose, $mid")
    }

    @Test
    fun theMovesPutTheStraightEyesWhereFaceFramePutsThem() {
        val pose = FaceTurn.pose(FloatArray(62), bases(25.0), floatArrayOf(100f, 80f, 300f, 280f))
        val moves = FaceTurn.moves(pose, 384)
        assertTrue(moves.isNotEmpty())
        fun eye(range: IntRange) = range.map { i -> moves.first { it.from == pose.posed[i] }.to }.let { p -> Pt(p.map { it.x }.average().toFloat(), p.map { it.y }.average().toFloat()) }
        val l = eye(36..41)
        val r = eye(42..47)
        assertEquals(FaceFrame.EYE_Y * 384, l.y, 0.5f)
        assertEquals(FaceFrame.EYE_Y * 384, r.y, 0.5f)
        assertEquals(FaceFrame.EYE_DIST * 384, r.x - l.x, 0.5f)
        assertEquals(192f, (l.x + r.x) / 2, 0.5f)
        // The far side's jaw is left out at 25 degrees.
        assertTrue(moves.size < FaceTurn.POINTS + 16)
    }

    @Test
    fun aNodAndAnUnsquareCameraAreKeptAsTheyAre() {
        // Looking down 20 degrees, the model's camera 1.5 times taller than wide: nothing to straighten, nothing stretched.
        val a = 20 * PI / 180
        val b = bases(0.0)
        val rows = arrayOf(floatArrayOf(40f, 0f, 0f), floatArrayOf(0f, 60f * cos(a).toFloat(), -60f * sin(a).toFloat()), floatArrayOf(0f, sin(a).toFloat(), cos(a).toFloat()))
        for (i in 0 until 3) for (j in 0 until 3) b.mean[i * 4 + j] = rows[i][j]
        val pose = FaceTurn.pose(FloatArray(62), b, roi)
        assertEquals(20f, abs(pose.pitch), 0.5f)
        for ((p, f) in pose.posed.zip(pose.front)) assertTrue(abs(p.x - f.x) < 0.05f && abs(p.y - f.y) < 0.05f, "$p stays, not $f")
        assertTrue(FaceTurn.moves(pose, 384).isEmpty())
    }

    @Test
    fun theSquareIsAroundTheFaceAndALittleLower() {
        val r = FaceTurn.roi(100f, 100f, 200f, 200f)
        assertEquals(158f, r[2] - r[0], 0.01f)
        assertEquals(158f, r[3] - r[1], 0.01f)
        assertTrue((r[1] + r[3]) / 2 > 150f)
    }
}
