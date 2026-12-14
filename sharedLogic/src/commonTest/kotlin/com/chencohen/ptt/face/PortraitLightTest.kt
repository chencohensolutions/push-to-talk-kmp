package com.chencohen.ptt.face

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PortraitLightTest {
    private val side = 128

    private fun disc(): BooleanArray = PortraitLight.inside(
        FloatArray(40) { 64 + 30 * kotlin.math.cos(it * 2 * kotlin.math.PI / 40).toFloat() },
        FloatArray(40) { 64 + 30 * kotlin.math.sin(it * 2 * kotlin.math.PI / 40).toFloat() },
        side,
    )

    private fun luma(p: Int) = 0.299f * ((p shr 16) and 0xff) + 0.587f * ((p shr 8) and 0xff) + 0.114f * (p and 0xff)

    @Test fun insideFillsAnOutline() {
        val d = disc()
        assertTrue(d[64 * side + 64])
        assertTrue(!d[5 * side + 5])
        val area = d.count { it }
        assertTrue(abs(area - kotlin.math.PI * 30 * 30) < 120, "area $area")
    }

    @Test fun aDimFaceIsBroughtUp() {
        val skin = (0xff shl 24) or (100 shl 16) or (80 shl 8) or 70
        val out = PortraitLight.even(IntArray(side * side) { skin }, side, disc())
        val y = luma(out[64 * side + 64]) / 255f
        assertTrue(abs(y - PortraitLight.TARGET) < 0.05f, "skin at $y")
        assertEquals(0xff, out[0] ushr 24)
        // A very dark one most of the way.
        val dark = (0xff shl 24) or (60 shl 16) or (48 shl 8) or 42
        val y2 = luma(PortraitLight.even(IntArray(side * side) { dark }, side, disc())[64 * side + 64]) / 255f
        assertTrue(y2 > 0.5f, "dark skin at $y2")
    }

    @Test fun aBrightFaceIsBroughtDown() {
        val skin = (0xff shl 24) or (250 shl 16) or (225 shl 8) or 210
        val y = luma(PortraitLight.even(IntArray(side * side) { skin }, side, disc())[64 * side + 64]) / 255f
        assertTrue(y < 0.8f, "skin at $y")
    }

    @Test fun aSideLightIsEvenedOut() {
        // Bright on the left, dark on the right, the same skin.
        val px = IntArray(side * side) { i ->
            val k = 1.4f - 0.8f * (i % side) / side
            val c = { v: Int -> (v * k).toInt().coerceIn(0, 255) }
            (0xff shl 24) or (c(170) shl 16) or (c(136) shl 8) or c(119)
        }
        val out = PortraitLight.even(px, side, disc())
        val before = luma(px[64 * side + 40]) / luma(px[64 * side + 88])
        val after = luma(out[64 * side + 40]) / luma(out[64 * side + 88])
        assertTrue(after < before && after < 1.3f, "left/right $before -> $after")
    }

    @Test fun aBlueCastIsPartlyTakenOut() {
        val px = IntArray(side * side) { (0xff shl 24) or (120 shl 16) or (120 shl 8) or 150 }
        val out = PortraitLight.even(px, side, disc())
        val p = out[64 * side + 64]
        val r = (p shr 16) and 0xff; val b = p and 0xff
        assertTrue(b.toFloat() / r < 150f / 120 * 0.9f, "r $r b $b")
    }

    @Test fun aRedStageLightStaysWarm() {
        // A concert's red light on skin (2026-12-14: it came out grey-green).
        val px = IntArray(side * side) { (0xff shl 24) or (150 shl 16) or (60 shl 8) or 45 }
        val p = PortraitLight.even(px, side, disc())[64 * side + 64]
        val r = (p shr 16) and 0xff; val g = (p shr 8) and 0xff; val b = p and 0xff
        assertTrue(g < r * 0.86f && b < g, "r $r g $g b $b")
        assertTrue(g > 60 * r / 150, "a little less red: r $r g $g")
    }

    @Test fun alphaIsKept() {
        val px = IntArray(side * side) { (0x40 shl 24) or (150 shl 16) or (120 shl 8) or 100 }
        val out = PortraitLight.even(px, side, disc())
        assertTrue(out.all { (it ushr 24) == 0x40 })
    }
}
