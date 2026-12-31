package com.chencohen.ptt.location

import com.chencohen.ptt.location.meet.KeptMeet
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messaging.shownAt
import kotlin.math.roundToInt

// What the map shows of saved paths (docs/screens/location.md, "Saved paths"): whose, and where everyone was at a moment.

/** One live share on a paths' map: its message, whose ("" mine). */
data class PathShare(val id: String, val user: String)

/** The time a paths' map is of, on the server's clock ([end] goes on with now while [live]), and the shares in it. */
data class PathSpan(val start: Long, val end: Long, val live: Boolean, val shares: List<PathShare>,
    /** The shares it is the time of: the one it was opened from, or who shares now. */
    val base: Set<String> = emptySet(),
) {
    /** The flag of the meetings in it at [at], out of what is [kept] with each share; null: none by then. */
    fun flag(kept: Map<String, List<KeptMeet>>, at: Long): TrailPoint? = KeptMeet.flag(base.flatMap { kept[it].orEmpty() }, at, end)

    val ids: Set<String> get() = shares.mapTo(LinkedHashSet()) { it.id }

    /** How long it is. */
    val length: TimeLeft get() = TimeLeft.lasted(end - start)

    companion object {
        /**
         * The span of live share [message], or (null) of who shares live now, and every share of [messages] (the chat's)
         * at an overlapping time, others' first, mine last. Null: nothing was live.
         */
        fun of(messages: List<TextMessage>, message: TextMessage?, now: Long): PathSpan? {
            val shares = messages.filter { it.location?.wasLive == true && !it.deleted && !it.covered }
            val base = if (message != null) shares.filter { it.id == message.id } else shares.filter { it.location!!.live(now) }
            if (base.isEmpty()) return null
            val start = base.minOf(::began)
            val live = base.any { it.location!!.live(now) }
            val end = maxOf(start, if (live) now else base.maxOf { over(it, now) })
            val within = shares.filter { it in base || (began(it) < end && over(it, now) > start) }.sortedBy(::began)
            return PathSpan(start, end, live, (within.filter { !it.outgoing } + within.filter { it.outgoing }).map { PathShare(it.id, if (it.outgoing) "" else it.author ?: it.user) }, base.mapTo(HashSet()) { it.id })
        }

        private fun began(m: TextMessage): Long = m.location!!.since.takeIf { it > 0 } ?: m.shownAt

        private fun over(m: TextMessage, now: Long): Long = m.location!!.over(now).takeIf { it > 0 } ?: now
    }
}

/** A stretch of a path to draw; [gap]: nothing was heard on the way, so it is dashed. */
data class PathPart(val points: List<TrailPoint>, val gap: Boolean)

/** Where someone was at a moment; [quietMs]: how long since a place came, when that was over [SharePath.GAP_MS] ago (0: known). */
data class PathNow(val place: Place, val speedKmh: Int?, val heading: Way?, val goneM: Double, val quietMs: Long)

/** One person's path within a span: every place of theirs, by time, and what it adds up to. */
class SharePath(
    /** "" me. */
    val user: String,
    val places: List<Place>,
) {
    /** Metres gone until each place. Standing still a fix wanders: a step counts once it is further than that. */
    private val gone = DoubleArray(places.size)

    /** The whole way, in metres. */
    val metres: Double

    /** Over the time in motion only, standing and gaps left out; null: hardly moved. */
    val averageKmh: Int?

    /** For drawing: points nearer than [DRAWN_M] to the one before are left out here, never in what is kept. */
    val parts: List<PathPart>

    init {
        var counted = places.firstOrNull()
        var sum = 0.0
        var inGaps = 0.0
        var movingMs = 0L
        for (i in 1 until places.size) {
            val p = places[i]
            val before = places[i - 1]
            val apart = p.at - before.at
            val from = counted ?: p
            if (p.accuracy <= LocationRules.VAGUE_M) {
                val step = Geo.metres(from, p)
                if (step >= maxOf(STEP_M, p.accuracy / 2.0)) {
                    sum += step
                    if (gap(before, p)) inGaps += step
                    counted = p
                }
            }
            gone[i] = sum
            if (apart in 1..GAP_MS && (p.speed ?: (Geo.metres(before, p) / (apart / 1000.0)).toFloat()) >= Place.MOVING) movingMs += apart
        }
        metres = sum
        averageKmh = if (movingMs < 10_000 || sum - inGaps < STEP_M) null else ((sum - inGaps) / (movingMs / 1000.0) * 3.6).roundToInt().takeIf { it > 0 }
        parts = drawn()
    }

    private fun drawn(): List<PathPart> {
        val out = ArrayList<PathPart>()
        var run = ArrayList<TrailPoint>()
        places.forEachIndexed { i, p ->
            val point = TrailPoint(p.latitude, p.longitude)
            if (i > 0 && gap(places[i - 1], p)) {
                val last = TrailPoint(places[i - 1].latitude, places[i - 1].longitude)
                if (run.lastOrNull() != last) run += last
                if (run.size > 1) out += PathPart(run, gap = false)
                if (last != point) out += PathPart(listOf(last, point), gap = true)
                run = arrayListOf(point)
            } else {
                val last = run.lastOrNull()
                if (last == null || i == places.lastIndex || Geo.metres(last.latitude, last.longitude, p.latitude, p.longitude) >= DRAWN_M) run += point
            }
        }
        if (run.size > 1) out += PathPart(run, gap = false)
        return out
    }

    /** Where they were at [at]: on their way between two places, or where they were last heard; null: not yet begun. */
    fun at(at: Long): PathNow? {
        if (places.isEmpty() || at < places.first().at) return null
        var low = 0
        var high = places.lastIndex
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (places[middle].at <= at) low = middle else high = middle - 1
        }
        val here = places[low]
        val next = places.getOrNull(low + 1)
        if (next == null || gap(here, next)) {
            // Who stands still says so once a minute.
            val known = if (next == null && here.speed != null && !here.moving) LocationRules.FRESH_MS else GAP_MS
            val quiet = (at - here.at).takeIf { it > known } ?: 0L
            return PathNow(here, speed(low), way(here), gone[low], quiet)
        }
        val part = (at - here.at).toDouble() / (next.at - here.at)
        val place = here.copy(latitude = here.latitude + (next.latitude - here.latitude) * part, longitude = here.longitude + (next.longitude - here.longitude) * part, at = at)
        return PathNow(place, speed(low), way(here), gone[low] + (gone[low + 1] - gone[low]) * part, 0)
    }

    /** As the phone said, else worked out from the way to the next place or from the last. */
    private fun speed(i: Int): Int? {
        places[i].speed?.let { return places[i].speedKmh }
        val (a, b) = if (i < places.lastIndex) places[i] to places[i + 1] else (places.getOrNull(i - 1) ?: return null) to places[i]
        val ms = b.at - a.at
        return if (ms in 1..GAP_MS) (Geo.metres(a, b) / ms * 3600).roundToInt() else null
    }

    private fun way(place: Place): Way? = place.heading?.let { Way.of(it.toDouble()) }

    companion object {
        /** With no place for longer than this, what was between isn't known. */
        const val GAP_MS = 60_000L

        /** But one who stands still is read once a minute: in the same place this long after, they stood there. */
        private const val STOOD_MS = 3 * 60_000L
        private const val STOOD_M = 20.0

        /** Whether what was between two places isn't known. */
        fun gap(from: Place, to: Place): Boolean {
            val apart = to.at - from.at
            return apart > GAP_MS && !(apart <= STOOD_MS && Geo.metres(from, to) <= STOOD_M)
        }

        private const val STEP_M = 5.0
        private const val DRAWN_M = 2.0

        /** The corners of all the [paths]: what a map of them keeps in view. None: no places. */
        fun corners(paths: List<SharePath>): List<Place> {
            val places = paths.flatMap { it.places }
            if (places.isEmpty()) return emptyList()
            return listOf(
                Place(places.minOf { it.latitude }, places.minOf { it.longitude }),
                Place(places.maxOf { it.latitude }, places.maxOf { it.longitude }),
            )
        }

        /** [span]'s paths out of the kept [paths] (by message), one for each person, only what is within it. */
        fun of(span: PathSpan, paths: Map<String, List<Place>>): List<SharePath> = span.shares.groupBy { it.user }.map { (user, shares) ->
            val all = shares.flatMap { paths[it.id].orEmpty() }.distinctBy { it.at }.sortedBy { it.at }
            val within = all.filter { it.at in span.start..span.end }
            // A share begins with a place the phone had a moment before.
            val first = all.lastOrNull { it.at < span.start && span.start - it.at <= LocationRules.KNOWN_FRESH_MS }
            SharePath(user, if (first != null && within.firstOrNull()?.at != span.start) listOf(first.copy(at = span.start)) + within else within)
        }
    }
}

/** Someone on a paths' card at a moment. */
data class PathPerson(
    /** "" me. */
    val user: String,
    /** Null: they had not begun yet. */
    val line: PersonLine?,
    /** Gone until this moment, and the whole way. */
    val gone: HowFar,
    val whole: HowFar,
    val averageKmh: Int?,
    /** How exact their place at this moment was; null: not known. */
    val exact: HowExact?,
)

/** A paths' map at moment [at]: everyone's face where they were, and the card. [apart]: between the two of a one-to-one chat. */
data class PathScene(val at: Long, val markers: List<MapMarker>, val people: List<PathPerson>, val apart: HowFar?) {
    companion object {
        fun of(chat: String, span: PathSpan, paths: List<SharePath>, at: Long): PathScene {
            val moment = at.coerceIn(span.start, span.end)
            val now = paths.map { it to it.at(moment) }
            val two = now.mapNotNull { (_, n) -> n?.takeIf { it.quietMs == 0L }?.place }
            return PathScene(
                moment,
                now.mapNotNull { (path, n) -> n?.let { MapMarker(path.user, it.place, emptyList(), live = it.quietMs == 0L) } },
                now.map { (path, n) ->
                    PathPerson(
                        path.user,
                        when {
                            n == null -> null
                            n.quietMs > 0 -> PersonLine.Updated((n.quietMs / 60_000).toInt().coerceAtLeast(1))
                            n.speedKmh != null && n.speedKmh >= SLOWEST_KMH -> PersonLine.Moving(n.speedKmh, n.heading)
                            else -> PersonLine.Still
                        },
                        HowFar.of(n?.goneM ?: 0.0), HowFar.of(path.metres), path.averageKmh, HowExact.of(n?.place),
                    )
                },
                if (Group.idOf(chat) == null && two.size == 2) HowFar.of(Geo.metres(two[0], two[1])) else null,
            )
        }

        private const val SLOWEST_KMH = 2
    }
}

/** The time bar of a paths' map. */
object PathTime {
    /** Play runs this much faster than it was. */
    const val SPEED = 30

    /** Where the thumb is for a moment, 0 to 1. */
    fun part(span: PathSpan, at: Long): Float = if (span.end <= span.start) 1f else ((at - span.start).toDouble() / (span.end - span.start)).toFloat().coerceIn(0f, 1f)

    /** The moment the thumb was put at; null: at the end, which a live span moves on with. */
    fun at(span: PathSpan, part: Float): Long? = if (part >= 0.999f) null else span.start + ((span.end - span.start) * part.coerceAtLeast(0f).toDouble()).toLong()

    /** Playing, [passedMs] of the clock after moment [at]; null: it reached the end. */
    fun played(span: PathSpan, at: Long, passedMs: Long): Long? = (at + passedMs * SPEED).takeIf { it < span.end }
}
