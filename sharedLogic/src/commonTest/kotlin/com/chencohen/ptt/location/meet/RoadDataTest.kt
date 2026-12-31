package com.chencohen.ptt.location.meet

import com.chencohen.ptt.location.TrailPoint
import com.chencohen.ptt.settings.KeyValueStore
import com.chencohen.ptt.settings.PttSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Getting the roads, keeping them, and planning by them (location/meet/RoadData, RoadPlanner). */
class RoadDataTest {
    private class Server : RoadsApi {
        val files = HashMap<String, ByteArray>()
        var now: RoadData? = null
        var asked = 0
        var down = false

        /** Each read breaks off after so many bytes. */
        var cut = Int.MAX_VALUE
        val from = ArrayList<Long>()
        var midway: suspend (Int) -> Unit = {}

        fun has(version: String, bytes: ByteArray, sum: String = bytes.toByteString().sha256().hex()): RoadData {
            files.clear()
            files[version] = bytes
            return RoadData(version, bytes.size.toLong(), sum).also { now = it }
        }

        override suspend fun offer(): RoadData? {
            asked++
            if (down) throw IllegalStateException("no network")
            return now
        }

        override suspend fun read(version: String, from: Long, onBytes: suspend (ByteArray) -> Unit): Boolean {
            this.from += from
            if (down) throw IllegalStateException("no network")
            val file = files[version] ?: return false
            var sent = 0
            for (at in from.toInt() until file.size step PIECE) {
                val piece = file.copyOfRange(at, minOf(at + PIECE, file.size))
                if (sent + piece.size > cut) throw IllegalStateException("broke off")
                midway(at)
                onBytes(piece)
                sent += piece.size
            }
            return true
        }
    }

    private class Phone : RoadFiles {
        var whole: Pair<RoadData, ByteArray>? = null
        val parts = HashMap<String, ByteArray>()
        var room = -1L
        override fun kept() = whole?.first
        override fun path(data: RoadData) = "/roads/${data.version}"
        override fun begun(data: RoadData): Long {
            parts.keys.retainAll(setOf(data.version))
            return parts[data.version]?.size?.toLong() ?: 0
        }

        override fun add(data: RoadData, bytes: ByteArray) {
            parts[data.version] = (parts[data.version] ?: ByteArray(0)) + bytes
        }

        override fun sum(data: RoadData) = parts.getValue(data.version).toByteString().sha256().hex()
        override fun keep(data: RoadData) {
            whole = data to parts.remove(data.version)!!
        }

        override fun drop(data: RoadData) {
            parts -= data.version
        }

        override fun clear() {
            parts.clear()
            whole = null
        }

        override fun free() = room
    }

    private class Memory : KeyValueStore {
        val kept = HashMap<String, String>()
        override fun getString(key: String): String? = kept[key]
        override fun putString(key: String, value: String?) {
            if (value == null) kept -= key else kept[key] = value
        }
    }

    private class Rig(val scope: TestScope) {
        val server = Server()
        val phone = Phone()
        val settings = PttSettings(Memory())
        var wifi = true
        fun open() = Roads(server, phone, settings, scope.backgroundScope, { wifi }, { 1_000_000 + scope.testScheduler.currentTime })
        val roads = open()
        val state get() = roads.state.value
        val card get() = RoadsCard.of(state)
    }

    private fun roads(body: suspend Rig.(TestScope) -> Unit) = runTest { Rig(this).body(this) }

    private val streets = ByteArray(10_000) { (it % 251).toByte() }

    @Test
    fun aMeetingOnWifiGetsThem() = roads { t ->
        server.has("1", streets)
        t.advanceTimeBy(60_000)
        assertEquals(0, server.asked, "nothing needs them")
        roads.need()
        t.runCurrent()
        assertEquals(server.now, state.have)
        assertContentEquals(streets, phone.whole?.second)
        assertFalse(state.busy)
        assertNull(card)
        // Said each second, the server is asked each hour.
        repeat(120) {
            roads.need()
            t.advanceTimeBy(1_000)
        }
        assertEquals(1, server.asked)
        assertEquals(listOf(0L), server.from)
        val again = open()
        t.runCurrent()
        assertEquals(server.now, again.state.value.have, "after a restart")
    }

    @Test
    fun onMobileDataItAsksFirst() = roads { t ->
        wifi = false
        server.has("1", streets)
        roads.need()
        t.runCurrent()
        assertEquals(RoadsCard.Ask(10_000, null), card)
        assertTrue(server.from.isEmpty())
        roads.get()
        t.runCurrent()
        assertEquals("1", state.have?.version)
        assertNull(card)
        // A newer one waits for Wi-Fi without a word, and Settings can get it.
        server.has("2", streets + streets)
        t.advanceTimeBy(Roads.LOOK_MS + 1)
        roads.need()
        t.runCurrent()
        assertTrue(state.newer)
        assertNull(card)
        assertEquals("1", state.have?.version)
        wifi = true
        t.advanceTimeBy(Roads.NEED_MS)
        roads.need()
        t.runCurrent()
        assertEquals("2", phone.whole?.first?.version)
    }

    @Test
    fun aCutDownloadGoesOn() = roads { t ->
        server.has("1", streets)
        server.cut = 4_000
        roads.need()
        t.runCurrent()
        assertIs<RoadsCard.Getting>(card)
        t.advanceTimeBy(60_000)
        assertEquals(listOf(0L, 4_000L, 8_000L), server.from)
        assertContentEquals(streets, phone.whole?.second)
    }

    @Test
    fun withNoNetworkWhatCameStays() = roads { t ->
        server.has("1", streets)
        server.midway = { at -> if (at >= 5_000) server.down = true; if (server.down) throw IllegalStateException("gone") }
        roads.get()
        t.advanceTimeBy(10 * 60_000)
        assertEquals(RoadsCard.Ask(10_000, RoadsTrouble.NETWORK), card)
        assertEquals(5_000, phone.begun(server.now!!))
        server.down = false
        server.midway = {}
        server.from.clear()
        roads.get()
        t.runCurrent()
        assertEquals(listOf(5_000L), server.from)
        assertContentEquals(streets, phone.whole?.second)
    }

    @Test
    fun leavingWifiInTheMiddleStopsItUnlessItWasTapped() = roads { t ->
        server.has("1", streets)
        server.midway = { at -> if (at == 3_000) wifi = false }
        roads.need()
        t.advanceTimeBy(60_000)
        assertEquals(RoadsCard.Ask(10_000, null), card)
        assertEquals(3_000, phone.begun(server.now!!))
        wifi = true
        server.midway = {}
        roads.need()
        t.advanceTimeBy(1_000)
        assertEquals(3_000L, server.from.last())
        assertNotNull(state.have)
        roads.delete()
        t.runCurrent()
        server.midway = { at -> if (at == 3_000) wifi = false }
        roads.get()
        t.runCurrent()
        assertNotNull(state.have, "a tap goes on over mobile data")
        assertFalse(wifi)
    }

    @Test
    fun whatIsWrongIsNotKept() = roads { t ->
        server.has("1", streets, sum = "0".repeat(64))
        roads.need()
        t.advanceTimeBy(60_000)
        assertNull(phone.whole)
        assertTrue(phone.parts.isEmpty())
        assertEquals(RoadsCard.Ask(10_000, RoadsTrouble.BROKEN), card)
        assertEquals(2, server.from.size, "once more, and no more")
        repeat(600) {
            roads.need()
            t.advanceTimeBy(1_000)
        }
        assertEquals(2, server.from.size)
        // Longer than it said.
        val said = server.has("2", streets)
        server.now = said.copy(size = 9_000)
        roads.get()
        t.advanceTimeBy(60_000)
        assertEquals(RoadsTrouble.BROKEN, state.trouble)
        assertNull(phone.whole)
        // And what isn't a version at all is no offer.
        server.now = said.copy(version = "../users")
        roads.refresh()
        t.runCurrent()
        assertNull(state.offer)
    }

    @Test
    fun aFullPhoneSaysSo() = roads { t ->
        server.has("1", streets)
        phone.room = Roads.SPARE + 9_999
        roads.need()
        t.runCurrent()
        assertEquals(RoadsCard.Ask(10_000, RoadsTrouble.ROOM), card)
        assertTrue(server.from.isEmpty())
        phone.room++
        roads.get()
        t.runCurrent()
        assertNotNull(state.have)
    }

    @Test
    fun aVersionThatWentMeanwhileGivesWayToTheNewOne() = roads { t ->
        val first = server.has("1", streets)
        server.cut = 4_000
        roads.get()
        t.runCurrent()
        assertEquals(4_000, phone.begun(first))
        server.cut = Int.MAX_VALUE
        server.has("2", streets + streets)
        t.advanceTimeBy(5_000)
        assertEquals("2", phone.whole?.first?.version)
        assertTrue(phone.parts.isEmpty())
    }

    @Test
    fun deletedTheyComeOnlyByATap() = roads { t ->
        server.has("1", streets)
        roads.need()
        t.runCurrent()
        roads.delete()
        t.runCurrent()
        assertNull(state.have)
        assertNull(phone.whole)
        t.advanceTimeBy(Roads.NEED_MS)
        roads.need()
        t.runCurrent()
        assertNull(state.have, "even on Wi-Fi")
        assertEquals(RoadsCard.Ask(10_000, null), card)
        // Given up in the middle.
        server.midway = { at -> if (at == 5_000) awaitCancellation() }
        roads.get()
        t.runCurrent()
        assertTrue(state.busy)
        roads.delete()
        t.runCurrent()
        assertFalse(state.busy)
        assertTrue(phone.parts.isEmpty())
    }

    @Test
    fun aServerWithNoneSaysNothing() = roads { t ->
        roads.need()
        t.runCurrent()
        assertEquals(1, server.asked)
        assertNull(card)
        assertNull(RoadsCard.of(RoadsState()), "a phone that can't")
    }

    // ---- planning by them ----

    private class Engine(val path: String, val log: MutableList<String>) : RoadEngine {
        init {
            log += "open $path"
        }

        override fun route(request: String): String {
            if ("\"auto\"" in request) throw IllegalStateException("No suitable edges near location")
            return WALK
        }

        override fun times(request: String) = TIMES
        override fun close() {
            log += "close $path"
        }
    }

    private val a = TrailPoint(32.0801, 34.78)
    private val b = TrailPoint(32.083, 34.7821)

    @Test
    fun thePlannerOpensWhatIsHere() = roads { t ->
        val log = ArrayList<String>()
        val planner = RoadPlanner(roads, CoroutineScope(t.backgroundScope.coroutineContext)) { Engine(it, log) }
        assertFalse(planner.roads)
        assertNull(planner.route(a, b, MoveBy.WALK))
        assertTrue(log.isEmpty())
        server.has("1", streets)
        planner.needed()
        t.runCurrent()
        assertTrue(planner.roads)
        val way = assertNotNull(planner.route(a, b, MoveBy.WALK))
        assertEquals(519.0, way.metres, 0.1)
        assertTrue(way.roads)
        assertEquals(listOf(a, b), listOf(way.line.first(), way.line.last()))
        assertEquals(listOf(listOf<Double?>(67.0), listOf(0.0)), planner.times(listOf(a, b), listOf(b), MoveBy.DRIVE))
        assertNull(planner.route(a, b, MoveBy.DRIVE), "no street near")
        assertEquals(listOf("open /roads/1"), log)
        // A newer one is opened in its place.
        server.has("2", streets)
        roads.get()
        t.runCurrent()
        planner.route(a, b, MoveBy.WALK)
        assertEquals(listOf("open /roads/1", "close /roads/1", "open /roads/2"), log)
        // Nobody asks for a while: it is closed, and opened again.
        t.advanceTimeBy(5 * 60_000 + 1)
        assertEquals("close /roads/2", log.last())
        planner.route(a, b, MoveBy.WALK)
        assertEquals("open /roads/2", log.last())
        roads.delete()
        t.runCurrent()
        assertFalse(planner.roads)
    }

    @Test
    fun aPhoneWhoseEngineDoesntOpenGoesStraight() = roads { t ->
        server.has("1", streets)
        roads.need()
        t.runCurrent()
        var tries = 0
        val planner = RoadPlanner(roads, CoroutineScope(t.backgroundScope.coroutineContext)) { tries++; throw Error("no library for this processor") }
        assertTrue(planner.roads)
        repeat(3) { assertNull(planner.route(a, b, MoveBy.WALK)) }
        assertFalse(planner.roads)
        assertEquals(1, tries)
    }

    private companion object {
        const val PIECE = 1_000

        // Valhalla 3.9.3's own answers (2026-12-31), over a made-up grid of streets.
        const val WALK = """{"trip":{"locations":[{"type":"break","lat":32.0801,"lon":34.78,"original_index":0},{"type":"break","lat":32.083,"lon":34.7821,"original_index":1}],"legs":[{"summary":{"has_time_restrictions":false,"has_toll":false,"has_highway":false,"has_ferry":false,"min_lat":32.0801,"min_lon":34.78,"max_lat":32.083,"max_lon":34.7821,"time":370.564,"length":0.519,"cost":375.564},"shape":"gm_e|@_uxiaAgw@?o}@?o}@??o}@?o}@?gE"}],"summary":{"has_time_restrictions":false,"has_toll":false,"has_highway":false,"has_ferry":false,"min_lat":32.0801,"min_lon":34.78,"max_lat":32.083,"max_lon":34.7821,"time":370.564,"length":0.519,"cost":375.564},"status_message":"Found route between points","status":0,"units":"kilometers","language":"en-US"}}"""
        const val TIMES = """{"sources_to_targets":[[{"from_index":0,"to_index":0,"time":67,"distance":0.519,"cost":124.217,"begin_heading":0.0,"end_heading":89.9,"begin_lat":32.0801,"begin_lon":34.78,"end_lat":32.083,"end_lon":34.7821}],[{"from_index":1,"to_index":0,"time":0,"distance":0.0,"cost":0.0}]],"sources":[{"lat":32.0801,"lon":34.78},{"lat":32.083,"lon":34.7821}],"targets":[{"lat":32.083,"lon":34.7821}],"units":"kilometers","algorithm":"costmatrix"}"""
    }
}
