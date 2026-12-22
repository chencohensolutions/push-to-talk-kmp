package com.chencohen.ptt.film

import kotlin.test.Test
import kotlin.test.assertEquals

class FilmSteadyTest {
    @Test
    fun aTapGoesThroughWhatTheCameraHas() {
        val all = FilmSteady.of(optical = true, digital = true)
        assertEquals(FilmSteady.OPTICAL, FilmSteady.OFF.next(all))
        assertEquals(FilmSteady.DIGITAL, FilmSteady.OPTICAL.next(all))
        assertEquals(FilmSteady.OFF, FilmSteady.DIGITAL.next(all))
    }

    @Test
    fun oneItDoesNotHaveIsOff() {
        val all = FilmSteady.of(optical = false, digital = true)
        assertEquals(FilmSteady.OFF, FilmSteady.OPTICAL.within(all))
        assertEquals(FilmSteady.DIGITAL, FilmSteady.OPTICAL.next(all))
        assertEquals(FilmSteady.OFF, FilmSteady.DIGITAL.next(FilmSteady.of(optical = false, digital = false)))
    }
}
