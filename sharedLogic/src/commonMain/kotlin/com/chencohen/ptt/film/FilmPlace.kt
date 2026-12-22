package com.chencohen.ptt.film

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where a film was at one moment (hen, 2026-12-22: "suggest a way to store the location changing with time"): what the
 * phone's location said, the unknown left null. [atMs]: when, since 1970.
 */
data class FilmPlace(
    val latitude: Double,
    val longitude: Double,
    val atMs: Long = 0,
    /** Metres above GPS's own smooth globe (WGS 84), not the sea. */
    val altitude: Double? = null,
    /** Metres a second, and which way, in degrees from north. */
    val speed: Float? = null,
    val bearing: Float? = null,
    /** To within how many metres. */
    val accuracy: Float? = null,
) {
    /** Metres to [other]. */
    fun metresTo(other: FilmPlace): Double {
        val north = (other.latitude - latitude) * RADIANS
        val east = (other.longitude - longitude) * RADIANS
        val a = sin(north / 2) * sin(north / 2) + cos(latitude * RADIANS) * cos(other.latitude * RADIANS) * sin(east / 2) * sin(east / 2)
        return 2 * EARTH * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** As ISO 6709 has it, which is how an MP4 says its one starting place. */
    fun words(): String {
        fun part(v: Double, whole: Int): String {
            val parts = kotlin.math.round(kotlin.math.abs(v) * 10_000).toLong()
            return (if (v < 0) "-" else "+") + (parts / 10_000).toString().padStart(whole, '0') + "." + (parts % 10_000).toString().padStart(4, '0')
        }
        return part(latitude, 2) + part(longitude, 3) + "/"
    }

    companion object {
        private const val EARTH = 6_371_000.0
        private const val RADIANS = PI / 180
    }
}

/**
 * The places of a film as a track inside it, beside its pictures and its sound: Google's open Camera Motion Metadata,
 * whose kind 6 is a GPS fix, so other programs can read it too. Little-endian, unlike the MP4 around it.
 */
object FilmPlaceTrack {
    /** What Android's own MP4 writer is told the track is. */
    const val MIME = "application/x-camera-motion-metadata"
    private const val KIND = 6
    private const val SIZE = 60

    /** 1970 to 1980, when GPS began to count, and the leap seconds GPS has gone ahead since. */
    private const val GPS_BEGAN = 315_964_800L
    private const val LEAPS = 18L

    /** One sample. Null: the place isn't known, which is also said, as the track must begin with the film. */
    fun sample(place: FilmPlace?): ByteArray {
        val out = ByteArray(SIZE)
        var at = 0
        fun bits(v: Long, bytes: Int) = repeat(bytes) { out[at++] = (v ushr (8 * it)).toByte() }
        fun double(v: Double) = bits(v.toRawBits(), 8)
        fun float(v: Float) = bits(v.toRawBits().toLong(), 4)
        bits(0, 2)
        bits(KIND.toLong(), 2)
        double(place?.let { it.atMs / 1000.0 - GPS_BEGAN + LEAPS } ?: 0.0)
        bits(if (place == null) 0 else if (place.altitude == null) 2 else 3, 4)
        double(place?.latitude ?: 0.0)
        double(place?.longitude ?: 0.0)
        float(place?.altitude?.toFloat() ?: 0f)
        float(place?.accuracy ?: 0f)
        float(0f)
        val speed = place?.speed ?: 0f
        val way = (place?.bearing ?: 0f) * PI / 180
        float((speed * sin(way)).toFloat())
        float((speed * cos(way)).toFloat())
        float(0f)
        float(0f)
        return out
    }

    /** The place in [sample]; null when it isn't one, or wasn't known. */
    fun read(sample: ByteArray): FilmPlace? {
        if (sample.size < SIZE) return null
        fun bits(at: Int, bytes: Int): Long = (0 until bytes).fold(0L) { v, i -> v or ((sample[at + i].toLong() and 0xff) shl (8 * i)) }
        fun double(at: Int) = Double.fromBits(bits(at, 8))
        fun float(at: Int) = Float.fromBits(bits(at, 4).toInt())
        val fix = bits(12, 4).toInt()
        if (bits(2, 2).toInt() != KIND || fix == 0) return null
        val east = float(44)
        val north = float(48)
        val speed = sqrt(east * east + north * north)
        val way = kotlin.math.atan2(east, north) * 180 / PI
        return FilmPlace(
            double(16), double(24), ((double(4) + GPS_BEGAN - LEAPS) * 1000).let { kotlin.math.round(it).toLong() },
            if (fix == 3) float(32).toDouble() else null, speed, if (speed > 0f) ((way + 360) % 360).toFloat() else null, float(36).takeIf { it > 0f },
        )
    }
}

/** Which of the phone's places a film keeps: each second on the move, one in ten seconds standing still. */
class FilmPath {
    private var kept: FilmPlace? = null
    private var keptAtMs = 0L

    /** Whether [place], known at [nowMs] of the film, is worth a point of its own. */
    fun keeps(place: FilmPlace, nowMs: Long): Boolean {
        val last = kept
        val passed = nowMs - keptAtMs
        // GPS wanders by about its accuracy while standing still: that isn't moving.
        val moved = last != null && ((place.speed ?: 0f) > WALKING || last.metresTo(place) > maxOf(place.accuracy ?: 0f, STEP))
        val keep = last == null || passed >= STILL_MS || moved && passed >= MOVING_MS
        if (keep) {
            kept = place
            keptAtMs = nowMs
        }
        return keep
    }

    private companion object {
        /** The places come about once a second, some a little early. */
        const val MOVING_MS = 900L
        const val STILL_MS = 10_000L
        const val WALKING = 0.7f
        const val STEP = 5f
    }
}
