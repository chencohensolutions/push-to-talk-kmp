package com.chencohen.ptt.media.live

import kotlin.test.Test
import kotlin.test.assertEquals

class FilmSeatsTest {
    @Test
    fun theOneOnTheScreenHasThePicture() {
        assertEquals("part", FilmSeats.pick(mapOf("bubble" to 0f, "part" to 600f), has = null))
        // Drawn ahead of the scroll, or scrolled away.
        assertEquals("part", FilmSeats.pick(mapOf("bubble" to 0f, "part" to 600f), has = "bubble"))
        assertEquals("part", FilmSeats.pick(mapOf("part" to 600f), has = "gone"))
    }

    @Test
    fun withBothOnTheScreenItStaysUntilTheOtherIsMuchMoreOfIt() {
        val both = mapOf("bubble" to 400f, "part" to 600f)
        assertEquals("bubble", FilmSeats.pick(both, has = "bubble"))
        assertEquals("part", FilmSeats.pick(both, has = "part"))
        assertEquals("part", FilmSeats.pick(mapOf("bubble" to 200f, "part" to 600f), has = "bubble"))
    }

    @Test
    fun offTheScreenNothingChanges() {
        assertEquals("bubble", FilmSeats.pick(mapOf("bubble" to 0f, "part" to 0f), has = "bubble"))
        assertEquals(null, FilmSeats.pick(mapOf("bubble" to 0f), has = null))
        assertEquals(null, FilmSeats.pick(emptyMap<String, Float>(), has = "bubble"))
    }
}
