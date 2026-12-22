package com.chencohen.ptt.film

import kotlin.test.Test
import kotlin.test.assertEquals

class FilmSteadyTest {
    @Test
    fun aTapTurnsTheLastKindOffAndOn() {
        val all = FilmSteady.of(optical = true, digital = true)
        assertEquals(FilmSteady.OFF, FilmSteady.OPTICAL.turned(FilmSteady.OPTICAL, all))
        assertEquals(FilmSteady.OPTICAL, FilmSteady.OFF.turned(FilmSteady.OPTICAL, all))
        assertEquals(FilmSteady.OFF, FilmSteady.DIGITAL.turned(FilmSteady.DIGITAL, all))
        assertEquals(FilmSteady.DIGITAL, FilmSteady.OFF.turned(FilmSteady.DIGITAL, all))
    }

    @Test
    fun oneItDoesNotHaveIsTheOther() {
        val digital = FilmSteady.of(optical = false, digital = true)
        assertEquals(FilmSteady.DIGITAL, FilmSteady.OPTICAL.within(digital))
        assertEquals(FilmSteady.OFF, FilmSteady.OPTICAL.turned(FilmSteady.OPTICAL, digital))
        assertEquals(FilmSteady.DIGITAL, FilmSteady.OFF.turned(FilmSteady.OPTICAL, digital))
        assertEquals(FilmSteady.OPTICAL, FilmSteady.DIGITAL.within(FilmSteady.of(optical = true, digital = false)))
        assertEquals(FilmSteady.OFF, FilmSteady.OFF.within(digital))
        val none = FilmSteady.of(optical = false, digital = false)
        assertEquals(FilmSteady.OFF, FilmSteady.DIGITAL.within(none))
        assertEquals(FilmSteady.OFF, FilmSteady.OFF.turned(FilmSteady.DIGITAL, none))
    }
}
