package com.chencohen.ptt.location

import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.MessagingState
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messaging.shownAt
import kotlin.math.abs
import kotlin.math.ceil

/** How close someone's phone says they are. */
enum class Near(val code: Int) {
    FAR(0),

    /** Under [LocationRules.NEAR_M]. */
    CLOSE(1),

    /** Under [LocationRules.SAME_M]. */
    SAME(2);

    companion object {
        fun of(code: Int): Near = entries.firstOrNull { it.code == code } ?: FAR
    }
}

/** What sharing my location goes by (2026-12-31, hen; docs/screens/location.md). */
object LocationRules {
    /** A place the phone had already goes at once when it is younger than this. */
    const val KNOWN_FRESH_MS = 2 * 60_000L

    /** How long a first place is waited for. */
    const val FIND_MS = 10_000L

    /**
     * How long after the send a better place still replaces the one sent (2026-12-31, hen: "keep it live for a minute to
     * gain more accuracy over time"; it was ten seconds), and at most how often.
     */
    const val SHARPEN_MS = 60_000L
    const val SHARPEN_EVERY_MS = 3_000L

    /** As good as it gets: this exact, and nothing better read for this long. */
    const val GOOD_M = 5f
    const val GOOD_FOR_MS = 10_000L

    /**
     * How far they are is still said beside a location that isn't live with my place this old: this phone's place is read
     * again once it is [KNOWN_FRESH_MS] old, and the distance stays meanwhile.
     */
    const val BESIDE_MS = KNOWN_FRESH_MS + 2 * FIND_MS

    /** Share live stands in my new location's bubble this long. */
    const val OFFER_MS = 60_000L

    /** Share live's choices, and Start sharing's. */
    val KEEP_MINUTES: List<Int> = listOf(15, 60, 480)
    const val SHARE_TOO_MINUTES = 60

    /**
     * What a live share of mine can go on until besides a time (2026-12-31, hen: "until im home and until we are all
     * together"), in the order they stand: my being home, once this phone knows a home ([homeKnown]), or, there
     * already ([home]), my being back there (hen: "set end on back home when im home, it will be triggered after i leave home
     * and back home"); our being together, with [someone] else in the chat.
     */
    fun ends(homeKnown: Boolean, home: Boolean, someone: Boolean): List<ShareEnd> =
        listOfNotNull((if (home) ShareEnd.BACK_HOME else ShareEnd.HOME).takeIf { homeKnown }, ShareEnd.TOGETHER.takeIf { someone })

    /** Those for [chat] as [state] has it. */
    fun ends(state: MessagingState, chat: String): List<ShareEnd> {
        // I am one of a group's readers.
        val someone = Group.idOf(chat)?.let { id -> state.groups.any { it.id == id && it.readers.size > 1 } } ?: state.contacts.any { it.user == chat }
        return ends(state.talkSettings.homeWifi.isNotEmpty(), state.ownStatus.homeSince > 0, someone)
    }

    /** What of [offered] a live share of mine that goes on until [now] can go on until instead: the two homes are one once I am out. */
    fun instead(now: ShareEnd, offered: List<ShareEnd>): List<ShareEnd> = offered.filter { it != now && !(it.home && now.home) }

    /**
     * A share until I'm back home counts once this phone was off the home Wi-Fi this long on end: the Wi-Fi dropping for a
     * moment at home doesn't make coming back out of it.
     */
    const val LEFT_MS = 2 * 60_000L

    /** A live share can be lengthened up to this much ahead; one until I am home or we are together ends by then at the latest. */
    const val LONGEST_MS = 24 * 60 * 60_000L

    /** While I share live my place is read, and kept in my path, this often, whoever looks (2026-12-31, hen: "save it each second"). */
    const val SAVED_MS = 1_000L

    // Places go this often: every second while watched, else when I am not where the others think ([Glide.differs]), and a heartbeat.
    const val WATCHED_MS = 1_000L
    const val CHANGED_MS = 3_000L

    /** While others share and I look, my own place is read this often. */
    const val MOVING_MS = 5_000L
    const val MOVED_M = 5.0
    const val REST_MS = 60_000L

    /** Someone with the map open says so this often, and is taken to have closed it this long after the last word. */
    const val WATCH_EVERY_MS = 10_000L
    const val WATCH_FOR_MS = 15_000L

    const val NEAR_M = 100.0
    const val SAME_M = 50.0

    /** In the same place this long, a share stops by itself. */
    const val MET_MS = 2 * 60_000L

    /** A place or a "close" older than this says nothing of now: a heartbeat, and room for a slow one. */
    const val FRESH_MS = 100_000L

    /** "Close" is said again this often while it holds. */
    const val NEAR_EVERY_MS = 30_000L

    /**
     * A phone that only says how close it is, with Talk in the back, reads its place at low power and only this often while
     * everyone who shares with it is far (2026-12-31, hen: "will it drain the other phone battery if im sharing location?").
     * Less than [FRESH_MS], so its place always says something.
     */
    const val FAR_EVERY_MS = 60_000L

    /** Far from this on; and near again, with [NEAR_EVERY_MS] and GPS, from this down. */
    const val FAR_M = 1_200.0
    const val NEARING_M = 1_000.0

    /** A place vaguer than this (the rough location Android can give) says nothing of being close. */
    const val VAGUE_M = 100f

    /** Whether a [known] place may go at once, at [now]. */
    fun goesAtOnce(known: Place?, now: Long): Boolean = known != null && now - known.at < KNOWN_FRESH_MS

    /**
     * Whether [new] takes the place of [sent], in the minute after it went: clearly more exact, or I have really moved
     * ([MOVED_M] at least, and further than both can be wrong), so one who walks on leaves no old place behind.
     */
    fun better(new: Place, sent: Place): Boolean =
        sharper(new, sent) || (new.at >= sent.at && new.accuracy > 0 && Geo.metres(sent, new) > maxOf(MOVED_M, (sent.accuracy + new.accuracy).toDouble()))

    /** Whether [sent], there since [since], needs no more looking: [GOOD_M] exact, and [here], read [GOOD_FOR_MS] later, was no better. */
    fun goodEnough(sent: Place, since: Long, here: Place): Boolean = sent.accuracy > 0 && sent.accuracy <= GOOD_M && here.at - since >= GOOD_FOR_MS

    /** Whether [new] is clearly more exact than [sent], and not older. */
    fun sharper(new: Place, sent: Place): Boolean = new.at >= sent.at && new.accuracy > 0 && (sent.accuracy <= 0 || new.accuracy <= sent.accuracy * 0.8f)

    /**
     * Whether my place goes now: [last] went at [lastAt] (null: none yet), I am at [here], and [watched] says that
     * someone in the chat has the map open.
     */
    fun due(last: Place?, lastAt: Long, here: Place, watched: Boolean, now: Long): Boolean {
        if (last == null) return true
        val passed = now - lastAt
        // The clock that asks ticks each second, a little early at times.
        if (watched) return passed >= WATCHED_MS - 100
        // Standing still my place is read once a minute: one a little early isn't left for the next.
        if (passed >= REST_MS - 5_000) return true
        return passed >= CHANGED_MS - 100 && Glide.differs(last, here)
    }

    /**
     * Whether [here] is so far from [there] that a coarse place is enough, [was]: it is read so already. The nearest they
     * can be counts, by how exact both are; without my place, or not knowing how exact one is: no.
     */
    fun far(here: Place?, there: Place, was: Boolean): Boolean {
        if (here == null || here.accuracy <= 0 || there.accuracy <= 0) return false
        return Geo.metres(here, there) - here.accuracy - there.accuracy > if (was) NEARING_M else FAR_M
    }

    /** How close [a] and [b] are; null where either is too vague to say. */
    fun near(a: Place, b: Place): Near? {
        if (a.accuracy > VAGUE_M || b.accuracy > VAGUE_M) return null
        val m = Geo.metres(a, b)
        return if (m < SAME_M) Near.SAME else if (m < NEAR_M) Near.CLOSE else Near.FAR
    }

    /**
     * Whether "close" goes to a sharer: [near] now, [said] at [saidAt] (null: nothing yet). A change goes at once; while
     * close it is said again; being far is said once, only after being close.
     */
    fun sayNear(near: Near, said: Near?, saidAt: Long, now: Long): Boolean = when {
        near == Near.FAR -> said != null && said != Near.FAR
        near != said -> true
        else -> now - saidAt >= NEAR_EVERY_MS
    }

    /**
     * Whether everyone who can be told of is in one place with me: [others] is each member who shares or reports, null
     * for one whose place isn't known now. Nobody to tell of: no.
     */
    fun together(others: Collection<Near?>): Boolean = others.isNotEmpty() && others.all { it == Near.SAME }

    /** The way walked with [place] on it: a new point each 10 m, and thinned to every other one when it has over [most]. */
    fun trail(trail: List<TrailPoint>, place: Place, most: Int = TRAIL_MOST): List<TrailPoint> {
        val last = trail.lastOrNull()
        if (last != null && Geo.metres(last.latitude, last.longitude, place.latitude, place.longitude) < TRAIL_STEP_M) return trail
        // A vague fix would draw a jump there and back.
        if (last != null && place.accuracy > VAGUE_M) return trail
        val longer = trail + TrailPoint(place.latitude, place.longitude)
        return if (longer.size <= most) longer else longer.filterIndexed { i, _ -> i % 2 == 0 || i == longer.lastIndex }
    }

    /**
     * The way along a whole [path], for the open map: its points are counted from the place of [from] to both sides, so
     * those already drawn stay where they are when older places come in before them.
     */
    fun way(path: List<Place>, from: Long): DrawnWay {
        val before = path.takeWhile { it.at <= from }.asReversed().fold(emptyList<TrailPoint>()) { way, place -> trail(way, place, WAY_MOST) }.asReversed()
        val after = path.drop(path.indexOfFirst { it.at > from }.let { if (it < 0) path.size else it })
        return after.fold(DrawnWay(before, (before.size - 1).coerceAtLeast(0), from), ::on)
    }

    /** [way] with my newest [place] on it. */
    fun on(way: DrawnWay, place: Place): DrawnWay {
        val points = trail(way.points, place, WAY_MOST)
        // Thinned: half as many points before it.
        return if (points === way.points) way else way.copy(points = points, anchor = if (points.size <= way.points.size) (way.anchor + 1) / 2 else way.anchor)
    }

    /**
     * My newest message of [messages] when Share live stands in its bubble at [now]: a location sent from this phone in the
     * last minute, never live; null: none. While its menu is [open] the minute doesn't end.
     */
    fun offer(messages: List<TextMessage>, now: Long, open: Boolean = false): TextMessage? {
        val newest = messages.lastOrNull { it.outgoing } ?: return null
        val location = newest.location ?: return null
        return newest.takeIf { location.here && !location.wasLive && !it.deleted && !it.covered && (open || now < it.shownAt + OFFER_MS) }
    }

    private const val TRAIL_STEP_M = 10.0
    private const val TRAIL_MOST = 120

    /** The points of a way on the open map, out of the whole path: 10 km at every 10 m. */
    const val WAY_MOST = 1_000
}

/** Whether we are getting closer, from the distances of the last ten seconds. */
class Closing {
    private val seen = ArrayDeque<Pair<Long, Double>>()

    enum class Kind { CLOSER, APART, NEITHER }

    /** [minutes] till we meet at this speed; null when not closing, or it would be past a day. */
    data class Now(val kind: Kind, val minutes: Int?)

    /** We are [metres] apart at [now]. */
    fun at(now: Long, metres: Double): Now {
        if (seen.lastOrNull()?.let { it.first > now } == true) seen.clear()
        seen.addLast(now to metres)
        while (seen.size > 1 && now - seen.first().first > SPAN_MS) seen.removeFirst()
        val (since, first) = seen.first()
        val seconds = (now - since) / 1000.0
        if (seconds < LEAST_S) return Now(Kind.NEITHER, null)
        val speed = (first - metres) / seconds
        if (abs(speed) < SLOWEST) return Now(Kind.NEITHER, null)
        if (speed < 0) return Now(Kind.APART, null)
        val minutes = ceil(metres / speed / 60).toInt().coerceAtLeast(1)
        return Now(Kind.CLOSER, minutes.takeIf { it < 24 * 60 })
    }

    /** Someone else is looked for now. */
    fun forget() = seen.clear()

    private companion object {
        const val SPAN_MS = 10_000L
        const val LEAST_S = 3.0
        /** Slower than this (m/s) is a fix moving about, not us. */
        const val SLOWEST = 0.4
    }
}

/** Which way the phone points, from Android's rotation matrix (device to world: x east, y north, z up; rows of three). */
object Compass {
    /**
     * Degrees from magnetic north of the screen's top when the phone lies flat, and of its back when it is held up: the
     * two are one way in between, so together they hold at any tilt. [turned]: the screen's quarter turns from the
     * phone's own upright (Android's Surface rotation).
     */
    fun heading(m: FloatArray, turned: Int): Float {
        val (up, sign) = when (turned) { 1 -> 0 to 1f; 2 -> 1 to -1f; 3 -> 0 to -1f; else -> 1 to 1f }
        val east = m[up] * sign - m[2]
        val north = m[3 + up] * sign - m[5]
        return Geo.turn(kotlin.math.atan2(east.toDouble(), north.toDouble()) * 180 / kotlin.math.PI).toFloat()
    }
}
