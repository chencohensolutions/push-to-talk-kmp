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
        Place(32.0 + metres / 111_320.0, 34.8, accuracy, noon + seconds * 1000L, speed)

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

    /** Counts what is written, by key. */
    private class Counted(val under: MemoryStore = MemoryStore()) : com.chencohen.ptt.store.SecureStore by under {
        val written = ArrayList<String>()
        override fun put(space: String, key: String, value: ByteArray) {
            written += key
            under.put(space, key, value)
        }
    }

    @Test
    fun aPlaceEachSecondIsWrittenEveryFive() {
        val store = Counted()
        val book = PathBook(store)
        repeat(3600) { book.add("a", at(it, it * 1.0), noon + it * 1000L) }
        assertTrue(store.written.size in 720..740, "${store.written.size}")
        assertEquals(3600, book.path("a").size, "what waits is read too")
        // Killed now, the last seconds are lost, and only they.
        val left = PathBook(store.under).path("a").size
        assertTrue(left in 3595..3600, "$left")
        assertEquals((0 until left).map { noon + it * 1000L }, PathBook(store.under).path("a").map { it.at })
        // No more come: written once five seconds have passed, or at once as the share ends.
        book.add("a", at(3600, 0.0), noon + 3_600_000)
        book.save("a")
        assertEquals(3601, PathBook(store.under).path("a").size)
        book.add("a", at(3601, 0.0), noon + 3_601_000)
        book.add("a", at(3602, 0.0), noon + 3_602_000)
        book.save("a", noon + 3_602_500)
        assertEquals(3601, PathBook(store.under).path("a").size, "two wait")
        book.save("a", noon + 3_606_100)
        assertEquals(3603, PathBook(store.under).path("a").size)
    }

    @Test
    fun morePlacesWriteOnlyThePiecesTheyFallIn() {
        val store = Counted()
        val book = PathBook(store)
        // What came live of an hour, one in five, and then the whole of it in pieces.
        for (i in 0..3600 step 5) book.add("a", at(i, i * 1.0))
        store.written.clear()
        (0..3600).chunked(1000).forEach { piece -> book.merge("a", piece.map { at(it, it * 1.0) }) }
        assertEquals((0..3600).map { noon + it * 1000L }, book.path("a").map { it.at })
        assertEquals((0..3600).map { noon + it * 1000L }, PathBook(store.under).path("a").map { it.at })
        store.written.clear()
        book.merge("a", (3590..3700).map { at(it, 1.0) })
        assertEquals(listOf("a/p000017", "a/p000018"), store.written)
        assertEquals(3701, book.path("a").size)
        // One from before the first, with places waiting: nothing is lost.
        book.add("a", at(3701, 1.0), noon + 3_701_000)
        book.add("a", at(3702, 1.0), noon + 3_702_000)
        book.add("a", at(-3, 1.0), noon)
        assertEquals(listOf(-3) + (0..3702), PathBook(store.under).path("a").map { ((it.at - noon) / 1000).toInt() })
    }

    /** An hour's walk, a fix each second with all Android says, as its bytes on the wire and in the store. */
    @Test
    fun anHourIsAboutSeventyKilobytes() {
        val random = kotlin.random.Random(4)
        var lat = 32.0853
        var lon = 34.7818
        val hour = (0 until 3600).map { i ->
            lat += (1.2 + random.nextDouble(-0.5, 0.5)) / 111_195
            lon += random.nextDouble(-0.7, 0.9) / 94_000
            Place(lat, lon, 4f + random.nextFloat() * 8, noon + i * 1000L + random.nextInt(-15, 15), 1.3f + random.nextFloat() * 0.4f, random.nextFloat() * 359, 38f + random.nextFloat() * 4, 3f + random.nextFloat() * 3, 0.2f + random.nextFloat(), 5f + random.nextFloat() * 40)
        }
        val pieces = hour.chunked(1_000).map { com.chencohen.ptt.messaging.ContentCodec.encode(com.chencohen.ptt.messaging.Content(path = PathContent("0123456789abcdef", 1, 2, PlacesContent.of(it)))) }
        val bytes = pieces.sumOf { it.size }
        println("an hour's path: ${pieces.size} messages, $bytes bytes, ${bytes / 3600.0} a place; the largest ${pieces.maxOf { it.size }}")
        assertTrue(bytes in 50_000..80_000, "$bytes")
        // Far under what the server takes in one envelope.
        assertTrue(pieces.maxOf { it.size } < 256 * 1024 / 8)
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
        assertEquals(PathSpan(noon, noon + 1_380_000, false, listOf(PathShare("1", "dana"), PathShare("2", "")), setOf("1")), span)
        assertEquals(TimeLeft(0, 23), span.length)
        // From the live map: who shares now, from when they began; its end is now.
        val live = assertNotNull(PathSpan.of(all, null, now))
        assertEquals(listOf(noon + 1_400_000, now), listOf(live.start, live.end))
        assertTrue(live.live)
        assertEquals(setOf("3"), live.ids)
        assertNull(PathSpan.of(listOf(hers), null, now))
        assertNull(PathSpan.of(listOf(hers.copy(location = null, deleted = true)), hers, now))
    }

    @Test
    fun whoStoodStillHasNoGap() {
        // A walk, seven minutes on a bench with a place a minute (a little late each), and on.
        val places = (0..60).map { at(it, it * 1.4, speed = 1.4f) } + (1..7).map { at(60 + it * 62, 84.0, speed = 0f) } + (1..60).map { at(500 + it, 84.0 + it * 1.4, speed = 1.4f) }
        val path = SharePath("dana", places)
        assertTrue(path.parts.none { it.gap }, "${path.parts.map { it.gap }}")
        assertEquals(168.0, path.metres, 8.0)
        assertEquals(5, path.averageKmh)
        assertEquals(0L, path.at(noon + 150_000)!!.quietMs)
        assertEquals(0, path.at(noon + 150_000)!!.speedKmh)
        // Its end, still standing: known for the minute until the next, and a little.
        val bench = SharePath("dana", places.take(63))
        assertEquals(0L, bench.at(places[62].at + 90_000)!!.quietMs)
        assertEquals(110_000L, bench.at(places[62].at + 110_000)!!.quietMs)
        // Elsewhere after a minute, or here but long after: not known.
        assertTrue(SharePath.gap(at(0, 0.0), at(61, 30.0)))
        assertTrue(SharePath.gap(at(0, 0.0), at(200, 0.0)))
        assertFalse(SharePath.gap(at(0, 0.0), at(60, 900.0)))
    }

    @Test
    fun piecesInAnyOrderAreWholeOnceNoneIsMissing() {
        val store = MemoryStore()
        val book = PathBook(store)
        book.came("a", 2_000, 3_000)
        book.came("a", 1_000, 2_000)
        assertEquals(0, book.wholeTo("a"))
        // Another process goes on.
        val again = PathBook(store)
        again.came("a", 0, 1_000)
        assertEquals(3_000, again.wholeTo("a"))
        assertEquals(1, store.keys(Spaces.LOCATION_PATHS).size, "nothing is remembered any more")
        // From an older app, the oldest first; and one that came twice.
        again.came("a", 3_000, 4_000)
        again.came("a", 3_000, 4_000)
        again.came("a", 5_000, 6_000)
        assertEquals(4_000, again.wholeTo("a"))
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

    private val box = BubbleBox(900f, 480f, 40f, 78f, 120f, 12f, 120.0)

    private fun ask(messages: List<TextMessage>, of: TextMessage) =
        BubbleAsk(assertNotNull(PathSpan.of(messages, of, noon + 10_000_000)), if (of.outgoing) "" else of.author ?: of.user, of.location!!.place, box, 0)

    @Test
    fun anEndedBubbleHasEveryonesPathOfItsTime() {
        val mine = share("1", 0, 3600, outgoing = true, ended = 600)
        val hers = share("2", 300, 3600, ended = 1200)
        val later = share("3", 700, 3600)
        val kept = mapOf(
            "1" to (0..600).map { at(it, it * 2.0, speed = 2f) },
            "2" to (300..1200).map { at(it, 5000.0 - it * 2.0, speed = 2f) },
            "3" to listOf(at(700, 90_000.0), at(710, 91_000.0)),
        )
        val made = BubblePaths.of(ask(listOf(mine, hers, later), mine), kept)
        assertEquals(listOf("dana", ""), made.paths.map { it.user }, "others first, mine last; not who began after it")
        assertEquals(HowFar("1.2", true), made.gone, "how far I went, not how far she did")
        // Faces where each was as mine ended, and all of it in the box with room for them.
        assertEquals(listOf("dana" to 3800.0, "" to 1200.0), made.markers.map { it.user to kotlin.math.round((it.place.latitude - 32.0) * 111_320.0) })
        assertTrue(made.markers.all { it.live && it.place.accuracy == 0f })
        val map = PlacesMap(made.fit, box.width, box.height, box.margin, box.top, box.bottom, box.least, box.side)
        made.paths.flatMap { it.parts }.flatMap { it.points }.map { map.at(it.latitude, it.longitude) }.forEach {
            assertTrue(it.x in box.side - 1..box.width - box.side + 1 && it.y in box.top + box.margin - 1..box.height - box.bottom - box.margin + 1, "$it")
        }
        // Hers, of the same time, is of her: until hers ended, after mine did.
        val other = BubblePaths.of(ask(listOf(mine, hers, later), hers), kept)
        assertEquals(setOf("", "dana"), other.paths.mapTo(HashSet()) { it.user })
        assertEquals(HowFar("1.8", true), other.gone)
    }

    @Test
    fun aBubbleWithNoPathKept() {
        val mine = share("1", 0, 600, outgoing = true)
        val hers = share("2", 0, 600)
        assertTrue(BubblePaths.of(ask(listOf(mine), mine), emptyMap()).none)
        assertTrue(BubblePaths.of(ask(listOf(mine), mine), mapOf("1" to listOf(at(1, 0.0)))).none, "one place is no way")
        // Mine is known and hers isn't: her face stands at the last place she sent, in view too.
        val made = BubblePaths.of(ask(listOf(mine, hers), hers), mapOf("1" to listOf(at(0, 500.0), at(30, 600.0))))
        assertEquals(listOf("dana", ""), made.markers.map { it.user })
        assertEquals(32.0, made.fit.minOf { it.latitude }, 1e-9)
        assertNull(made.gone)
    }

    @Test
    fun aBubblesLineHasOnlyWhatIsSeen() {
        // Hours of standing, heard of every four minutes with the fix wandering, then a walk of 1 km.
        val places = (0 until 60).map { at(it * 240, if (it % 2 == 0) 0.0 else 3.0) } + (0..1000).map { at(14_400 + it, it.toDouble(), speed = 1f) }
        val parts = SharePath("", places).parts
        val world = PlacesMap(SharePath.corners(listOf(SharePath("", places))), 900f, 480f, 40f, 120f, 12f, 120.0).sight.world
        val thin = BubblePaths.thin(parts, world)
        assertTrue(parts.sumOf { it.points.size } > 400 && thin.sumOf { it.points.size } < 220, "${thin.sumOf { it.points.size }}")
        assertEquals(1, thin.size, "nothing of the standing is seen")
        fun y(p: TrailPoint) = Mercator.y(p.latitude) * world
        val points = thin.single().points
        assertEquals(parts.last().points.last(), points.last())
        assertTrue(points.zipWithNext().dropLast(1).all { (a, b) -> kotlin.math.abs(y(a) - y(b)) >= BubblePaths.APART - 1e-6 })
        // Many short steps, each too small to see alone, still add up to the way.
        val slow = (0..200).map { PathPart(listOf(TrailPoint(32.0 + it * 1e-6, 34.8), TrailPoint(32.0 + (it + 1) * 1e-6, 34.8)), gap = it % 2 == 1) }
        val gone = BubblePaths.thin(slow, 1.5 / (Mercator.y(32.0) - Mercator.y(32.0 + 5e-6)) * 1.0001)
        assertTrue(gone.size in 35..45, "${gone.size}")
        gone.zipWithNext().forEach { (a, b) -> assertEquals(a.points.last(), b.points.first(), "one line, with no hole") }
        assertTrue(BubblePaths.thin(emptyList(), 1.0).isEmpty())
    }

    @Test
    fun facesThatMetStandBesideEachOther() {
        fun p(x: Float, y: Float = 100f) = PlacesMap.Point(x, y)
        assertEquals(listOf(100f, 300f), FacesBeside.of(listOf(p(100f), p(300f)), 40f, 0f, 900f))
        assertEquals(listOf(100f, 110f), FacesBeside.of(listOf(p(100f, 0f), p(110f, 200f)), 40f, 0f, 900f), "one over the other")
        assertEquals(listOf(80f, 120f), FacesBeside.of(listOf(p(100f), p(100f)), 40f, 0f, 900f))
        assertEquals(listOf(60f, 20f), FacesBeside.of(listOf(p(12f), p(4f)), 40f, 0f, 900f), "never out of the box")
        val many = FacesBeside.of(List(6) { p(90f) }, 40f, 0f, 100f)
        assertEquals(listOf(20f, 80f), listOf(many.first(), many.last()))
        assertTrue(FacesBeside.of(emptyList(), 40f, 0f, 100f).isEmpty())
    }

    @Test
    fun aFlagWithFacesOnItStandsOverThem() {
        fun p(x: Float, y: Float) = PlacesMap.Point(x, y)
        fun up(vararg faces: PlacesMap.Point, flag: PlacesMap.Point = p(300f, 400f)) = FlagOver.up(flag, faces.toList(), 42f, 50f, 28f, 35f)
        assertEquals(0f, up())
        assertEquals(0f, up(p(340f, 400f), p(300f, 360f), p(300f, 455f)), "beside, over and under it")
        assertEquals(50f, up(p(300f, 400f)))
        assertEquals(60f, up(p(279f, 398f), p(321f, 390f)), "over the higher of two who met")
        assertEquals(90f, up(p(300f, 400f), p(310f, 360f)), "and over one behind them")
        assertEquals(5f, up(p(300f, 40f), flag = p(300f, 40f)), "never out of the map")
    }

    @Test
    fun theMapsMadeLastAreKept() {
        val mine = share("1", 0, 600, outgoing = true)
        val first = ask(listOf(mine), mine)
        val kept = BubblePathsKept()
        val made = BubblePaths.of(first, emptyMap())
        kept.put(first, made)
        assertEquals(made, kept.get(first))
        assertNull(kept.get(first.copy(came = 1)), "more of a path came")
        repeat(BubblePathsKept.MOST - 1) { kept.put(first.copy(came = it + 2), made) }
        assertNotNull(kept.get(first))
        kept.put(first.copy(came = 1000), made)
        assertNotNull(kept.get(first), "looked at just before")
        assertNull(kept.get(first.copy(came = 2)))
    }
}
