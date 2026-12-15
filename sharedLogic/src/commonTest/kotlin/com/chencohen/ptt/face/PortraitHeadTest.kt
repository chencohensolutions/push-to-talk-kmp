package com.chencohen.ptt.face

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortraitHeadTest {
    private val side = 128

    private fun disc(cx: Float, cy: Float, r: Float) = BooleanArray(side * side) { i ->
        val x = i % side + 0.5f - cx; val y = i / side + 0.5f - cy
        x * x + y * y <= r * r
    }

    private fun at(m: FloatArray, x: Int, y: Int) = m[y * side + x]

    @Test fun distanceIsNearEuclidean() {
        val d = PortraitHead.distance(BooleanArray(side * side) { it == 64 * side + 64 }, side)
        assertTrue(abs(d[64 * side + 94] - 30f) < 0.01f)
        assertTrue(abs(d[94 * side + 94] - 30f * kotlin.math.sqrt(2f)) < 0.5f)
    }

    @Test fun hairAboveTheFaceStaysAndTheBackgroundGoes() {
        val ours = disc(64f, 70f, 20f)
        val hair = FloatArray(side * side) { i -> if (disc(64f, 55f, 26f)[i] && !ours[i]) 1f else 0f }
        val skin = FloatArray(side * side) { if (ours[it]) 1f else 0f }
        // A sign far off, marked as an accessory.
        val acc = FloatArray(side * side) { i -> if (i % side in 2..12 && i / side in 2..12) 1f else 0f }
        val m = PortraitHead.mask(hair, skin, acc, ours, side)!!
        assertTrue(at(m, 64, 70) > 0.9f, "face")
        assertTrue(at(m, 64, 33) > 0.9f, "hair on top")
        assertTrue(at(m, 6, 6) < 0.05f, "a sign far away")
        assertTrue(at(m, 120, 120) < 0.05f, "background")
    }

    @Test fun theFaceBesideIsLeftOut() {
        val ours = disc(50f, 64f, 18f)
        val theirs = disc(100f, 64f, 18f)
        // Hair all over, joining both heads.
        val hair = FloatArray(side * side) { i -> if (i / side in 30..90 && !ours[i] && !theirs[i]) 1f else 0f }
        val skin = FloatArray(side * side) { if (ours[it] || theirs[it]) 1f else 0f }
        val m = PortraitHead.mask(hair, skin, FloatArray(side * side), ours, side)!!
        assertTrue(at(m, 50, 64) > 0.9f, "our face")
        assertTrue(at(m, 100, 64) < 0.05f, "their face")
        assertTrue(at(m, 88, 40) < 0.05f, "their side")
        assertTrue(at(m, 30, 50) > 0.9f, "our hair")
    }

    @Test fun nothingBelowTheChin() {
        val ours = disc(64f, 50f, 18f)
        val hair = FloatArray(side * side) { i -> if (!ours[i]) 1f else 0f }
        val m = PortraitHead.mask(hair, FloatArray(side * side) { if (ours[it]) 1f else 0f }, FloatArray(side * side), ours, side)!!
        assertTrue(at(m, 64, 80) < 0.05f)
    }

    @Test fun noFaceNoMask() {
        val z = FloatArray(side * side)
        assertNull(PortraitHead.mask(z, z, z, BooleanArray(side * side), side))
    }
}
