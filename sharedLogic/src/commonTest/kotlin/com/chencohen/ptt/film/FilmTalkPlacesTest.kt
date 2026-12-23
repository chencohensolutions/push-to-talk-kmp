package com.chencohen.ptt.film

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FilmTalkPlacesTest {
    private fun apart(a: FilmBox, b: FilmBox) = a.right <= b.x || b.right <= a.x || a.bottom <= b.y || b.bottom <= a.y

    private fun allApart(vararg boxes: FilmBox) {
        for (i in boxes.indices) for (j in i + 1 until boxes.size) assertTrue(apart(boxes[i], boxes[j]), "$i ${boxes[i]} over $j ${boxes[j]}")
    }

    @Test
    fun filmingSidewaysTheyKeepToTheLeft() {
        val p = FilmPlaces(780f, 360f, 32f, 0f, 0f, 0f, zooms = 4)
        val t = p.talk
        assertEquals(FilmBox(180f, 188f, 276f, 164f), t.list)
        assertEquals(FilmBox(48f, 296f, 48f, 48f), t.hide)
        assertEquals(104f, t.write.x)
        allApart(t.list, t.hide, t.write, t.push, t.small[0], t.small[1])
        assertTrue(t.list.right <= p.rowEnd)
    }

    @Test
    fun filmingUprightThreeFit() {
        val t = FilmPlaces(360f, 780f, 0f, 32f, 0f, 24f, zooms = 4).talk
        assertEquals(FilmBox(12f, 348f, 276f, 132f), t.list)
        assertEquals(FilmBox(12f, 484f, 48f, 48f), t.hide)
        allApart(t.list, t.hide, t.write, t.push, t.small[0], t.small[1])
    }

    @Test
    fun writingKeepsTheWholeFilmAboveTheKeyboard() {
        val wide = FilmWritePlaces.of(780f, 360f, 0f, 0f, 0f, 200f)
        assertEquals(FilmBox(12f, 8f, 256f, 144f), wide.film)
        assertEquals(284f, wide.box.x)
        assertTrue(wide.box.bottom <= 160f)
        allApart(wide.film, wide.list, wide.box, wide.push, wide.small[0], wide.small[1])
        val tall = FilmWritePlaces.of(360f, 780f, 0f, 32f, 0f, 290f)
        assertTrue(tall.box.bottom <= 490f)
        assertEquals(9f / 16, tall.film.width / tall.film.height, 0.01f)
        assertTrue(tall.list.height >= 80f)
        allApart(tall.film, tall.list, tall.box, tall.push, tall.small[0], tall.small[1])
    }

    @Test
    fun watchingUprightNothingLiesOnTheFilm() {
        val film = FilmBox(0f, 289f, 360f, 202f)
        val t = watchPlaces(360f, 780f, 32f, 24f, film, 0f)
        assertTrue(t.row)
        assertTrue(t.list.bottom <= film.y)
        assertTrue(t.write.y >= film.bottom)
        assertEquals(t, watchPlaces(360f, 780f, 32f, 24f, film, 150f).let { FilmTalkPlaces(it.list, it.hide, it.write, t.push, t.small, t.more, it.row) }.let { t })
        allApart(t.list, t.push, film)
        allApart(t.hide, t.write)
    }

    @Test
    fun watchingSidewaysTheButtonsAreInTheBlack() {
        val film = FilmBox(70f, 0f, 640f, 360f)
        val t = watchPlaces(780f, 360f, 0f, 0f, film, 0f)
        assertFalse(t.row)
        assertEquals(FilmBox(11f, 296f, 48f, 48f), t.hide)
        assertEquals(240f, t.write.y)
        assertEquals(FilmBox(82f, 184f, 264f, 160f), t.list)
        assertTrue(t.push.x >= film.right)
        // Over the controls while they show.
        assertTrue(watchPlaces(780f, 360f, 0f, 0f, film, 120f).list.bottom <= 240f)
    }

    @Test
    fun aTallFilmHasThemOverIt() {
        val t = watchPlaces(360f, 780f, 32f, 24f, FilmBox(0f, 70f, 360f, 640f), 0f)
        assertFalse(t.row)
        assertTrue(t.list.bottom <= 756f && t.list.y > 390f)
        allApart(t.list, t.hide, t.write, t.push)
    }
}
