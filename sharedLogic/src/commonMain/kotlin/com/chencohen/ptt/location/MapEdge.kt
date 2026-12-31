package com.chencohen.ptt.location

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/** A part of the screen. */
data class MapBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun holds(p: PlacesMap.Point): Boolean = p.x in left..right && p.y in top..bottom
}

/** A face at the map's edge: its middle, and which way whose it is are from there, in degrees clockwise from up. */
data class EdgeFace(val user: String, val x: Float, val y: Float, val angle: Float)

/**
 * Whoever is outside what the map shows, at its edge with an arrow to where they are (2026-12-31, hen: "when someone
 * location is outside the map show his face at the edge of the map with an arrow about where it is").
 */
object MapEdge {
    /**
     * [seen]: what shows of the map; a place in it needs nothing. [edge]: the box the faces' middles stand on, inside
     * [seen], where the line from its middle to the place crosses it. Faces nearer than [apart] make room for each other
     * along the edge, each by as little as it can.
     */
    fun of(places: List<Pair<String, PlacesMap.Point>>, seen: MapBox, edge: MapBox, apart: Float): List<EdgeFace> {
        val out = places.filterNot { seen.holds(it.second) }
        if (out.isEmpty() || edge.right <= edge.left || edge.bottom <= edge.top) return emptyList()
        val round = Round(edge)
        val wanted = out.map { round.of(it.second) }
        val order = out.indices.sortedWith(compareBy({ wanted[it] }, { out[it].first }))
        val spots = spread(order.map { wanted[it] }, apart, round)
        return order.mapIndexed { i, index ->
            val (user, place) = out[index]
            val at = round.at(spots[i])
            val turn = atan2((place.x - at.x).toDouble(), (at.y - place.y).toDouble()) * 180 / PI
            EdgeFace(user, at.x, at.y, ((turn + 360) % 360).toFloat())
        }
    }

    /** [wanted] (sorted) moved along the edge until each is [apart] from the next, together where they are crowded. */
    private fun spread(wanted: List<Float>, apart: Float, round: Round): List<Float> {
        val n = wanted.size
        if (n < 2) return wanted
        // The line is cut where the edge is emptiest, so nobody is pushed over the cut.
        val cut = (0 until n).maxBy { i -> if (i == 0) wanted[0] + round.length - wanted[n - 1] else wanted[i] - wanted[i - 1] }
        val line = List(n) { i -> wanted[(cut + i) % n] + if (cut + i >= n) round.length else 0f }
        val most = round.length / n
        var gaps = FloatArray(n) { if (it == 0) 0f else minOf(apart, most) }
        var spots = pushed(line, gaps)
        // Round a corner two are nearer than the way between them: those get more of it.
        repeat(3) {
            val next = gaps.copyOf()
            for (i in 1 until n) {
                val a = round.at(spots[i - 1])
                val b = round.at(spots[i])
                if (hypot(b.x - a.x, b.y - a.y) < minOf(apart, most) - 0.5f) next[i] = minOf(apart * sqrt(2f), most)
            }
            if (next.contentEquals(gaps)) return@repeat
            gaps = next
            spots = pushed(line, gaps)
        }
        val back = spots.map { ((it % round.length) + round.length) % round.length }
        // In [wanted]'s order again.
        return List(n) { i -> back[(i - cut + n) % n] }
    }

    /** The places nearest to [line] with at least [gaps] between neighbours: crowded ones share the middle of theirs. */
    private fun pushed(line: List<Float>, gaps: FloatArray): List<Float> {
        val before = FloatArray(line.size)
        for (i in 1 until line.size) before[i] = before[i - 1] + gaps[i]
        val sums = ArrayList<Float>()
        val counts = ArrayList<Int>()
        line.forEachIndexed { i, s ->
            sums += s - before[i]
            counts += 1
            while (sums.size > 1 && sums[sums.size - 2] / counts[counts.size - 2] > sums.last() / counts.last()) {
                val sum = sums.removeAt(sums.lastIndex)
                val count = counts.removeAt(counts.lastIndex)
                sums[sums.lastIndex] += sum
                counts[counts.lastIndex] += count
            }
        }
        val out = ArrayList<Float>()
        sums.forEachIndexed { k, sum -> repeat(counts[k]) { out += sum / counts[k] + before[out.size] } }
        return out
    }

    /** The edge as one line round, clockwise from its top left corner. */
    private class Round(private val box: MapBox) {
        private val wide = box.right - box.left
        private val high = box.bottom - box.top
        val length = 2 * (wide + high)

        /** Where the line from the box's middle to [p] crosses the edge. */
        fun of(p: PlacesMap.Point): Float {
            val middleX = box.left + wide / 2
            val middleY = box.top + high / 2
            val dx = p.x - middleX
            val dy = p.y - middleY
            // How many times that way reaches past the edge.
            val across = abs(dx) / (wide / 2)
            val along = abs(dy) / (high / 2)
            if (across == 0f && along == 0f) return 0f
            if (across >= along) {
                val y = (middleY + dy / across).coerceIn(box.top, box.bottom)
                return if (dx > 0) wide + (y - box.top) else 2 * wide + high + (box.bottom - y)
            }
            val x = (middleX + dx / along).coerceIn(box.left, box.right)
            return if (dy < 0) x - box.left else wide + high + (box.right - x)
        }

        fun at(s: Float): PlacesMap.Point {
            val on = ((s % length) + length) % length
            return when {
                on <= wide -> PlacesMap.Point(box.left + on, box.top)
                on <= wide + high -> PlacesMap.Point(box.right, box.top + (on - wide))
                on <= 2 * wide + high -> PlacesMap.Point(box.right - (on - wide - high), box.bottom)
                else -> PlacesMap.Point(box.left, box.bottom - (on - 2 * wide - high))
            }
        }
    }
}
