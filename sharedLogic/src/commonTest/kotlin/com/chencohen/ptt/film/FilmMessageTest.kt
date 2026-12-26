package com.chencohen.ptt.film

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FilmMessageTest {
    @Test
    fun whatGoesWithTheFilm() {
        assertEquals("Noa is third\nfrom the left", FilmMessage.sent("  Noa is third\nfrom the left \n"))
        assertEquals("", FilmMessage.sent(" \n "))
        assertEquals(FilmMessage.MOST, FilmMessage.sent("a".repeat(5_000)).length)
    }

    @Test
    fun aFullBoxStillLetsWordsBeTakenOut() {
        assertTrue(FilmMessage.takes("", "a".repeat(4_000)))
        assertFalse(FilmMessage.takes("a".repeat(4_000), "a".repeat(4_001)))
        assertTrue(FilmMessage.takes("a".repeat(5_000), "a".repeat(4_999)))
    }

    @Test
    fun whatNoFilmTookGoesBackIntoTheChatsBox() {
        assertEquals("a comment", FilmMessage.box("", "a comment"))
        // The message went with the film: only the comment is left.
        assertEquals("a comment", FilmMessage.box("a comment", ""))
        assertEquals("a comment\nfor the next film", FilmMessage.box("a comment", "for the next film"))
        assertEquals("", FilmMessage.box("", ""))
    }
}
