package com.chencohen.ptt.film

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WholeFilmTest {
    // The S25's back camera, and larger and wider ones.
    private val offers = listOf(3840 to 2160, 4000 to 3000, 4080 to 3060, 4080 to 2296, 3648 to 2736, 1920 to 1440, 1440 to 1080, 8160 to 6120)

    @Test
    fun theSharpestWholeSizeThenTheEasiestAsSharpAs4K() {
        assertEquals(listOf(4080 to 3060, 3648 to 2736), WholeFilm.sizes(offers, easy = false))
        assertEquals(listOf(3648 to 2736), WholeFilm.sizes(offers, easy = true))
        assertEquals(listOf(3392 to 2544), WholeFilm.sizes(listOf(3392 to 2544, 1920 to 1440), easy = false))
        assertTrue(WholeFilm.sizes(listOf(3840 to 2160, 1920 to 1440), easy = false).isEmpty(), "4K in 16:9 is sharper")
    }

    @Test
    fun aFilmShowsTheMostOfThePictureThatItsShapeHolds() {
        assertEquals(1f to 1f, WholeFilm.part(1920, 1440, 1440, 1920))
        assertEquals(1f to 1f, WholeFilm.part(1920, 1080, 3840, 2160))
        val (long, short) = WholeFilm.part(1920, 1440, 1080, 1920)
        assertEquals(1f, long)
        assertEquals(0.75f, short, 0.001f)
        val (less, all) = WholeFilm.part(1920, 1080, 4080, 3060)
        assertEquals(0.75f, less, 0.001f)
        assertEquals(1f, all)
    }

    @Test
    fun theSameBitsToEachPixel() {
        assertEquals(5_000_000, WholeFilm.bitrate(5_000_000, 1080, 1920))
        assertEquals(6_666_666, WholeFilm.bitrate(5_000_000, 1920, 1440))
    }
}
