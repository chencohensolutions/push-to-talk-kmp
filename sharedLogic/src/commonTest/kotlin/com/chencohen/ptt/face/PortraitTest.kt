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

    @Test fun theDialSetsTheFaceKept() {
        assertEquals(1f, PortraitSteps.faceScale(0f))
        assertEquals(0.5f, PortraitSteps.faceScale(1f))
        assertEquals(0.5f, PortraitSteps.faceScale(PortraitSteps.FIRST_DIAL))
        val n = PortraitSteps.initNoise(1)
        val mean = n.average()
        val sd = sqrt(n.map { (it - mean) * (it - mean) }.average())
        assertTrue(abs(mean) < 0.05 && abs(sd - 1) < 0.05, "$mean $sd")
        kotlin.test.assertContentEquals(n, PortraitSteps.initNoise(1))
    }

    @Test fun theLastStepGivesTheCleanLatent() {
        // At the last step (to sigma 0) DPM++ returns the clean latent the noise guess points to.
        val n = PortraitSteps.LATENT
        val k = PortraitSteps.NORMAL_STEPS - 1
        val sigma = PortraitSteps.NORMAL_SIGMAS[PortraitSteps.NORMAL_START + k]
        val a = 1f / sqrt(sigma * sigma + 1f)
        val x0 = FloatArray(n) { (it % 7) * 0.1f - 0.3f }
        val eps = FloatArray(n) { (it % 5) * 0.2f - 0.4f }
        val x = FloatArray(n) { a * x0[it] + sigma * a * eps[it] }
        val (out, _) = PortraitSteps.dpmStep(x, k, eps, x0)
        for (i in 0 until n step 997) assertEquals(x0[i], out[i], 1e-4f)
    }

    @Test fun dpmStepsAsDiffusers() {
        // diffusers' DPMSolverMultistepScheduler (karras, dpmsolver++, 28 steps from index 3) on the same made-up noise
        // guesses gave these (tools: the same latent sin(0.01 j), noise cos(0.013 j), eps tanh(0.3 x + t / 1000)).
        val n = PortraitSteps.LATENT
        val mean = FloatArray(n) { kotlin.math.sin(it * 0.01).toFloat() / PortraitSteps.VAE_SCALE }
        val noise = FloatArray(n) { kotlin.math.cos(it * 0.013).toFloat() }
        var x = PortraitSteps.normalStart(mean, FloatArray(n), FloatArray(n), noise)
        var prev: FloatArray? = null
        for (k in 0 until PortraitSteps.NORMAL_STEPS) {
            val t = PortraitSteps.NORMAL_TIMESTEPS[PortraitSteps.NORMAL_START + k]
            val eps = FloatArray(n) { kotlin.math.tanh(x[it] * 0.3 + t / 1000.0).toFloat() }
            val (next, x0) = PortraitSteps.dpmStep(x, k, eps, prev)
            x = next; prev = x0
        }
        assertEquals(25, PortraitSteps.NORMAL_STEPS)
        val want = mapOf(0 to 1.953328251838684f, 100 to -1.3667385578155518f, 1000 to 1.0595147609710693f, 5000 to -6.038010597229004f)
        for ((j, v) in want) assertEquals(v, x[j], 2e-3f * maxOf(1f, kotlin.math.abs(v)))
    }
}
