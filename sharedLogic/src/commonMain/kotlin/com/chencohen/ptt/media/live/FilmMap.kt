package com.chencohen.ptt.media.live

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/**
 * The way a film was filmed along, drawn in a box: north up, the whole way inside it, never closer than [LEAST_M] across so
 * that standing still doesn't look like walking. A phone draws it alone: no map server learns where it was.
 */
class FilmMap(private val places: List<LivePlace>, private val width: Float, private val height: Float, private val margin: Float) {
    class Point(val x: Float, val y: Float)

    private val south = places.minOfOrNull { it.latitude } ?: 0.0
    private val north = places.maxOfOrNull { it.latitude } ?: 0.0
    private val west = places.minOfOrNull { it.longitude } ?: 0.0
    private val east = places.maxOfOrNull { it.longitude } ?: 0.0

    // A degree east is shorter the further from the equator.
    private val across = cos((south + north) / 2 * PI / 180)

    /** Points of the screen for each metre. */
    private val scale: Double = run {
        val wide = maxOf((east - west) * across * METRES, LEAST_M)
        val high = maxOf((north - south) * METRES, LEAST_M)
        minOf((width - 2 * margin) / wide, (height - 2 * margin) / high)
    }

    fun at(place: LivePlace): Point = at(place.latitude, place.longitude)

    private fun at(latitude: Double, longitude: Double) = Point(
        (width / 2 + (longitude - (west + east) / 2) * across * METRES * scale).toFloat(),
        (height / 2 - (latitude - (south + north) / 2) * METRES * scale).toFloat(),
    )

    val way: List<Point> = places.map(::at)

    /** Where the film was at [ms], between the places known. */
    fun at(ms: Long): Point? {
        val after = places.indexOfFirst { it.atMs > ms }
        if (after == 0) return way.first()
        if (after < 0) return way.lastOrNull()
        val from = places[after - 1]
        val to = places[after]
        val part = (ms - from.atMs).toDouble() / (to.atMs - from.atMs).coerceAtLeast(1)
        return at(from.latitude + (to.latitude - from.latitude) * part, from.longitude + (to.longitude - from.longitude) * part)
    }

    /** The moment of the film nearest to a touch at [x], [y]; null when it isn't within [reach] of the way. */
    fun moment(x: Float, y: Float, reach: Float): Long? {
        val near = way.indices.minByOrNull { hypot(way[it].x - x, way[it].y - y) } ?: return null
        return places[near].atMs.takeIf { hypot(way[near].x - x, way[near].y - y) <= reach }
    }

    /** How far [metres] is on the box, for its scale. */
    fun length(metres: Double): Float = (metres * scale).toFloat()

    /** A round length for the scale's line, at most a third of the box: 10, 20, 50, 100 metres and so on. */
    val round: Int = generateSequence(1) { it * 10 }.takeWhile { it <= 1_000_000 }.flatMap { listOf(it, it * 2, it * 5) }.lastOrNull { length(it.toDouble()) <= width / 3 } ?: 1

    companion object {
        /** In a degree of latitude. */
        const val METRES = 111_320.0
        const val LEAST_M = 60.0
    }
}
