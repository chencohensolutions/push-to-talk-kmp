package com.chencohen.ptt.location

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh

/**
 * The earth laid flat as every street map's tiles are (Web Mercator): 0 to 1 from the date line east, and from the top
 * (85.05 degrees north) down. A tile of zoom z is a 2^z-th of it each way.
 */
object Mercator {
    /** Metres round the equator. */
    const val ROUND_M = 40_075_016.685578488

    /** The furthest north and south it reaches. */
    const val MOST = 85.05112877980659

    fun x(longitude: Double): Double = (longitude + 180) / 360

    fun y(latitude: Double): Double {
        val s = sin(latitude.coerceIn(-MOST, MOST) * PI / 180)
        return 0.5 - ln((1 + s) / (1 - s)) / (4 * PI)
    }

    fun longitude(x: Double): Double = x * 360 - 180

    fun latitude(y: Double): Double = atan(sinh(PI * (1 - 2 * y))) * 180 / PI
}

/** What the streets' map is told to show: the ground in the middle of the view, and the tiles' zoom. */
data class MapCamera(val latitude: Double, val longitude: Double, val zoom: Double)

/** What a map looks at: the place in its middle on [Mercator]'s earth, and how many points of the screen the whole earth is wide. */
data class MapSight(val x: Double, val y: Double, val world: Double) {
    val latitude: Double get() = Mercator.latitude(y)
    val longitude: Double get() = Mercator.longitude(x)

    companion object {
        /** On the way from [a] to [b], [t] from 0 to 1: the scale by equal parts, as a pinch goes. */
        fun between(a: MapSight, b: MapSight, t: Float): MapSight {
            if (t >= 1f) return b
            val world = a.world * (b.world / a.world).pow(t.toDouble())
            // The middle goes as much of its way as the scale did, so what both show stays put; with one scale, evenly.
            val part = if (kotlin.math.abs(b.world / a.world - 1) < 0.001) t.toDouble() else (1 / a.world - 1 / world) / (1 / a.world - 1 / b.world)
            return MapSight(a.x + (b.x - a.x) * part, a.y + (b.y - a.y) * part, world)
        }
    }
}

/**
 * Places drawn in a box: north up, everyone inside it with room around them, never closer than [least] metres across. It
 * alone says what a map shows; the streets under it (MapStyle) are told to show the same ([camera]), so its projection is
 * theirs to the point ([Mercator]). [top] and [bottom]: what covers the box there (a title, a card), where nobody should
 * be. [side]: the room at the left and the right, when it isn't [margin]. [looks]: a hand moved it (2026-12-31, hen), so it
 * shows that, not everyone.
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

    private val centreY = top + (height - top - bottom) / 2

    /** What it shows now, to move on from: the ground at the middle of what isn't covered. */
    val sight: MapSight = looks ?: run {
        val xs = places.map { Mercator.x(it.longitude) }
        val ys = places.map { Mercator.y(it.latitude) }
        val x = ((xs.minOrNull() ?: 0.5) + (xs.maxOrNull() ?: 0.5)) / 2
        val y = ((ys.minOrNull() ?: 0.5) + (ys.maxOrNull() ?: 0.5)) / 2
        val closest = least / metresAcross(y)
        val wide = maxOf((xs.maxOrNull() ?: 0.0) - (xs.minOrNull() ?: 0.0), closest)
        val high = maxOf((ys.maxOrNull() ?: 0.0) - (ys.minOrNull() ?: 0.0), closest)
        MapSight(x, y, minOf((width - 2 * side).coerceAtLeast(1f) / wide, (height - top - bottom - 2 * margin).coerceAtLeast(1f) / high))
    }

    /** The same, of the box's own middle: what a picture of the whole box looks at. */
    val view: MapSight = sight.copy(y = sight.y + (height / 2 - centreY) / sight.world)

    fun at(latitude: Double, longitude: Double): Point = on(Mercator.x(longitude), Mercator.y(latitude))

    fun at(place: Place): Point = at(place.latitude, place.longitude)

    /** Where a point of [Mercator]'s earth is in the box. */
    fun on(x: Double, y: Double): Point = Point((width / 2 + (x - sight.x) * sight.world).toFloat(), (centreY + (y - sight.y) * sight.world).toFloat())

    /** The ground under a point of the box. */
    fun ground(x: Float, y: Float): TrailPoint =
        TrailPoint(Mercator.latitude((sight.y + (y - centreY) / sight.world).coerceIn(0.0, 1.0)), Mercator.longitude((sight.x + (x - width / 2) / sight.world).coerceIn(0.0, 1.0)))

    /** How far [metres] is in the box, at its middle: the scale's line. */
    fun length(metres: Double): Float = (metres / metresAcross(sight.y) * sight.world).toFloat()

    /**
     * What the streets' map shows for this, on a screen of [density] points for each dp; null: this shows more than the
     * whole earth from top to bottom, where that map would show something else.
     */
    fun camera(density: Float): MapCamera? {
        val zoom = log2(view.world / (TILE_DP * density))
        val half = height / 2 / view.world
        if (zoom < 0 || view.y - half < -1e-9 || view.y + half > 1 + 1e-9) return null
        return MapCamera(view.latitude, view.longitude, zoom)
    }

    /** The same box, showing [sight]. */
    fun looking(sight: MapSight): PlacesMap = PlacesMap(places, width, height, margin, top, bottom, least, side, sight)

    /** A hand on it: what is under ([x], [y]) goes by ([panX], [panY]), and all around it grows [zoom] times. */
    fun held(x: Float, y: Float, panX: Float, panY: Float, zoom: Float): MapSight {
        val groundX = sight.x + (x - width / 2) / sight.world
        val groundY = sight.y + (y - centreY) / sight.world
        // No closer than CLOSEST_M across, unless it is already; no further than the earth from top to bottom.
        val furthest = height.toDouble()
        val closest = maxOf(width / CLOSEST_M * metresAcross(sight.y), sight.world)
        val world = (sight.world * zoom).coerceIn(minOf(furthest, sight.world), maxOf(closest, furthest))
        val above = centreY / world
        val below = 1 - (height - centreY) / world
        val nextY = groundY - (y + panY - centreY) / world
        return MapSight((groundX - (x + panX - width / 2) / world).coerceIn(0.0, 1.0), if (above <= below + 1e-9) nextY.coerceIn(minOf(above, below), below) else nextY, world)
    }

    /** [place] in the middle of what isn't covered, as near as it is now. */
    fun centring(place: Place): MapSight {
        val above = centreY / sight.world
        val below = 1 - (height - centreY) / sight.world
        val y = Mercator.y(place.latitude)
        return sight.copy(x = Mercator.x(place.longitude), y = if (above <= below + 1e-9) y.coerceIn(minOf(above, below), below) else y)
    }

    /** [place] brought into view with [others], who are in view already; never closer than it is now. */
    fun including(place: Place, others: List<Place>): MapSight {
        val fitted = PlacesMap(others + place, width, height, margin, top, bottom, least, side).sight
        return fitted.copy(world = minOf(fitted.world, sight.world))
    }

    /** How big [place]'s accuracy circle is drawn: to scale, but never too small to see; 0: how exact isn't known. */
    fun ring(place: Place, smallest: Float): Float =
        if (place.accuracy <= 0f) 0f else maxOf((place.accuracy / metresAcross(Mercator.y(place.latitude)) * sight.world).toFloat(), smallest)

    /** A round length for the scale and the grid, at most a third of the box: 10, 20, 50, 100 metres and so on. */
    val round: Int = generateSequence(1) { it * 10 }.takeWhile { it <= 1_000_000 }.flatMap { listOf(it, it * 2, it * 5) }.lastOrNull { length(it.toDouble()) <= width / 3 } ?: 1

    /** Where the grid's lines up and down cross the box; they stay with the ground as the map moves. */
    val columns: List<Float> = lines(sight.x, width / 2, width)

    val rows: List<Float> = lines(sight.y, centreY, height)

    private fun lines(ground: Double, screen: Float, size: Float): List<Float> {
        // As wide as [round] at a whole degree near here: a step that changed with each move would slide the lines.
        val step = round / (Mercator.ROUND_M * cos(kotlin.math.round(sight.latitude) * PI / 180).coerceAtLeast(0.01))
        if (step * sight.world < 4) return emptyList()
        // The ground's own multiple of the step at or before the box's start.
        val first = floor((ground - screen / sight.world) / step)
        return generateSequence(0) { it + 1 }.map { (screen + ((first + it) * step - ground) * sight.world).toFloat() }.takeWhile { it <= size }.filter { it >= 0 }.toList()
    }

    companion object {
        /** A zoom's whole earth is 2^zoom of these wide, as MapLibre counts. */
        const val TILE_DP = 512.0

        /** The box's width by hand, at the closest. */
        private const val CLOSEST_M = 30.0

        /** Metres round the earth at [y]: shorter the further from the equator. */
        private fun metresAcross(y: Double): Double = Mercator.ROUND_M * cos(Mercator.latitude(y) * PI / 180).coerceAtLeast(0.01)
    }
}
