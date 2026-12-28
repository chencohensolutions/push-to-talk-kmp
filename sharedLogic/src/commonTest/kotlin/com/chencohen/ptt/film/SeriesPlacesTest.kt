package com.chencohen.ptt.film

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The photo series' camera, upright and sideways. */
class SeriesPlacesTest {
    private fun apart(all: List<FilmBox>) {
        for ((i, a) in all.withIndex()) for (b in all.drop(i + 1)) {
            assertTrue(a.right <= b.x + 0.1f || b.right <= a.x + 0.1f || a.bottom <= b.y + 0.1f || b.bottom <= a.y + 0.1f, "$a over $b")
        }
    }

    private fun SeriesPlaces.all() = base.hands + base.steady + base.zoom + base.flip + listOf(shutter, hold, done, message, strip, counts)

    @Test
    fun nothingLiesOverAnother() {
        for (p in listOf(SeriesPlaces(360f, 780f, 0f, 32f, 0f, 24f, 4), SeriesPlaces(411f, 914f, 0f, 40f, 0f, 24f, 4), SeriesPlaces(780f, 360f, 32f, 0f, 0f, 0f, 4), SeriesPlaces(700f, 360f, 24f, 0f, 24f, 0f, 3))) {
            apart(p.all())
            for (box in p.all()) assertTrue(box.x >= 0 && box.y >= 0 && box.right <= p.width && box.bottom <= p.height, "$box is on the screen")
        }
    }

    @Test
    fun whileAFilmStreamsItsCommentsAndWhoPushesHaveRoom() {
        for (p in listOf(SeriesPlaces(360f, 780f, 0f, 32f, 0f, 24f, 4), SeriesPlaces(780f, 360f, 32f, 0f, 0f, 0f, 4))) {
            apart(listOf(p.talk.list, p.talk.hide, p.talk.push, p.strip, p.counts, p.shutter, p.hold) + p.talk.small + p.base.hands)
        }
    }

    @Test
    fun theWholePhotoIsSeenOverTheStrip() {
        val p = SeriesPlaces(360f, 780f, 0f, 32f, 0f, 24f, 4)
        assertEquals(FilmBox(0f, 76f, 360f, 480f), p.picture(tall = true))
        assertTrue(p.picture(tall = true).bottom <= p.counts.y + 4)
        // The film's part of it is 9:16.
        val film = 360f - p.outside(tall = true).sumOf { it.width.toDouble() }.toFloat()
        assertTrue(abs(film / 480f - 9f / 16) < 0.001f)
        val side = SeriesPlaces(780f, 360f, 32f, 0f, 0f, 0f, 4)
        val picture = side.picture(tall = true)
        assertTrue(abs(picture.width / picture.height - 4f / 3) < 0.001f)
        assertTrue(picture.right <= side.base.hands.first().x)
        assertTrue(p.outside(tall = false).isEmpty())
    }

    @Test
    fun theStripSaysHowManyMoreThereAre() {
        val p = SeriesPlaces(360f, 780f, 0f, 32f, 0f, 24f, 4)
        assertEquals(5, p.fits(5))
        assertEquals(4, p.fits(30))
    }
}
