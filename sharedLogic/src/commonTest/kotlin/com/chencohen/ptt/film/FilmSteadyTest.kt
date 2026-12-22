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
    fun oneItDoesNotHaveIsTheOther() {
        val digital = FilmSteady.of(optical = false, digital = true)
        assertEquals(FilmSteady.DIGITAL, FilmSteady.OPTICAL.within(digital))
        assertEquals(FilmSteady.OFF, FilmSteady.OPTICAL.next(digital))
        assertEquals(FilmSteady.OPTICAL, FilmSteady.DIGITAL.within(FilmSteady.of(optical = true, digital = false)))
        assertEquals(FilmSteady.OFF, FilmSteady.OFF.within(digital))
        val none = FilmSteady.of(optical = false, digital = false)
        assertEquals(FilmSteady.OFF, FilmSteady.DIGITAL.within(none))
        assertEquals(FilmSteady.OFF, FilmSteady.DIGITAL.next(none))
    }
}
