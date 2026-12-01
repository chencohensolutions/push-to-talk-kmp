package com.chencohen.ptt.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Refactor step 8, second sweep: the four byte-size rules, each as the screen had it. */
class ByteSizesTest {
    @Test
    fun shortRoundsKilobytesUpThenOneThenTwoDecimals() {
        assertEquals("0 KB", ByteSizes.short(0))
        assertEquals("1 KB", ByteSizes.short(1))
        assertEquals("1000 KB", ByteSizes.short(999_999))
        assertEquals("1.0 MB", ByteSizes.short(1_000_000))
        assertEquals("3.5 MB", ByteSizes.short(3_450_000))
        assertEquals("1.25 GB", ByteSizes.short(1_250_000_000))
    }

    @Test
    fun infoHasNothingForAnUnknownSize() {
        assertNull(ByteSizes.info(0))
        assertEquals("2 KB", ByteSizes.info(1_001))
        assertEquals("12.3 MB", ByteSizes.info(12_340_000))
    }

    @Test
    fun mbIsADecimalUnderOneAndWholeAbove() {
        assertEquals("0.4", ByteSizes.mb(400_000))
        assertEquals("0.0", ByteSizes.mb(0))
        assertEquals("12", ByteSizes.mb(12_900_000))
    }

    @Test
    fun gibCountsIn1024s() {
        assertEquals("1.0", ByteSizes.gib(1024L * 1024 * 1024))
        assertEquals("2.5", ByteSizes.gib(5L * 512 * 1024 * 1024))
    }

    @Test
    fun fixedRoundsHalfUp() {
        assertEquals("0.13", ByteSizes.fixed(0.125, 2))
        assertEquals("2", ByteSizes.fixed(1.5, 0))
        assertEquals("-1.5", ByteSizes.fixed(-1.5, 1))
        assertEquals("10.0", ByteSizes.fixed(9.96, 1))
    }
}
