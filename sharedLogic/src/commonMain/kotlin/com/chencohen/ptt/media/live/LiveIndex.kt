package com.chencohen.ptt.media.live

import com.chencohen.ptt.film.FilmPlace
import com.chencohen.ptt.media.MediaCrypto
import com.chencohen.ptt.talk.Aes256Gcm
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber

/**
 * One line of a live film's index, the small file that grows beside the film: where each second of it begins, so a viewer
 * can join now or anywhere before, and what happened when. [atMs]: of the film.
 */
@Serializable
internal data class LiveEntry(
    @ProtoNumber(1) val kind: Int = 0,
    @ProtoNumber(2) val atMs: Long = 0,
    /** [PART]: where in the film's file it begins, and how long it lasts. */
    @ProtoNumber(3) val offset: Long = 0,
    @ProtoNumber(4) val lastsMs: Long = 0,
    /** [PLACE]: degrees times 10^7, and to within how many metres. */
    @ProtoNumber(5) val latE7: Int = 0,
    @ProtoNumber(6) val lonE7: Int = 0,
    @ProtoNumber(7) val within: Int = 0,
    /** When it was filmed, on the filming phone's clock. */
    @ProtoNumber(8) val filmedAt: Long = 0,
) {
    companion object {
        const val PART = 1
        /** A moment worth jumping to. */
        const val MARK = 2
        const val PAUSED = 3
        const val PLACE = 4
        /** The film is whole; the last line. Without it the phone was cut off. */
        const val END = 5

        /** The film reaches [atMs] now: more of the last [PART] is there. An older app passes over it. */
        const val MORE = 6

        fun place(place: FilmPlace, atMs: Long) = LiveEntry(PLACE, atMs, latE7 = (place.latitude * 1e7).roundToInt(), lonE7 = (place.longitude * 1e7).roundToInt(), within = place.accuracy?.roundToLong()?.toInt() ?: 0)
    }
}

/**
 * The index as the server keeps it: each line sealed by itself (AES-256-GCM, its number as the nonce, bound to its file and
 * number so none can be moved), after its length in four bytes.
 */
internal object LiveIndexCrypto {
    /** A line is a few dozen bytes; more isn't one. */
    private const val MOST = 1024

    private fun aad(blob: String, number: Long) = "talk live index v1|$blob|$number".encodeToByteArray()

    fun seal(partKey: ByteArray, blob: String, number: Long, entry: LiveEntry): ByteArray {
        val sealed = Aes256Gcm.seal(partKey, MediaCrypto.nonce(number), aad(blob, number), ProtoBuf.encodeToByteArray(LiveEntry.serializer(), entry))
        return ByteArray(4) { (sealed.size ushr (24 - 8 * it)).toByte() } + sealed
    }

    /** Reads the lines as their bytes arrive. */
    class Reader(private val partKey: ByteArray, private val blob: String) {
        private var number = 0L
        private var waiting = ByteArray(0)

        /** How far into the file whole lines were read. */
        var read = 0L
            private set

        /** [read], and what came of the next line. */
        val seen: Long get() = read + waiting.size

        /** Throws when a line isn't this file's next one. */
        fun feed(bytes: ByteArray): List<LiveEntry> {
            waiting += bytes
            val out = ArrayList<LiveEntry>()
            var at = 0
            while (waiting.size - at >= 4) {
                val size = (0 until 4).fold(0) { v, i -> (v shl 8) or (waiting[at + i].toInt() and 0xff) }
                require(size in MediaCrypto.TAG..MOST) { "Not a live film's index" }
                if (waiting.size - at - 4 < size) break
                val plain = requireNotNull(Aes256Gcm.open(partKey, MediaCrypto.nonce(number), aad(blob, number), waiting.copyOfRange(at + 4, at + 4 + size))) { "A line of the index didn't open" }
                out += ProtoBuf.decodeFromByteArray(LiveEntry.serializer(), plain)
                number++
                at += 4 + size
            }
            waiting = waiting.copyOfRange(at, waiting.size)
            read += at
            return out
        }

        /** The connection broke in the middle of a line: it is read again from [read]. */
        fun restart() {
            waiting = ByteArray(0)
        }
    }
}

/** What a viewer knows of a live film so far, from its index. */
class LiveTimeline internal constructor(
    /** Where each part begins, in milliseconds of the film and in bytes of its file. */
    private val parts: List<Part> = emptyList(),
    /** Moments marked by who films. */
    val marks: List<Long> = emptyList(),
    val places: List<LivePlace> = emptyList(),
    /** The live is paused since this moment of the film; null: it isn't. */
    val pausedAt: Long? = null,
    /** The film is whole; or [cut] off: its phone went and never ended it. */
    val ended: Boolean = false,
    val cut: Boolean = false,
    /** It comes in small pieces, not a second at a time as from an older app: who watches can be nearer to now. */
    val small: Boolean = false,
) {
    class Part internal constructor(val atMs: Long, val lastsMs: Long, val offset: Long)

    /** How much of the film there is: the live moment while it is filmed. */
    val lengthMs: Long get() = parts.lastOrNull()?.let { if (cutAt != null) it.atMs else it.atMs + it.lastsMs } ?: 0

    /** Where a film that was [cut] off stops being whole, in bytes of its file: the end of its last second may be missing. */
    val cutAt: Long? get() = if (cut && parts.size > 1) parts.last().offset else null

    val over: Boolean get() = ended || cut

    /** The part that shows [ms]; null before there is any. */
    fun part(ms: Long): Part? {
        var low = 0
        var high = parts.size - 1
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (parts[middle].atMs <= ms) low = middle else high = middle - 1
        }
        return parts.getOrNull(low)
    }

    /**
     * Where to start to be live: a little before the end, so more arrives before this was played. In a film that comes a
     * second at a time, at a part's beginning.
     */
    fun liveStart(): Long = if (small) maxOf(0, lengthMs - LivePace.BACK_MS) else part(maxOf(0, lengthMs - LIVE_BACK_MS))?.atMs ?: 0

    /** Whether someone playing [ms] is watching live. */
    fun live(ms: Long): Boolean = !over && lengthMs - ms <= LIVE_WITHIN_MS

    /** Where the film was at [ms]. */
    fun place(ms: Long): LivePlace? = places.lastOrNull { it.atMs <= ms } ?: places.firstOrNull()

    internal fun with(entries: List<LiveEntry>): LiveTimeline {
        if (entries.isEmpty()) return this
        val parts = ArrayList(parts)
        val marks = ArrayList(marks)
        val places = ArrayList(places)
        var paused = pausedAt
        var ended = ended
        var small = small
        for (e in entries) when (e.kind) {
            LiveEntry.PART -> {
                val last = parts.lastOrNull()
                if (last == null || e.atMs > last.atMs && e.offset > last.offset) parts += Part(e.atMs, e.lastsMs, e.offset)
                paused = null
            }
            LiveEntry.MORE -> {
                parts.lastOrNull()?.takeIf { e.atMs > it.atMs + it.lastsMs }?.let { parts[parts.lastIndex] = Part(it.atMs, e.atMs - it.atMs, it.offset) }
                paused = null
                small = true
            }
            LiveEntry.MARK -> marks += e.atMs
            LiveEntry.PAUSED -> paused = e.atMs
            LiveEntry.PLACE -> places += LivePlace(e.atMs, e.latE7 / 1e7, e.lonE7 / 1e7, e.within)
            LiveEntry.END -> ended = true
        }
        return LiveTimeline(parts, marks, places, paused, ended, cut && !ended, small)
    }

    internal fun cutOff() = LiveTimeline(parts, marks, places, pausedAt, ended, cut = !ended, small)

    companion object {
        const val LIVE_BACK_MS = 2_000L

        /** A player that waited for a part or two is still live. */
        const val LIVE_WITHIN_MS = 8_000L
    }
}

class LivePlace(val atMs: Long, val latitude: Double, val longitude: Double, val within: Int)
