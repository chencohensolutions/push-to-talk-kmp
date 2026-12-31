package com.chencohen.ptt.location.meet

import com.chencohen.ptt.location.LocationLink
import com.chencohen.ptt.location.LocationRules
import com.chencohen.ptt.location.LocationState
import com.chencohen.ptt.location.Place
import com.chencohen.ptt.location.TrailPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil

/**
 * The chats' meetings (2026-12-31, hen; docs/screens/location.md, "Meeting"): one point for everyone who shares live in a
 * chat, worked out by one phone and told to all, and each one's own way there, planned by their own phone. Part of
 * [com.chencohen.ptt.location.LocationSharing], whose state holds them ([LocationState.meets]) and whose places they go by;
 * runs where it does, one thing at a time.
 */
internal class Meetings(
    private val link: LocationLink,
    private val scope: CoroutineScope,
    private val planner: RoutePlanner,
    private val state: () -> LocationState,
    private val set: ((LocationState) -> LocationState) -> Unit,
) {
    /** My way as it was planned, whole. */
    private class Mine(val route: Route, val to: TrailPoint, val by: MoveBy, val at: Long, /** The planner knew the roads. */ val knew: Boolean)

    /** What goes on about a chat's meeting besides what the screens see. */
    private class Run {
        // Working out the point.
        var looked = 0L
        var who: Set<Pair<String, MoveBy>> = emptySet()

        /** The point is to be the best again, however near the one there is. */
        var anew = true

        /** Someone came, left or moves another way since it was looked for: looked at afresh, though someone is arriving. */
        var changed = false

        /** How far from the point everyone was when it was put there ([pointAt]: which one), or they came. */
        val began = HashMap<String, Double>()
        var pointAt = 0L

        /** The planner knew the roads as it was looked for. */
        var knew = false
        var looking: Job? = null

        // My way.
        var mine: Mine? = null
        var planning: Job? = null
        val off = OffRoute()
        val guess = MoveGuess()

        // What the chat was told: [untold] waits for a phone that is off, a beat doesn't.
        var untold = false
        var telling = false
        var toldAt = 0L
        var wayTelling = false
        var wayAt = 0L
        var wayBy: MoveBy? = null
        var lineAt = 0L
        var lineTold = 0L

        var sharing: Set<String> = emptySet()
        var together = 0L
        val saved = HashSet<Pair<String, Long>>()
    }

    private val runs = HashMap<String, Run>()

    /** Meetings that are over, so a word of theirs that comes late doesn't begin them again. */
    private val over = HashSet<String>()
    private var ticker: Job? = null

    private fun real(user: String): String = user.ifEmpty { link.me() }
    private fun local(user: String): String = if (user == link.me()) "" else user

    private fun put(m: Meeting) = set { it.copy(meets = it.meets + (m.chat to m)) }
    private fun at(chat: String): Meeting? = state().meets[chat]
    private fun on(chat: String): Meeting? = at(chat)?.takeIf { it.on }

    /** The places of who shares live in [chat], the newest of each; mine as this phone reads it. */
    private fun places(chat: String, now: Long): Map<String, Pair<Place, Long>> {
        val s = state()
        val all = s.shares.values.filter { it.chat == chat && it.until > now }.groupBy { it.user }.mapValues { (_, theirs) -> theirs.maxBy { it.heardAt }.let { it.place to it.heardAt } }
        val here = s.hereNow(now)
        return if (here != null && s.mine[chat] != null) all + ("" to (here to here.at)) else all
    }

    // ---- what is tapped ----

    /** Meet, on the map: this phone is the planner. */
    fun start(chat: String) {
        val share = state().mine[chat] ?: return
        val now = link.now()
        if (on(chat) != null || state().others(chat, now).isEmpty()) return
        runs[chat] = Run().also { it.untold = true }
        put(Meeting(link.newId(), chat, now, "", share.id, "", 0, leading = true, heardAt = now, seen = true))
        run()
    }

    /** Meet here: the point is where I hold the map, for everyone. */
    fun here(chat: String, place: TrailPoint) = move(chat, place, "")

    /** Best point again: it is the planner's to choose. */
    fun best(chat: String) = on(chat)?.point?.takeIf { it.by != null }?.let { move(chat, it.at, null) } ?: Unit

    private fun move(chat: String, place: TrailPoint, by: String?) {
        val m = on(chat) ?: return
        if (state().mine[chat] == null) return
        put(m.copy(point = MeetPoint(place, maxOf(link.now(), (m.point?.since ?: 0) + 1), (m.point?.turn ?: 0) + 1, by, roads = false)))
        val run = run(chat)
        run.untold = true
        if (by == null) run.anew = true
        tick(chat)
    }

    /** Walk or Drive. */
    fun by(chat: String, by: MoveBy) {
        put((on(chat) ?: return).copy(by = by, said = true))
        tick(chat)
    }

    /** Stop meeting: the planner's alone. */
    fun stop(chat: String) {
        if (on(chat)?.leading == true) end(chat, MeetWhy.STOPPED)
    }

    private fun end(chat: String, why: MeetWhy) {
        run(chat).untold = true
        finish((on(chat) ?: return).copy(endedAt = link.now(), why = why))
    }

    private fun finish(m: Meeting) {
        over += m.id
        put(m)
        run(m.chat).let {
            it.looking?.cancel()
            it.planning?.cancel()
        }
        note(m)
    }

    // ---- each second, and with each place of mine ----

    private fun run(chat: String): Run = runs.getOrPut(chat) { Run() }

    private fun run() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (state().meets.isNotEmpty()) {
                for (chat in state().meets.keys.toList()) tick(chat)
                delay(1_000)
            }
        }
    }

    fun tick(chat: String) {
        val m = at(chat) ?: return
        val run = run(chat)
        val now = link.now()
        if (!m.on) {
            if (run.untold) tell(chat, now)
            // "You're together" stays on the map for a moment.
            if (now - m.endedAt >= SHOWN_MS) {
                runs.remove(chat)
                set { it.copy(meets = it.meets - chat) }
            }
            return
        }
        val places = places(chat, now)
        val sharing = places.keys
        // Nobody is left to say that it ended. (Just heard of, their shares may still be coming.)
        if (sharing.isEmpty() && now - m.heardAt > 10_000) return finish(m.copy(endedAt = now, why = MeetWhy.FEW))
        val iShare = state().mine[chat] != null
        if (iShare) planner.needed()
        // Someone new hasn't what was told; whoever is new to me may be new to it all.
        if ((sharing - run.sharing).isNotEmpty()) {
            run.toldAt = 0
            run.lineTold = 0
        }
        run.sharing = sharing
        // On every phone, for whoever plans next.
        m.point?.let { point ->
            if (run.pointAt != point.since) run.began.clear()
            run.pointAt = point.since
            run.began.keys.retainAll(sharing)
            for ((user, at) in places) if (user !in run.began) run.began[user] = Lines.metres(at.first.point(), point.at)
        }
        if (m.planner in sharing && !m.seen) put(at(chat)!!.copy(seen = true))
        if (!lead(chat, places, iShare, now)) return
        if (iShare) way(chat, run, now)
        note(at(chat) ?: return)
        save(chat, run)
        tell(chat, now)
    }

    /** The planner's part, and whose it is. False: the meeting is over. */
    private fun lead(chat: String, places: Map<String, Pair<Place, Long>>, iShare: Boolean, now: Long): Boolean {
        var m = on(chat) ?: return false
        val run = run(chat)
        if (m.leading && !iShare) {
            // My share ended: the others' phones see that and go on.
            put(m.copy(leading = false, heardAt = now))
            return true
        }
        if (iShare && m.next(places.keys, places.filter { (user, place) -> user.isEmpty() || now - place.second <= LocationRules.FRESH_MS }.keys, now, ::real) == "") {
            m = m.copy(planner = "", term = m.term + 1, leading = true, heardAt = now, seen = true)
            put(m)
            run.untold = true
            run.looked = now
        }
        if (!m.leading) return true
        if (places.size < 2) {
            end(chat, MeetWhy.FEW)
            return false
        }
        val known = places.values.map { (place, heardAt) -> place.takeIf { now - heardAt <= LocationRules.FRESH_MS } }
        run.together = if (!Meeting.together(known)) 0 else run.together.takeIf { it > 0 } ?: now
        if (run.together > 0 && now - run.together >= Meeting.TOGETHER_MS) {
            end(chat, MeetWhy.TOGETHER)
            return false
        }
        look(chat, places, now)
        return true
    }

    /** Works out the point again: each minute, and when someone came, left or moves another way. */
    private fun look(chat: String, places: Map<String, Pair<Place, Long>>, now: Long) {
        val m = on(chat) ?: return
        val run = run(chat)
        if (m.point?.by != null || run.looking?.isActive == true) return
        val who = places.map { (user, at) -> Meeter(user, at.first.point(), by(m, user, at.first)) }
        val moving = who.mapTo(HashSet()) { it.user to it.by }
        if (run.who.isNotEmpty() && moving != run.who) run.changed = true
        val since = now - run.looked
        // The roads have just come: they give a better point than the straight lines did.
        if (planner.roads && !run.knew && m.point?.roads != true) run.anew = true
        if (!run.anew && since < Meeting.LOOK_MS && (moving == run.who || since < SOONEST_MS)) return
        run.looked = now
        run.who = moving
        run.knew = planner.roads
        val anew = run.anew
        run.anew = false
        val changed = run.changed
        run.changed = false
        val had = m.point
        run.looking = scope.launch {
            val found = MeetingPoint.find(who, had?.at, had?.roads == true, planner)
            if (found == null) {
                if (changed) run.changed = true
                return@launch
            }
            val after = on(chat)?.takeIf { it.id == m.id && it.leading } ?: return@launch
            // Chosen by hand meanwhile, or given back: that has its own turn.
            if (after.point != had) return@launch
            val arriving = had != null && !changed && who.any { w ->
                val now = Lines.metres(w.at, had.at)
                // (A way to the point before this one says nothing of it.)
                MeetingPoint.arriving(run.began[w.user] ?: now, now, after.ways[w.user]?.takeIf { it.lineAt >= had.since }?.metres ?: now)
            }
            // The first by the roads takes a straight line's place, wherever that was.
            val must = had == null || anew || (found.roads && !had.roads)
            if (!must && !MeetingPoint.moves(found, arriving)) return@launch
            put(after.copy(point = MeetPoint(found.point, maxOf(link.now(), (had?.since ?: 0) + 1), had?.turn ?: 0, null, found.roads)))
            run.untold = true
            tick(chat)
        }
    }

    private fun by(m: Meeting, user: String, place: Place): MoveBy =
        if (user.isEmpty()) m.by else m.ways[user]?.by ?: if ((place.speed ?: 0f) > MoveBy.FAST) MoveBy.DRIVE else MoveBy.WALK

    // ---- my way ----

    private fun way(chat: String, run: Run, now: Long) {
        var m = on(chat) ?: return
        val here = state().hereNow(now) ?: return
        if (!m.said && m.by != MoveBy.DRIVE) run.guess.at(here)?.let {
            m = m.copy(by = it)
            put(m)
        }
        val to = m.point?.at ?: return
        val mine = run.mine
        val fits = mine != null && mine.to == to && mine.by == m.by
        // Straight for want of a planner: it is asked again now and then, and as soon as it has the roads.
        val need = !fits || run.off.at(mine!!.route.line, here) || (planner.roads && !mine.route.roads && (!mine.knew || now - mine.at >= Meeting.LOOK_MS))
        if (need && run.planning?.isActive != true) {
            val by = m.by
            val id = m.id
            run.planning = scope.launch {
                val from = here.point()
                val knew = planner.roads
                val route = (if (planner.roads) planned { planner.route(from, to, by) } else null)?.takeIf { it.line.isNotEmpty() } ?: StraightPlanner.straight(from, to, by)
                if (on(chat)?.id != id) return@launch
                run.mine = Mine(route, to, by, maxOf(link.now(), (run.mine?.at ?: 0) + 1), knew)
                run.off.begin()
                run.planning = null
                tick(chat)
            }
        }
        if (mine == null || !fits) return
        // What is left, by how much of the line is: nothing is planned for that.
        val left = Lines.beside(mine.route.line, here)?.left ?: 0.0
        val whole = Lines.metres(mine.route.line)
        val part = if (whole > 0) left / whole else 0.0
        val had = m.ways[""]
        val line = had?.line?.takeIf { had.lineAt == mine.at } ?: Lines.thin(mine.route.line, MeetWayContent.POINTS)
        put(m.copy(ways = m.ways + ("" to MeetWay(mine.by, line, mine.at, mine.route.roads, mine.route.metres * part, mine.route.seconds * part, now))))
    }

    // ---- what the chat is told ----

    private fun tell(chat: String, now: Long) {
        val m = at(chat) ?: return
        val run = run(chat)
        if (!run.telling && (run.untold || (m.on && m.leading && now - run.toldAt >= Meeting.BEAT_MS))) {
            val queued = run.untold
            run.telling = true
            run.untold = false
            run.toldAt = now
            scope.launch {
                val went = link.tellMeet(chat, MeetContent.of(m, ::real), live = !queued)
                // It says all there is: the next one makes up for it.
                if (!went && queued) {
                    delay(AGAIN_MS)
                    run.untold = true
                }
                run.telling = false
            }
        }
        val way = m.ways[""] ?: return
        if (!m.on || state().mine[chat] == null || run.wayTelling || way.heardAt < now - 5_000) return
        val whole = way.lineAt != run.lineAt || now - run.lineTold >= LINE_MS
        if (!whole && way.by == run.wayBy && now - run.wayAt < WAY_MS) return
        run.wayTelling = true
        scope.launch {
            try {
                val content = MeetWayContent(m.id, way.by.code, if (whole) Polyline6.encode(way.line) else "", way.lineAt, way.roads, ceil(way.metres).toInt(), ceil(way.seconds).toInt())
                if (link.tellWay(chat, content)) {
                    run.wayAt = now
                    run.wayBy = way.by
                    if (whole) {
                        run.lineAt = way.lineAt
                        run.lineTold = now
                    }
                }
            } finally {
                run.wayTelling = false
            }
        }
    }

    // ---- from the others ----

    /** [user] of [chat] ("" another phone of mine) says how the meeting there is. */
    fun take(chat: String, user: String, content: MeetContent) {
        val now = link.now()
        val word = content.toMeeting(chat, now, ::local) ?: return
        val had = at(chat)
        if (had?.id == word.id) {
            if (!had.on) return
            val next = had.hear(word, user, now, ::real)
            // They don't know that it is another's, or where it is, by now: told again.
            if (had.leading && next.leading && (word.planner != had.planner || had.point?.over(word.point, ::real) == true)) run(chat).toldAt = 0
            // Given back to this phone to choose.
            if (next.point != had.point && next.point?.by == null && next.leading) run(chat).anew = true
            if (next == had) return
            if (next.on) put(next) else finish(next)
        } else {
            if (word.id in over || (had?.on == true && !word.on)) return
            if (had?.on == true && Meeting.first(had, word)) {
                if (had.leading) run(chat).toldAt = 0
                return
            }
            // (Over already as it is heard of: only its lines are left to say.)
            if (had?.on == true) {
                over += had.id
                unnote(had)
            }
            runs[chat]?.looking?.cancel()
            runs[chat]?.planning?.cancel()
            runs[chat] = Run().also { it.anew = false }
            if (word.on) put(word) else finish(word)
        }
        tick(chat)
        run()
    }

    /** [user]'s way in [chat] ("" me, from another phone of mine). */
    fun takeWay(chat: String, user: String, content: MeetWayContent) {
        val m = on(chat)?.takeIf { it.id == content.id } ?: return
        if (user.isEmpty() && state().mine[chat] != null) return
        val way = content.toWay(m.ways[user], link.now()) ?: return
        put(m.copy(ways = m.ways + (user to way)))
    }

    // ---- what stays ----

    /** The meeting's lines in the chat, with the message it was begun from, once that is here. */
    private fun note(m: Meeting) {
        val message = link.message(m.share)?.takeIf { it.user == m.chat && !it.deleted } ?: return
        val location = message.location ?: return
        val note = MeetNote(m.id, m.began, m.endedAt, m.why)
        if (note in location.meets) return
        link.put(message.copy(location = location.copy(meets = location.meets.filter { it.id != m.id } + note)))
        link.publish()
    }

    /** Two were begun at once, and [m] isn't the one that stayed: it never was. */
    private fun unnote(m: Meeting) {
        val message = link.message(m.share)?.takeIf { !it.deleted } ?: return
        val location = message.location?.takeIf { l -> l.meets.any { it.id == m.id } } ?: return
        link.put(message.copy(location = location.copy(meets = location.meets.filter { it.id != m.id })))
        link.publish()
    }

    /** The point and each one's route, with the paths of the shares that are in it. */
    private fun save(chat: String, run: Run) {
        val m = on(chat) ?: return
        val now = link.now()
        for (share in state().shares.values) {
            if (share.chat != chat || share.until <= now) continue
            val point = m.point?.takeIf { run.saved.add(share.id to it.since) }
            val way = m.ways[share.user]?.takeIf { it.line.isNotEmpty() && run.saved.add("way ${share.id}" to it.lineAt) }
            if (point == null && way == null) continue
            link.paths.addMeet(share.id, KeptMeet(m.id, listOfNotNull(point?.let(KeptPoint::of)), listOfNotNull(way?.let { KeptRoute(Polyline6.encode(it.line), it.lineAt, it.by.code, it.roads) })))
            if (share.id in state().paths) set { it.copy(pathMeets = it.pathMeets + (share.id to link.paths.meets(share.id))) }
        }
    }

    private fun Place.point() = TrailPoint(latitude, longitude)

    private companion object {
        const val SHOWN_MS = 60_000L

        /** Those who come and go one after the other don't each have the point worked out at once. */
        const val SOONEST_MS = 3_000L

        /** What didn't go is tried again. */
        const val AGAIN_MS = 5_000L

        /** How far I have come goes this often, and my line whole, for who came meanwhile. */
        const val WAY_MS = 10_000L
        const val LINE_MS = 30_000L
    }
}
