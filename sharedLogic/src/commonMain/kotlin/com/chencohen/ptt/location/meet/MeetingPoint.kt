package com.chencohen.ptt.location.meet

import com.chencohen.ptt.location.TrailPoint

/**
 * Where everyone meets: the place where the last one to arrive arrives soonest, of two such the one with the smaller sum.
 * Looked for among everyone's own places and places along the ways between them, by the planner's table of times.
 */
object MeetingPoint {
    /** Where they were found to meet: how long the last one takes, and how long the last one takes to the point there is ([lastNow] null: there is none, or no way to it). */
    data class Found(val point: TrailPoint, val roads: Boolean, val last: Double, val lastNow: Double?)

    /**
     * [now]: the point there is; [nowRoads]: it was found by the roads, and stays rather than give way to a straight line's when the
     * planner fails. Null: it stays.
     */
    suspend fun find(who: List<Meeter>, now: TrailPoint?, nowRoads: Boolean, planner: RoutePlanner): Found? {
        if (who.size < 2) return null
        if (planner.roads) planned { byRoads(who, now, planner) }?.let { return it }
        if (now != null && nowRoads) return null
        val middle = StraightPlanner.middle(who)
        return Found(middle, roads = false, who.maxOf { StraightPlanner.seconds(it.at, middle, it.by) }, now?.let { p -> who.maxOf { StraightPlanner.seconds(it.at, p, it.by) } })
    }

    private suspend fun byRoads(who: List<Meeter>, now: TrailPoint?, planner: RoutePlanner): Found? {
        val candidates = candidates(who, planner)
        val to = candidates + listOfNotNull(now)
        val times = HashMap<String, List<Double?>>()
        for ((by, some) in who.groupBy { it.by }) {
            val table = planner.times(some.map { it.at }, to, by)?.takeIf { rows -> rows.size == some.size && rows.all { it.size == to.size } } ?: return null
            some.forEachIndexed { i, m -> times[m.user] = table[i] }
        }
        val rows = who.map { times.getValue(it.user) }
        val best = choose(rows.map { it.take(candidates.size) }) ?: return null
        return Found(candidates[best], roads = true, rows.maxOf { it[best]!! }, if (now == null) null else rows.map { it.last() ?: return Found(candidates[best], true, rows.maxOf { r -> r[best]!! }, null) }.max())
    }

    /** Everyone's own place, and places each tenth of the ways between them: [MOST] at most, those of the ways thinned evenly. */
    internal suspend fun candidates(who: List<Meeter>, planner: RoutePlanner): List<TrailPoint> {
        val own = who.map { it.at }.distinct().take(MOST)
        val pairs = who.indices.flatMap { i -> (i + 1 until who.size).map { who[i] to who[it] } }
            .sortedByDescending { (a, b) -> Lines.metres(a.at, b.at) }.take(MOST_WAYS)
        val ways = pairs.flatMap { (a, b) ->
            // A way both can go at least a part of.
            val by = if (a.by == MoveBy.WALK && b.by == MoveBy.WALK) MoveBy.WALK else MoveBy.DRIVE
            planner.route(a.at, b.at, by)?.let { Lines.along(it.line, 9) }.orEmpty()
        }
        val room = MOST - own.size
        return own + if (ways.size <= room) ways else (0 until room).map { ways[it * ways.size / room] }
    }

    /** The column of [times] (a row for each one, in seconds) with the smallest longest time, then the smallest sum; null: none that everyone can reach. */
    fun choose(times: List<List<Double?>>): Int? = times.firstOrNull()?.indices?.filter { c -> times.all { it[c] != null } }
        ?.minWithOrNull(compareBy({ c -> times.maxOf { it[c]!! } }, { c -> times.sumOf { it[c]!! } }))

    /**
     * Whether the point moves to one [found]: only when the last one arrives [SOONER_S] and a fifth sooner, and never while
     * someone who went to it is [arriving].
     */
    fun moves(found: Found, arriving: Boolean): Boolean = when {
        arriving -> false
        found.lastNow == null -> true
        else -> found.lastNow - found.last >= SOONER_S && found.last <= found.lastNow * 0.8
    }

    /**
     * Whether someone with [left] metres of their way to the point is about to arrive: in the last [LAST_M] of it, having come
     * [LAST_M] nearer since the point is there ([began] and [now]: how far from it they were then and are, straight). Who only
     * stands there, or near, isn't: they lose nothing when it moves (2026-12-31: it was stuck where someone stood).
     */
    fun arriving(began: Double, now: Double, left: Double): Boolean = left <= LAST_M && began - now >= LAST_M

    /** Candidates asked about at once. */
    const val MOST = 25

    /** Ways between two asked for at most: those furthest apart. */
    private const val MOST_WAYS = 10
    const val SOONER_S = 120.0
    const val LAST_M = 150.0
}
