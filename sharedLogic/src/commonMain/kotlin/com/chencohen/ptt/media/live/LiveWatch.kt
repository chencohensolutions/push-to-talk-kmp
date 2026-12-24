package com.chencohen.ptt.media.live

import com.chencohen.ptt.media.MediaCrypto
import com.chencohen.ptt.media.OriginalStream
import com.chencohen.ptt.talk.BlobApi
import com.chencohen.ptt.talk.BlobException
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** How much of a film was downloaded here: a piece read twice counts once. Added to on one thread, read from any. */
internal class LiveGot {
    private val chunks = HashSet<Long>()
    @Volatile var bytes = 0L
        private set

    fun add(chunk: Long, size: Int) {
        if (chunks.add(chunk)) bytes += size
    }
}

/**
 * A live film being watched: its [timeline], which grows while it is filmed, and its bytes from anywhere ([open]). Both are
 * read only while someone watches: [follow] runs as long as its caller does.
 */
internal class LiveWatch(
    private val film: LiveSend.Blob,
    private val index: LiveSend.Blob,
    private val blobs: BlobApi,
    private val scope: CoroutineScope,
    /** The whole index, when this phone has it. */
    kept: ByteArray? = null,
    /** Its message says it was cut off: nothing more comes, also where nobody told the server so. */
    private val cut: Boolean = false,
    private val got: LiveGot = LiveGot(),
) {
    private val _timeline = MutableStateFlow(LiveTimeline())
    val timeline: StateFlow<LiveTimeline> = _timeline.asStateFlow()

    private val reader = LiveIndexCrypto.Reader(index.key, index.id)

    init {
        if (kept != null) runCatching { reader.feed(kept) }.onSuccess { _timeline.value = _timeline.value.with(it) }
    }

    /**
     * Reads the index as it grows, until the film ends; again after a lost connection. Throws when it is gone (404). What the
     * server has already is told in one: a long film's first lines alone would have its live moment minutes ago.
     */
    suspend fun follow() {
        var tries = 0
        var there = -1L
        val early = ArrayList<LiveEntry>()
        while (!_timeline.value.over) {
            try {
                val before = reader.read
                if (there < 0) there = blobs.state(index.id)?.size ?: 0
                blobs.readFrom(index.id, reader.read, follow = !cut) {
                    early += reader.feed(it)
                    if (reader.seen >= there) {
                        _timeline.value = _timeline.value.with(early)
                        early.clear()
                    }
                }
                if (_timeline.value.ended) return
                // The answer ended with nothing new for a minute, or because the server ended the file for a phone that never did.
                if (blobs.state(index.id)?.let { (it.complete || cut) && it.size <= reader.read } == true) _timeline.value = _timeline.value.cutOff()
                tries = if (reader.read > before) 0 else tries + 1
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if ((e as? BlobException)?.status == 404 || e is IllegalArgumentException) throw e
                tries++
            }
            reader.restart()
            delay(minOf(500L * tries, 5_000L))
        }
    }

    /** The film's file from byte [position] on, opened piece by piece and followed as it grows; it ends when the film does. */
    fun open(position: Long): OriginalStream {
        val pieces = Channel<ByteArray>(AHEAD)
        val job = scope.launch {
            var chunk = position / MediaCrypto.CHUNK
            var skip = (position % MediaCrypto.CHUNK).toInt()
            var tries = 0

            // Hands on what is inside [sealed]; true when it was the file's last chunk.
            suspend fun give(sealed: ByteArray): Boolean {
                val more = if (sealed.size == MediaCrypto.SEALED) MediaCrypto.openChunk(film.key, film.id, chunk, false, sealed) else null
                val plain = more ?: MediaCrypto.openChunk(film.key, film.id, chunk, true, sealed) ?: throw BlobException(0, "A piece of the film didn't open")
                got.add(chunk, plain.size)
                chunk++
                val out = if (skip > 0) plain.copyOfRange(minOf(skip, plain.size), plain.size) else plain
                skip = 0
                if (out.isNotEmpty()) pieces.send(out)
                return more == null
            }
            try {
                while (true) {
                    val pending = ByteArray(MediaCrypto.SEALED)
                    var filled = 0
                    val before = chunk
                    var over = false
                    try {
                        blobs.readFrom(film.id, chunk * MediaCrypto.SEALED, follow = !cut) { bytes ->
                            var at = 0
                            while (at < bytes.size && !over) {
                                val n = minOf(pending.size - filled, bytes.size - at)
                                bytes.copyInto(pending, filled, at, at + n)
                                filled += n
                                at += n
                                if (filled == pending.size) {
                                    filled = 0
                                    over = give(pending)
                                }
                            }
                        }
                        val state = if (over) null else blobs.state(film.id)
                        if (state != null && (state.complete || cut) && state.size <= chunk * MediaCrypto.SEALED + filled) {
                            // What is left is the last, shorter chunk; one cut in the middle by a phone that went can't be opened.
                            if (filled > MediaCrypto.TAG) runCatching { give(pending.copyOf(filled)) }.onFailure { if (it is CancellationException) throw it }
                            over = true
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // 416: joined past what the server has yet.
                        if (e is BlobException && e.status in listOf(0, 403, 404)) throw e
                    }
                    if (over) break
                    tries = if (chunk > before) 0 else tries + 1
                    delay(minOf(500L * tries, 3_000L))
                }
                pieces.close()
            } catch (e: CancellationException) {
                pieces.close()
                throw e
            } catch (e: Exception) {
                pieces.close(e)
            }
        }
        return OriginalStream(-1, pieces, job)
    }

    private companion object {
        /** Pieces read ahead of the player: under a megabyte, so a film nobody plays any more stops at once. */
        const val AHEAD = 12
    }
}
