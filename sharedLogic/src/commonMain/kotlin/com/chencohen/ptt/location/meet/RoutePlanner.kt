package com.chencohen.ptt.location.meet

import com.chencohen.ptt.location.Geo
import com.chencohen.ptt.location.Place
import com.chencohen.ptt.location.TrailPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

// Meeting each other (2026-12-31, hen; docs/screens/location.md, "Meeting"): what plans the ways there:
// each phone by itself, over the roads it has ([RoadPlanner], [Roads]), or straight without them ([StraightPlanner]).

/** How someone moves. */
enum class MoveBy(val code: Int) {
    WALK(0), DRIVE(1);

    companion object {
        fun of(code: Int): MoveBy = entries.firstOrNull { it.code == code } ?: WALK

        /** Over this (15 km/h, in m/s) nobody walks. */
        const val FAST = 15 / 3.6f
    }
}

/** A way from one place to another: its [line], how long it is and takes; not [roads]: straight through the air. */
data class Route(val line: List<TrailPoint>, val metres: Double, val seconds: Double, val roads: Boolean)

/** What works out ways over the roads. It is given by the platform (AndroidPtt, IosPtt) and minds its own thread. */
interface RoutePlanner {
    /** It knows the roads, now. */
    val roads: Boolean get() = true

    /** A meeting of mine is on, said each second while it is: what it plans by may be fetched. */
    fun needed() = Unit

    /** The fastest way; null: there is none, or it can't be worked out now. */
    suspend fun route(from: TrailPoint, to: TrailPoint, by: MoveBy): Route?

    /** The seconds from each of [from] (the rows) to each of [to], null where there is no way; null: it can't be worked out now. */
    suspend fun times(from: List<TrailPoint>, to: List<TrailPoint>, by: MoveBy): List<List<Double?>>?
}

/** [ask]ed of a planner: one that fails, or takes longer than this, has no answer. */
internal suspend fun <T : Any> planned(ask: suspend () -> T?): T? = try {
    withTimeoutOrNull(PLAN_MS) { ask() }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

private const val PLAN_MS = 20_000L

/** What is asked of a line of points. */
object Lines {
    fun metres(a: TrailPoint, b: TrailPoint): Double = Geo.metres(a.latitude, a.longitude, b.latitude, b.longitude)

    fun metres(line: List<TrailPoint>): Double = line.zipWithNext { a, b -> metres(a, b) }.sum()

    /** Where a place is beside a line: how far [off] it, and how much of the line is [left] from there, in metres. */
    data class Beside(val off: Double, val left: Double)

    /** Null: the line is nothing. */
    fun beside(line: List<TrailPoint>, place: Place): Beside? {
        if (line.isEmpty()) return null
        if (line.size == 1) return metres(line[0], TrailPoint(place.latitude, place.longitude)).let { Beside(it, it) }
        // Flat round the place: right to the centimetre where it matters, near it.
        val high = 111_195.0
        val wide = high * cos(place.latitude * PI / 180)
        var off = Double.MAX_VALUE
        var gone = 0.0
        var at = 0.0
        for (i in 1 until line.size) {
            val ax = (line[i - 1].longitude - place.longitude) * wide
            val ay = (line[i - 1].latitude - place.latitude) * high
            val dx = (line[i].longitude - line[i - 1].longitude) * wide
            val dy = (line[i].latitude - line[i - 1].latitude) * high
            val square = dx * dx + dy * dy
            val part = if (square == 0.0) 0.0 else (-(ax * dx + ay * dy) / square).coerceIn(0.0, 1.0)
            val away = hypot(ax + dx * part, ay + dy * part)
            val length = metres(line[i - 1], line[i])
            if (away < off) {
                off = away
                at = gone + length * part
            }
            gone += length
        }
        return Beside(off, gone - at)
    }

    /** The last [left] metres of [line]. */
    fun rest(line: List<TrailPoint>, left: Double): List<TrailPoint> {
        var more = left
        for (i in line.lastIndex downTo 1) {
            val length = metres(line[i - 1], line[i])
            if (length >= more) {
                if (length == 0.0) continue
                val part = more / length
                return listOf(between(line[i], line[i - 1], part)) + line.subList(i, line.size)
            }
            more -= length
        }
        return line
    }

    /** [count] places on [line], evenly apart, its ends left out. */
    fun along(line: List<TrailPoint>, count: Int): List<TrailPoint> {
        val whole = metres(line)
        if (whole == 0.0) return emptyList()
        return (1..count).map { rest(line, whole * (1 - it.toDouble() / (count + 1))).first() }
    }

    /** [line] with [most] points at most, its ends as they are: points near the one before go, near being as far as that takes. */
    fun thin(line: List<TrailPoint>, most: Int): List<TrailPoint> {
        var out = line
        var near = 2.0
        while (out.size > most) {
            val kept = arrayListOf(line.first())
            for (i in 1 until line.lastIndex) if (metres(kept.last(), line[i]) >= near) kept += line[i]
            kept += line.last()
            out = kept
            near *= 1.5
        }
        return out
    }

    private fun between(a: TrailPoint, b: TrailPoint, part: Double) =
        TrailPoint(a.latitude + (b.latitude - a.latitude) * part, a.longitude + (b.longitude - a.longitude) * part)
}

/** Whether I left my route: [FAR_M] beside it for [FOR_MS], so one bad fix plans nothing. A new route starts it anew. */
class OffRoute {
    private var since = 0L

    fun at(line: List<TrailPoint>, place: Place): Boolean {
        val off = Lines.beside(line, place)?.off ?: return false
        if (off <= FAR_M) {
            since = 0
            return false
        }
        if (since == 0L || place.at < since) since = place.at
        return place.at - since >= FOR_MS
    }

    fun begin() {
        since = 0
    }

    companion object {
        const val FAR_M = 40.0
        const val FOR_MS = 10_000L
    }
}

/** How I move, guessed until I say: [MoveBy.DRIVE] once I was faster than anyone walks for [FOR_MS]. */
class MoveGuess {
    private var since = 0L

    fun at(place: Place): MoveBy? {
        if ((place.speed ?: 0f) <= MoveBy.FAST) {
            since = 0
            return null
        }
        if (since == 0L || place.at < since) since = place.at
        return if (place.at - since >= FOR_MS) MoveBy.DRIVE else null
    }

    companion object {
        const val FOR_MS = 20_000L
    }
}
