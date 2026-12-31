@file:OptIn(ExperimentalSerializationApi::class)

package com.chencohen.ptt.location

import com.chencohen.ptt.location.meet.KeptMeet
import com.chencohen.ptt.location.meet.KeptMeets
import com.chencohen.ptt.store.SecureStore
import com.chencohen.ptt.store.Spaces
import com.chencohen.ptt.util.SyncLock
import com.chencohen.ptt.util.locked
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoIntegerType
import kotlinx.serialization.protobuf.ProtoNumber
import kotlinx.serialization.protobuf.ProtoPacked
import kotlinx.serialization.protobuf.ProtoType
import kotlin.math.roundToInt

/**
 * Every place of the live shares, each member's (2026-12-31, hen: "save path with time, save all location information"),
 * by their message's id, for as long as the message is (docs/screens/location.md, "Saved paths"). Unthinned, beside the
 * short trail a message keeps for its bubble. In the encrypted store, in pieces of [IN_PIECE] places, so a new place
 * writes one small piece again and not the whole path. My own come each second and are written together every
 * [SAVE_EVERY_MS], about 4 KB at a time: an app that is killed loses those seconds at most.
 */
internal class PathBook(private val store: SecureStore) {
    /** The newest piece of a path being written: its number, its places, and when it was last written; [waits]: there are newer ones since. */
    private class Tail(var number: Int, val places: ArrayList<Place>, var savedAt: Long = 0, var waits: Boolean = false)

    private val lock = SyncLock()
    private val tails = HashMap<String, Tail>()

    /** The whole path of [id], oldest first. */
    fun path(id: String): List<Place> = lock.locked { read(id) }

    /**
     * Another place of [id]'s path; the usual one is the newest. Written at once, or with [now] (mine, each second) only
     * when the last writing is [SAVE_EVERY_MS] old: [save] writes what is left when no more come.
     */
    fun add(id: String, place: Place, now: Long? = null) = lock.locked {
        val tail = tail(id)
        val last = tail.places.lastOrNull()
        when {
            last == null || place.at > last.at -> {
                if (tail.places.size >= IN_PIECE) {
                    if (tail.waits) write(id, tail)
                    tail.number++
                    tail.places.clear()
                }
                tail.places += place
                tail.waits = true
                if (now == null || due(tail, now)) {
                    write(id, tail)
                    tail.savedAt = now ?: 0
                }
            }
            place.at == last.at -> Unit
            else -> mergeIn(id, listOf(place), over = false)
        }
    }

    /** Writes the places of [id] that wait for it: once they are due at [now], or (null) whatever there is. */
    fun save(id: String, now: Long? = null) = lock.locked {
        val tail = tails[id]?.takeIf { it.waits } ?: return@locked
        if (now != null && !due(tail, now)) return@locked
        write(id, tail)
        tail.savedAt = now ?: 0
    }

    private fun due(tail: Tail, now: Long) = tail.savedAt == 0L || now - tail.savedAt !in 0 until SAVE_EVERY_MS

    /** What [id]'s own phone sent of its path: put in by time, and taken over what this phone had of the same moment. */
    fun merge(id: String, places: List<Place>) = lock.locked { if (places.isNotEmpty()) mergeIn(id, places, over = true) }

    /** What is kept of the meetings share [id] was in. */
    fun meets(id: String): List<KeptMeet> = lock.locked {
        store.get(Spaces.LOCATION_PATHS, "$id/$MEETS")?.let { runCatching { ProtoBuf.decodeFromByteArray(KeptMeets.serializer(), it).meets }.getOrNull() }.orEmpty()
    }

    fun addMeet(id: String, meet: KeptMeet) = addMeets(id, listOf(meet))

    fun addMeets(id: String, more: List<KeptMeet>) = lock.locked {
        if (more.isNotEmpty()) store.put(Spaces.LOCATION_PATHS, "$id/$MEETS", ProtoBuf.encodeToByteArray(KeptMeets.serializer(), KeptMeets(KeptMeet.merge(meets(id), more))))
    }

    /** Until when this phone has the path of [id] whole, as its own phone keeps it; 0: not asked yet. */
    fun wholeTo(id: String): Long = lock.locked { store.get(Spaces.LOCATION_PATHS, "$id/$WHOLE")?.decodeToString()?.toLongOrNull() ?: 0L }

    /**
     * All of [id]'s path after [from] until [to] is here. The pieces come the newest first, so what is whole moves on
     * once those before it are here; they are remembered till then, over a restart too.
     */
    fun came(id: String, from: Long, to: Long) = lock.locked {
        val had = store.get(Spaces.LOCATION_PATHS, "$id/$CAME")?.decodeToString().orEmpty()
        val waiting = had.split(',').mapNotNull { span -> span.split('-').mapNotNull { it.toLongOrNull() }.takeIf { it.size == 2 }?.let { it[0] to it[1] } } + (from to to)
        val was = wholeTo(id)
        var whole = was
        for ((a, b) in waiting.sortedBy { it.first }) if (a <= whole) whole = maxOf(whole, b)
        if (whole > was) setWholeTo(id, whole)
        val left = waiting.filter { it.first > whole }.distinct().joinToString(",") { "${it.first}-${it.second}" }
        if (left == had) return@locked
        if (left.isEmpty()) store.remove(Spaces.LOCATION_PATHS, "$id/$CAME") else store.put(Spaces.LOCATION_PATHS, "$id/$CAME", left.encodeToByteArray())
    }

    fun setWholeTo(id: String, at: Long) = lock.locked { store.put(Spaces.LOCATION_PATHS, "$id/$WHOLE", at.toString().encodeToByteArray()) }

    /** Until when everyone in the chat was sent the path of my share [id]; 0: nothing went to all of them. */
    fun givenTo(id: String): Long = lock.locked { store.get(Spaces.LOCATION_PATHS, "$id/$GIVEN")?.decodeToString()?.toLongOrNull() ?: 0L }

    fun setGivenTo(id: String, at: Long) = lock.locked { store.put(Spaces.LOCATION_PATHS, "$id/$GIVEN", at.toString().encodeToByteArray()) }

    /** My shares that are over and whose path the chat wasn't sent whole yet, also after a restart. */
    fun owed(): Set<String> = lock.locked { store.keys(Spaces.LOCATION_PATHS).filter { it.endsWith("/$OWED") }.mapTo(LinkedHashSet()) { it.substringBefore('/') } }

    fun setOwed(id: String, on: Boolean) = lock.locked {
        if (on) store.put(Spaces.LOCATION_PATHS, "$id/$OWED", byteArrayOf(1)) else store.remove(Spaces.LOCATION_PATHS, "$id/$OWED")
    }

    /** The message is gone: its path too. */
    fun remove(id: String) = lock.locked {
        tails.remove(id)
        store.keys(Spaces.LOCATION_PATHS).filter { it.startsWith("$id/") }.forEach { store.remove(Spaces.LOCATION_PATHS, it) }
    }

    /** The messages that have a path here. */
    fun ids(): Set<String> = lock.locked { store.keys(Spaces.LOCATION_PATHS).mapTo(HashSet()) { it.substringBefore('/') } }

    private fun pieces(id: String): List<String> = store.keys(Spaces.LOCATION_PATHS).filter { it.startsWith("$id/$PIECE") }

    private fun read(id: String): List<Place> = numbers(id).flatMap { places(id, it) }

    /** The pieces there are, the one that waits to be written too; they have no gaps. */
    private fun numbers(id: String): List<Int> {
        val kept = pieces(id).mapNotNull { it.substringAfterLast(PIECE).toIntOrNull() }
        val tail = tails[id]?.takeIf { it.places.isNotEmpty() } ?: return kept
        return if (kept.lastOrNull().let { it == null || it < tail.number }) kept + tail.number else kept
    }

    private fun places(id: String, number: Int): List<Place> =
        tails[id]?.takeIf { it.number == number }?.places?.toList() ?: store.get(Spaces.LOCATION_PATHS, key(id, number))?.let(::decode).orEmpty()

    private fun key(id: String, number: Int) = "$id/$PIECE${number.toString().padStart(6, '0')}"

    private fun tail(id: String): Tail = tails.getOrPut(id) {
        val key = pieces(id).lastOrNull()
        Tail(key?.substringAfterLast(PIECE)?.toIntOrNull() ?: 0, ArrayList(key?.let { store.get(Spaces.LOCATION_PATHS, it) }?.let(::decode).orEmpty()))
    }

    private fun mergeIn(id: String, places: List<Place>, over: Boolean) {
        // From the piece the first of them falls in: the ones before stay as they are, however long the path is.
        val first = places.minOf { it.at }
        val numbers = numbers(id)
        var from = numbers.size
        var had = emptyList<Place>()
        while (from > 0 && (had.isEmpty() || had.first().at > first)) had = places(id, numbers[--from]) + had
        val start = numbers.getOrElse(from) { 0 }
        val byTime = HashMap<Long, Place>(had.size + places.size)
        for (p in if (over) had + places else places + had) byTime[p.at] = p
        val all = byTime.values.sortedBy { it.at }
        val chunks = all.chunked(IN_PIECE)
        chunks.forEachIndexed { i, piece -> write(id, start + i, piece) }
        // (There are never fewer places than before, so no old piece is left over.)
        tails[id] = Tail(start + chunks.lastIndex, ArrayList(chunks.last()))
    }

    private fun write(id: String, tail: Tail) {
        write(id, tail.number, tail.places)
        tail.waits = false
    }

    private fun write(id: String, number: Int, places: List<Place>) =
        store.put(Spaces.LOCATION_PATHS, key(id, number), ProtoBuf.encodeToByteArray(PlacesContent.serializer(), PlacesContent.of(places)))

    private fun decode(bytes: ByteArray): List<Place> = runCatching { ProtoBuf.decodeFromByteArray(PlacesContent.serializer(), bytes).toPlaces() }.getOrDefault(emptyList())

    companion object {
        const val IN_PIECE = 200
        const val SAVE_EVERY_MS = 5_000L
        private const val PIECE = "p"
        private const val WHOLE = "whole"
        private const val CAME = "came"
        private const val MEETS = "meets"
        private const val GIVEN = "given"
        private const val OWED = "owed"
    }
}

/**
 * Places one after the other, small enough to keep and send by the thousand: a column for each thing a fix has, the time
 * and the place as steps from the one before, the rest one more than its value with 0 for "not known". A column nobody
 * knows anything of is left out.
 */
@Serializable
internal data class PlacesContent(
    @ProtoNumber(1) @ProtoPacked @ProtoType(ProtoIntegerType.SIGNED) val at: List<Long> = emptyList(),
    /** Degrees times 10^7. */
    @ProtoNumber(2) @ProtoPacked @ProtoType(ProtoIntegerType.SIGNED) val lat: List<Int> = emptyList(),
    @ProtoNumber(3) @ProtoPacked @ProtoType(ProtoIntegerType.SIGNED) val lon: List<Int> = emptyList(),
    /** Decimetres. */
    @ProtoNumber(4) @ProtoPacked val accuracy: List<Int> = emptyList(),
    /** Centimetres a second. */
    @ProtoNumber(5) @ProtoPacked val speed: List<Int> = emptyList(),
    /** Tenths of a degree from north. */
    @ProtoNumber(6) @ProtoPacked val heading: List<Int> = emptyList(),
    /** Decimetres over 20 km under the sea. */
    @ProtoNumber(7) @ProtoPacked val altitude: List<Int> = emptyList(),
    @ProtoNumber(8) @ProtoPacked val altitudeAccuracy: List<Int> = emptyList(),
    @ProtoNumber(9) @ProtoPacked val speedAccuracy: List<Int> = emptyList(),
    @ProtoNumber(10) @ProtoPacked val headingAccuracy: List<Int> = emptyList(),
) {
    /** The places, oldest first; none when the columns don't fit each other. */
    fun toPlaces(): List<Place> {
        val n = at.size
        if (n > MOST || lat.size != n || lon.size != n) return emptyList()
        if (listOf(accuracy, speed, heading, altitude, altitudeAccuracy, speedAccuracy, headingAccuracy).any { it.isNotEmpty() && it.size != n }) return emptyList()
        var t = 0L
        var la = 0
        var lo = 0
        return (0 until n).mapNotNull { i ->
            t += at[i]
            la += lat[i]
            lo += lon[i]
            if (la !in -900_000_000..900_000_000 || lo !in -1_800_000_000..1_800_000_000) return@mapNotNull null
            Place(
                la / 1e7, lo / 1e7, known(accuracy, i, 10f) ?: 0f, t, known(speed, i, 100f), known(heading, i, 10f),
                known(altitude, i, 10f)?.let { it - DEEPEST_M }, known(altitudeAccuracy, i, 10f), known(speedAccuracy, i, 100f), known(headingAccuracy, i, 10f),
            )
        }
    }

    private fun known(column: List<Int>, i: Int, parts: Float): Float? = column.getOrNull(i)?.takeIf { it > 0 }?.let { (it - 1) / parts }

    companion object {
        const val MOST = 5_000
        private const val DEEPEST_M = 20_000f

        fun of(places: List<Place>): PlacesContent {
            val la = places.map { (it.latitude * 1e7).roundToInt() }
            val lo = places.map { (it.longitude * 1e7).roundToInt() }
            return PlacesContent(
                places.mapIndexed { i, p -> if (i == 0) p.at else p.at - places[i - 1].at },
                la.mapIndexed { i, v -> if (i == 0) v else v - la[i - 1] },
                lo.mapIndexed { i, v -> if (i == 0) v else v - lo[i - 1] },
                column(places, 10f) { p -> p.accuracy.takeIf { it > 0 } },
                column(places, 100f) { it.speed },
                column(places, 10f) { p -> p.heading?.let { Geo.turn(it.toDouble()).toFloat() } },
                column(places, 10f) { p -> p.altitude?.let { it + DEEPEST_M } },
                column(places, 10f) { it.altitudeAccuracy },
                column(places, 100f) { it.speedAccuracy },
                column(places, 10f) { it.headingAccuracy },
            )
        }

        private fun column(places: List<Place>, parts: Float, of: (Place) -> Float?): List<Int> =
            places.map { p -> of(p)?.takeIf { it >= 0 && it < 10_000_000f }?.let { (it * parts).roundToInt() + 1 } ?: 0 }.let { if (it.all { v -> v == 0 }) emptyList() else it }
    }
}

/** Asks the phone that shared live message [id] for its path after [after] (0: all of it). */
@Serializable
internal data class PathAskContent(@ProtoNumber(1) val id: String = "", @ProtoNumber(2) val after: Long = 0)

/** Some of the path of the sender's live share [id]: all its [places] after [after] until [upTo]. */
@Serializable
internal data class PathContent(
    @ProtoNumber(1) val id: String = "",
    @ProtoNumber(2) val after: Long = 0,
    @ProtoNumber(3) val upTo: Long = 0,
    @ProtoNumber(4) val places: PlacesContent = PlacesContent(),
    /** The meetings it was in, with the first piece. */
    @ProtoNumber(5) val meets: List<KeptMeet> = emptyList(),
)
