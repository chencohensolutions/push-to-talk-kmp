@file:OptIn(ExperimentalSerializationApi::class)

package com.chencohen.ptt.location

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

// Sharing my location (2026-12-31, hen; docs/screens/location.md). What a place is, and the sums on two of them.

/** Where a phone was: at [at] on the server's clock, exact to [accuracy] metres; [speed] (m/s) and [heading] (degrees from north) when known. */
@Serializable
data class Place(
    val latitude: Double,
    val longitude: Double,
    val accuracy: Float = 0f,
    val at: Long = 0,
    val speed: Float? = null,
    val heading: Float? = null,
    /** Metres over the sea, and how exact that, the speed (m/s) and the heading (degrees) are, when the phone says. */
    val altitude: Float? = null,
    val altitudeAccuracy: Float? = null,
    val speedAccuracy: Float? = null,
    val headingAccuracy: Float? = null,
) {
    /** Moving, not standing with a jittery fix. */
    val moving: Boolean get() = (speed ?: 0f) >= MOVING

    val speedKmh: Int get() = ((speed ?: 0f) * 3.6f).roundToInt()

    /** What an app from before locations shows for it: its numbers, which any map takes. */
    fun fallback(): String = "📍 ${digits(latitude)}, ${digits(longitude)}"

    private fun digits(degrees: Double): String {
        val all = kotlin.math.abs((degrees * 100_000).roundToLong())
        return (if (degrees < 0 && all > 0) "-" else "") + "${all / 100_000}.${(all % 100_000).toString().padStart(5, '0')}"
    }

    companion object {
        /** From here on it is moving (m/s): a slow walk. */
        const val MOVING = 0.6f
    }
}

/** One point of the way a live share went. */
@Serializable
data class TrailPoint(val latitude: Double, val longitude: Double)

/**
 * What a location message holds ([com.chencohen.ptt.messaging.TextMessage.location]): the last [place] of it, and for a
 * live share until when it goes on ([until]; 0: never live), when it began ([since]), when it ended ([endedAt]; 0: it
 * didn't) and [why], and the way so far. Times are the server's clock's.
 */
@Serializable
data class SharedLocation(
    val place: Place,
    val until: Long = 0,
    val since: Long = 0,
    val endedAt: Long = 0,
    val why: StopWhy = StopWhy.NONE,
    val trail: List<TrailPoint> = emptyList(),
    /** Sent from this phone: only it can go on sharing. This phone only. */
    val here: Boolean = false,
    /** Changed since the chat was last told of it. This phone only. */
    val untold: Boolean = false,
    /** Mine: whose phone said they are close, and when first (one line in the chat each). This phone only. */
    val close: Map<String, Long> = emptyMap(),
    /** The meetings begun from this live share, for their lines in the chat (location/meet). This phone only. */
    val meets: List<com.chencohen.ptt.location.meet.MeetNote> = emptyList(),
    /** What ends it; [until] is only the ceiling unless that is [ShareEnd.TIME]. */
    val ends: ShareEnd = ShareEnd.TIME,
    /** Mine until I'm back home: this phone has been away from home since ([LocationRules.LEFT_MS]), so being there ends it now. This phone only. */
    val left: Boolean = false,
) {
    val wasLive: Boolean get() = until > 0

    /** Whether it is live at [now]. */
    fun live(now: Long): Boolean = until > now && endedAt == 0L

    /** As it is once nobody goes on with it: over at [now] when it was live. */
    fun ended(now: Long): SharedLocation = if (live(now)) copy(endedAt = now) else this

    /** When it ended, as known at [now]; 0: it is live, or never was. */
    fun over(now: Long): Long = if (until == 0L || live(now)) 0L else if (endedAt > 0) min(endedAt, until) else until
}

/** Why a live share ended: by its time or Stop ([NONE]), or by itself. */
@Serializable
enum class StopWhy(val code: Int) {
    NONE(0), MET(1), HOME(2);

    companion object {
        fun of(code: Int): StopWhy = entries.firstOrNull { it.code == code } ?: NONE
    }
}

/** What ends a live share, as chosen: its time, that who shares is home, or that everyone who shares is in one place. */
@Serializable
enum class ShareEnd(val code: Int) {
    TIME(0), HOME(1), TOGETHER(2),

    /** Chosen at home: first out, then home again. It travels as [HOME] with [LocationContent.back] beside it, so an app that doesn't know it says "until I'm home". */
    BACK_HOME(1);

    /** Being home is what ends it. */
    val home: Boolean get() = this == HOME || this == BACK_HOME

    companion object {
        /** One a newer app says and this one doesn't know: its ceiling is what holds. */
        fun of(code: Int): ShareEnd = entries.firstOrNull { it.code == code } ?: TIME
    }
}

/** The eight ways of a compass, in words. */
enum class Way {
    NORTH, NORTH_EAST, EAST, SOUTH_EAST, SOUTH, SOUTH_WEST, WEST, NORTH_WEST;

    companion object {
        fun of(degrees: Double): Way = entries[((Geo.turn(degrees) + 22.5) / 45).toInt() % 8]
    }
}

object Geo {
    private const val EARTH_M = 6_371_008.8
    private const val RAD = PI / 180

    /** [degrees] within 0 to 360. */
    fun turn(degrees: Double): Double = ((degrees % 360) + 360) % 360

    /** Metres between [a] and [b]. */
    fun metres(a: Place, b: Place): Double = metres(a.latitude, a.longitude, b.latitude, b.longitude)

    fun metres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = sin((lat2 - lat1) * RAD / 2)
        val dLon = sin((lon2 - lon1) * RAD / 2)
        val h = dLat * dLat + cos(lat1 * RAD) * cos(lat2 * RAD) * dLon * dLon
        return 2 * EARTH_M * asin(min(1.0, sqrt(h)))
    }

    /** Which way [to] is from [from], in degrees from north. */
    fun bearing(from: Place, to: Place): Double {
        val dLon = (to.longitude - from.longitude) * RAD
        val a = from.latitude * RAD
        val b = to.latitude * RAD
        return turn(atan2(sin(dLon) * cos(b), cos(a) * sin(b) - sin(a) * cos(b) * cos(dLon)) / RAD)
    }
}

/** A distance as it is said: metres under a kilometre, else kilometres with one digit under ten. */
data class HowFar(val value: String, val kilometres: Boolean) {
    companion object {
        fun of(metres: Double): HowFar {
            val m = metres.coerceAtLeast(0.0)
            // Under 100 m to the metre, then to ten: a fix isn't better than that.
            val near = if (m < 100) m.roundToInt() else (m / 10).roundToInt() * 10
            if (near < 1000) return HowFar(near.toString(), false)
            val tenths = (m / 100).roundToLong()
            return HowFar(if (tenths < 100) "${tenths / 10}.${tenths % 10}" else (m / 1000).roundToLong().toString(), true)
        }
    }
}

/** Time left as it is said: [hours] and [minutes], a minute begun counted whole ("58 min left" with 57:10 to go). */
data class TimeLeft(val hours: Int, val minutes: Int) {
    companion object {
        fun of(ms: Long): TimeLeft {
            val all = ((ms.coerceAtLeast(0) + 59_999) / 60_000).toInt()
            return TimeLeft(all / 60, all % 60)
        }

        /** How long something that is over took: to the nearest minute, one at least. */
        fun lasted(ms: Long): TimeLeft {
            val all = ((ms + 30_000) / 60_000).toInt().coerceAtLeast(1)
            return TimeLeft(all / 60, all % 60)
        }
    }
}

// What travels inside the ciphertext (messaging/Content.kt): degrees times 10^7, as a shared picture's place.

@Serializable
internal data class SpotContent(
    @ProtoNumber(1) val latE7: Int = 0,
    @ProtoNumber(2) val lonE7: Int = 0,
    /** Metres, rounded up. */
    @ProtoNumber(3) val accuracy: Int = 0,
    @ProtoNumber(4) val at: Long = 0,
    /** Centimetres a second, and degrees from north; -1: not known. */
    @ProtoNumber(5) val speed: Int = -1,
    @ProtoNumber(6) val heading: Int = -1,
    /** Decimetres over the sea, and how exact: decimetres, centimetres a second, degrees; null: not known. */
    @ProtoNumber(7) val altitude: Int? = null,
    @ProtoNumber(8) val altitudeAccuracy: Int? = null,
    @ProtoNumber(9) val speedAccuracy: Int? = null,
    @ProtoNumber(10) val headingAccuracy: Int? = null,
) {
    /** Null when it is no place on earth. */
    fun toPlace(): Place? {
        if (latE7 !in -900_000_000..900_000_000 || lonE7 !in -1_800_000_000..1_800_000_000) return null
        return Place(latE7 / 1e7, lonE7 / 1e7, accuracy.coerceIn(0, 100_000).toFloat(), at, speed.takeIf { it >= 0 }?.let { it / 100f }, heading.takeIf { it in 0..360 }?.toFloat(),
            altitude?.let { it / 10f }, altitudeAccuracy?.let { it / 10f }, speedAccuracy?.let { it / 100f }, headingAccuracy?.toFloat())
    }

    companion object {
        fun of(place: Place) = SpotContent(
            (place.latitude * 1e7).roundToInt(), (place.longitude * 1e7).roundToInt(), kotlin.math.ceil(place.accuracy).toInt(), place.at,
            place.speed?.let { (it * 100).roundToInt().coerceAtLeast(0) } ?: -1,
            // Standing still a phone has no heading worth telling.
            place.heading?.takeIf { place.moving }?.let { Geo.turn(it.toDouble()).roundToInt() % 360 } ?: -1,
            place.altitude?.let { (it * 10).roundToInt() }, place.altitudeAccuracy?.let { (it * 10).roundToInt() },
            place.speedAccuracy?.let { (it * 100).roundToInt() }, place.headingAccuracy?.takeIf { place.moving }?.roundToInt(),
        )
    }
}

/**
 * Where the sender is ([com.chencohen.ptt.messaging.Content.location]), with the message's text (which older apps show):
 * [until]: live until then (0: this one place). And as a message of its own ([com.chencohen.ptt.messaging.Content.place]):
 * location message [id] as it is now, a sharper or newer place, live or longer, or ended ([endedAt], [why]). [ends]: what
 * ends it ([ShareEnd.code]); an app that doesn't know that sees a live share until [until], which is then 24 hours ahead.
 * [back]: with [ShareEnd.HOME], that they were home as they began, so it is [ShareEnd.BACK_HOME].
 */
@Serializable
internal data class LocationContent(
    @ProtoNumber(1) val spot: SpotContent = SpotContent(),
    @ProtoNumber(2) val until: Long = 0,
    @ProtoNumber(3) val since: Long = 0,
    @ProtoNumber(4) val id: String = "",
    @ProtoNumber(5) val endedAt: Long = 0,
    @ProtoNumber(6) val why: Int = 0,
    @ProtoNumber(7) val ends: Int = 0,
    @ProtoNumber(8) val back: Boolean = false,
) {
    val end: ShareEnd get() = ShareEnd.of(ends).let { if (back && it == ShareEnd.HOME) ShareEnd.BACK_HOME else it }

    /** As a message keeps it; null when it names no place. */
    fun toShared(): SharedLocation? = spot.toPlace()?.let { SharedLocation(it, until.coerceAtLeast(0), since.coerceAtLeast(0), endedAt.coerceAtLeast(0), StopWhy.of(why), ends = end) }

    companion object {
        fun of(shared: SharedLocation, id: String = "") = LocationContent(SpotContent.of(shared.place), shared.until, shared.since, id, shared.endedAt, shared.why.code, shared.ends.code, shared.ends == ShareEnd.BACK_HOME)
    }
}

/**
 * How close the sender is to live share [id] of the receiver's ([Near.code]), as the sender's phone worked it out: only
 * that, never where it is. Live only.
 */
@Serializable
internal data class NearContent(@ProtoNumber(1) val id: String = "", @ProtoNumber(2) val near: Int = 0)
