package com.chencohen.ptt.film

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class JpegQualityTest {
    /** A JPEG's beginning: an application block, then a table whose numbers add up to [sum]. */
    private fun jpeg(sum: Int): ByteArray {
        val table = IntArray(64) { sum / 64 + if (it < sum % 64) 1 else 0 }
        return (listOf(0xff, 0xd8, 0xff, 0xe1, 0, 4, 1, 2, 0xff, 0xdb, 0, 67, 0) + table.toList()).map { it.toByte() }.toByteArray()
    }

    @Test
    fun theTableSaysTheQuality() {
        // The sums libjpeg's own tables have at these qualities.
        for ((sum, quality) in listOf(64 to 100, 221 to 97, 369 to 95, 736 to 90, 1858 to 75, 3688 to 50)) assertEquals(quality, JpegQuality.of(jpeg(sum)))
    }

    @Test
    fun whatIsNoJpegHasNone() {
        assertNull(JpegQuality.of(ByteArray(0)))
        assertNull(JpegQuality.of(ByteArray(200)))
        assertNull(JpegQuality.of(jpeg(369).copyOf(40)))
        assertNull(JpegQuality.of(listOf(0xff, 0xd8, 0xff, 0xda, 0, 4, 1, 2).map { it.toByte() }.toByteArray()))
    }
}
