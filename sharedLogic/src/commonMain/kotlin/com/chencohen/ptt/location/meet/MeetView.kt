package com.chencohen.ptt.location.meet

import com.chencohen.ptt.location.Geo
import com.chencohen.ptt.location.HowFar
import com.chencohen.ptt.location.LocationRules
import com.chencohen.ptt.location.LocationState
import com.chencohen.ptt.location.Place
import com.chencohen.ptt.location.TimeLeft
import com.chencohen.ptt.location.TrailPoint
import kotlin.math.abs
import kotlin.math.roundToLong

/** The meeting card's big line. */
sealed interface MeetHead {
    /** The point is being worked out, or nobody's way is known yet. */
    data object Looking : MeetHead

    /** "All together in about 12 min": when the last one is there. */
    data class In(val left: TimeLeft) : MeetHead

    /** Everyone is at the point. */
    data object There : MeetHead

    /** It is over: "You're together", or it ended otherwise. */
    data class Over(val together: Boolean) : MeetHead
}

/** Someone's row: how long and how far they still have, and how they move. */
data class MeetPerson(
    /** "" me. */
    val user: String,
    /** Null: their way isn't known yet. */
    val left: TimeLeft?,
    val away: HowFar?,
    val by: MoveBy?,
    /** At the point. */
    val there: Boolean,
    /** Not heard from for so many minutes; 0: they are. */
    val quiet: Int,
)

/** What is left of someone's way, to draw; not [roads]: dashed. */
data class MeetLineOnMap(val user: String, val points: List<TrailPoint>, val roads: Boolean)

/** A chat's meeting as its map shows it. */
data class MeetView(
    val point: TrailPoint?,
    /** Who put it there ("" me); null: it is the best one. */
    val chosenBy: String?,
    val head: MeetHead,
    /** The first to arrive first, the last at the bottom. */
    val people: List<MeetPerson>,
    /** Mine last, over the others'. */
    val lines: List<MeetLineOnMap>,
    /** What the map keeps in view besides the faces: the point, and the corners of the ways. */
    val fit: List<Place>,
    /** How I move; null: I am not in it. */
    val by: MoveBy?,
    /** Planned without roads. */
    val noRoads: Boolean,
    /** In my last [LAST_M]: the one nearest to me, whom the arrow is for now. */
    val nearest: String?,
    /** I share there, so the point is mine to put elsewhere. */
    val canMove: Boolean,
    /** This phone is the planner. */
    val canStop: Boolean,
    /** Driving: the point in Waze. */
    val waze: String?,
) {
    val on: Boolean get() = head !is MeetHead.Over

    companion object {
        /** From here on it is each other we look for. */
        const val LAST_M = 50.0

        /** Null: there is no meeting. */
        fun of(chat: String, state: LocationState, now: Long): MeetView? {
            val m = state.meets[chat] ?: return null
            val mine = state.mine[chat] != null
            val sharing = state.shares.values.filter { it.chat == chat && it.until > now }.groupBy { it.user }.mapValues { (_, theirs) -> theirs.maxBy { it.heardAt } }
            if (!m.on) return MeetView(null, null, MeetHead.Over(m.why == MeetWhy.TOGETHER), emptyList(), emptyList(), emptyList(), null, false, null, false, false, null)
            // Mine is worked out here each second; the others' go on with their live places between their words.
            val ways = m.ways.filterKeys { it in sharing }.mapValues { (user, way) -> if (user.isEmpty() && mine) way else way.at(sharing.getValue(user).place, now) }
            val people = sharing.keys.map { user ->
                val way = ways[user]
                val quiet = if (user.isEmpty()) 0L else now - sharing.getValue(user).heardAt
                MeetPerson(
                    user, way?.let { TimeLeft.of((it.seconds * 1000).roundToLong()) }, way?.let { HowFar.of(it.metres) }, way?.by ?: if (user.isEmpty()) m.by else null,
                    there = way != null && way.metres <= THERE_M, quiet = if (quiet > LocationRules.FRESH_MS) (quiet / 60_000).toInt().coerceAtLeast(1) else 0,
                )
            }.sortedWith(compareBy({ ways[it.user]?.seconds ?: Double.MAX_VALUE }, { it.user }))
            val lines = ways.filterValues { it.line.size > 1 && it.metres > THERE_M }.map { (user, way) ->
                val whole = Lines.metres(way.line)
                // Planned metres and drawn ones differ a little: by part of the whole. (The whole of it isn't known to others: near enough.)
                MeetLineOnMap(user, Lines.rest(way.line, minOf(way.metres, whole)), way.roads)
            }.sortedBy { it.user.isEmpty() }
            val here = state.hereNow(now) ?: state.mine[chat]?.let { state.shares[it.id]?.place }
            val nearest = if (mine && here != null && (ways[""]?.metres ?: Double.MAX_VALUE) <= LAST_M) sharing.values.filter { !it.mine }.minByOrNull { Geo.metres(here, it.place) }?.user else null
            return MeetView(
                point = m.point?.at, chosenBy = m.point?.by,
                head = when {
                    m.point == null || ways.isEmpty() -> MeetHead.Looking
                    people.all { it.there } -> MeetHead.There
                    else -> MeetHead.In(TimeLeft.of((ways.values.maxOf { it.seconds } * 1000).roundToLong()))
                },
                people = people, lines = lines,
                fit = (lines.flatMap { it.points } + listOfNotNull(m.point?.at)).corners(),
                by = if (mine) m.by else null,
                noRoads = ways.values.any { !it.roads } || (m.point != null && m.point.by == null && !m.point.roads),
                nearest = nearest, canMove = mine, canStop = m.leading,
                waze = m.point?.takeIf { mine && m.by == MoveBy.DRIVE }?.let { waze(it.at) },
            )
        }

        /** Whether Meet stands on [chat]'s map: I share live from here, so does someone else, and no meeting is on. */
        fun canMeet(chat: String, state: LocationState, now: Long): Boolean =
            state.mine[chat] != null && state.meets[chat]?.on != true && state.others(chat, now).isNotEmpty()

        /** Whether Join stands on the chat's line of meeting [id], and on its map: it is on, and I don't share there. */
        fun canJoin(chat: String, id: String?, state: LocationState): Boolean =
            state.meets[chat]?.let { it.on && (id == null || it.id == id) } == true && chat !in state.finding && state.shares.values.none { it.chat == chat && it.mine }

        /** The point in Waze, which begins to drive there. */
        fun waze(point: TrailPoint): String = "https://waze.com/ul?ll=${digits(point.latitude)},${digits(point.longitude)}&navigate=yes"

        private fun digits(degrees: Double): String {
            val all = abs((degrees * 1e6).roundToLong())
            return (if (degrees < 0 && all > 0) "-" else "") + "${all / 1_000_000}.${(all % 1_000_000).toString().padStart(6, '0')}"
        }

        private fun List<TrailPoint>.corners(): List<Place> = if (isEmpty()) emptyList()
        else listOf(Place(minOf { it.latitude }, minOf { it.longitude }), Place(maxOf { it.latitude }, maxOf { it.longitude }))

        private const val THERE_M = 20.0
    }
}
