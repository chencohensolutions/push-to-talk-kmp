package com.chencohen.ptt.media.live

import com.chencohen.ptt.film.FilmPlace
import com.chencohen.ptt.film.LiveMp4
import com.chencohen.ptt.media.MediaCrypto
import com.chencohen.ptt.media.MediaFiles
import com.chencohen.ptt.talk.BlobApi
import com.chencohen.ptt.talk.BlobException
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How a live film is going up. [mbits]: what went up lately, in Mbit/s; [behindMs]: how long ago what the server has now was filmed. */
data class LiveSending(
    val mbits: Double = 0.0,
    val behindMs: Long = 0,
    /** It falls behind more and more, or nothing goes up: worth telling who films. */
    val late: Boolean = false,
    /** The quality to film the live in now, in bits a second. */
    val bitrate: Int = LiveSpeed.LEVELS.first(),
    /** The server has a part of it and its index says where: it can be watched. */
    val playable: Boolean = false,
    /** Everything is on the server. */
    val done: Boolean = false,
    /** The server won't take it (no longer allowed, or it is full); filming goes on. */
    val refused: Int? = null,
)

/**
 * A film sent while it is filmed (Film live; hen, 2026-12-21). What [LiveMp4] writes is sealed as shared media is, kept in
 * a file here, and goes up from there about each second, so a lost connection loses nothing: the server only falls behind,
 * and catches up. [scope] runs one thing at a time, and not on the main thread: a phone seals and writes here. Its [index] goes up behind it, each line only once the server has the part it tells of.
 */
internal class LiveSend(
    private val film: Blob,
    private val index: Blob,
    private val blobs: BlobApi,
    private val files: MediaFiles,
    private val peer: String?,
    private val group: String?,
    private val now: () -> Long,
    private val scope: CoroutineScope,
    /** Everything is up; the film's plain size. */
    private val onDone: suspend (size: Long, lastsMs: Long) -> Unit = { _, _ -> },
) {
    /** A file on the server, and the key it is sealed with (of that part alone). */
    class Blob(val id: String, val key: ByteArray)

    private sealed interface Order
    private class Add(val bytes: ByteArray, val part: LiveMp4.Fragment?) : Order
    private class Line(val entry: LiveEntry) : Order
    private class Most(val bitrate: Int) : Order
    private object End : Order

    /** From the camera's threads to the one that seals and writes. */
    private val orders = Channel<Order>(Channel.UNLIMITED)
    private val news = Channel<Unit>(Channel.CONFLATED)

    private val _state = MutableStateFlow(LiveSending())
    val state: StateFlow<LiveSending> = _state.asStateFlow()

    private class Due(val entry: LiveEntry, val afterBytes: Long)

    // All of this is touched only on [scope].
    private var plain = 0L
    private var tail = ByteArray(0)
    private var chunks = 0L
    private var sealed = 0L
    private var filmedMs = 0L
    private var filmedAt = 0L
    private var whole = false
    private var resting = false
    private val due = ArrayDeque<Due>()

    private var sent = 0L

    /** How much of the film the server has, in bytes of its file. */
    @Volatile var there = 0L
        private set
    private var sentMs = 0L
    private val lately = ArrayDeque<Pair<Long, Int>>()
    private var line = 0L
    private val speed = LiveSpeed()

    private val jobs = ArrayList<Job>()

    /** Begins with the film's [header]. */
    fun begin(header: ByteArray, startedMs: Long) {
        filmedAt = startedMs
        orders.trySend(Add(header, null))
        jobs += scope.launch { seal() }
        jobs += scope.launch { send() }
        jobs += scope.launch { while (!_state.value.done && _state.value.refused == null) { tell(); delay(1_000) } }
    }

    fun add(part: LiveMp4.Fragment) {
        orders.trySend(Add(part.bytes, part))
    }

    fun mark(atMs: Long) {
        orders.trySend(Line(LiveEntry(LiveEntry.MARK, atMs)))
    }

    fun paused(atMs: Long) {
        orders.trySend(Line(LiveEntry(LiveEntry.PAUSED, atMs)))
    }

    fun place(place: FilmPlace, atMs: Long) {
        orders.trySend(Line(LiveEntry.place(place, atMs)))
    }

    /** The quality to film the live in is at most [bitrate]. */
    fun most(bitrate: Int) {
        orders.trySend(Most(bitrate))
    }

    /** Filming ended: what is left goes up, then [onDone]. */
    fun end() {
        orders.trySend(End)
    }

    /** Given up: nothing more goes up. */
    fun cancel() {
        jobs.forEach { it.cancel() }
        files.dropGrowing(film.id)
    }

    private suspend fun seal() {
        for (order in orders) {
            when (order) {
                is Add -> {
                    val at = plain
                    plain += order.bytes.size
                    tail += order.bytes
                    // The last chunk says it is the last, so the newest full one waits until there is more.
                    var from = 0
                    while (tail.size - from > MediaCrypto.CHUNK) {
                        write(tail.copyOfRange(from, from + MediaCrypto.CHUNK), last = false)
                        from += MediaCrypto.CHUNK
                    }
                    if (from > 0) tail = tail.copyOfRange(from, tail.size)
                    order.part?.let {
                        filmedMs = it.atMs + it.lastsMs
                        resting = false
                        due += Due(LiveEntry(LiveEntry.PART, it.atMs, at, it.lastsMs, filmedAt = filmedAt + it.atMs), plain - MediaCrypto.CHUNK)
                    }
                }
                is Line -> {
                    if (order.entry.kind == LiveEntry.PAUSED) resting = true
                    due += Due(order.entry, plain - MediaCrypto.CHUNK)
                }
                is Most -> {
                    speed.most = order.bitrate
                    _state.update { it.copy(bitrate = speed.bitrate) }
                }
                End -> {
                    write(tail, last = true)
                    whole = true
                    due += Due(LiveEntry(LiveEntry.END, filmedMs), plain)
                    news.trySend(Unit)
                    return
                }
            }
            news.trySend(Unit)
        }
    }

    private fun write(chunk: ByteArray, last: Boolean) {
        val bytes = MediaCrypto.sealChunk(film.key, film.id, chunks++, last, chunk)
        files.appendGrowing(film.id, bytes)
        sealed += bytes.size
    }

    private var lines = 0L
    private var indexSent = 0L

    /** All of the index, which this phone keeps, to watch its own film by. */
    private var indexAll = ByteArray(0)

    /** Lines sealed and not yet on the server: sealed once only, as their number is the nonce. */
    private var indexWaiting = ByteArray(0)
    private var indexWhole = false
    private var indexDone = false

    private suspend fun send() {
        var tries = 0
        while (true) {
            try {
                val worked = sendFilm() or sendIndex()
                tries = 0
                if (indexDone) break
                if (!worked) withTimeoutOrNull(5_000) { news.receive() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Refused for good: no longer allowed here (403, 404), too big (413) or the server is full (507).
                (e as? BlobException)?.status?.takeIf { it in listOf(403, 404, 413, 507) }?.let { status ->
                    println("TalkFilm: the server refused the live film ($status) at $sent bytes")
                    _state.update { it.copy(refused = status, late = true) }
                    return
                }
                tries++
                delay(minOf(500L * tries, 5_000L))
            }
        }
        files.finishGrowing(film.id, sent = true)
        files.write(index.id, indexAll, sent = true)
        _state.update { it.copy(done = true, behindMs = 0, late = false) }
        println("TalkFilm: the live film is whole on the server: $plain bytes, $filmedMs ms, ${now() - filmedAt - filmedMs} ms after filming")
        onDone(plain, filmedMs)
    }

    private suspend fun sendFilm(): Boolean {
        val upTo = sealed
        val ends = whole
        if (sent >= upTo) return false
        val bytes = files.readGrowing(film.id, sent, minOf(upTo - sent, PIECE).toInt()) ?: throw IllegalStateException("The live film's file is gone")
        val began = now()
        val last = ends && sent + bytes.size == upTo
        val has = blobs.putLive(film.id, peer, group, sent, bytes, last)
        val took = (now() - began).coerceAtLeast(1)
        if (has > sent) {
            lately += now() to (has - sent).toInt()
            // What the line can do is seen in the bigger pieces; a small one is mostly waiting for its answer.
            if (bytes.size >= PIECE / 4) (bytes.size * 8_000L / took).let { line = if (line == 0L) it else (line * 3 + it) / 4 }
        }
        sent = has
        there = has / MediaCrypto.SEALED * MediaCrypto.CHUNK
        return true
    }

    private suspend fun sendIndex(): Boolean {
        val there = if (whole && sent >= sealed) Long.MAX_VALUE else sent / MediaCrypto.SEALED * MediaCrypto.CHUNK
        while (due.isNotEmpty() && due.first().afterBytes <= there) {
            val entry = due.removeFirst().entry
            if (entry.kind == LiveEntry.PART) sentMs = entry.atMs + entry.lastsMs
            if (entry.kind == LiveEntry.END) indexWhole = true
            val sealed = LiveIndexCrypto.seal(index.key, index.id, lines++, entry)
            indexWaiting += sealed
            indexAll += sealed
        }
        if (indexWaiting.isEmpty()) return false
        val has = blobs.putLive(index.id, peer, group, indexSent, indexWaiting, indexWhole)
        val took = has - indexSent
        if (took !in 0..indexWaiting.size) throw BlobException(409, "The index didn't fit what the server has")
        indexWaiting = indexWaiting.copyOfRange(took.toInt(), indexWaiting.size)
        indexSent = has
        if (sentMs > 0 && !_state.value.playable) _state.update { it.copy(playable = true) }
        if (indexWhole && indexWaiting.isEmpty()) indexDone = true
        return true
    }

    private fun tell() {
        val at = now()
        while (lately.isNotEmpty() && at - lately.first().first > LATELY_MS) lately.removeFirst()
        // Paused or ended, time goes on and nothing is behind by it.
        val filmed = if (resting || whole) filmedMs else at - filmedAt
        val behind = (filmed - sentMs).coerceAtLeast(0)
        val before = _state.value
        _state.update {
            it.copy(
                mbits = lately.sumOf { (_, n) -> n.toLong() } * 8 / 1000.0 / LATELY_MS, behindMs = behind,
                late = behind > LiveSpeed.LATE_MS && (behind > before.behindMs || before.late), bitrate = speed.next(at, behind, line),
            )
        }
    }

    private companion object {
        const val PIECE = 512L * 1024
        const val LATELY_MS = 5_000L
    }
}
