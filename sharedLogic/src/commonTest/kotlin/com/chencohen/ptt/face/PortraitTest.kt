package com.chencohen.ptt.face

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PortraitTest {
    @Test
    fun halfFloatsRead() {
        // 1.0, -2.0, 0.5, 65504 (the largest), a subnormal, little-endian.
        val bytes = byteArrayOf(0x00, 0x3c, 0x00, 0xc0.toByte(), 0x00, 0x38, 0xff.toByte(), 0x7b, 0x01, 0x00)
        val v = PortraitSteps.halfs(bytes)
        assertEquals(listOf(1f, -2f, 0.5f, 65504f), v.take(4))
        assertTrue(abs(v[4] - 5.9604645e-8f) < 1e-12f)
    }

    @Test
    fun theScheduleIsSixStepsDown() {
        val s = PortraitSteps.STEPS
        assertEquals(6, s.size)
        assertEquals(listOf(859, 719, 579, 439, 299, 159), s.map { it.timestep })
        for (i in 0 until s.size - 1) assertEquals(s[i + 1].alpha, s[i].alphaPrev)
        assertEquals(null, s.last().noise)
        assertEquals(PortraitSteps.LATENT_ALPHA, s.first().alpha)
    }

    @Test
    fun aStepWithPerfectGuessesGivesTheCleanLatent() {
        // x = sqrt(a) x0 + sqrt(1-a) eps: with eps guessed right both times, the last step returns x0 (c_out ≈ 1).
        val step = PortraitSteps.STEPS.last()
        val n = PortraitSteps.LATENT
        val x0 = FloatArray(n) { (it % 7) * 0.1f - 0.3f }
        val eps = FloatArray(n) { (it % 5) * 0.2f - 0.4f }
        val x = FloatArray(n) { sqrt(step.alpha) * x0[it] + sqrt(1 - step.alpha) * eps[it] }
        val out = PortraitSteps.step(x, step, eps, eps, null)
        for (i in 0 until n step 997) assertTrue(abs(out[i] - x0[i]) < 1e-4f, "at $i: ${out[i]} vs ${x0[i]}")
    }

    @Test
    fun guidanceLeansTowardsThePrompt() {
        // eps = uncond + 1.5 (cond − uncond): with uncond 0 and cond 1, the step sees 1.5.
        val step = PortraitSteps.STEPS.last()
        val n = PortraitSteps.LATENT
        val x = FloatArray(n)
        val out = PortraitSteps.step(x, step, FloatArray(n), FloatArray(n) { 1f }, null)
        val expected = step.cOut * (-sqrt(1 - step.alpha) * 1.5f / sqrt(step.alpha))
        assertTrue(abs(out[0] - expected) < 1e-4f)
    }

    @Test
    fun pixelsGoInChannelsFirst() {
        val side = PortraitSteps.SIDE
        val rgb = IntArray(side * side) { 0xff8000 }
        val v = PortraitSteps.vaePixels(rgb)
        val n = side * side
        assertEquals(1f, v[0])
        assertTrue(abs(v[n] - (128 / 127.5f - 1)) < 1e-6f)
        assertEquals(-1f, v[2 * n])
        val back = PortraitSteps.pixelsOf(FloatArray(3 * n) { if (it < n) 1f else 0f })
        assertEquals(0xffff0000.toInt(), back[0])
        val clip = PortraitSteps.clipPixels(IntArray(PortraitSteps.CLIP * PortraitSteps.CLIP) { 0xffffff })
        assertTrue(abs(clip[0] - (1 - 0.48145466f) / 0.26862954f) < 1e-5f)
    }

    @Test
    fun dilationIsADiamond() {
        val side = 21
        val m = BooleanArray(side * side).also { it[10 * side + 10] = true }
        val d = PortraitMatte.dilate(m, side, 3)
        assertTrue(d[10 * side + 13])
        assertTrue(d[11 * side + 12])
        assertTrue(!d[12 * side + 12])
        assertEquals(25, d.count { it })
    }

    @Test
    fun blurKeepsTheSumAndSpreads() {
        val side = 32
        val v = FloatArray(side * side).also { it[16 * side + 16] = 1f }
        val b = PortraitMatte.gaussian(v, side, 2f)
        assertTrue(abs(b.sum() - 1f) < 1e-4f)
        assertTrue(b[16 * side + 16] < 0.05f && b[16 * side + 18] > 0f)
    }

    @Test
    fun piecesAreCounted() {
        val side = 10
        val m = BooleanArray(side * side)
        for (x in 0 until 4) m[x] = true // a piece of 4
        m[5 * side + 5] = true // a piece of 1
        m[5 * side + 6] = true // joined: 2
        m[6 * side + 7] = true // diagonal only: its own
        val (labels, sizes) = PortraitMatte.pieces(m, side)
        assertEquals(listOf(4, 2, 1), sizes)
        assertEquals(labels[5 * side + 5], labels[5 * side + 6])
    }

    @Test
    fun theBackgroundFitFollowsAGradient() {
        val side = 64
        // A left-to-right gradient in red, flat green and blue.
        val rgb = IntArray(side * side) { i -> val x = i % side; ((x * 3) shl 16) or (100 shl 8) or 200 }
        val bg = PortraitMatte.background(rgb, side)
        val i = 40 * side + 30
        assertTrue(abs(bg[3 * i] - 90f) < 0.5f, "${bg[3 * i]}")
        assertTrue(abs(bg[3 * i + 1] - 100f) < 0.5f)
        assertTrue(abs(bg[3 * i + 2] - 200f) < 0.5f)
    }

    @Test
    fun aCutIsFramedOnTheFace() {
        val side = 64
        // A plain grey square with a "person" block in the middle: rows 10..63, columns 20..43.
        val rgb = IntArray(side * side) { 0xdedfe2 }
        val alpha = FloatArray(side * side) { i -> val x = i % side; val y = i / side; if (y >= 10 && x in 20..43) 1f else 0f }
        val person = alpha.copyOf()
        val cut = PortraitMatte.cut(rgb, alpha, person, side, 22f, 14f, 42f, 40f)
        // Face 26 px tall → 0.52 of 64: scale 1.28; hair top (row 10) to 0.05 × 64.
        assertTrue(abs(cut.scale - 0.52f * 64 / 26) < 1e-4f)
        assertTrue(abs(cut.dy - (0.05f * 64 - 10 * cut.scale)) < 1e-3f)
        assertTrue(abs(cut.dx - (32 - 32 * cut.scale)) < 1e-3f)
        assertEquals(0, cut.pixels[0] ushr 24)
        assertEquals(255, cut.pixels[30 * side + 30] ushr 24)
    }

    @Test fun wordsAndFaceAtTheSameGuidanceStepAsOne() {
        // The dial at 0: the words and the face guided apart step exactly as the two-pass guidance.
        val r = kotlin.random.Random(1)
        val n = PortraitSteps.LATENT
        val x = FloatArray(n) { r.nextFloat() }; val u = FloatArray(n) { r.nextFloat() }
        val w = FloatArray(n) { r.nextFloat() }; val b = FloatArray(n) { r.nextFloat() }; val z = FloatArray(n) { r.nextFloat() }
        val s = PortraitSteps.STEPS[1]
        val one = PortraitSteps.step(x, s, u, b, z)
        val apart = PortraitSteps.stepApart(x, s, u, w, b, PortraitSteps.wordsGuidance(0f), PortraitSteps.faceGuidance(0f), z)
        for (i in 0 until n step 997) kotlin.test.assertEquals(one[i], apart[i], 1e-4f)
        kotlin.test.assertEquals(PortraitSteps.MOST_WORDS, PortraitSteps.wordsGuidance(1f))
        kotlin.test.assertEquals(PortraitSteps.LEAST_FACE, PortraitSteps.faceGuidance(1f))
    }

    @Test fun theScheduleOfSixIsTheStoredOne() {
        val made = PortraitSteps.schedule(6)
        assertEquals(PortraitSteps.STEPS.map { it.timestep }, made.map { it.timestep })
        for ((a, b) in PortraitSteps.STEPS.zip(made)) {
            assertEquals(a.alpha, b.alpha, 1e-5f)
            assertEquals(a.alphaPrev ?: -1f, b.alphaPrev ?: -1f, 1e-5f)
            assertEquals(a.cSkip, b.cSkip, 1e-12f)
            assertEquals(a.cOut, b.cOut, 1e-6f)
        }
    }

    @Test fun twentySteps() {
        val s = PortraitSteps.schedule(20)
        assertEquals(20, s.size)
        assertEquals(859, s.first().timestep)
        assertEquals(99, s.last().timestep)
        assertEquals(null, s.last().noise)
        val n = PortraitSteps.stepNoise(1)
        val mean = n.average()
        val sd = kotlin.math.sqrt(n.map { (it - mean) * (it - mean) }.average())
        kotlin.test.assertTrue(kotlin.math.abs(mean) < 0.05 && kotlin.math.abs(sd - 1) < 0.05, "$mean $sd")
        kotlin.test.assertContentEquals(n, PortraitSteps.stepNoise(1))
    }
}
