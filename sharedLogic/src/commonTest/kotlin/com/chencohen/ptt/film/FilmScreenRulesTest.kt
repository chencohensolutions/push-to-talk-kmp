package com.chencohen.ptt.film

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilmScreenRulesTest {
    @Test
    fun aTouchFindsItsPlaceOnTheSensor() {
        // A sensor turned 90 degrees: the top right of the upright picture is its top left.
        assertEquals(FilmSpot(0f, 0f), FilmSpot(1f, 0f).onSensor(90))
        assertEquals(FilmSpot(0.25f, 0.9f), FilmSpot(0.1f, 0.25f).onSensor(90).let { FilmSpot(it.x, it.y) })
        assertEquals(FilmSpot(0f, 1f), FilmSpot(1f, 0f).onSensor(180))
        assertEquals(FilmSpot(1f, 1f), FilmSpot(1f, 0f).onSensor(270))
        assertEquals(FilmSpot(0.3f, 0.6f), FilmSpot(0.3f, 0.6f).onSensor(0))
        assertEquals(FilmSpot(1f, 1f), FilmSpot(1f, 0f).onSensor(-90))
    }

    @Test
    fun theFrontCameraTurnsTheOtherWay() {
        // The S25's sensors: the back at 90, the front at 270. Upright they are half a turn apart, sideways they agree.
        assertEquals(listOf(90, 0, 180), listOf(0, 90, 270).map { FilmTurn.film(90, it, front = false) })
        assertEquals(listOf(270, 0, 180), listOf(0, 90, 270).map { FilmTurn.film(270, it, front = true) })
        // Held a quarter clockwise is the screen turned 270.
        for (front in listOf(false, true)) for (screen in listOf(0, 90, 180, 270)) {
            assertEquals(FilmTurn.film(90, screen, front), FilmTurn.photo(90, (360 - screen) % 360, front))
        }
    }

    @Test
    fun aTouchCountsThePictureTheScreenCuts() {
        // 9:16 on a taller screen: its sides are cut, so the screen's edge is inside the picture.
        val places = FilmPlaces(360f, 780f, 0f, 32f, 0f, 24f, zooms = 4)
        assertTrue(places.cuts)
        val filling = places.picture(whole = false)
        val left = checkNotNull(FilmSpot.touched(0f, 390f, filling))
        assertEquals(0.09f, left.x, 0.005f)
        assertEquals(0.5f, left.y, 0.001f)
        assertEquals(FilmSpot(0.5f, 0.5f), FilmSpot.touched(180f, 390f, filling))
        assertNull(FilmSpot.touched(1f, 1f, FilmBox(0f, 0f, 0f, 0f)))
    }

    @Test
    fun allOfThePictureFitsTheScreen() {
        val whole = FilmPlaces(360f, 780f, 0f, 32f, 0f, 24f, zooms = 4).picture(whole = true)
        assertEquals(FilmBox(0f, 70f, 360f, 640f), whole)
        assertEquals(FilmSpot(0f, 0.5f), FilmSpot.touched(0f, 390f, whole))
        // The black over it is no place on the picture.
        assertNull(FilmSpot.touched(180f, 40f, whole))
        assertEquals(FilmBox(70f, 0f, 640f, 360f), FilmPlaces(780f, 360f, 32f, 0f, 0f, 0f, zooms = 4).picture(whole = true))
        assertFalse(FilmPlaces(360f, 640f, 0f, 0f, 0f, 0f, zooms = 4).cuts)
    }

    @Test
    fun theZoomCatchesOnItsSteps() {
        val dial = ZoomDial(0.6f, 10f)
        assertEquals(listOf(0.6f, 1f, 2f, 3f, 5f, 10f), dial.steps)
        assertEquals(0.6f, dial.tapped(0f))
        assertEquals(10f, dial.tapped(1f))
        assertEquals(2f, dial.tapped(dial.place(2.03f)))
        assertEquals(2.4f, dial.tapped(dial.place(2.4f)), 0.001f)
        assertTrue(dial.ticks(3f))
        assertFalse(dial.ticks(2.4f))
        assertEquals(0.6f, dial.pinched(1f, 0.2f))
    }

    @Test
    fun theZoomsWords() {
        assertEquals(listOf(".6×", "1×", "2.4×", "10×"), listOf(0.6f, 1f, 2.4f, 10f).map(ZoomDial::words))
    }

    @Test
    fun roomForFilming() {
        assertEquals(listOf(5, 9, 18, 36), FilmRoom.ORIGINALS.map { FilmRoom.gbAnHour(it * 1_000_000L) })
        assertEquals(0, FilmRoom.seconds(2_000_000_000, 50_000_000))
        assertEquals(8000, FilmRoom.seconds(53_000_000_000, 50_000_000))
        assertEquals("2 h 13 min", FilmRoom.words(8000))
        assertEquals("12 min", FilmRoom.words(12 * 60 + 40))
        assertEquals(listOf("0:07", "12:40", "1:02:05"), listOf(7, 760, 3725).map(FilmRoom::clock))
    }

    @Test
    fun aKeptBitrateBecomesOneOfTheChoices() {
        // 10, 30, 50 and 80 were the choices until 2026-12-22, 10 the default.
        assertEquals(listOf(20, 40, 40, 80), listOf(10, 30, 50, 80).map { FilmRoom.original(it * 1_000_000) / 1_000_000 })
        assertEquals(FilmRoom.ORIGINAL, FilmRoom.original(null))
    }

    @Test
    fun theUprightScreenIsTheDesigns() {
        val p = FilmPlaces(360f, 780f, 0f, 32f, 0f, 24f, zooms = 4)
        assertEquals(listOf(55f, 105f, 155f, 205f, 255f, 305f).map { FilmBox(it - 24, 548f, 48f, 48f) }, p.hands + p.steady)
        assertEquals(listOf(86f, 134f, 182f, 230f), p.zoom.map { it.x })
        assertEquals(604f, p.zoom[0].y)
        assertEquals(FilmBox(304f, 604f, 44f, 44f), p.flip)
        assertTrue(p.zoom.last().right <= p.flip.x && p.flip.bottom <= p.photo.y)
        assertEquals(FilmBox(48f, 678f, 264f, 56f), p.slide)
        assertEquals(FilmBox(8f, 436f, 344f, 104f), p.ruler)
        assertEquals(listOf(64f, 180f, 296f), listOf(p.mark, p.stop, p.photo).map { it.centreX })
        assertEquals(698f, p.stop.centreY)
        assertEquals(540f, p.stripsBottom)
        assertEquals(listOf(-1, 0, 1), listOf(10f, 180f, 350f).map(p::atEdge))
    }

    @Test
    fun theSidewaysScreenIsTheDesigns() {
        val p = FilmPlaces(780f, 360f, 32f, 0f, 0f, 0f, zooms = 4)
        assertEquals(listOf(281f, 231f, 181f, 131f, 81f, 31f), (p.hands + p.steady).map { it.y })
        assertEquals(FilmBox(576f, 281f, 48f, 48f), p.hands[0])
        assertEquals(listOf(224f, 180f, 136f, 92f), p.zoom.map { it.y })
        assertEquals(FilmBox(468f, 16f, 96f, 328f), p.ruler)
        assertEquals(456f, p.rowEnd)
        // Up is more.
        assertEquals(listOf(1, 0, -1), listOf(10f, 180f, 350f).map(p::atEdge))
    }

    @Test
    fun theMessagesBoxStandsOverTheSlide() {
        val without = FilmPlaces(360f, 780f, 0f, 32f, 0f, 24f, zooms = 4)
        val p = FilmPlaces(360f, 780f, 0f, 32f, 0f, 24f, zooms = 4, message = true)
        val m = p.messages
        assertEquals(FilmBox(48f, 630f, 264f, 44f), m.box)
        assertEquals(m.box, m.written)
        assertNull(m.told)
        assertTrue(m.box.bottom <= p.slide.y && (p.zoom + p.flip).all { it.bottom <= m.box.y })
        // The thumb's rows and what is over them rise together; the slide and Stop stay.
        assertEquals(without.hands.map { it.y - 20 }, p.hands.map { it.y })
        assertEquals(listOf(without.steady.y, without.zoom[0].y, without.flip.y, without.ruler.y, without.stripsBottom, without.talk.hide.y, without.talk.list.y).map { it - 20 }, listOf(p.steady.y, p.zoom[0].y, p.flip.y, p.ruler.y, p.stripsBottom, p.talk.hide.y, p.talk.list.y))
        assertEquals(listOf(without.slide, without.stop, without.photo), listOf(p.slide, p.stop, p.photo))
        assertTrue(p.ruler.bottom <= p.hands[0].y && p.talk.hide.bottom <= p.hands[0].y)
    }

    @Test
    fun sidewaysTheMessagesBoxIsAtTheLowerLeft() {
        val without = FilmPlaces(780f, 360f, 32f, 0f, 0f, 0f, zooms = 4)
        val p = FilmPlaces(780f, 360f, 32f, 0f, 0f, 0f, zooms = 4, message = true)
        val m = p.messages
        val told = checkNotNull(m.told)
        assertEquals(FilmBox(48f, 300f, 300f, 44f), m.box)
        assertEquals(344f, m.written.width)
        assertTrue(m.written.bottom <= told.y && told.bottom <= 360f - 16)
        assertTrue(m.written.right <= p.rowEnd && p.hint + 18 <= m.written.y)
        // Nothing else moves.
        assertEquals(without.hands + without.zoom + without.flip + without.ruler, p.hands + p.zoom + p.flip + p.ruler)
        assertEquals(without.talk.list, p.talk.list)
        // A narrow one keeps the ✕ out of the ruler too.
        FilmPlaces(640f, 360f, 32f, 0f, 24f, 0f, zooms = 4, message = true).let { assertTrue(it.messages.written.right <= it.rowEnd && it.messages.box.width >= 200f) }
    }

    @Test
    fun sidewaysNothingOverlaps() {
        for ((w, h) in listOf(780f to 360f, 830f to 384f, 780f to 344f)) {
            val p = FilmPlaces(w, h, 24f, 0f, 24f, 0f, zooms = 4)
            val all = p.hands + p.steady + p.zoom + p.stop + p.photo + p.mark + p.flip
            for (a in all) {
                assertTrue(a.y >= 0 && a.bottom <= h && a.right <= w - 24, "$a on $w by $h")
                for (b in all) if (a !== b) assertFalse(a.x < b.right && b.x < a.right && a.y < b.bottom && b.y < a.bottom, "$a over $b")
            }
            assertTrue(p.ruler.right <= p.hands[0].x && p.ruler.y >= 0 && p.ruler.bottom <= h && p.rowEnd <= p.ruler.x)
            assertTrue(p.stop.centreY in p.slide.y..p.slide.bottom)
        }
    }
}
