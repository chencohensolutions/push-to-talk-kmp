package com.chencohen.ptt.location.meet

import com.chencohen.ptt.location.BubbleAsk
import com.chencohen.ptt.location.BubbleBox
import com.chencohen.ptt.location.BubblePaths
import com.chencohen.ptt.location.HowFar
import com.chencohen.ptt.location.LiveShare
import com.chencohen.ptt.location.LocationNote
import com.chencohen.ptt.location.LocationState
import com.chencohen.ptt.location.MeetLine
import com.chencohen.ptt.location.MyShare
import com.chencohen.ptt.location.PathBook
import com.chencohen.ptt.location.PathContent
import com.chencohen.ptt.location.PathSpan
import com.chencohen.ptt.location.Place
import com.chencohen.ptt.location.SharedLocation
import com.chencohen.ptt.location.TimeLeft
import com.chencohen.ptt.location.TrailPoint
import com.chencohen.ptt.location.spot
import com.chencohen.ptt.messaging.Content
import com.chencohen.ptt.messaging.PrivateMessages
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.store.MemoryStore
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.protobuf.ProtoBuf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [north] and [east] metres from a corner. */
internal fun p(north: Double, east: Double = 0.0) = spot(north, east).let { TrailPoint(it.latitude, it.longitude) }

/** Streets that go north and east only: each way is two sides of a square. It fails while [down]. */
internal class Blocks(var down: Boolean = false) : RoutePlanner {
    var routes = 0
    var tables = 0
    private fun corner(a: TrailPoint, b: TrailPoint) = TrailPoint(b.latitude, a.longitude)
    override suspend fun route(from: TrailPoint, to: TrailPoint, by: MoveBy): Route? {
        routes++
        if (down) throw IllegalStateException("no tiles")
        val line = listOf(from, corner(from, to), to)
        return Route(line, Lines.metres(line), Lines.metres(line) / speed(by), roads = true)
    }

    override suspend fun times(from: List<TrailPoint>, to: List<TrailPoint>, by: MoveBy): List<List<Double?>>? {
        tables++
        if (down) return null
        return from.map { a -> to.map { b -> Lines.metres(listOf(a, corner(a, b), b)) / speed(by) } }
    }

    private fun speed(by: MoveBy) = if (by == MoveBy.WALK) 1.25 else 10.0
}

@OptIn(ExperimentalSerializationApi::class)
class MeetRulesTest {
    private fun apart(a: TrailPoint, b: TrailPoint) = Lines.metres(a, b)
    private fun near(metres: Double, a: TrailPoint, b: TrailPoint) = assertTrue(apart(a, b) <= metres, "$b is ${apart(a, b)} m from $a")

    // ---- the lines ----

    @Test
    fun whatIsLeftOfALine() {
        val line = listOf(p(0.0), p(300.0), p(300.0, 400.0))
        val beside = assertNotNull(Lines.beside(line, spot(300.0 + 30, 100.0)))
        assertEquals(30.0, beside.off, 0.3)
        assertEquals(300.0, beside.left, 1.0)
        assertEquals(700.0, Lines.beside(line, spot(-50.0))!!.left, 1.0)
        assertEquals(0.0, Lines.beside(line, spot(300.0, 500.0))!!.left, 0.1)
        assertNull(Lines.beside(emptyList(), spot(0.0)))
        val rest = Lines.rest(line, 500.0)
        assertEquals(500.0, Lines.metres(rest), 0.5)
        near(1.0, p(200.0), rest.first())
        assertEquals(line, Lines.rest(line, 5_000.0))
        val along = Lines.along(line, 9)
        assertEquals(9, along.size)
        near(1.0, p(70.0), along.first())
        near(1.0, p(300.0, 330.0), along.last())
        val long = (0..5_000).map { p(it * 10.0, (it % 2) * 3.0) }
        val thin = Lines.thin(long, 800)
        assertTrue(thin.size in 200..800, "${thin.size}")
        assertEquals(listOf(long.first(), long.last()), listOf(thin.first(), thin.last()))
        assertEquals(line, Lines.thin(line, 800))
    }

    @Test
    fun offMyRouteForTenSeconds() {
        val off = OffRoute()
        val line = listOf(p(0.0), p(1_000.0))
        assertFalse(off.at(line, spot(100.0, 39.0, at = 1_000)))
        assertFalse(off.at(line, spot(100.0, 45.0, at = 2_000)))
        assertFalse(off.at(line, spot(100.0, 45.0, at = 11_000)))
        assertFalse(off.at(line, spot(100.0, 10.0, at = 12_000)), "back on it: it begins anew")
        assertFalse(off.at(line, spot(100.0, 45.0, at = 13_000)))
        assertTrue(off.at(line, spot(120.0, 60.0, at = 23_000)))
        off.begin()
        assertFalse(off.at(line, spot(120.0, 60.0, at = 24_000)))
    }

    @Test
    fun fasterThanAWalkForTwentySecondsIsDriving() {
        val guess = MoveGuess()
        fun at(second: Int, kmh: Float) = guess.at(spot(0.0, at = second * 1000L, speed = kmh / 3.6f))
        assertNull(at(1, 30f))
        assertNull(at(20, 30f))
        assertNull(at(21, 14f), "slower once: it begins anew")
        assertNull(at(22, 16f))
        assertNull(at(41, 40f))
        assertEquals(MoveBy.DRIVE, at(42, 40f))
    }

    // ---- the point ----

    @Test
    fun theLastOneArrivesSoonestThenTheSumIsSmallest() {
        assertEquals(1, MeetingPoint.choose(listOf(listOf(0.0, 300.0, 600.0), listOf(600.0, 310.0, 0.0))))
        // The same longest time: the smaller sum.
        assertEquals(2, MeetingPoint.choose(listOf(listOf(400.0, 500.0, 100.0), listOf(500.0, 150.0, 500.0), listOf(500.0, 500.0, 500.0))))
        // Somewhere not everyone gets to is no place to meet.
        assertEquals(1, MeetingPoint.choose(listOf(listOf(1.0, 900.0), listOf(null, 900.0))))
        assertNull(MeetingPoint.choose(listOf(listOf(1.0, null), listOf(null, 1.0))))
        assertNull(MeetingPoint.choose(emptyList()))
    }

    @Test
    fun candidatesAreTheirPlacesAndTheWaysBetween() = runTest {
        val two = listOf(Meeter("a", p(0.0), MoveBy.WALK), Meeter("b", p(1_000.0, 1_000.0), MoveBy.WALK))
        val found = MeetingPoint.candidates(two, Blocks())
        assertEquals(11, found.size)
        assertEquals(two.map { it.at }, found.take(2))
        near(1.0, p(200.0), found[2])
        val planner = Blocks()
        val eight = (0 until 8).map { Meeter("u$it", p(it * 100.0, (it % 3) * 200.0), MoveBy.DRIVE) }
        val many = MeetingPoint.candidates(eight, planner)
        assertEquals(MeetingPoint.MOST, many.size)
        assertTrue(planner.routes <= 10, "not a way between each two of many")
        assertTrue(many.containsAll(eight.map { it.at }))
    }

    @Test
    fun aDriverComesFurtherThanAWalker() = runTest {
        val who = listOf(Meeter("walks", p(0.0), MoveBy.WALK), Meeter("drives", p(5_000.0), MoveBy.DRIVE))
        val planner = Blocks()
        val found = assertNotNull(MeetingPoint.find(who, null, false, planner))
        assertTrue(found.roads)
        assertNull(found.lastNow)
        assertEquals(2, planner.tables, "one table for each way of moving")
        near(1.0, p(500.0), found.point)
        assertEquals(450.0, found.last, 5.0)
        // With the time to the point there is.
        val again = assertNotNull(MeetingPoint.find(who, p(2_000.0), true, planner))
        assertEquals(1_600.0, again.lastNow!!, 5.0)
        assertNull(MeetingPoint.find(who.take(1), null, false, planner))
    }

    @Test
    fun withNoPlannerItIsInTheMiddleByTheirSpeeds() = runTest {
        // 5 km/h and 40: the car does 8 of 9 parts.
        val who = listOf(Meeter("walks", p(0.0), MoveBy.WALK), Meeter("drives", p(9_000.0), MoveBy.DRIVE))
        val found = assertNotNull(MeetingPoint.find(who, null, false, StraightPlanner))
        near(5.0, p(1_000.0), found.point)
        assertFalse(found.roads)
        assertEquals(720.0, found.last, 5.0)
        // Three who walk: as far from each of the two furthest, whoever is between them.
        val three = listOf(p(0.0), p(0.0, 2_000.0), p(100.0, 900.0)).mapIndexed { i, at -> Meeter("$i", at, MoveBy.WALK) }
        near(5.0, p(0.0, 1_000.0), StraightPlanner.middle(three))
        near(1.0, p(7.0), StraightPlanner.middle(listOf(p(7.0), p(7.0)).mapIndexed { i, at -> Meeter("$i", at, MoveBy.DRIVE) }))
        // A planner that fails gives way to it, but not once there is a point by the roads.
        val down = Blocks(down = true)
        assertFalse(MeetingPoint.find(who, null, false, down)!!.roads)
        assertNull(MeetingPoint.find(who, p(500.0), true, down))
        // Nor does one that never answers hold it up for ever.
        val stuck = object : RoutePlanner {
            override suspend fun route(from: TrailPoint, to: TrailPoint, by: MoveBy): Route? = awaitCancellation()
            override suspend fun times(from: List<TrailPoint>, to: List<TrailPoint>, by: MoveBy) = null
        }
        near(5.0, p(1_000.0), MeetingPoint.find(who, null, false, stuck)!!.point)
        val route = StraightPlanner.route(p(0.0), p(500.0), MoveBy.WALK)
        assertEquals(listOf(360.0, 500.0), listOf(kotlin.math.round(route.seconds), kotlin.math.round(route.metres)))
    }

    @Test
    fun thePointMovesOnlyWhenItIsWorthIt() {
        fun moves(now: Double?, new: Double, arriving: Boolean = false) = MeetingPoint.moves(MeetingPoint.Found(p(0.0), true, new, now), arriving)
        assertTrue(moves(600.0, 480.0))
        assertFalse(moves(600.0, 481.0), "not two minutes")
        assertFalse(moves(3_600.0, 3_000.0), "ten minutes, and not a fifth")
        assertTrue(moves(3_600.0, 2_880.0))
        assertFalse(moves(3_600.0, 600.0, arriving = true), "someone is nearly there")
        assertTrue(moves(null, 600.0), "the old one can't be reached")
        assertFalse(moves(null, 600.0, arriving = true))
        assertTrue(MeetingPoint.arriving(began = 900.0, now = 120.0, left = 150.0))
        assertTrue(MeetingPoint.arriving(began = 900.0, now = 0.0, left = 0.0), "there, and it cost them the way")
        assertFalse(MeetingPoint.arriving(began = 900.0, now = 120.0, left = 200.0), "a detour is left")
        assertFalse(MeetingPoint.arriving(began = 0.0, now = 0.0, left = 0.0), "they only stand there")
        assertFalse(MeetingPoint.arriving(began = 200.0, now = 100.0, left = 110.0), "hardly begun")
    }

    // ---- the meeting ----

    private val real = { user: String -> user.ifEmpty { "hen" } }
    private fun meeting(planner: String = "", term: Int = 0, leading: Boolean = planner.isEmpty(), point: MeetPoint? = null) =
        Meeting("m", "#g", 1_000, planner, "s", planner, term, leading, heardAt = 0, seen = true, point = point)

    @Test
    fun byHandStandsUntilItIsGivenBack() {
        fun point(turn: Int, since: Long, by: String?) = MeetPoint(p(0.0), since, turn, by, false)
        val auto = point(0, 100, null)
        val chosen = point(1, 90, "dana")
        assertTrue(chosen.over(auto, real), "also when the planner moved it a moment later")
        assertFalse(auto.over(chosen, real))
        assertFalse(chosen.over(chosen, real))
        // Two at once: the later, and at the very same moment one of them, everywhere the same.
        assertTrue(point(1, 95, "").over(chosen, real))
        assertTrue(point(1, 90, "").over(chosen, real) != chosen.over(point(1, 90, ""), real))
        assertTrue(point(2, 80, null).over(chosen, real), "given back")
        val mine = meeting(point = auto)
        assertEquals("dana", mine.hear(meeting("").copy(point = chosen), "dana", 200, real).point?.by)
        assertEquals(auto, mine.hear(meeting().copy(point = point(0, 50, null)), "dana", 200, real).point)
    }

    @Test
    fun whoThePlannerIs() {
        val m = meeting("dana", leading = false)
        assertNull(m.next(setOf("", "dana", "ari"), setOf("", "dana", "ari"), 90_000, real), "she is there")
        // Silent for 90 s, or not sharing: the smallest id of the others whose phones are there.
        assertEquals("ari", m.next(setOf("", "dana", "ari"), setOf("", "dana", "ari"), 90_001, real))
        assertEquals("ari", m.next(setOf("", "ari"), setOf("", "ari"), 10, real))
        assertEquals("", m.next(setOf("", "ari"), setOf(""), 10, real), "ari's phone is off")
        assertEquals("", m.next(setOf("", "noa"), setOf("", "noa"), 10, real), "me: hen is before noa")
        assertNull(m.copy(seen = false).next(setOf("", "noa"), setOf("", "noa"), 10, real), "her share may still be on its way")
        assertNull(meeting().next(setOf(""), setOf(""), 900_000, real), "I am")
        assertEquals("", meeting("").copy(leading = false).next(setOf("", "noa"), setOf("", "noa"), 90_001, real), "my phone was, and began anew")
        // It says so with a higher term; the old one lets go when it hears of it.
        val took = meeting("noa", term = 1)
        val let = meeting().hear(took, "noa", 500, real)
        assertEquals(listOf("noa", 1, false, 500L), listOf(let.planner, let.term, let.leading, let.heardAt))
        // Nobody makes someone else the planner, and an old one isn't heard.
        assertTrue(meeting().hear(took, "ari", 500, real).leading)
        assertEquals("noa", let.hear(meeting("dana", term = 0), "dana", 600, real).planner)
        // Two took it at once: the smaller id.
        assertEquals("ari", let.hear(meeting("ari", term = 1), "ari", 600, real).planner)
        assertEquals("noa", let.hear(meeting("zoe", term = 1), "zoe", 600, real).planner)
    }

    @Test
    fun onlyThePlannerEndsIt() {
        val over = meeting("dana").copy(endedAt = 900, why = MeetWhy.STOPPED)
        val m = meeting("dana", leading = false)
        assertTrue(m.hear(over, "ari", 1_000, real).on)
        val ended = m.hear(over, "dana", 1_000, real)
        assertEquals(listOf(900L, MeetWhy.STOPPED), listOf(ended.endedAt, ended.why))
        assertEquals(ended, ended.hear(meeting("dana").copy(point = MeetPoint(p(0.0), 1, 1, null, false)), "dana", 2_000, real), "over is over")
        assertTrue(Meeting.first(meeting(), meeting().copy(began = 1_001)))
        assertFalse(Meeting.first(meeting().copy(id = "n"), meeting()))
    }

    @Test
    fun togetherIsEveryoneWithinFiftyMetresOfEveryone() {
        assertTrue(Meeting.together(listOf(spot(0.0), spot(20.0), spot(45.0))))
        assertFalse(Meeting.together(listOf(spot(0.0), spot(40.0), spot(80.0))), "the ends aren't")
        assertFalse(Meeting.together(listOf(spot(0.0), null)))
        assertFalse(Meeting.together(listOf(spot(0.0))))
        assertFalse(Meeting.together(listOf(spot(0.0), spot(0.0, accuracy = 500f))), "too vague to say")
    }

    // ---- Valhalla ----

    @Test
    fun valhallaIsAskedInItsWords() {
        val a = TrailPoint(32.0853, 34.7818)
        val b = TrailPoint(32.09, 34.79)
        assertEquals("""{"locations":[{"lat":32.0853,"lon":34.7818},{"lat":32.09,"lon":34.79}],"costing":"pedestrian","units":"kilometers","directions_type":"none"}""", ValhallaJson.route(a, b, MoveBy.WALK))
        assertEquals("""{"sources":[{"lat":32.0853,"lon":34.7818}],"targets":[{"lat":32.09,"lon":34.79},{"lat":32.0853,"lon":34.7818}],"costing":"auto","units":"kilometers"}""", ValhallaJson.times(listOf(a), listOf(b, a), MoveBy.DRIVE))
    }

    @Test
    fun valhallasRoute() {
        val first = Polyline6.encode(listOf(TrailPoint(32.0853, 34.7818), TrailPoint(32.0861, 34.782), TrailPoint(32.087, 34.7841)))
        val second = Polyline6.encode(listOf(TrailPoint(32.087, 34.7841), TrailPoint(32.09, 34.79)))
        fun leg(shape: String) = """{"has_time_restrictions":false,"summary":{"time":120.5,"length":0.4,"min_lat":32.0853},"shape":"${shape.replace("\\", "\\\\")}"}"""
        val answer = """{"trip":{"locations":[{"type":"break","lat":32.0853,"lon":34.7818,"original_index":0},{"type":"break","lat":32.09,"lon":34.79,"original_index":1}],
            "legs":[${leg(first)},${leg(second)}],"summary":{"has_toll":false,"time":741.306,"length":1.029,"cost":749.1},
            "status_message":"Found route between points","status":0,"units":"kilometers","language":"en-US"}}"""
        val route = assertNotNull(ValhallaJson.route(answer))
        assertEquals(741.306, route.seconds)
        assertEquals(1_029.0, route.metres, 0.001)
        assertTrue(route.roads)
        assertEquals(4, route.line.size, "the legs' common point once")
        assertEquals(TrailPoint(32.09, 34.79), route.line.last())
        assertEquals(1_656.0, ValhallaJson.route(answer.replace("\"kilometers\"", "\"miles\""))!!.metres, 0.1)
        assertNull(ValhallaJson.route("""{"error_code":442,"error":"No path could be found for input","status_code":400,"status":"Bad Request"}"""))
        assertNull(ValhallaJson.route(answer.replace("\"status\":0", "\"status\":442")))
        assertNull(ValhallaJson.route("<html>502 Bad Gateway</html>"))
        assertNull(ValhallaJson.route("""{"trip":{"legs":[{"shape":7}],"summary":{"time":1,"length":1},"status":0}}"""))
        assertNull(ValhallaJson.route("[]"))
    }

    @Test
    fun valhallasTable() {
        val answer = """{"sources_to_targets":[[{"distance":0.0,"time":0,"to_index":0,"from_index":0},{"distance":1.2,"time":864.2,"to_index":1,"from_index":0}],
            [{"distance":null,"time":null,"to_index":0,"from_index":1},{"distance":0.3,"time":61,"to_index":1,"from_index":1}]],"units":"kilometers","algorithm":"costmatrix"}"""
        assertEquals(listOf(listOf(0.0, 864.2), listOf(null, 61.0)), ValhallaJson.times(answer))
        assertEquals(listOf(listOf(0.0, null)), ValhallaJson.times("""{"sources_to_targets":{"durations":[[0,null]],"distances":[[0,null]]},"units":"kilometers"}"""))
        assertNull(ValhallaJson.times("""{"error_code":154,"error":"Path distance exceeds the max distance limit","status_code":400,"status":"Bad Request"}"""))
        assertNull(ValhallaJson.times(""))
    }

    @Test
    fun aLineAsText() {
        // The well-known line of the format's own description, at six digits.
        val line = listOf(TrailPoint(38.5, -120.2), TrailPoint(40.7, -120.95), TrailPoint(43.252, -126.453))
        assertEquals("_izlhA~rlgdF_{geC~ywl@_kwzCn`{nI", Polyline6.encode(line))
        assertEquals(line, Polyline6.decode(Polyline6.encode(line)))
        val ends = listOf(TrailPoint(-90.0, -180.0), TrailPoint(90.0, 180.0), TrailPoint(0.0, 0.0), TrailPoint(-0.000001, 0.000001))
        assertEquals(ends, Polyline6.decode(Polyline6.encode(ends)))
        assertEquals(emptyList(), Polyline6.decode(""))
        assertNull(Polyline6.decode("_izlhA"), "half a point")
        assertNull(Polyline6.decode("\u0001\u0002"))
        assertNull(Polyline6.decode("~~~~~~~~~~~~~~~~"))
        assertNull(Polyline6.decode(Polyline6.encode(listOf(TrailPoint(95.0, 0.0)))), "off the earth")
    }

    // ---- on the wire and kept ----

    @Test
    fun aMeetingTravels() {
        val point = MeetPoint(TrailPoint(32.0853, -34.7818), 5_000, 3, "", false)
        val mine = meeting(point = point).copy(starter = "dana", term = 2)
        val content = Content(meet = MeetContent.of(mine, real), meetWay = MeetWayContent("m", 1, Polyline6.encode(listOf(p(0.0), p(50.0))), 7, true, 50, 9))
        val back = ProtoBuf.decodeFromByteArray(Content.serializer(), ProtoBuf.encodeToByteArray(Content.serializer(), content))
        assertEquals(content, back)
        // On dana's phone she is "" and I am hen.
        val theirs = assertNotNull(back.meet!!.toMeeting("#g", 9_000) { if (it == "dana") "" else it })
        assertEquals(mine.copy(starter = "", planner = "hen", leading = false, heardAt = 9_000, seen = false, point = point.copy(by = "hen")), theirs)
        assertNull(Content(meet = MeetContent("m", planner = "hen", began = 1)).meet!!.toMeeting("#g", 9_000) { it }!!.point)
        assertNull(MeetContent().toMeeting("#g", 9_000) { it })
        assertNull(MeetContent("m", planner = "hen", began = 900_000).toMeeting("#g", 9_000) { it }, "not begun yet")
        assertNull(MeetContent("m", planner = "hen", began = 1, latE7 = 2_000_000_000, pointAt = 5).toMeeting("#g", 9_000) { it }!!.point)
        // A way: its line once, then what is left of it.
        val way = assertNotNull(back.meetWay!!.toWay(null, 100))
        assertEquals(2, way.line.size)
        val on = MeetWayContent("m", 1, "", 7, true, 20, 4).toWay(way, 200)!!
        assertEquals(way.line, on.line)
        assertEquals(20.0, on.metres)
        assertTrue(MeetWayContent("m", 1, "", 8, true, 20, 4).toWay(way, 200)!!.line.isEmpty(), "another line that hasn't come")
        assertNull(MeetWayContent("m", 1, "?!", 8, true, 20, 4).toWay(way, 200))
        assertNull(MeetWayContent("m", metres = -1).toWay(way, 200))
    }

    @Test
    fun whatIsKeptWithThePaths() {
        val book = PathBook(MemoryStore())
        val a = KeptPoint.of(MeetPoint(p(0.0), 100, 0, null, false))
        val b = KeptPoint.of(MeetPoint(p(500.0), 300, 1, "dana", false))
        book.addMeet("s", KeptMeet("m", listOf(a)))
        book.addMeet("s", KeptMeet("m", listOf(b, a), listOf(KeptRoute(Polyline6.encode(listOf(p(0.0), p(9.0))), 120, 1, false))))
        assertEquals(listOf(KeptMeet("m", listOf(a, b), listOf(KeptRoute(Polyline6.encode(listOf(p(0.0), p(9.0))), 120, 1, false)))), book.meets("s"))
        assertEquals(setOf("s"), book.ids())
        assertTrue(book.path("s").isEmpty(), "they are no places of the path")
        val content = PathContent("s", meets = book.meets("s"))
        assertEquals(content, ProtoBuf.decodeFromByteArray(PathContent.serializer(), ProtoBuf.encodeToByteArray(PathContent.serializer(), content)))
        // The flag where it was at a moment, and nothing of after the share.
        val kept = book.meets("s")
        assertNull(KeptMeet.flag(kept, 99))
        near(0.1, p(0.0), KeptMeet.flag(kept, 299)!!)
        near(0.1, p(500.0), KeptMeet.flag(kept, 300)!!)
        near(0.1, p(0.0), KeptMeet.flag(kept, 900, until = 200)!!)
        book.remove("s")
        assertTrue(book.meets("s").isEmpty())
    }

    @Test
    fun anEndedBubbleHasTheFlagAndACoveredOneNothing() {
        val message = TextMessage("s", "dana", outgoing = true, body = "", at = 1_000, secret = true,
            location = SharedLocation(spot(0.0), 9_000, 1_000, 5_000, meets = listOf(MeetNote("m", 2_000, 4_000, MeetWhy.TOGETHER))))
        val span = assertNotNull(PathSpan.of(listOf(message), message, 10_000))
        val kept = listOf(KeptMeet("m", listOf(KeptPoint.of(MeetPoint(p(2_000.0), 2_100, 0, null, false)))))
        val ask = BubbleAsk(span, "", spot(0.0), BubbleBox(900f, 480f, 40f, 78f, 120f, 12f, 120.0), 0)
        val made = BubblePaths.of(ask, mapOf("s" to listOf(spot(0.0, at = 1_000), spot(100.0, at = 4_000))), mapOf("s" to kept, "other" to emptyList()))
        near(0.1, p(2_000.0), made.flag!!)
        assertTrue(made.fit.any { abs(it.latitude - p(2_000.0).latitude) < 1e-6 }, "in view")
        assertNull(span.flag(mapOf("other" to kept), 5_000), "someone else's meeting")
        // Its lines are the share's: covered as a private message, they go with it.
        assertEquals(listOf(MeetLine.Kind.STARTED to 2_000L, MeetLine.Kind.TOGETHER to 4_000L), LocationNote.of(message).mapNotNull { n -> n.meet?.let { it.kind to n.at } })
        assertEquals(3, LocationNote.of(message).map { it.key }.toSet().size)
        val covered = PrivateMessages.cover(message)
        assertTrue(LocationNote.of(covered).isEmpty())
        assertNull(PathSpan.of(listOf(covered), covered, 10_000))
    }

    // ---- what the map says ----

    @Test
    fun whatIsLeftGoesDownWithTheirLivePlaceBetweenTheirWords() {
        // 1 km, 90 m longer by the streets than it is drawn; told at 100 m along it.
        val line = listOf(p(0.0), p(500.0), p(500.0, 500.0))
        val told = MeetWay(MoveBy.WALK, line, 1, true, metres = 900.0, seconds = 720.0, heardAt = 10_000)
        val on = told.at(spot(112.0, 5.0), 18_000)
        assertEquals(888.0, on.metres, 1.0)
        assertEquals(720.0 * 888 / 900, on.seconds, 1.0)
        assertEquals(told, told.at(spot(100.0), 10_000).copy(metres = 900.0, seconds = 720.0), "as they said, when it comes")
        assertEquals(told, told.at(spot(80.0), 12_000), "an older place: never more")
        assertEquals(told, told.at(spot(112.0, 60.0), 18_000), "off the line")
        assertEquals(told, told.at(spot(500.0, 100.0), 18_000), "nobody walks that fast")
        assertEquals(told.copy(line = emptyList()), told.copy(line = emptyList()).at(spot(112.0), 18_000))
        // On the card and the map; mine is my own phone's.
        val m = meeting(point = MeetPoint(p(500.0, 500.0), 5, 0, null, true)).copy(ways = mapOf("" to told, "dana" to told))
        val state = LocationState(
            shares = listOf(share("", spot(130.0)), share("dana", spot(130.0))).associateBy { it.id }, mine = mapOf("#g" to MyShare("s", "#g", 1, 9_000_000)),
            here = spot(130.0, at = 18_000), meets = mapOf("#g" to m),
        )
        val view = MeetView.of("#g", state, 18_000)!!
        assertEquals(HowFar("870", false), view.people.single { it.user == "dana" }.away)
        assertEquals(HowFar("900", false), view.people.single { it.user == "" }.away)
        near(1.0, p(130.0), view.lines.single { it.user == "dana" }.points.first())
    }

    private fun share(user: String, place: Place, heardAt: Long = 10_000) = LiveShare("s$user", "#g", user, place, 9_000_000, 1, emptyList(), heardAt)

    @Test
    fun theCard() {
        val now = 10_000L
        val way = MeetWay(MoveBy.WALK, listOf(p(0.0), p(1_000.0)), 1, true, 400.0, 290.0, now)
        val m = meeting(point = MeetPoint(p(1_000.0), 5, 0, null, true)).copy(ways = mapOf("" to way, "dana" to way.copy(by = MoveBy.DRIVE, metres = 3_000.0, seconds = 700.0), "gone" to way))
        val state = LocationState(
            shares = listOf(share("", spot(600.0)), share("dana", spot(4_000.0)), share("noa", spot(0.0), heardAt = -200_000)).associateBy { it.id },
            mine = mapOf("#g" to MyShare("s", "#g", 1, 9_000_000)), here = spot(600.0, at = now), meets = mapOf("#g" to m),
        )
        val view = assertNotNull(MeetView.of("#g", state, now))
        assertEquals(MeetHead.In(TimeLeft(0, 12)), view.head, "the longest")
        assertEquals(listOf("", "dana", "noa"), view.people.map { it.user }, "the last at the bottom, then who isn't known")
        assertEquals(MeetPerson("", TimeLeft(0, 5), HowFar("400", false), MoveBy.WALK, there = false, quiet = 0), view.people[0])
        assertEquals(listOf(null, 3), view.people[2].let { listOf(it.left, it.quiet) })
        assertEquals(listOf("dana", ""), view.lines.map { it.user }, "mine over the others'")
        near(2.0, p(600.0), view.lines[1].points.first())
        assertFalse(view.noRoads)
        assertNull(view.waze, "I walk")
        assertNull(view.nearest)
        assertTrue(view.canStop && view.canMove)
        assertFalse(MeetView.canMeet("#g", state, now))
        // Driving, nearly there, by hand, with one straight line.
        val close = m.copy(by = MoveBy.DRIVE, leading = false, point = m.point!!.copy(by = "dana"), ways = m.ways + ("" to way.copy(metres = 45.0, roads = false)))
        val last = MeetView.of("#g", state.copy(meets = mapOf("#g" to close)), now)!!
        assertEquals("noa", last.nearest)
        assertEquals("dana", last.chosenBy)
        assertTrue(last.noRoads && !last.canStop)
        assertEquals(MeetView.waze(last.point!!), last.waze)
        assertEquals("https://waze.com/ul?ll=-0.500000,34.781800&navigate=yes", MeetView.waze(TrailPoint(-0.5, 34.7818)))
        // Someone who doesn't share sees it, and can join.
        val outside = LocationState(shares = mapOf("sdana" to share("dana", spot(0.0))), meets = mapOf("#g" to m.copy(leading = false, ways = emptyMap())))
        val seen = MeetView.of("#g", outside, now)!!
        assertEquals(MeetHead.Looking, seen.head)
        assertTrue(!seen.canMove && seen.by == null)
        assertTrue(MeetView.canJoin("#g", "m", outside) && MeetView.canJoin("#g", null, outside))
        assertFalse(MeetView.canJoin("#g", "old", outside) || MeetView.canJoin("#g", "m", state))
        // Everyone at the point, then over.
        val there = m.copy(ways = listOf("", "dana", "noa").associateWith { way.copy(metres = 8.0) })
        assertEquals(MeetHead.There, MeetView.of("#g", state.copy(meets = mapOf("#g" to there)), now)!!.head)
        val over = state.copy(meets = mapOf("#g" to m.copy(endedAt = 9_000, why = MeetWhy.TOGETHER)))
        assertEquals(MeetHead.Over(true), MeetView.of("#g", over, now)!!.head)
        assertTrue(MeetView.canMeet("#g", over, now))
        assertFalse(MeetView.canMeet("#g", outside, now), "I don't share")
        assertNull(MeetView.of("dana", state, now))
    }
}
