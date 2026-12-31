package com.chencohen.ptt.location

import com.chencohen.ptt.location.meet.MeetWhy
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messaging.shownAt
import kotlin.math.ceil

// What the screens say of locations: worked out here, the apps only choose the words and draw. Every time is on the
// server's clock ([LocationState.clock] beside the phone's).

/** The bubble's title, under its map. */
enum class BubbleTitle { IM_HERE, MINE, THEIRS }

/** The line over the bubble's map (until 2026-12-31 a label on it): none, "Live · 15 min left" or "Live · until I'm home" ([Live.ends]), or "Ended at 21:31 · home" ([Ended.why]: by itself). */
sealed interface BubbleHead {
    data object None : BubbleHead
    data class Live(val left: TimeLeft, val ends: ShareEnd = ShareEnd.TIME) : BubbleHead
    data class Ended(val at: Long, val why: StopWhy = StopWhy.NONE) : BubbleHead
}

/** The bubble's second line. */
sealed interface BubbleLine {
    data object None : BubbleLine

    /** "Exact to 12 m"; [improving]: mine, just sent, and a better place still replaces it. */
    data class Exact(val metres: Int, val improving: Boolean = false) : BubbleLine

    /** Theirs, not live: "1.2 km from you · exact to 5 m" ([exact] 0: how exact isn't known). */
    data class From(val away: HowFar, val exact: Int) : BubbleLine

    /** "Stops by itself at 22:08". */
    data class StopsAt(val at: Long) : BubbleLine

    /** Mine, live, with no time: what it waits for ([ShareEnd.HOME] or [ShareEnd.TOGETHER]); [alone]: nobody else shares here, so we can't be together yet. */
    data class StopsWhen(val ends: ShareEnd, val alone: Boolean) : BubbleLine

    /** Over: "23 min · 1.2 km": how long, and how far its person went ([gone] null: not known). */
    data class Over(val length: TimeLeft, val gone: HowFar?) : BubbleLine

    /** Theirs, live: "1.2 km from you · updated now" ([away] null: my phone doesn't know where I am; [minutes] 0: now). */
    data class Away(val away: HowFar?, val minutes: Int) : BubbleLine
}

/** A location's bubble as it is now. */
data class LocationBubble(
    val title: BubbleTitle,
    val head: BubbleHead,
    val line: BubbleLine,
    /** Where its face stands: theirs glides on between two places ([Glide]). */
    val place: Place,
    val trail: List<TrailPoint>,
    val live: Boolean,
    val ended: Boolean,
) {
    /** On screen it asks where this phone is, to say how far it is ([LocationSharing.looksAt]); a live one has that already. */
    val asksMine: Boolean get() = title == BubbleTitle.THEIRS && !live && !ended

    /** With what is known once its [paths] are read. */
    fun with(paths: BubblePaths?): LocationBubble = if (line is BubbleLine.Over) copy(line = line.copy(gone = paths?.gone)) else this

    companion object {
        /** [message]'s bubble; [state]: a live share's place, and mine. Null: it holds no location. */
        fun of(message: TextMessage, state: LocationState, now: Long): LocationBubble? {
            val location = message.location ?: return null
            val share = state.shares[message.id]
            val live = location.live(now)
            val over = location.over(now)
            val place = share?.place ?: location.place
            val drawn = share?.let { Glide.of(it, now) } ?: place
            val mine = message.outgoing
            val line = when {
                live && mine && location.ends != ShareEnd.TIME -> BubbleLine.StopsWhen(location.ends, state.others(message.user, now).isEmpty())
                live && mine -> BubbleLine.StopsAt(location.until)
                over > 0 -> BubbleLine.Over(TimeLeft.lasted(over - (location.since.takeIf { it > 0 } ?: message.shownAt)), null)
                mine -> exact(place, improving = message.id in state.sharpening)
                else -> {
                    val away = (if (live) state.hereNow(now) else state.hereBeside(now))?.let { HowFar.of(Geo.metres(it, place)) }
                    if (live) BubbleLine.Away(away, ((now - (share?.heardAt ?: message.shownAt)).coerceAtLeast(0) / 60_000).toInt())
                    else if (away == null) exact(place)
                    else BubbleLine.From(away, metresOf(place))
                }
            }
            return LocationBubble(
                title = when {
                    !mine -> BubbleTitle.THEIRS
                    live || over > 0 -> BubbleTitle.MINE
                    else -> BubbleTitle.IM_HERE
                },
                head = if (live) BubbleHead.Live(TimeLeft.of(location.until - now), location.ends) else if (over > 0) BubbleHead.Ended(over, location.why) else BubbleHead.None,
                line = line,
                place = drawn,
                trail = if (location.wasLive) share?.trail ?: location.trail else emptyList(),
                live = live,
                ended = over > 0,
            )
        }

        private fun exact(place: Place, improving: Boolean = false): BubbleLine = metresOf(place).let { if (it > 0) BubbleLine.Exact(it, improving) else BubbleLine.None }

        /** How exact [place] is, in whole metres; 0: not known. */
        private fun metresOf(place: Place): Int = if (place.accuracy > 0) ceil(place.accuracy).toInt() else 0
    }
}

/** How exact a place is, for a row: "± 8 m"; [vague]: over [LocationRules.VAGUE_M], said in the warning colour. */
data class HowExact(val metres: Int, val vague: Boolean) {
    companion object {
        /** Null: no place, or its phone didn't say. */
        fun of(place: Place?): HowExact? = place?.takeIf { it.accuracy > 0 }?.let { HowExact(ceil(it.accuracy).toInt(), it.accuracy > LocationRules.VAGUE_M) }
    }
}

/**
 * The row under the chat's header while anyone in it shares live, I too (2026-12-31, hen: "show only banner with open map
 * and stop sharing or start sharing. and all the faces that share"; until then a strip of the map).
 */
data class LocationBanner(
    /** By user, the first to begin first, "" me last. */
    val sharers: List<String>,
    /** The one nearest to me, and how far; null: nobody else, or my place isn't known. */
    val nearest: Near?,
    val button: ShareButton,
) {
    data class Near(val user: String, val away: HowFar)

    /** The first [faces] of [sharers] that fit, but always me when I share and two fit. */
    fun faces(faces: Int): List<String> = when {
        faces >= sharers.size -> sharers
        faces >= 2 && sharers.last().isEmpty() -> sharers.take(faces - 1) + ""
        else -> sharers.take(faces)
    }

    companion object {
        /** Null: nobody shares there. */
        fun of(chat: String, state: LocationState, now: Long, canWrite: Boolean): LocationBanner? {
            // One face for each, also when they share from two phones: where they were heard last.
            val others = state.others(chat, now).groupBy { it.user }.map { (_, theirs) -> theirs.maxBy { it.heardAt } }
            val mine = state.shares.values.any { it.chat == chat && it.mine && it.until > now }
            if (others.isEmpty() && !mine) return null
            val here = state.hereNow(now)
            return LocationBanner(
                others.map { it.user } + if (mine) listOf("") else emptyList(),
                if (here == null) null else others.map { it.user to Geo.metres(here, it.place) }.minByOrNull { it.second }?.let { (user, metres) -> Near(user, HowFar.of(metres)) },
                ShareButton.of(chat, state, now, canWrite),
            )
        }
    }
}

/** Stop or Start sharing, on the banner and on the full map (2026-12-31, hen: "i want to be able to to stop sharing or start sharing from full screen map"). */
enum class ShareButton {
    /** I share there from this phone. */
    STOP,

    /** Live for [LocationRules.SHARE_TOO_MINUTES]. */
    START,

    /** Start was tapped: my place is being found. */
    STARTING,

    /** I can't write there, or share from another phone of mine, which alone can stop it. */
    NONE;

    companion object {
        fun of(chat: String, state: LocationState, now: Long, canWrite: Boolean): ShareButton = when {
            (state.mine[chat]?.until ?: 0) > now -> STOP
            !canWrite || state.shares.values.any { it.chat == chat && it.mine && it.until > now } -> NONE
            chat in state.finding -> STARTING
            else -> START
        }
    }
}

/** What of the banner fits its width: [faces] of those who share, [more] as "+3", Open map in [words] or as its icon, and the [line]. */
data class BannerFit(val faces: Int, val more: Int, val words: Boolean, val line: Boolean) {
    companion object {
        /**
         * The buttons stay first, then the faces, as many as fit, then the line, which stands whole or not at all. Open map is
         * its icon alone where its words would leave no room for one face. All sizes in one unit: [width] is the row's
         * without its margins, a face is [face] wide and each next one [step] further; [plus], [line], [open], [icon] and
         * [action] (0: none) are what "+3", the line and the buttons take with the room beside them.
         */
        fun of(width: Float, count: Int, face: Float, step: Float, plus: Float, line: Float, open: Float, icon: Float, action: Float): BannerFit {
            fun wide(faces: Int) = face + (faces - 1) * step + if (faces < count) plus else 0f
            val words = width - action - open >= wide(1)
            val room = width - action - if (words) open else icon
            val faces = (count downTo 1).firstOrNull { wide(it) <= room } ?: 1
            return BannerFit(faces, count - faces, words, line > 0 && faces == count && wide(faces) + line <= room)
        }
    }
}

/** Whose face in a chat's header wears the pin: everyone who shares live there now, "" me (2026-12-31, hen). */
object LocationPins {
    fun of(chat: String, state: LocationState, now: Long): Set<String> =
        state.shares.values.filter { it.chat == chat && it.until > now }.mapTo(HashSet()) { it.user }
}

/** The first row of the chat's options while I share here (until 2026-12-31 a strip over the writing box). */
data class LocationStrip(
    val left: TimeLeft,
    val until: Long,
    /** In the same place: seconds till it stops by itself; null: not now. */
    val stopsIn: Int?,
    /** What ends it; [until] is then only the latest. */
    val ends: ShareEnd = ShareEnd.TIME,
) {
    companion object {
        fun of(share: MyShare?, now: Long): LocationStrip? {
            if (share == null || share.until <= now) return null
            return LocationStrip(TimeLeft.of(share.until - now), share.until, share.stopsAt.takeIf { it > 0 }?.let { ((it - now + 999) / 1000).coerceIn(0, LocationRules.MET_MS / 1000).toInt() }, share.ends)
        }
    }
}

/**
 * What Android's notification says while I share: with whom ([chats]), how long the longest still goes, or what ends it ([ends]), and the one that
 * is about to stop by itself for being in the same place ([stopping]: its chat; [stopsIn] seconds), the soonest of them.
 * The chat itself doesn't show that countdown, so it is here, with Keep going.
 */
data class ShareNotice(val chats: List<String>, val left: TimeLeft, val until: Long, val stopping: String?, val stopsIn: Int, val ends: ShareEnd = ShareEnd.TIME) {
    companion object {
        /** Null: nothing is shared. */
        fun of(state: LocationState, now: Long): ShareNotice? {
            val shares = state.mine.values.filter { it.until > now }
            if (shares.isEmpty()) return null
            val longest = shares.maxBy { it.until }
            val until = longest.until
            val next = shares.filter { it.stopsAt > 0 }.minByOrNull { it.stopsAt }
            return ShareNotice(shares.map { it.chat }, TimeLeft.of(until - now), until, next?.chat, next?.let { LocationStrip.of(it, now)?.stopsIn } ?: 0, longest.ends)
        }
    }
}

/** A line in the chat about a share, at its time: someone came close to me, or it ended ([why]), or what happened to a meeting begun from it ([meet]). */
data class LocationNote(val id: String, val at: Long, val closeBy: String?, val why: StopWhy, val meet: MeetLine? = null) {
    /** Of its message. */
    val key: String get() = "$id/${closeBy ?: ""}" + (meet?.let { "/${it.id}/${it.kind}" } ?: "")

    companion object {
        /** [message]'s lines (the chat puts them by their time); its end once it is written ([LocationSharing] writes it as the time is up). */
        fun of(message: TextMessage): List<LocationNote> {
            val location = message.location?.takeIf { !message.deleted } ?: return emptyList()
            val over = if (location.endedAt > 0) location.over(location.endedAt) else 0L
            val meets = location.meets.flatMap { m ->
                listOfNotNull(MeetLine(m.id, MeetLine.Kind.STARTED) to m.at, if (m.endedAt > 0) MeetLine(m.id, if (m.why == MeetWhy.TOGETHER) MeetLine.Kind.TOGETHER else MeetLine.Kind.ENDED) to m.endedAt else null)
            }.map { (line, at) -> LocationNote(message.id, at, null, StopWhy.NONE, line) }
            return meets + location.close.entries.sortedBy { it.value }.map { (user, at) -> LocationNote(message.id, at, user, StopWhy.NONE) } +
                if (over > 0) listOf(LocationNote(message.id, over, null, location.why)) else emptyList()
        }
    }
}

/** What a line says of meeting [id]: the writer of its message began it, or it is over. */
data class MeetLine(val id: String, val kind: Kind) {
    enum class Kind { STARTED, TOGETHER, ENDED }
}

/** Someone on the map's card, and how they move. */
data class MapPerson(
    /** "" me. */
    val user: String,
    /** Null: they don't say where they are. */
    val place: Place?,
    val line: PersonLine,
    /** Whether their whole path is drawn; null: they don't share live, so there is none to turn on or off. */
    val path: Boolean? = null,
) {
    val exact: HowExact? get() = HowExact.of(place)
}

sealed interface PersonLine {
    /** "42 km/h · heading south-west" ([heading] null: not known). */
    data class Moving(val kmh: Int, val heading: Way?) : PersonLine
    data object Still : PersonLine

    /** Not heard of for [minutes]. */
    data class Updated(val minutes: Int) : PersonLine

    /** "Sees my location · isn't sharing theirs". */
    data object SeesMine : PersonLine

    /** Me, not sharing. */
    data object NotShared : PersonLine
}

/** What the card's big line says. */
sealed interface MapHead {
    /** Who the arrow and Navigate are for, how far, which way they are from me (degrees from north, and its word). */
    data class Toward(val user: String, val away: HowFar, val bearing: Float, val way: Way, val closing: Closing.Now) : MapHead

    /** Their place, without mine. */
    data class Place(val user: String) : MapHead

    /** They don't share, but their phone says they are close. */
    data class Close(val user: String) : MapHead

    /** Only I share: they see me. */
    data class OnlyMe(val user: String?) : MapHead

    /** Nobody shares here any more. */
    data object Nobody : MapHead
}

/** A face on the map: [user] ("" me), where, how exact, the way it went; [live] or ended or once ([SharedLocation]). */
data class MapMarker(val user: String, val place: Place, val trail: List<TrailPoint>, val live: Boolean,
    /** The point of [trail] its dots are counted from: they stay where they are while older ones come before them. */
    val anchor: Int = 0,
    /** [trail] is their whole path, drawn as a line in their colour; else the last of the way, dotted. */
    val whole: Boolean = false,
    /** Me, not sharing: my place is a dot, for my eyes only. */
    val dot: Boolean = false,
)

/**
 * The map of a chat as it is now: its faces, its card. [chosen]: whom the arrow and Navigate are for. With nobody live
 * it shows the one location [message] it was opened from.
 */
data class LocationMapView(val markers: List<MapMarker>, val people: List<MapPerson>, val head: MapHead, val chosen: String?, val target: Place?, val anyLive: Boolean) {
    /** Whose paths can be turned on and off. */
    val sharers: List<String> get() = people.filter { it.path != null }.map { it.user }

    /** Whether any path is drawn: how the button for all of them looks. */
    val anyPath: Boolean get() = people.any { it.path == true }

    companion object {
        /**
         * [others]: the chat's other people. [wanted]: the row tapped last. [closing] keeps the last ten seconds'
         * distances to the one chosen between calls: forget it when [chosen] changes. [paths]: whose whole path is drawn.
         */
        fun of(chat: String, others: List<String>, message: TextMessage?, wanted: String?, state: LocationState, now: Long, closing: Closing, paths: MapPaths = MapPaths()): LocationMapView {
            val group = com.chencohen.ptt.messaging.Group.idOf(chat) != null
            // One face for each, also when they share from two phones: where they were heard last.
            val sharing = state.others(chat, now).groupBy { it.user }.map { (_, theirs) -> theirs.maxBy { it.heardAt } }
            val mine = state.mine[chat]
            val here = state.hereNow(now) ?: mine?.let { state.shares[it.id]?.place }
            // Opened from a location that isn't live: that place too, unless its sender is on the map already.
            val old = message?.location?.takeIf { !message.deleted && !it.live(now) }
            val oldUser = if (message == null || message.outgoing) "" else message.author ?: message.user
            val oldMarker = old?.takeIf { sharing.none { s -> s.user == oldUser } }?.let { MapMarker(oldUser, it.place, it.trail, live = false) }
            val markers = listOfNotNull(oldMarker) + sharing.map { marker(it.user, Glide.of(it, now), it, state, paths) } +
                listOfNotNull(here?.takeIf { oldMarker?.user != "" }?.let { marker("", it, mine?.let { m -> state.shares[m.id] }, state, paths) })
            val theirs = markers.filter { it.user.isNotEmpty() }
            val chosen = theirs.firstOrNull { it.user == wanted } ?: theirs.firstOrNull { it.live } ?: theirs.firstOrNull()
            // My own old place opened by itself: Navigate goes back to it.
            val target = chosen?.let { c -> sharing.firstOrNull { it.user == c.user }?.place ?: c.place } ?: oldMarker?.place
            val near = mine?.near.orEmpty().filter { (u, said) -> said.near != Near.FAR && now - said.at <= LocationRules.FRESH_MS && sharing.none { it.user == u } }.keys.firstOrNull()
            val head = when {
                chosen != null && here != null -> {
                    // The numbers go by the place they sent, never by where the face glides.
                    val real = sharing.firstOrNull { it.user == chosen.user }?.place ?: chosen.place
                    val metres = Geo.metres(here, real)
                    val bearing = Geo.bearing(here, real)
                    MapHead.Toward(chosen.user, HowFar.of(metres), bearing.toFloat(), Way.of(bearing), if (chosen.live) closing.at(now, metres) else Closing.Now(Closing.Kind.NEITHER, null))
                }
                chosen != null -> MapHead.Place(chosen.user)
                near != null -> MapHead.Close(near)
                mine != null -> MapHead.OnlyMe(if (group) null else chat)
                else -> MapHead.Nobody
            }
            val rows = sharing.map { MapPerson(it.user, it.place, line(it.place, it.heardAt, now), path = paths.shows(it.user)) } +
                // One to one, the other is there even when they don't share.
                (if (!group && sharing.isEmpty() && mine != null) others.map { MapPerson(it, null, PersonLine.SeesMine) } else emptyList()) +
                listOf(MapPerson("", here, if (mine == null) PersonLine.NotShared else if (here == null) PersonLine.Still else line(here, here.at, now), path = if (mine == null) null else paths.shows("")))
            return LocationMapView(markers, rows, head, chosen?.user, target, sharing.isNotEmpty() || mine != null)
        }

        /** [user]'s face at [place], with their live [share]'s whole path, or the last of its way. */
        private fun marker(user: String, place: Place, share: LiveShare?, state: LocationState, paths: MapPaths): MapMarker {
            val whole = share != null && paths.shows(user)
            val way = share?.takeIf { whole }?.let { state.ways[it.id] }
            return MapMarker(user, place, way?.points ?: share?.trail.orEmpty(), live = share != null, anchor = way?.anchor ?: 0, whole = whole, dot = user.isEmpty() && share == null)
        }

        private fun line(place: Place, heardAt: Long, now: Long): PersonLine = when {
            now - heardAt > LocationRules.FRESH_MS -> PersonLine.Updated(((now - heardAt) / 60_000).toInt().coerceAtLeast(1))
            place.moving && place.speedKmh > 0 -> PersonLine.Moving(place.speedKmh, place.heading?.let { Way.of(it.toDouble()) })
            else -> PersonLine.Still
        }
    }
}
