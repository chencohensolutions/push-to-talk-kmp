package com.chencohen.ptt.location

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow

/** What a map looks at when a hand moved it: the ground in its middle, and points of the screen for each metre. */
data class MapSight(val latitude: Double, val longitude: Double, val scale: Double) {
    companion object {
        /** On the way from [a] to [b], [t] from 0 to 1: the scale by equal parts, as a pinch goes. */
        fun between(a: MapSight, b: MapSight, t: Float): MapSight {
            if (t >= 1f) return b
            val scale = a.scale * (b.scale / a.scale).pow(t.toDouble())
            // The middle goes as much of its way as the scale did, so what both show stays put; with one scale, evenly.
            val part = if (abs(b.scale / a.scale - 1) < 0.001) t.toDouble() else (1 / a.scale - 1 / scale) / (1 / a.scale - 1 / b.scale)
            return MapSight(a.latitude + (b.latitude - a.latitude) * part, a.longitude + (b.longitude - a.longitude) * part, scale)
        }
    }
}

/**
 * Places drawn in a box, as Film live's way is ([com.chencohen.ptt.media.live.FilmMap]): north up, everyone inside it with
 * room around them, never closer than [least] metres across. The phone draws it alone: no map server learns of them.
 * [top] and [bottom]: what covers the box there (a title, a card), where nobody should be. [side]: the room at the left
 * and the right, when it isn't [margin]. [looks]: a hand moved it (2026-12-31, hen), so it shows that, not everyone.
 */
class PlacesMap(
    private val places: List<Place>,
    private val width: Float,
    private val height: Float,
    private val margin: Float,
    private val top: Float,
    private val bottom: Float,
    private val least: Double,
    private val side: Float = margin,
    looks: MapSight? = null,
) {
    data class Point(val x: Float, val y: Float)

    private val south = places.minOfOrNull { it.latitude } ?: 0.0
    private val north = places.maxOfOrNull { it.latitude } ?: 0.0
    private val west = places.minOfOrNull { it.longitude } ?: 0.0
    private val east = places.maxOfOrNull { it.longitude } ?: 0.0
    private val middleLat = looks?.latitude ?: ((south + north) / 2)
    private val middleLon = looks?.longitude ?: ((west + east) / 2)

    // A degree east is shorter the further from the equator.
    private val across = cos(middleLat * PI / 180).coerceAtLeast(0.01)

    /** Points of the screen for each metre. */
    private val scale: Double = looks?.scale ?: run {
        val wide = maxOf((east - west) * across * METRES, least)
        val high = maxOf((north - south) * METRES, least)
        minOf((width - 2 * side).coerceAtLeast(1f) / wide, (height - top - bottom - 2 * margin).coerceAtLeast(1f) / high)
    }

    private val centreY = top + (height - top - bottom) / 2

    fun at(latitude: Double, longitude: Double): Point = Point(
        (width / 2 + (longitude - middleLon) * across * METRES * scale).toFloat(),
        (centreY - (latitude - middleLat) * METRES * scale).toFloat(),
    )

    fun at(place: Place): Point = at(place.latitude, place.longitude)

    /** What it shows now, to move on from. */
    val sight: MapSight = MapSight(middleLat, middleLon, scale)

    /** The same box, showing [sight]. */
    fun looking(sight: MapSight): PlacesMap = PlacesMap(places, width, height, margin, top, bottom, least, side, sight)

    /** A hand on it: what is under ([x], [y]) goes by ([panX], [panY]), and all around it grows [zoom] times. */
    fun held(x: Float, y: Float, panX: Float, panY: Float, zoom: Float): MapSight {
        val lat = middleLat - (y - centreY) / (METRES * scale)
        val lon = middleLon + (x - width / 2) / (METRES * scale * across)
        val next = (scale * zoom).coerceIn(width / FURTHEST_M, maxOf(width / CLOSEST_M, scale))
        val newLat = (lat + (y + panY - centreY) / (METRES * next)).coerceIn(-85.0, 85.0)
        val east = cos(newLat * PI / 180).coerceAtLeast(0.01)
        return MapSight(newLat, (lon - (x + panX - width / 2) / (METRES * next * east)).coerceIn(-180.0, 180.0), next)
    }

    /** [place] brought into view with [others], who are in view already; never closer than it is now. */
    fun including(place: Place, others: List<Place>): MapSight {
        val fitted = PlacesMap(others + place, width, height, margin, top, bottom, least, side).sight
        return fitted.copy(scale = minOf(fitted.scale, scale))
    }

    /** How big a circle of [accuracy] metres is drawn: to scale, but never too small to see; 0: how exact isn't known. */
    fun ring(accuracy: Float, smallest: Float): Float = if (accuracy <= 0f) 0f else maxOf(length(accuracy.toDouble()), smallest)

    /** How far [metres] is on the box: an accuracy circle, the scale's line. */
    fun length(metres: Double): Float = (metres * scale).toFloat()

    /** A round length for the scale and the grid, at most a third of the box: 10, 20, 50, 100 metres and so on. */
    val round: Int = generateSequence(1) { it * 10 }.takeWhile { it <= 1_000_000 }.flatMap { listOf(it, it * 2, it * 5) }.lastOrNull { length(it.toDouble()) <= width / 3 } ?: 1

    /** Where the grid's lines up and down cross the box; they stay with the ground as the map moves. */
    val columns: List<Float> = lines(middleLon * across * METRES, width / 2, width)

    val rows: List<Float> = lines(-middleLat * METRES, centreY, height)

    private fun lines(ground: Double, screen: Float, size: Float): List<Float> {
        val step = round.toDouble()
        val apart = length(step)
        if (apart < 4f) return emptyList()
        // The ground's own multiple of the step at or before the box's start.
        val start = floor((ground - screen / scale) / step) * step
        return generateSequence(start) { it + step }.map { (screen + (it - ground) * scale).toFloat() }.takeWhile { it <= size }.filter { it >= 0 }.toList()
    }

    companion object {
        /** In a degree of latitude. */
        const val METRES = 111_320.0

        /** The box's width by hand: the closest, and the furthest. */
        private const val CLOSEST_M = 30.0
        private const val FURTHEST_M = 20_000_000.0
    }
}
