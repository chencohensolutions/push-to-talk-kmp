package com.chencohen.ptt.location

import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.store.MemoryStore
import com.chencohen.ptt.store.Spaces
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SavedPathsTest {
    private val noon = 1_800_000_000_000L

    /** [metres] north of a corner, [seconds] after noon. */
    private fun at(seconds: Int, metres: Double, speed: Float? = null, accuracy: Float = 5f) =
        Place(32.0 + metres / PlacesMap.METRES, 34.8, accuracy, noon + seconds * 1000L, speed)

    private fun share(id: String, from: Int, until: Int, outgoing: Boolean = false, author: String? = null, ended: Int = 0, chat: String = "dana") = TextMessage(
        id, chat, outgoing = outgoing, body = "📍", at = noon + from * 1000L, author = author,
        location = SharedLocation(at(from, 0.0), noon + until * 1000L, noon + from * 1000L, if (ended > 0) noon + ended * 1000L else 0),
    )

    @Test
    fun aPathIsKeptWholeInPieces() {
        val store = MemoryStore()
        val book = PathBook(store)
        repeat(450) { book.add("a", at(it, it * 1.0)) }
        book.add("b", at(1, 1.0))
        assertEquals(450, book.path("a").size)
        assertEquals(3, store.keys(Spaces.LOCATION_PATHS).count { it.startsWith("a/") })
        // Another process goes on where this one was.
        val again = PathBook(store)
        again.add("a", at(450, 450.0))
        assertEquals((0..450).map { noon + it * 1000L }, again.path("a").map { it.at })
        // The same moment twice is one; a late one takes its place.
        again.add("a", at(450, 9.0))
        again.add("b", at(0, 0.0))
        assertEquals(451, again.path("a").size)
        assertEquals(listOf(noon, noon + 1000), again.path("b").map { it.at })
        again.setWholeTo("a", 7)
        assertEquals(7, book.wholeTo("a"))
        again.remove("a")
        assertEquals(setOf("b"), again.ids())
        assertTrue(again.path("a").isEmpty())
        assertEquals(0, again.wholeTo("a"))
    }

    @Test
    fun whatTheSharersPhoneSaysTakesThePlaceOfTheRough() {
        val book = PathBook(MemoryStore())
        book.add("a", at(5, 5.0, accuracy = 20f))
        book.merge("a", (0..500).map { at(it, it * 1.0, speed = 1f, accuracy = 12.3f) })
        assertEquals(501, book.path("a").size)
        assertEquals(12.3f, book.path("a")[5].accuracy, 0.01f)
        book.add("a", at(501, 501.0))
        assertEquals(502, book.path("a").size)
    }

    @Test
    fun placesTravelWithAllTheyHave() {
        val full = Place(-32.1234567, -179.9999999, 12.3f, noon, 13.37f, 359.9f, -412.5f, 2.5f, 0.25f, 4.5f)
        val bare = Place(80.0, 179.9999999, at = noon + 86_400_000L * 30)
        val back = PlacesContent.of(listOf(full, bare)).toPlaces()
        assertEquals(bare, back[1])
        val b = back[0]
        assertEquals(full.latitude, b.latitude, 1e-9)
        assertEquals(full.longitude, b.longitude, 1e-9)
        listOf(full.accuracy to b.accuracy, full.speed to b.speed, full.heading to b.heading, full.altitude to b.altitude, full.altitudeAccuracy to b.altitudeAccuracy, full.speedAccuracy to b.speedAccuracy, full.headingAccuracy to b.headingAccuracy)
            .forEach { (was, now) -> assertEquals(assertNotNull(was), assertNotNull(now), 0.02f) }
        assertTrue(PlacesContent.of(listOf(bare)).speed.isEmpty())
        // Nonsense from another phone is no path.
        assertTrue(PlacesContent(listOf(1, 2), listOf(1), listOf(1, 2)).toPlaces().isEmpty())
        assertTrue(PlacesContent(listOf(1), listOf(2_000_000_000), listOf(1)).toPlaces().isEmpty())
        assertEquals(full.copy(speed = null, heading = null, headingAccuracy = null).altitude, SpotContent.of(full).toPlace()?.altitude)
    }

    @Test
    fun aSpanTakesTheSharesOfItsTime() {
        val hers = share("1", 0, 3600, ended = 1380)
        val mine = share("2", 600, 1200, outgoing = true)
        val before = share("0", -900, 0, outgoing = true)
        val later = share("3", 1400, 9000)
        val all = listOf(before, hers, mine, later)
        val now = noon + 2_000_000L
        val span = assertNotNull(PathSpan.of(all, hers, now))
        assertEquals(PathSpan(noon, noon + 1_380_000, false, listOf(PathShare("1", "dana"), PathShare("2", ""))), span)
        assertEquals(23, span.minutes)
        // From the live map: who shares now, from when they began; its end is now.
        val live = assertNotNull(PathSpan.of(all, null, now))
        assertEquals(listOf(noon + 1_400_000, now), listOf(live.start, live.end))
        assertTrue(live.live)
        assertEquals(setOf("3"), live.ids)
        assertNull(PathSpan.of(listOf(hers), null, now))
        assertNull(PathSpan.of(listOf(hers.copy(location = null, deleted = true)), hers, now))
    }

    @Test
    fun aMomentIsBetweenTwoPlaces() {
        // 10 s standing (the fix wanders 3 m), 100 s at 5 m/s, two minutes unheard, then 100 m on.
        val places = (0..10).map { at(it, if (it % 2 == 0) 0.0 else 3.0, speed = 0f) } + (1..20).map { at(10 + it * 5, it * 25.0, speed = 5f) } + at(230, 700.0) + at(240, 800.0)
        val path = SharePath("dana", places)
        assertEquals(800.0, path.metres, 5.0)
        assertNull(path.at(noon - 1))
        assertEquals(0.0, path.at(noon + 9_000)!!.goneM)
        val between = assertNotNull(path.at(noon + 12_500))
        assertEquals(12.5, Geo.metres(at(0, 0.0), between.place), 0.5)
        assertEquals(12.5, between.goneM, 1.0)
        assertEquals(18, path.at(noon + 15_000)!!.speedKmh)
        // Unheard: where they were last, and for how long.
        val quiet = assertNotNull(path.at(noon + 200_000))
        assertEquals(90_000, quiet.quietMs)
        assertEquals(500.0, Geo.metres(at(0, 0.0), quiet.place), 1.0)
        // With no speed said, it is worked out.
        assertEquals(36, path.at(noon + 235_000)!!.speedKmh)
        // The gap's way counts as gone and not in the average: 600 m in 110 s.
        assertEquals(20, path.averageKmh)
        assertEquals(listOf(false, true, false), path.parts.map { it.gap })
        assertEquals(TrailPoint(places.last().latitude, 34.8), path.parts.last().points.last())
        assertNull(SharePath("", listOf(at(0, 0.0))).averageKmh)
        assertNull(SharePath("", emptyList()).at(noon))
    }

    @Test
    fun aSceneSaysWhereEveryoneWas() {
        val hers = share("1", 0, 600)
        val mine = share("2", 300, 600, outgoing = true)
        val now = noon + 700_000
        val span = assertNotNull(PathSpan.of(listOf(hers, mine), hers, now))
        val kept = mapOf("1" to (0..120).map { at(it * 5, it * 25.0, speed = 5f) }, "2" to listOf(at(290, 3000.0)) + (61..120).map { at(it * 5, 3000.0, speed = 0f) })
        val paths = SharePath.of(span, kept)
        assertEquals(listOf("dana", ""), paths.map { it.user })
        assertEquals(noon, paths[1].places.first().at - 290_000, "mine keeps its own first place")
        val early = PathScene.of("dana", span, paths, noon + 60_000)
        assertEquals(listOf("dana"), early.markers.map { it.user })
        assertNull(early.people[1].line)
        assertNull(early.apart)
        assertEquals(HowFar("300", false), early.people[0].gone)
        assertEquals(HowFar("3.0", true), early.people[0].whole)
        assertEquals(18, early.people[0].averageKmh)
        val late = PathScene.of("dana", span, paths, noon + 400_000)
        assertEquals(PersonLine.Moving(18, null), late.people[0].line)
        assertEquals(PersonLine.Still, late.people[1].line)
        assertEquals(HowFar("1.0", true), late.apart)
        assertNull(PathScene.of("#trip", span, paths, noon + 400_000).apart)
    }

    @Test
    fun theTimeBar() {
        val span = PathSpan(noon, noon + 600_000, true, emptyList())
        assertEquals(0.5f, PathTime.part(span, noon + 300_000))
        assertEquals(noon + 150_000, PathTime.at(span, 0.25f))
        assertNull(PathTime.at(span, 1f), "the end moves on with now")
        assertEquals(noon + 30_000, PathTime.played(span, noon, 1_000))
        assertNull(PathTime.played(span, noon + 599_000, 100))
        assertFalse(PathTime.part(PathSpan(noon, noon, false, emptyList()), noon).isNaN())
    }
}
