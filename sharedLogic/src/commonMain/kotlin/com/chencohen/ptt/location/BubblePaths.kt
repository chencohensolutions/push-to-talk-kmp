package com.chencohen.ptt.location

import com.chencohen.ptt.location.meet.KeptMeet
import com.chencohen.ptt.util.SyncLock
import com.chencohen.ptt.util.locked
import kotlin.math.abs
import kotlin.math.hypot

// The small map of an ended live share's bubble (2026-12-31, hen: "when navigation end, don't show it grayed out, show in
// the bubble the map with the rout paths of each member, zoom to fit"; docs/screens/location.md, "A live share").

/** The box a bubble's map is drawn in, in pixels, as [PlacesMap] takes it; [least] in metres. */
data class BubbleBox(val width: Float, val height: Float, val margin: Float, val side: Float, val top: Float, val bottom: Float, val least: Double)

/** What an ended bubble's map is made of; it is made again only when one of these is another. */
data class BubbleAsk(
    /** The share's time, and every share of the chat in it ([PathSpan.of]): the same as on the paths' map. */
    val span: PathSpan,
    /** Whose bubble ("" mine), and the last place its message has. */
    val user: String,
    val place: Place,
    val box: BubbleBox,
    /** How many times more of these shares' paths came from other phones ([LocationState.pathsCame]). */
    val came: Int,
)

/** One person's line in a bubble. */
data class BubblePath(val user: String, val parts: List<PathPart>)

/** An ended bubble's map, ready to draw. */
data class BubblePaths(
    /** Others' first, mine last. */
    val paths: List<BubblePath>,
    /** Everyone's face at the end of their path; the bubble's own person also with no path of theirs here, at their last place. */
    val markers: List<MapMarker>,
    /** What stays in view: the corners of it all. */
    val fit: List<Place>,
    /** How far the bubble's person went; null: not known, or they stayed where they were. */
    val gone: HowFar?,
    /** Where they were to meet, as the share ended. */
    val flag: TrailPoint? = null,
) {
    /** No path is kept here: the bubble shows the message's own last place. */
    val none: Boolean get() = paths.isEmpty()

    companion object {
        /** Points of a line nearer to the last drawn than this, in pixels, aren't seen in a bubble. */
        const val APART = 1.5

        /** Out of the [kept] paths and [meets], by message. It reads every place of them: not on the screen's thread. */
        fun of(ask: BubbleAsk, kept: Map<String, List<Place>>, meets: Map<String, List<KeptMeet>> = emptyMap()): BubblePaths {
            val all = SharePath.of(ask.span, kept).filter { it.places.isNotEmpty() }
            if (all.none { it.places.size > 1 }) return BubblePaths(emptyList(), emptyList(), emptyList(), null)
            val own = all.firstOrNull { it.user == ask.user }
            // (No circle of how exact at the end of a path: it is about the way.)
            val lone = if (own == null) listOf(face(ask.user, ask.place)) else emptyList()
            val markers = (lone + all.map { face(it.user, it.places.last()) }).sortedBy { it.user.isEmpty() }
            val flag = ask.span.flag(meets, ask.span.end)
            val fit = SharePath.corners(all) + lone.map { it.place } + listOfNotNull(flag?.let { Place(it.latitude, it.longitude) })
            val box = ask.box
            val world = PlacesMap(fit, box.width, box.height, box.margin, box.top, box.bottom, box.least, box.side).sight.world
            return BubblePaths(all.map { BubblePath(it.user, thin(it.parts, world)) }, markers, fit, own?.metres?.takeIf { it > 0 }?.let(HowFar::of), flag)
        }

        private fun face(user: String, place: Place) = MapMarker(user, place.copy(accuracy = 0f), emptyList(), live = true)

        /**
         * [parts] as they look where the whole earth is [world] pixels wide: without the points under [APART] from the last
         * one drawn, over the ends of the parts too (someone who stood for hours has many short ones), and still ending where they do.
         */
        fun thin(parts: List<PathPart>, world: Double): List<PathPart> {
            var pen = parts.firstOrNull()?.points?.firstOrNull() ?: return emptyList()
            val out = ArrayList<PathPart>()
            parts.forEachIndexed { i, part ->
                val line = arrayListOf(pen)
                for (p in part.points) if (pixels(line.last(), p, world) >= APART) line += p
                val end = part.points.lastOrNull()
                if (i == parts.lastIndex && end != null && line.last() != end) line += end
                if (line.size > 1) {
                    out += PathPart(line, part.gap)
                    pen = line.last()
                }
            }
            return out
        }

        private fun pixels(a: TrailPoint, b: TrailPoint, world: Double): Double =
            hypot(Mercator.x(b.longitude) - Mercator.x(a.longitude), Mercator.y(b.latitude) - Mercator.y(a.latitude)) * world
    }
}

/** The ended bubbles' maps made last, so that a chat scrolled back shows them at once. From any thread. */
class BubblePathsKept {
    private val lock = SyncLock()
    private val made = LinkedHashMap<BubbleAsk, BubblePaths>()

    fun get(ask: BubbleAsk): BubblePaths? = lock.locked { made.remove(ask)?.also { made[ask] = it } }

    fun put(ask: BubbleAsk, paths: BubblePaths) = lock.locked {
        made.remove(ask)
        made[ask] = paths
        while (made.size > MOST) made.remove(made.keys.first())
    }

    companion object {
        const val MOST = 40
    }
}

/** A meeting's flag where faces stand on it: over them, so that it is seen whole, its pole reaching down between them to the point. */
object FlagOver {
    /**
     * How far up the flag goes from its point [flag], in pixels; 0: no face is in its way. [faces]: where each face's own point
     * is; a face is [wide] and [high] with its point, the flag [flagWide] and [flagHigh]. It never leaves the box at the top.
     */
    fun up(flag: PlacesMap.Point, faces: List<PlacesMap.Point>, wide: Float, high: Float, flagWide: Float, flagHigh: Float): Float {
        var up = 0f
        // Over one, it may be in the way of the next higher one.
        for (f in faces.sortedByDescending { it.y }) {
            val bottom = flag.y - up
            if (abs(f.x - flag.x) < (wide + flagWide) / 2 && f.y - high < bottom && f.y > bottom - flagHigh) up = flag.y - (f.y - high)
        }
        return up.coerceAtMost((flag.y - flagHigh).coerceAtLeast(0f))
    }
}

/** Faces that would lie on one another, as when two met: beside each other instead, so that everyone is seen. */
object FacesBeside {
    /** Where the middle of each face goes across, for the [points] they stand on; a face is [wide], the box from [left] to [right]. */
    fun of(points: List<PlacesMap.Point>, wide: Float, left: Float, right: Float): List<Float> {
        val out = points.map { it.x }.toFloatArray()
        val waiting = points.indices.toMutableList()
        while (waiting.isNotEmpty()) {
            val group = arrayListOf(waiting.removeAt(0))
            var i = 0
            while (i < group.size) {
                val at = points[group[i++]]
                val near = waiting.filter { abs(points[it].x - at.x) < wide && abs(points[it].y - at.y) < wide }
                group += near
                waiting -= near.toSet()
            }
            if (group.size < 2) continue
            group.sortBy { points[it].x }
            // Too many for the box lie partly over one another.
            val step = minOf(wide, (right - left - wide).coerceAtLeast(0f) / (group.size - 1))
            val row = step * (group.size - 1)
            val first = (group.map { points[it].x }.average().toFloat() - row / 2).coerceIn(left + wide / 2, maxOf(left + wide / 2, right - wide / 2 - row))
            group.forEachIndexed { n, face -> out[face] = first + n * step }
        }
        return out.toList()
    }
}
