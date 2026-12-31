package com.chencohen.ptt.location.meet

import com.chencohen.ptt.location.TrailPoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/** Someone to be met: where they are, and how they move. */
data class Meeter(val user: String, val at: TrailPoint, val by: MoveBy)

/** The ways with no road data at hand: straight, at the speed of a walk or of a car in town. */
object StraightPlanner : RoutePlanner {
    override val roads: Boolean get() = false

    override suspend fun route(from: TrailPoint, to: TrailPoint, by: MoveBy): Route = straight(from, to, by)

    override suspend fun times(from: List<TrailPoint>, to: List<TrailPoint>, by: MoveBy): List<List<Double?>> = from.map { a -> to.map { b -> seconds(a, b, by) } }

    fun straight(from: TrailPoint, to: TrailPoint, by: MoveBy): Route = Route(listOf(from, to), Lines.metres(from, to), seconds(from, to, by), roads = false)

    fun seconds(from: TrailPoint, to: TrailPoint, by: MoveBy): Double = Lines.metres(from, to) / metresASecond(by)

    private fun metresASecond(by: MoveBy): Double = when (by) {
        MoveBy.WALK -> 5 / 3.6
        MoveBy.DRIVE -> 40 / 3.6
    }

    /** Where the last of [who] arrives soonest, all going straight at their speed: the faster go further. */
    fun middle(who: List<Meeter>): TrailPoint {
        val south = who.minOf { it.at.latitude }
        val west = who.minOf { it.at.longitude }
        val high = 111_195.0
        val wide = high * cos((south + who.maxOf { it.at.latitude }) / 2 * PI / 180)
        val xs = who.map { (it.at.longitude - west) * wide }
        val ys = who.map { (it.at.latitude - south) * high }
        val speeds = who.map { metresASecond(it.by) }
        fun last(x: Double, y: Double): Double {
            var most = 0.0
            for (i in xs.indices) most = maxOf(most, hypot(xs[i] - x, ys[i] - y) / speeds[i])
            return most
        }
        // The time is a bowl over the ground, and so is its lowest along each line: found by thirds, across and then up.
        fun best(x: Double): Pair<Double, Double> = lowest(ys.max()) { last(x, it) }
        val x = lowest(xs.max()) { best(it).second }.first
        return TrailPoint(south + best(x).first / high, west + x / wide)
    }

    /** Where between 0 and [end] the bowl [of] is lowest, and how low, to a tenth of a metre. */
    private fun lowest(end: Double, of: (Double) -> Double): Pair<Double, Double> {
        var a = 0.0
        var b = end
        while (b - a > 0.1) {
            val third = (b - a) / 3
            if (of(a + third) <= of(b - third)) b -= third else a += third
        }
        return ((a + b) / 2).let { it to of(it) }
    }
}
