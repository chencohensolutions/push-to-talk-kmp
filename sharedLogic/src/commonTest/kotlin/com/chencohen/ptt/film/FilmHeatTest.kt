package com.chencohen.ptt.film

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FilmHeatTest {
    @Test
    fun theValuesAsThePhoneGivesThem() {
        assertEquals(FilmHeat(38.5f, 72, 0), FilmHeat.of(385, 0.72f, 0))
        // Past the limit it says more than all of it.
        assertEquals(110, FilmHeat.of(450, 1.1f, 3).limit)
    }

    @Test
    fun whatThePhoneDoesntSayIsLeftOut() {
        assertEquals(FilmHeat(null, null, 0), FilmHeat.of(0, Float.NaN, 0))
        assertEquals(FilmHeat(31f, null, 0), FilmHeat.of(310, Float.NaN, 0))
    }

    @Test
    fun itWarnsNearTheLimitOrWhenAndroidDoes() {
        assertFalse(FilmHeat.of(380, 0.89f, 1).hot)
        assertTrue(FilmHeat.of(380, 0.9f, 1).hot)
        assertTrue(FilmHeat.of(380, Float.NaN, 2).hot)
        assertFalse(FilmHeat.of(380, Float.NaN, 0).hot)
    }
}
