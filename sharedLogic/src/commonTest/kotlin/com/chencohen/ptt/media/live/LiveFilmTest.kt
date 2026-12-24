package com.chencohen.ptt.media.live

import com.chencohen.ptt.film.FilmPlace
import com.chencohen.ptt.film.LiveMp4
import com.chencohen.ptt.media.MediaCrypto
import com.chencohen.ptt.media.MemoryMediaFiles
import com.chencohen.ptt.media.OriginalStream
import com.chencohen.ptt.talk.BlobApi
import com.chencohen.ptt.talk.BlobException
import com.chencohen.ptt.talk.BlobState
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class LiveFilmTest {
    /** The server's open files, as its docs say: a PUT only where the file ends, a GET that follows. */
    private class Server(private val scope: TestScope) : BlobApi {
        class File(var bytes: ByteArray = ByteArray(0), var complete: Boolean = false)

        val files = mutableMapOf<String, File>()
        private val grew = MutableStateFlow(0)
        var down = false
        var refuses = 0

        /** Bits a second it takes; 0: at once. */
        var line = 0L

        /** Takes the bytes, but its answer is lost. */
        var losesAnswer = false

        override suspend fun read(id: String, onBytes: suspend (ByteArray) -> Unit) = readFrom(id, 0, false, onBytes)
        override suspend fun put(id: String, peer: String?, group: String?, bytes: ByteArray) = error("not here")

        override suspend fun putLive(id: String, peer: String?, group: String?, offset: Long, bytes: ByteArray, last: Boolean): Long {
            if (line > 0) delay(bytes.size * 8_000L / line)
            if (refuses != 0) throw BlobException(refuses, "refused")
            if (down) throw IllegalStateException("no network")
            val file = files.getOrPut(id) { File() }
            if (offset != file.bytes.size.toLong() || file.complete) return file.bytes.size.toLong()
            file.bytes += bytes
            file.complete = last
            grew.value++
            if (losesAnswer) {
                losesAnswer = false
                throw IllegalStateException("the answer was lost")
            }
            return file.bytes.size.toLong()
        }

        fun end(id: String) {
            files.getValue(id).complete = true
            grew.value++
        }

        override suspend fun readFrom(id: String, offset: Long, follow: Boolean, onBytes: suspend (ByteArray) -> Unit) {
            val file = files[id] ?: throw BlobException(404, "none")
            if (offset > file.bytes.size) throw BlobException(416, "past it")
            var at = offset.toInt()
            while (true) {
                val seen = grew.value
                while (at < file.bytes.size) {
                    val n = minOf(10_000, file.bytes.size - at)
                    onBytes(file.bytes.copyOfRange(at, at + n))
                    at += n
                }
                if (file.complete || down) return
                grew.first { it != seen }
            }
        }

        override suspend fun state(id: String) = files[id]?.let { BlobState(it.bytes.size.toLong(), it.complete) } ?: throw BlobException(404, "none")
    }

    private val film = LiveSend.Blob("a".repeat(32), Random(1).nextBytes(32))
    private val index = LiveSend.Blob("b".repeat(32), Random(2).nextBytes(32))

    private fun part(n: Int, size: Int = 600_000) = LiveMp4.Fragment(n, n * 1000L, 1000, Random(n + 10).nextBytes(size))
    private val header = Random(3).nextBytes(900)

    private fun TestScope.send(server: Server, files: MemoryMediaFiles = MemoryMediaFiles(), done: (Long, Long) -> Unit = { _, _ -> }) =
        LiveSend(film, index, server, files, "dana", null, { currentTime }, backgroundScope) { size, ms -> done(size, ms) }

    private suspend fun OriginalStream.all(): ByteArray {
        var out = ByteArray(0)
        while (true) out += read() ?: return out
    }

    @Test
    fun aViewerJoinsLiveAndCanGoBackToTheStart() = runTest {
        val server = Server(this)
        val files = MemoryMediaFiles()
        var done: Pair<Long, Long>? = null
        val send = send(server, files) { size, ms -> done = size to ms }
        val parts = (0 until 6).map { part(it) }
        send.begin(header, 0)
        for (p in parts.take(4)) {
            advanceTimeBy(1000)
            send.add(p)
        }
        send.mark(2500)
        send.place(FilmPlace(32.0853, 34.7818, accuracy = 5f), 3000)
        advanceTimeBy(100)
        runCurrent()

        val watch = LiveWatch(film, index, server, backgroundScope)
        backgroundScope.launch { watch.follow() }
        runCurrent()
        var t = watch.timeline.value
        assertEquals(4000, t.lengthMs)
        assertEquals(listOf(2500L), t.marks)
        assertEquals(32.0853, t.place(3500)!!.latitude, 1e-6)
        assertEquals(2000, t.liveStart())
        assertTrue(t.live(t.liveStart()))
        val joined = t.part(t.liveStart())!!
        val whole = header + parts.map { it.bytes }.reduce { a, b -> a + b }
        assertEquals(header.size + 1_200_000L, joined.offset)
        val live = backgroundScope.async { watch.open(joined.offset).all() }
        runCurrent()

        for (p in parts.drop(4)) {
            advanceTimeBy(1000)
            send.add(p)
        }
        send.end()
        advanceTimeBy(2000)
        runCurrent()
        t = watch.timeline.value
        assertTrue(t.ended)
        assertEquals(6000, t.lengthMs)
        assertContentEquals(whole.copyOfRange(joined.offset.toInt(), whole.size), live.await())
        assertContentEquals(whole, watch.open(0).all(), "from the start")
        assertEquals(whole.size.toLong() to 6000L, done)
        assertTrue(send.state.value.done)

        // Whole, it is an ordinary shared clip: the same sealing, here and on the server.
        assertContentEquals(whole, MediaCrypto.openAll(film.key, film.id, server.files.getValue(film.id).bytes))
        assertContentEquals(server.files.getValue(film.id).bytes, files.read(film.id))
    }

    @Test
    fun aLostConnectionOnlyFallsBehind() = runTest {
        val server = Server(this)
        val send = send(server)
        send.begin(header, 0)
        repeat(3) { advanceTimeBy(1000); send.add(part(it)) }
        advanceTimeBy(500)
        assertTrue(send.state.value.behindMs < 2000)
        assertTrue(send.state.value.mbits > 1)
        server.down = true
        for (n in 3 until 12) { advanceTimeBy(1000); send.add(part(n)) }
        advanceTimeBy(100)
        assertTrue(send.state.value.late, "${send.state.value}")
        assertTrue(send.state.value.behindMs in 8_000..11_000, "${send.state.value}")
        assertTrue(send.state.value.bitrate < 5_000_000)
        server.down = false
        server.losesAnswer = true
        send.end()
        advanceTimeBy(30_000)
        assertTrue(send.state.value.done)
        val whole = header + (0 until 12).map { part(it).bytes }.reduce { a, b -> a + b }
        assertContentEquals(whole, MediaCrypto.openAll(film.key, film.id, server.files.getValue(film.id).bytes))
        val watch = LiveWatch(film, index, server, backgroundScope)
        watch.follow()
        assertEquals(12_000, watch.timeline.value.lengthMs)
    }

    @Test
    fun aFilmItsPhoneNeverEndedCanBeWatchedAsFarAsItCame() = runTest {
        val server = Server(this)
        val send = send(server)
        send.begin(header, 0)
        repeat(3) { advanceTimeBy(1000); send.add(part(it)) }
        advanceTimeBy(500)
        send.cancel()
        // The server's sweep, two days on.
        server.end(film.id)
        server.end(index.id)
        val watch = LiveWatch(film, index, server, backgroundScope)
        watch.follow()
        assertTrue(watch.timeline.value.cut)
        val whole = header + (0 until 3).map { part(it).bytes }.reduce { a, b -> a + b }
        val got = watch.open(0).all()
        assertTrue(whole.size - got.size < 2 * MediaCrypto.CHUNK)
        assertContentEquals(whole.copyOf(got.size), got)
    }

    @Test
    fun aRefusalIsToldAndTheIndexCantBeMoved() = runTest {
        val server = Server(this).apply { refuses = 403 }
        val send = send(server)
        send.begin(header, 0)
        advanceTimeBy(100)
        send.add(part(0))
        advanceTimeBy(1000)
        assertEquals(403, send.state.value.refused)

        val line = LiveIndexCrypto.seal(index.key, index.id, 0, LiveEntry(LiveEntry.PART, 5))
        assertEquals(5, LiveIndexCrypto.Reader(index.key, index.id).feed(line).single().atMs)
        assertTrue(runCatching { LiveIndexCrypto.Reader(index.key, film.id).feed(line) }.isFailure)
        assertTrue(runCatching { LiveIndexCrypto.Reader(index.key, index.id).feed(line + line) }.isFailure)
    }

    @Test
    fun theTimelineFindsPartsAndPauses() {
        val t = LiveTimeline().with((0 until 100).map { LiveEntry(LiveEntry.PART, it * 1000L, 10L + it, 1000) })
        assertEquals(47_000, t.part(47_900)!!.atMs)
        assertEquals(0, t.part(-5)!!.atMs)
        assertEquals(99_000, t.part(1_000_000)!!.atMs)
        assertNull(LiveTimeline().part(0))
        val paused = t.with(listOf(LiveEntry(LiveEntry.PAUSED, 100_000)))
        assertEquals(100_000, paused.pausedAt)
        assertNull(paused.with(listOf(LiveEntry(LiveEntry.PART, 130_000, 500, 1000))).pausedAt)
    }

    @Test
    fun theQualityGoesDownWhenLateAndUpAfterAWhile() {
        val speed = LiveSpeed()
        var now = 0L
        fun ask(behind: Long, line: Long): Int { now += 1000; return speed.next(now, behind, line) }
        repeat(10) { assertEquals(5_000_000, ask(1500, 6_000_000)) }
        assertEquals(3_000_000, ask(5500, 3_000_000))
        assertEquals(3_000_000, ask(5600, 3_000_000), "not twice at once")
        assertEquals(3_000_000, ask(5200, 4_000_000), "catching up")
        repeat(3) { ask(4000, 8_000_000) }
        repeat(19) { assertEquals(3_000_000, ask(1500, 9_000_000)) }
        repeat(3) { ask(1500, 9_000_000) }
        assertEquals(5_000_000, speed.bitrate)
    }

    /** A film's pieces of a fifth of a second at [bitrate], the key picture's much bigger. */
    private fun pieces(seconds: Int, bitrate: Int = 5_000_000) = (0 until seconds * 5).map { n ->
        LiveMp4.Fragment(n, n * 200L, 200, Random(n).nextBytes(bitrate / 8 / 5 * (if (n % 5 == 0) 2 else 3) / (if (n % 5 == 0) 1 else 4)), starts = n % 5 == 0)
    }

    @Test
    fun whatIsFilmedIsThereHalfASecondLaterAndIsJoinedCloseToNow() = runTest {
        for (bitrate in listOf(5_000_000, 1_500_000)) {
            val server = Server(this).apply { line = 12_000_000 }
            val send = LiveSend(film, index, server, MemoryMediaFiles(), "dana", null, { currentTime }, backgroundScope)
            val began = currentTime
            send.begin(header, began)
            val watch = LiveWatch(film, index, server, backgroundScope)
            val behind = ArrayList<Long>()
            pieces(20, bitrate).forEachIndexed { n, piece ->
                advanceTimeBy(200)
                send.add(piece)
                if (n == 10) backgroundScope.launch { watch.follow() }
                if (n > 20) behind += currentTime - began - watch.timeline.value.lengthMs
            }
            assertTrue(behind.max() <= if (bitrate == 5_000_000) 500 else 800, "$bitrate: $behind")
            val t = watch.timeline.value
            assertTrue(t.small)
            assertEquals(t.lengthMs - 1200, t.liveStart())
            assertEquals(0, t.part(t.liveStart())!!.atMs % 1000, "read from a picture to start from")
            assertEquals(1000, t.part(5_500)!!.lastsMs)
            assertTrue(send.state.value.behindMs < 1000, "${send.state.value}")
            assertEquals(5_000_000, send.state.value.bitrate)
            send.cancel()
        }
    }

    @Test
    fun aPauseIsToldThoughTheLastPieceFillsNoChunk() = runTest {
        val server = Server(this)
        val send = send(server)
        send.begin(header, 0)
        val all = pieces(3, 500_000)
        all.take(8).forEach { advanceTimeBy(200); send.add(it) }
        send.paused(1700)
        advanceTimeBy(100)
        val watch = LiveWatch(film, index, server, backgroundScope)
        backgroundScope.launch { watch.follow() }
        runCurrent()
        assertEquals(1700, watch.timeline.value.pausedAt)
        send.end()
        advanceTimeBy(1000)
        assertTrue(watch.timeline.value.ended)
        assertEquals(1600, watch.timeline.value.lengthMs)
    }

    @Test
    fun aLongFilmIsJoinedAtItsEndNotWhereItsFirstLinesAre() = runTest {
        val server = Server(this)
        var bytes = ByteArray(0)
        repeat(1000) { bytes += LiveIndexCrypto.seal(index.key, index.id, it.toLong(), LiveEntry(LiveEntry.PART, it * 1000L, 900L + it, 1000)) }
        server.putLive(index.id, null, null, 0, bytes, false)
        val watch = LiveWatch(film, index, server, backgroundScope)
        val first = backgroundScope.async { watch.timeline.first { it.lengthMs > 0 } }
        backgroundScope.launch { watch.follow() }
        runCurrent()
        assertEquals(1_000_000, first.await().lengthMs)
    }

    @Test
    fun whoWatchesStaysCloseAndFurtherWhereThePictureWaits() {
        val pace = LivePace()
        var now = 1000L
        assertEquals(1f, pace.speed(now, 1400, 1200, true))
        assertEquals(LivePace.HURRY, pace.speed(now, 1900, 1500, true))
        assertEquals(LivePace.HURRY, pace.speed(now, 1300, 900, true), "until it is there")
        assertEquals(1f, pace.speed(now, 1200, 900, true))
        pace.waited(now)
        assertEquals(1800, pace.backMs)
        assertEquals(1f, pace.speed(now, 1900, 1500, true))
        repeat(9) { pace.waited(now) }
        assertEquals(4200, pace.backMs)
        repeat(400) { now += 1000; pace.speed(now, 1000, 900, true) }
        assertEquals(1200, pace.backMs)
        assertEquals(1f, pace.speed(now, 4000, 3000, false), "an older app's film")
        assertEquals(LivePace.HURRY, pace.speed(now, 5500, 3000, false))
    }
}
