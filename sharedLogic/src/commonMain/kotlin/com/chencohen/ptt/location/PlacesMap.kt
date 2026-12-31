package com.chencohen.ptt.location

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor

/**
 * Places drawn in a box, as Film live's way is ([com.chencohen.ptt.media.live.FilmMap]): north up, everyone inside it with
 * room around them, never closer than [least] metres across. The phone draws it alone: no map server learns of them.
 * [top] and [bottom]: what covers the box there (a title, a card), where nobody should be.
 */
class PlacesMap(
    places: List<Place>,
    private val width: Float,
    private val height: Float,
    private val margin: Float,
    private val top: Float,
    private val bottom: Float,
    least: Double,
) {
    data class Point(val x: Float, val y: Float)

    private val south = places.minOfOrNull { it.latitude } ?: 0.0
    private val north = places.maxOfOrNull { it.latitude } ?: 0.0
    private val west = places.minOfOrNull { it.longitude } ?: 0.0
    private val east = places.maxOfOrNull { it.longitude } ?: 0.0
    private val middleLat = (south + north) / 2
    private val middleLon = (west + east) / 2

    // A degree east is shorter the further from the equator.
    private val across = cos(middleLat * PI / 180).coerceAtLeast(0.01)

    /** Points of the screen for each metre. */
    private val scale: Double = run {
        val wide = maxOf((east - west) * across * METRES, least)
        val high = maxOf((north - south) * METRES, least)
        minOf((width - 2 * margin).coerceAtLeast(1f) / wide, (height - top - bottom - 2 * margin).coerceAtLeast(1f) / high)
    }

    private val centreY = top + (height - top - bottom) / 2

    fun at(latitude: Double, longitude: Double): Point = Point(
        (width / 2 + (longitude - middleLon) * across * METRES * scale).toFloat(),
        (centreY - (latitude - middleLat) * METRES * scale).toFloat(),
    )

    fun at(place: Place): Point = at(place.latitude, place.longitude)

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
    }
}
