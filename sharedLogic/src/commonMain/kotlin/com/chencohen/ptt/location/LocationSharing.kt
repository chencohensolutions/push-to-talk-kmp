package com.chencohen.ptt.location

import com.chencohen.ptt.location.meet.KeptMeet
import com.chencohen.ptt.location.meet.MeetContent
import com.chencohen.ptt.location.meet.MeetWayContent
import com.chencohen.ptt.location.meet.Meetings
import com.chencohen.ptt.location.meet.RoutePlanner
import com.chencohen.ptt.location.meet.StraightPlanner
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.TextMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What [LocationSharing] asks of the chats around it (messaging/Messaging.kt). */
internal interface LocationLink {
    /** The server's clock, which every phone in a chat reads the same. */
    fun now(): Long
    fun clock(): Long
    fun message(id: String): TextMessage?
    fun put(message: TextMessage)
    fun publish()

    /** The messages whose live share isn't over, as kept. */
    fun live(): List<TextMessage>

    /** Paired and not blocked, or in the group. */
    fun canShare(chat: String): Boolean

    /** Whether [user] reads [chat]. */
    fun inChat(chat: String, user: String): Boolean

    /** A new message of mine with [location], kept; [deliver] sends it. */
    suspend fun create(chat: String, location: SharedLocation): TextMessage
    suspend fun deliver(id: String)

    /** Whether [id] reached the server, so that what changes in it must be told. */
    fun sent(id: String): Boolean

    /** Tells [chat] end to end, with no push; [live]: only the phones connected now. False: it didn't go. */
    suspend fun tell(chat: String, content: LocationContent, live: Boolean): Boolean
    suspend fun tellWatching(chat: String, open: Boolean)

    /** Tells [user] alone where that can be, else [chat]. */
    suspend fun tellNear(chat: String, user: String, near: NearContent): Boolean

    /** The live shares' whole paths. */
    val paths: PathBook

    /** The messages with a location that are here still, and those an Undo may bring back. */
    fun messageIds(): Set<String>

    /** To [user] alone where that can be, else in [chat]; kept for a phone that is off. False: it didn't go. */
    suspend fun askPath(chat: String, user: String, ask: PathAskContent): Boolean
    suspend fun tellPath(chat: String, user: String, path: PathContent): Boolean

    /** This phone is home (Settings › Status). */
    fun home(): Boolean

    /** What a live share in [chat] can go on until besides a time ([LocationRules.ends]). */
    fun ends(chat: String): List<ShareEnd>

    /** The two switches of Stop by itself. */
    fun stopsMet(): Boolean
    fun stopsHome(): Boolean

    /** Talk is on screen. */
    fun front(): Boolean

    /** My places go out: the connection stays open in the back ([on]), or may close. */
    suspend fun hold(on: Boolean)

    /** This user, as others know them. */
    fun me(): String
    fun newId(): String

    /** To [chat]: how its meeting is ([live]: only to the phones connected now), and my way there. False: it didn't go. */
    suspend fun tellMeet(chat: String, content: MeetContent, live: Boolean): Boolean
    suspend fun tellWay(chat: String, content: MeetWayContent): Boolean

    /** An unread location message went live: its notification says so, without a sound. */
    fun wentLive(message: TextMessage)
}

/**
 * Sharing my location (2026-12-31, hen; docs/screens/location.md): sending it, live shares out and in, the "watching"
 * and "close" signals, and stopping by itself. Runs where [com.chencohen.ptt.messaging.Messaging] does, one thing at a
 * time. A share's places live in [state]; its message keeps the last one now and then, and when it ends. Places go end to
 * end and only to phones connected now; what changes the share itself (it went live, longer, ended, a sharper place)
 * waits for a phone that is off. The whole path, a place each second, is kept here ([PathBook]) and goes to who opens the
 * map, and once it is over to everyone ([giveWhole]).
 */
internal class LocationSharing(
    private val link: LocationLink,
    private val scope: CoroutineScope,
    /** What plans the ways of a meeting. */
    planner: RoutePlanner = StraightPlanner,
) {
    private val _state = MutableStateFlow(LocationState())
    val state: StateFlow<LocationState> = _state.asStateFlow()

    /** What went out of a live share of mine: the last place and when. */
    private class Told(var place: Place? = null, var at: Long = 0, var going: Boolean = false)

    private val told = HashMap<String, Told>()

    /** When each live share's message was last kept with its place. */
    private val keptAt = HashMap<String, Long>()

    /** Who has the map open: until when, by chat and user. */
    private val watching = HashMap<Pair<String, String>, Long>()

    /** What this phone said to each sharer (by message), and when. */
    private val nearSaid = HashMap<String, NearSaid>()

    /** My shares that were away from home since they began: only then does coming home end them. */
    private val away = HashSet<String>()

    /** My shares until I'm back home: since when this phone is off the home Wi-Fi ([LocationRules.LEFT_MS]). */
    private val outSince = HashMap<String, Long>()

    /** Shares whose path was asked for from here, and when; and who is being answered. */
    private val pathAsked = HashMap<String, Long>()
    private val lookedAsked = HashSet<String>()
    private val answering = HashSet<Pair<String, String>>()
    private var swept = false

    /** The live shares asked for since the map open here was opened, or the connection came back. */
    private val mapAsked = HashSet<String>()

    /** Shares just over: their phone sends the whole path by itself, so it is asked for only later. */
    private val hoped = HashMap<String, Job>()

    /** When a piece of a share's path last came; the screens hear of it once a run of pieces is through. */
    private val pieceAt = HashMap<String, Long>()
    private val coming = HashMap<String, Job>()

    /** My shares whose whole path is on its way to the chat. */
    private val giving = HashSet<String>()

    /** What keeps the connection open in the back: my live shares ([LIVE]), and each location still getting better. */
    private val holders = HashSet<String>()

    private suspend fun hold(who: String) {
        holders += who
        link.hold(true)
    }

    private suspend fun letGo(who: String) {
        if (holders.remove(who) && holders.isEmpty()) link.hold(false)
    }

    /** Others' locations that aren't live, on screen here (their messages): they say how far they are from this phone. */
    private val looked = HashSet<String>()

    /** This phone's place is being read once for them. */
    private var asking = false
    private var asker: Job? = null

    /** Whether I stand still, when my place was last kept, and whether this phone has a motion sensor to end the rest. */
    private val stillness = Stillness()
    private var savedAt = 0L
    private var wakes = false

    private var ticker: Job? = null
    private var looker: Job? = null
    private var watcher: Job? = null
    private var ending: Job? = null
    private val telling = HashSet<Job>()

    /** The meetings of those who share live. */
    val meetings = Meetings(link, scope, planner, { _state.value }, ::set)

    private fun set(change: (LocationState) -> LocationState) {
        val next = change(_state.value)
        _state.value = next.copy(need = need(next), clock = link.clock())
        if (next.shares.values.any { !it.mine }) look()
    }

    private fun need(s: LocationState): PlaceNeed {
        val now = link.now()
        val front = link.front()
        return when {
            s.finding.isNotEmpty() || s.sharpening.isNotEmpty() || s.map != null || asking -> PlaceNeed(1_000)
            resting(s) -> PlaceNeed(LocationRules.REST_MS, rest = true)
            s.mine.isNotEmpty() -> PlaceNeed(LocationRules.SAVED_MS)
            front && s.shares.values.any { !it.mine && it.until > now } -> PlaceNeed(LocationRules.MOVING_MS)
            // In the back only while their places come (the connection is open there).
            !front -> s.shares.values.filter { !it.mine && it.until > now && now - it.heardAt < LocationRules.FRESH_MS }.let { compared ->
                if (compared.isEmpty()) PlaceNeed()
                else if (compared.all { farFrom(s, it, now) }) PlaceNeed(LocationRules.FAR_EVERY_MS, back = true, coarse = true)
                else PlaceNeed(LocationRules.NEAR_EVERY_MS, back = true)
            }
            else -> PlaceNeed()
        }
    }

    /**
     * [other] is far enough for a coarse place of mine. Never while my last word to them is that I am close: that I left is
     * said by a fine place, so a coarse one that is wrong can't say it.
     */
    private fun farFrom(s: LocationState, other: LiveShare, now: Long): Boolean =
        (nearSaid[other.id]?.near ?: Near.FAR) == Near.FAR && LocationRules.far(s.hereNow(now), other.place, was = s.need.coarse)

    /**
     * I share and stand still: my place is read once a minute, until I move. Not while anyone looks at the map or I am in a
     * meeting, nor while a share counts down in the same place, which goes by fresh places.
     */
    private fun resting(s: LocationState): Boolean =
        wakes && stillness.still && s.mine.isNotEmpty() && s.finding.isEmpty() && s.sharpening.isEmpty() && s.map == null && !asking &&
            s.mine.values.none { it.sameSince > 0 || watched(it.chat) || s.meets[it.chat]?.on == true }

    /** This phone has a sensor that says when it begins to move ([moves]); without one my place is read each second all along. */
    fun wakes(on: Boolean) {
        wakes = on
        set { it }
    }

    /** The phone's motion sensor: it moves. My place is read each second again; until now I stood where I was. */
    fun moves() {
        if (resting(_state.value)) stood()
        stillness.moves()
        set { it }
    }

    /** I stood still until now: my paths say so. */
    private fun stood() {
        val now = link.now()
        val here = _state.value.here ?: return
        for (share in _state.value.mine.values.toList()) walked(share.id, here.copy(at = now, speed = 0f, heading = null))
        savedAt = now
    }

    /** While others share, what is needed of this phone is looked at again now and then: their places stop coming, their time ends. */
    private fun look() {
        if (looker?.isActive == true) return
        looker = scope.launch {
            while (_state.value.shares.values.any { !it.mine }) {
                delay(LocationRules.NEAR_EVERY_MS)
                set { it }
            }
        }
    }

    /** Talk came on screen or left it. */
    fun frontChanged() {
        askOrStop()
        set { it }
    }

    /**
     * [id], someone's location that isn't live, is on screen here ([on]) or no more: to say how far it is this phone's place
     * is read, once, unless it is known; again only when that has grown old with one still on screen. Nothing is read
     * where location isn't allowed, and it isn't asked for (2026-12-31: with nobody live beside it, nobody read the place).
     */
    fun looksAt(id: String, on: Boolean) {
        if (if (on) looked.add(id) else looked.remove(id)) askOrStop()
    }

    private fun askOrStop() {
        if (looked.isEmpty() || !link.front()) {
            asker?.cancel()
            asker = null
            asks(false)
        } else if (asker?.isActive != true) asker = scope.launch {
            while (true) {
                if (!knownNow()) {
                    asks(true)
                    withTimeoutOrNull(LocationRules.FIND_MS) { while (!knownNow()) delay(200) }
                    asks(false)
                }
                // Known until then; not found, not tried again sooner.
                val now = link.now()
                delay(if (knownNow()) (_state.value.here?.at ?: now) + LocationRules.KNOWN_FRESH_MS - now else LocationRules.KNOWN_FRESH_MS)
            }
        }
    }

    private fun knownNow() = LocationRules.goesAtOnce(_state.value.here, link.now())

    private fun asks(now: Boolean) {
        if (asking == now) return
        asking = now
        set { it }
    }

    // ---- sending ----

    /** Location in +'s tray ([liveMinutes] 0), or Start sharing: sends where this phone is, live for [liveMinutes]. */
    suspend fun send(chat: String, liveMinutes: Int): LocationSend {
        if (chat in _state.value.mine) return LocationSend.LIVE_ALREADY
        if (chat in _state.value.finding || !link.canShare(chat)) return LocationSend.NOT_SENT
        set { it.copy(finding = it.finding + chat) }
        var id: String? = null
        try {
            val first = withTimeoutOrNull(LocationRules.FIND_MS) {
                while (!LocationRules.goesAtOnce(_state.value.here, link.now())) delay(200)
                _state.value.here
            } ?: return LocationSend.NOT_FOUND
            val now = link.now()
            val location = if (liveMinutes > 0) SharedLocation(first, now + liveMinutes * 60_000L, now, trail = LocationRules.trail(emptyList(), first), here = true) else SharedLocation(first, here = true)
            id = link.create(chat, location).id
            if (liveMinutes > 0) begin(id)
        } finally {
            val new = id
            set { it.copy(finding = it.finding - chat, sharpening = if (new == null || liveMinutes > 0) it.sharpening else it.sharpening + new) }
        }
        val sent = id
        scope.launch { link.deliver(sent) }
        if (liveMinutes <= 0) scope.launch {
            try {
                hold(sent)
                sharpen(sent)
            } finally {
                set { it.copy(sharpening = it.sharpening - sent) }
            }
            // The place it stays with, kept for the phones that are off; the ones before went only to those connected.
            withTimeoutOrNull(15_000) { tellNow(sent) }
            letGo(sent)
        }
        return LocationSend.SENT
    }

    /**
     * For a minute a better fix takes the sent one's place, in the same message, with the app off the screen too. It stops
     * sooner once it is as good as it gets, when the message goes live (its places go by themselves then) or is deleted.
     */
    private suspend fun sharpen(id: String) {
        val began = link.now()
        var since = began
        var went = 0L
        while (link.now() - began < LocationRules.SHARPEN_MS) {
            delay(1_000)
            val message = link.message(id)?.takeIf { !it.deleted } ?: return
            val location = message.location?.takeIf { !it.wasLive } ?: return
            val here = _state.value.here ?: continue
            val now = link.now()
            if (LocationRules.better(here, location.place)) {
                if (now - went < LocationRules.SHARPEN_EVERY_MS) continue
                went = now
                since = now
                val changed = location.copy(place = here, untold = true)
                link.put(message.copy(location = changed))
                link.publish()
                if (link.sent(id)) scope.launch { link.tell(message.user, LocationContent.of(changed, id), live = true) }
            } else if (LocationRules.goodEnough(location.place, since, here)) return
        }
    }

    /** Changes my message [id]'s location, and tells the chat once the message itself is there. */
    private fun change(id: String, how: (SharedLocation) -> SharedLocation) {
        val message = link.message(id) ?: return
        val location = message.location ?: return
        link.put(message.copy(location = how(location).copy(untold = true)))
        link.publish()
        catchUp(id)
    }

    fun catchUp(id: String) {
        val job = scope.launch {
            tellNow(id)
            if (id in link.paths.owed()) giveWhole(id)
        }
        telling += job
        job.invokeOnCompletion { telling -= job }
    }

    /** Tells the chat of my message [id] as it is now, if it doesn't know; not sent yet, the message says it itself. */
    private suspend fun tellNow(id: String) {
        val message = link.message(id)?.takeIf { !it.deleted } ?: return
        val location = message.location?.takeIf { it.untold } ?: return
        if (!link.sent(id) || !link.tell(message.user, LocationContent.of(location, id), live = false)) return
        val after = link.message(id) ?: return
        // Changed again meanwhile: that is told by its own turn.
        if (after.location?.copy(close = location.close, meets = location.meets, left = location.left) == location) link.put(after.copy(location = after.location.copy(untold = false)))
    }

    /** Connected: what the chats weren't told while away. */
    suspend fun connected(messages: List<TextMessage>) {
        for (m in messages) if (m.outgoing && m.location?.untold == true) tellNow(m.id)
        mapAsked.clear()
        _state.value.map?.let {
            link.tellWatching(it, true)
            askForMap(it)
        }
        askPaths(_state.value.paths.keys)
        for (id in link.paths.owed()) giveWhole(id)
    }

    // ---- my live share ----

    /** Share live, in my message [id]: it is live from now for [minutes]. */
    fun keep(id: String, minutes: Int) = keep(id, minutes * 60_000L, ShareEnd.TIME)

    /** Share live until I am home or back there, or we are together ([ends]). */
    fun keepUntil(id: String, ends: ShareEnd) {
        val message = link.message(id) ?: return
        keep(id, LocationRules.LONGEST_MS, asOffered(message.user, ends) ?: return)
    }

    /** [ends] as it can be in [chat] now; null: it can't (home meanwhile, say). Out of the house before "until I'm back home" was tapped, it is until I'm home. */
    private fun asOffered(chat: String, ends: ShareEnd): ShareEnd? {
        val offered = link.ends(chat)
        return if (ends in offered) ends else ShareEnd.HOME.takeIf { ends == ShareEnd.BACK_HOME && it in offered }
    }

    private fun keep(id: String, length: Long, ends: ShareEnd) {
        val message = link.message(id)?.takeIf { it.outgoing && !it.deleted } ?: return
        val location = message.location?.takeIf { it.here && !it.wasLive } ?: return
        if (message.user in _state.value.mine || !link.canShare(message.user)) return
        val now = link.now()
        val place = _state.value.hereNow(now) ?: location.place
        walked(id, location.place)
        change(id) { it.copy(place = place, until = now + length, since = now, ends = ends, trail = LocationRules.trail(LocationRules.trail(emptyList(), location.place), place)) }
        begin(id)
    }

    private fun begin(id: String) {
        val message = link.message(id) ?: return
        val location = message.location ?: return
        val now = link.now()
        told[id] = Told()
        keptAt[id] = now
        walked(id, location.place)
        if (!link.home()) away += id
        set {
            it.copy(
                mine = it.mine + (message.user to MyShare(id, message.user, location.since, location.until, ends = location.ends)),
                shares = it.shares + (id to LiveShare(id, message.user, "", location.place, location.until, location.since, location.trail, now)),
            )
        }
        run()
    }

    /** +15 min, +1 hour on the sheet of my live location. */
    fun extend(chat: String, minutes: Int) {
        // One that doesn't go by time has none to add to.
        val share = _state.value.mine[chat]?.takeIf { it.ends == ShareEnd.TIME } ?: return
        val until = minOf(share.until + minutes * 60_000L, link.now() + LocationRules.LONGEST_MS)
        if (until <= share.until) return
        goesOn(share.copy(until = until))
    }

    /** My live share in [chat] goes on until I am home, or we are together ([ends]), instead of what it did. */
    fun runUntil(chat: String, ends: ShareEnd) {
        val share = _state.value.mine[chat] ?: return
        val end = asOffered(chat, ends)?.takeIf { it != share.ends } ?: return
        goesOn(share.copy(until = link.now() + LocationRules.LONGEST_MS, ends = end, sameSince = 0, keepGoing = false))
    }

    /** [share] of mine as it goes on from now, told to the chat. */
    private fun goesOn(share: MyShare) {
        val until = share.until
        change(share.id) { it.copy(until = until, ends = share.ends, left = it.left && it.ends == share.ends) }
        set { s ->
            s.copy(
                mine = s.mine + (share.chat to share),
                shares = s.shares[share.id]?.let { s.shares + (share.id to it.copy(until = until)) } ?: s.shares,
            )
        }
    }

    /** Stop, wherever it is tapped. */
    fun stop(chat: String) = end(chat, StopWhy.NONE)

    fun stopAll() = _state.value.mine.keys.toList().forEach(::stop)

    /** Keep going: being in the same place doesn't stop this share any more; one until we are together, not till we parted ([tick]). */
    fun keepGoing(chat: String) = set { s -> s.mine[chat]?.let { s.copy(mine = s.mine + (chat to it.copy(keepGoing = true, sameSince = 0))) } ?: s }

    private fun end(chat: String, why: StopWhy) {
        val share = _state.value.mine[chat] ?: return
        if (resting(_state.value)) stood()
        val last = _state.value.shares[share.id]
        val now = link.now()
        drop(chat)
        link.paths.setOwed(share.id, true)
        change(share.id) { it.copy(place = last?.place ?: it.place, trail = last?.trail ?: it.trail, until = share.until, endedAt = minOf(now, share.until), why = why) }
    }

    /** My share in [chat] is no more here; nothing is said. */
    private fun drop(chat: String) {
        val share = _state.value.mine[chat] ?: return
        told.remove(share.id)
        keptAt.remove(share.id)
        away.remove(share.id)
        outSince.remove(share.id)
        link.paths.save(share.id)
        set { it.copy(mine = it.mine - chat, shares = it.shares - share.id) }
    }

    private fun run() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            hold(LIVE)
            while (_state.value.mine.isNotEmpty()) {
                for (chat in _state.value.mine.keys.toList()) tick(chat)
                if (_state.value.mine.isNotEmpty()) delay(1_000)
            }
            // The word that it ended goes before the connection may close.
            withTimeoutOrNull(15_000) { telling.toList().forEach { it.join() } }
            if (_state.value.mine.isEmpty()) letGo(LIVE)
        }.also { job ->
            // One begun while the last one was letting go.
            job.invokeOnCompletion { if (it == null && _state.value.mine.isNotEmpty()) scope.launch { run() } }
        }
    }

    private fun tick(chat: String) {
        val share = _state.value.mine[chat] ?: return
        val now = link.now()
        val message = link.message(share.id)
        // Deleted: everyone's bubble went with it.
        if (message == null || message.deleted) return drop(chat)
        if (now >= share.until || !link.canShare(chat)) return end(chat, StopWhy.NONE)
        if (!link.home()) away += share.id
        else when (share.ends) {
            ShareEnd.TIME -> link.stopsHome() && share.id in away
            ShareEnd.HOME -> true
            ShareEnd.BACK_HOME -> message.location?.left == true
            ShareEnd.TOGETHER -> false
        }.let { if (it) return end(chat, StopWhy.HOME) }
        if (share.ends == ShareEnd.BACK_HOME) leaves(message, now)
        // The switches are for shares that go by time; one with an end of its own has only that, whatever they say.
        val counts = if (share.ends == ShareEnd.TIME) link.stopsMet() else share.ends == ShareEnd.TOGETHER
        val near = if (counts) closeness(share, now) else emptyList()
        // Until we are together, Keep going is for this time only: once one of us was away, it counts again.
        val going = share.keepGoing && !(share.ends == ShareEnd.TOGETHER && Near.FAR in near)
        val same = counts && !going && LocationRules.together(near)
        val since = if (!same) 0L else maxOf(share.sameSince.takeIf { it > 0 } ?: now, quietSince(share, now))
        if (same && now - since >= LocationRules.MET_MS) return end(chat, StopWhy.MET)
        // Looked at again each second: whoever closed the map stops counting ([need]).
        set { s -> s.mine[chat]?.let { s.copy(mine = s.mine + (chat to it.copy(sameSince = since, keepGoing = going))) } ?: s }
        sendPlace(share, now)
        link.paths.save(share.id, now)
        if (now - (keptAt[share.id] ?: 0) >= LocationRules.REST_MS) keepPlace(share.id, now)
    }

    /** [message]'s share goes on until I'm back home: out for long enough, that is kept with it, through a restart too. */
    private fun leaves(message: TextMessage, now: Long) {
        val location = message.location?.takeIf { !it.left } ?: return
        if (link.home()) outSince.remove(message.id)
        else if (now - outSince.getOrPut(message.id) { now } >= LocationRules.LEFT_MS) {
            link.put(message.copy(location = location.copy(left = true)))
            link.publish()
        }
    }

    /**
     * How close each member who shares here or whose phone reports is; null for one who shares and whose place isn't known
     * now. Who does neither isn't in it: nothing is known of them. Until we are all together too (2026-12-31, hen: only
     * those who shared counted before).
     */
    private fun closeness(share: MyShare, now: Long): List<Near?> {
        val s = _state.value
        val here = s.hereNow(now)
        val sharing = s.others(share.chat, now)
        val names = sharing.mapTo(HashSet()) { it.user }
        return sharing.map { o -> if (here == null || now - o.heardAt > LocationRules.FRESH_MS) null else LocationRules.near(here, o.place) } +
            share.reports(now).filterKeys { it !in names }.values
    }

    /**
     * Until we are all together, someone whose phone said "close" and then went quiet has the 2 minutes begin again, from
     * when their word went stale: they may have left. After that they are unknown, as who never reported, so a phone that
     * was put away doesn't hold the share up for good. 0: nobody went quiet.
     */
    private fun quietSince(share: MyShare, now: Long): Long {
        if (share.ends != ShareEnd.TOGETHER) return 0L
        val names = _state.value.others(share.chat, now).mapTo(HashSet()) { it.user }
        return share.near.filter { (user, said) -> user !in names && said.near != Near.FAR && now - said.at > LocationRules.FRESH_MS }
            .maxOfOrNull { it.value.at + LocationRules.FRESH_MS } ?: 0L
    }

    /** Whether someone in [chat] has the map open, I too. */
    private fun watched(chat: String): Boolean {
        val now = link.now()
        return _state.value.map == chat || watching.any { (at, until) -> at.first == chat && until > now }
    }

    private fun sendPlace(share: MyShare, now: Long) {
        val place = _state.value.shares[share.id]?.place ?: return
        val told = told[share.id] ?: return
        if (told.going || !link.sent(share.id) || !LocationRules.due(told.place, told.at, place, watched(share.chat), now)) return
        told.going = true
        scope.launch {
            try {
                val shared = SharedLocation(place, share.until, share.since, ends = share.ends)
                if (link.tell(share.chat, LocationContent.of(shared, share.id), live = true)) {
                    told.place = place
                    told.at = now
                }
            } finally {
                told.going = false
            }
        }
    }

    /** [chat] is looked at by someone who came to it: my place goes to them now. */
    fun wanted(chat: String) {
        val share = _state.value.mine[chat] ?: return
        val now = link.now()
        told[share.id]?.let { if (now - it.at >= LocationRules.WATCHED_MS) it.place = null }
        sendPlace(share, now)
    }

    /** The place of a live share is kept with its message now and then, for the bubble after a restart. */
    private fun keepPlace(id: String, now: Long) {
        val live = _state.value.shares[id] ?: return
        val message = link.message(id) ?: return
        val location = message.location ?: return
        keptAt[id] = now
        if (location.place == live.place) return
        link.put(message.copy(location = location.copy(place = live.place, trail = live.trail)))
        link.publish()
    }

    // ---- this phone's place ----

    /** Where this phone is, as the platform just [read] it. */
    fun here(read: Place) {
        val had = _state.value.here
        if (had != null && read.at < had.at) return
        val now = link.now()
        val rested = resting(_state.value)
        stillness.take(read, slow = rested)
        val rests = rested && stillness.still
        // Read at low power it is vaguer than the one I came to rest with, and says only that I am there still.
        val place = if (rests && had != null && had.accuracy > 0 && (read.accuracy <= 0 || read.accuracy >= had.accuracy)) had.copy(at = read.at, speed = 0f, heading = null) else read
        set { s ->
            val ids = s.mine.values.mapTo(HashSet()) { it.id }
            s.copy(here = place, shares = if (ids.isEmpty()) s.shares else s.shares.mapValues { (id, o) -> if (id in ids) o.copy(place = place, trail = LocationRules.trail(o.trail, place), heardAt = now) else o })
        }
        // Each fix, also those that don't go out: this phone has the path whole. Resting, one a minute, though other apps' come between.
        if (!rests || place.at - savedAt >= LocationRules.REST_MS - 5_000) {
            for (share in _state.value.mine.values.toList()) walked(share.id, place)
            savedAt = place.at
        }
        sayNear()
        // Now, not at the next second: a phone asleep in a pocket wakes for its place alone.
        for (chat in _state.value.mine.keys.toList()) tick(chat)
        for (chat in _state.value.meets.keys.toList()) if (chat in _state.value.mine) meetings.tick(chat)
    }

    /** Tells those who share with me, and whom I don't share with, how close I am: only that. */
    private fun sayNear() {
        val s = _state.value
        val now = link.now()
        val here = s.here?.takeIf { now - it.at < LocationRules.FRESH_MS } ?: return
        for (o in s.shares.values) {
            if (o.mine || o.until <= now || o.chat in s.mine || now - o.heardAt > LocationRules.FRESH_MS) continue
            val near = LocationRules.near(here, o.place) ?: continue
            val said = nearSaid[o.id]
            if (!LocationRules.sayNear(near, said?.near, said?.at ?: 0, now)) continue
            val saying = NearSaid(near, now)
            nearSaid[o.id] = saying
            scope.launch {
                // Didn't go: said again with their next place.
                if (!link.tellNear(o.chat, o.user, NearContent(o.id, near.code)) && nearSaid[o.id] === saying) if (said != null) nearSaid[o.id] = said else nearSaid.remove(o.id)
            }
        }
    }

    // ---- the map ----

    /** The map of [chat] is on screen here (null: closed): whoever shares there sends each second meanwhile. */
    fun mapOpen(chat: String?) {
        val was = _state.value.map
        if (was == chat) return
        watcher?.cancel()
        mapAsked.clear()
        set { it.copy(map = chat, ways = emptyMap()) }
        if (was != null) scope.launch { link.tellWatching(was, false) }
        if (chat != null) watcher = scope.launch {
            while (true) {
                // Where they are now first; the way they came follows.
                link.tellWatching(chat, true)
                for (id in _state.value.shares.values.filter { it.chat == chat }.map { it.id }) if (id !in _state.value.ways) drawWay(id)
                askForMap(chat)
                delay(LocationRules.WATCH_EVERY_MS)
            }
        }
    }

    /** The live shares on [chat]'s open map: what this phone lacks of their paths, once; one just asked for waits for the next turn. */
    private suspend fun askForMap(chat: String) {
        mapAsked += askPaths(_state.value.shares.values.filter { it.chat == chat && it.id !in mapAsked }.map { it.id })
    }

    /** The way of live share [id] is drawn from its whole path while its chat's map is open. */
    private fun drawWay(id: String) {
        if (_state.value.map == null || _state.value.shares[id]?.chat != _state.value.map) return
        val path = link.paths.path(id)
        val way = LocationRules.way(path, _state.value.ways[id]?.from ?: path.lastOrNull()?.at ?: return)
        set { it.copy(ways = it.ways + (id to way)) }
    }

    // ---- the whole paths ----

    /** Another place of share [id]: kept, all of it, and shown where its path is on screen. */
    private fun walked(id: String, place: Place) {
        val mine = _state.value.mine.values.any { it.id == id }
        link.paths.add(id, place, if (mine) link.now() else null)
        _state.value.ways[id]?.let { way ->
            if (place.at < (_state.value.shares[id]?.place?.at ?: 0)) drawWay(id)
            else set { it.copy(ways = it.ways + (id to LocationRules.on(way, place))) }
        }
        val shown = _state.value.paths[id] ?: return
        val last = shown.lastOrNull()
        if (last == null || place.at > last.at) set { it.copy(paths = it.paths + (id to shown + place)) }
        else if (place.at < last.at) set { it.copy(paths = it.paths + (id to link.paths.path(id))) }
    }

    /** The paths of [ids] are on screen here; those of other phones are asked for what this one lacks. */
    suspend fun showPaths(ids: Set<String>) {
        set { s -> s.copy(paths = ids.associateWith { s.paths[it] ?: link.paths.path(it) }, pathMeets = ids.associateWith(link.paths::meets)) }
        askPaths(ids)
    }

    /** All of [id]'s path that is kept here: tens of thousands of places at most. */
    fun path(id: String): List<Place> = link.paths.path(id)

    /** What is kept of the meetings it was in. */
    fun meets(id: String): List<KeptMeet> = link.paths.meets(id)

    /** Ended bubbles with the paths of [ids] are on screen: what is lacking is asked for, once while Talk runs, as a chat is scrolled past many. */
    suspend fun lookAtPaths(ids: Set<String>) {
        askPaths(ids - lookedAsked)
        ids.filterTo(lookedAsked) { it in pathAsked }
    }

    /**
     * A phone that was off, or came late, hasn't the places that went meanwhile, and none has those that weren't worth
     * sending live. The phone that shared has them all: it is asked for what came after the last time this one was
     * whole. It answers when it can, also after it was off. The ones asked for now are returned.
     */
    private suspend fun askPaths(ids: Collection<String>): Set<String> {
        val asked = HashSet<String>()
        for (id in ids) {
            val message = link.message(id)?.takeIf { !it.deleted } ?: continue
            val location = message.location?.takeIf { it.wasLive && !it.here } ?: continue
            val now = link.now()
            val whole = link.paths.wholeTo(id)
            val over = location.over(now)
            if (over > 0 && whole >= over) continue
            // Just over: it comes by itself.
            if (over > 0 && now < maxOf(over, pieceAt[id] ?: 0) + COMES_MS) {
                hope(id, over)
                continue
            }
            if (now - (pathAsked[id] ?: -ASK_EVERY_MS) < ASK_EVERY_MS) continue
            pathAsked[id] = now
            // Mine from another phone of mine: it hears what goes to the chat.
            val user = if (message.outgoing) "" else message.author ?: message.user
            if (link.askPath(message.user, user, PathAskContent(id, whole))) asked += id else pathAsked.remove(id)
        }
        return asked
    }

    /** Share [id] ended at [over] a moment ago: its path is asked for only if it doesn't come (its phone went off, or is an older app). */
    private fun hope(id: String, over: Long) {
        if (hoped[id]?.isActive == true) return
        hoped[id] = scope.launch {
            while (true) {
                val left = maxOf(over, pieceAt[id] ?: 0) + COMES_MS - link.now()
                if (left <= 0) break
                delay(left)
            }
            hoped.remove(id)
            askPaths(setOf(id))
        }
    }

    /** [user] (or another phone of mine: [mine]) lacks some of the path of a share this phone made. */
    fun takePathAsk(user: String, mine: Boolean, ask: PathAskContent) {
        val message = link.message(ask.id)?.takeIf { it.outgoing && !it.deleted } ?: return
        val location = message.location?.takeIf { it.here && it.wasLive } ?: return
        if (!mine && !link.inChat(message.user, user)) return
        val key = ask.id to user
        if (!answering.add(key)) return
        scope.launch {
            try {
                // The newest first: their map shows how I came here, and then from further and further back.
                sendPath(message.user, if (mine) "" else user, ask.id, ask.after, location.over(link.now()), newestFirst = true)
            } finally {
                answering -= key
            }
        }
    }

    /**
     * What came after [from] of the path of my share [id], over at [over] (0: live), in pieces: to [user], or ("") to
     * everyone in [chat]. False: not all of it went.
     */
    private suspend fun sendPath(chat: String, user: String, id: String, from: Long, over: Long, newestFirst: Boolean = false): Boolean {
        // One to one, what goes to them goes to the whole chat.
        val everyone = user.isEmpty() || Group.idOf(chat) == null
        var pieces = link.paths.path(id).filter { it.at > from }.chunked(IN_MESSAGE).ifEmpty { listOf(emptyList()) }.let { all ->
            var after = from
            all.mapIndexed { i, piece ->
                val last = piece.lastOrNull()?.at ?: after
                // Over, there is nothing more to ask for after this.
                val upTo = if (i < all.lastIndex) last else maxOf(last, over)
                PathContent(id, after, upTo, PlacesContent.of(piece)).also { after = upTo }
            }
        }
        val whole = pieces.last().upTo
        if (newestFirst) pieces = pieces.asReversed()
        for ((i, piece) in pieces.withIndex()) {
            if (!link.tellPath(chat, user, if (i == 0) piece.copy(meets = link.paths.meets(id)) else piece)) return false
            if (everyone) given(id, piece.after, if (i == pieces.lastIndex) whole else piece.upTo)
            // Deleted for everyone meanwhile.
            if (link.message(id)?.deleted == true) return false
        }
        return true
    }

    /** Everyone in the chat was sent my share [id]'s path after [from] until [to]. */
    private fun given(id: String, from: Long, to: Long) {
        val given = link.paths.givenTo(id)
        if (from <= given && to > given) link.paths.setGivenTo(id, to)
    }

    /**
     * My share [id] is over (2026-12-31, hen: "when ending the sharing the path should be updated"): everyone in the chat is
     * sent what they weren't yet of its path, with no asking; a phone that is off gets it from the server's queue. What
     * doesn't go now stays owed, over a restart too, until the next connection.
     */
    private suspend fun giveWhole(id: String) {
        val message = link.message(id)?.takeIf { it.outgoing && !it.deleted } ?: return
        val over = message.location?.takeIf { it.here }?.over(link.now()) ?: 0
        if (over == 0L || !link.canShare(message.user)) return link.paths.setOwed(id, false)
        if (!link.sent(id) || !giving.add(id)) return
        try {
            if (sendPath(message.user, "", id, link.paths.givenTo(id), over)) link.paths.setOwed(id, false)
        } finally {
            giving -= id
        }
    }

    /** Some of the path of [user]'s share ([mine]: from another phone of mine), from the phone that made it. */
    fun takePath(user: String, mine: Boolean, content: PathContent) {
        val message = link.message(content.id)?.takeIf { it.outgoing == mine && !it.deleted } ?: return
        if (!mine && (message.author ?: message.user) != user) return
        if (message.location?.let { it.wasLive && !it.here } != true) return
        val places = content.places.toPlaces()
        link.paths.merge(content.id, places)
        link.paths.addMeets(content.id, content.meets)
        pieceAt[content.id] = link.now()
        link.paths.came(content.id, content.after, content.upTo)
        if (places.isNotEmpty() || content.meets.isNotEmpty()) came(content.id)
    }

    /** More of [id]'s path is here: whatever shows it is drawn anew, once for pieces that come one after the other. */
    private fun came(id: String) {
        if (coming[id]?.isActive == true) return
        coming[id] = scope.launch {
            delay(CAME_MS)
            coming.remove(id)
            set { it.copy(pathsCame = it.pathsCame + (id to (it.pathsCame[id] ?: 0) + 1)) }
            if (id in _state.value.paths) set { it.copy(paths = it.paths + (id to link.paths.path(id)), pathMeets = it.pathMeets + (id to link.paths.meets(id))) }
            drawWay(id)
        }
    }

    // ---- from the others ----

    /** [user] of [chat] has its map open, or closed it. */
    fun takeWatching(chat: String, user: String, open: Boolean) {
        val key = chat to user
        val now = link.now()
        val had = (watching[key] ?: 0) > now
        if (open) watching[key] = now + LocationRules.WATCH_FOR_MS else watching.remove(key)
        set { it }
        if (open && !had) wanted(chat)
    }

    /** [user] says how close they are to my share. */
    fun takeNear(user: String, content: NearContent) {
        val share = _state.value.mine.values.firstOrNull { it.id == content.id && link.inChat(it.chat, user) } ?: return
        val chat = share.chat
        val near = Near.of(content.near)
        val now = link.now()
        set { it.copy(mine = it.mine + (chat to share.copy(near = share.near + (user to NearSaid(near, now))))) }
        if (near == Near.FAR) return
        val message = link.message(share.id) ?: return
        val location = message.location ?: return
        // A line in the chat, once.
        if (user in location.close) return
        link.put(message.copy(location = location.copy(close = location.close + (user to now))))
        link.publish()
    }

    /** A location message came, or was found kept: live, it is followed. */
    fun note(message: TextMessage) {
        val location = message.location ?: return
        val now = link.now()
        if (message.deleted || !location.live(now)) return
        set {
            it.copy(
                shares = it.shares + (message.id to LiveShare(message.id, message.user, if (message.outgoing) "" else (message.author ?: message.user), location.place, location.until, location.since, location.trail.ifEmpty { LocationRules.trail(emptyList(), location.place) }, now)),
            )
        }
        keptAt[message.id] = now
        if (!location.here) walked(message.id, location.place)
        endInTime()
        sayNear()
    }

    /** Message [LocationContent.id] of [chat] as its sender has it now; [author]: whose, in a group; [mine]: from another phone of this user's. */
    fun take(chat: String, author: String?, mine: Boolean, content: LocationContent) {
        val message = link.message(content.id)?.takeIf { it.user == chat && it.outgoing == mine && !it.deleted } ?: return
        if (author != null && !mine && message.author != author) return
        val location = message.location ?: return
        // This phone's own share, or one that is over: nobody else moves it.
        if (location.here || location.endedAt > 0) return
        val now = link.now()
        val place = content.spot.toPlace() ?: return
        if (content.until > 0) walked(content.id, place)
        val had = _state.value.shares[content.id]
        // One that comes late, behind a newer: only its place is old.
        val newest = had?.place ?: location.place
        val at = if (place.at >= newest.at) place else newest
        val until = if (content.until > 0) maxOf(location.until, minOf(content.until, now + LocationRules.LONGEST_MS)) else location.until
        val ends = if (content.until > 0) content.end else location.ends
        val since = if (location.since > 0) location.since else content.since
        val trail = if (until > 0) LocationRules.trail(had?.trail ?: LocationRules.trail(location.trail, location.place), at) else emptyList()
        if (content.endedAt > 0) {
            forget(content.id)
            link.put(message.copy(location = location.copy(place = at, until = until, since = since, endedAt = content.endedAt, why = StopWhy.of(content.why), trail = trail, ends = ends)))
            link.publish()
            if (StopWhy.of(content.why) == StopWhy.MET && !mine) metToo(chat)
            return
        }
        val live = until > now
        if (live) set { it.copy(shares = it.shares + (content.id to LiveShare(content.id, chat, if (mine) "" else author ?: chat, at, until, since, trail, now))) }
        val wasLive = location.wasLive
        if (until != location.until || ends != location.ends || !live || now - (keptAt[content.id] ?: 0) >= LocationRules.REST_MS) {
            val updated = message.copy(location = location.copy(place = at, until = until, since = since, trail = trail, ends = ends))
            link.put(updated)
            link.publish()
            keptAt[content.id] = now
            if (live && !wasLive && !mine && !message.read) link.wentLive(updated)
        }
        if (live) endInTime()
        sayNear()
    }

    /** Their share stopped because we met: mine would a second later, but they no longer say where they are. */
    private fun metToo(chat: String) {
        val share = _state.value.mine[chat] ?: return
        if (share.sameSince > 0 && _state.value.others(chat, link.now()).isEmpty()) end(chat, StopWhy.MET)
    }

    private fun forget(id: String) {
        nearSaid.remove(id)
        keptAt.remove(id)
        set { it.copy(shares = it.shares - id) }
    }

    /** Message [id] was deleted. */
    fun gone(id: String) {
        val mine = _state.value.mine.values.firstOrNull { it.id == id }
        if (mine != null) drop(mine.chat) else if (id in _state.value.shares) forget(id)
    }

    /** My message [id] goes from this phone only: if it was live, the others are told that it ended. */
    fun goneForMe(id: String) {
        val share = _state.value.mine.values.firstOrNull { it.id == id } ?: return gone(id)
        val location = link.message(id)?.location
        val last = _state.value.shares[id]?.place
        val now = link.now()
        drop(share.chat)
        if (location == null) return
        val over = location.copy(place = last ?: location.place, endedAt = minOf(now, share.until))
        val job = scope.launch {
            // Its path is here until Undo has passed; once only, as its message is gone.
            if (link.tell(share.chat, LocationContent.of(over, id), live = false) && link.paths.path(id).isNotEmpty()) sendPath(share.chat, "", id, link.paths.givenTo(id), over.endedAt)
        }
        telling += job
        job.invokeOnCompletion { telling -= job }
    }

    /** The live shares this phone only follows. */
    private fun notHere(): List<LiveShare> = _state.value.let { s -> s.shares.values.filter { s.mine[it.chat]?.id != it.id } }

    /** Others' shares whose time is up end here by themselves: their phone may be off. */
    private fun endInTime() {
        ending?.cancel()
        val next = notHere().minOfOrNull { it.until } ?: return
        ending = scope.launch {
            delay((next - link.now()).coerceAtLeast(0) + 50)
            val now = link.now()
            for (o in notHere().filter { it.until <= now }) {
                forget(o.id)
                val message = link.message(o.id) ?: continue
                val location = message.location ?: continue
                link.put(message.copy(location = location.copy(place = o.place, trail = o.trail, endedAt = o.until)))
            }
            link.publish()
            ending = null
            endInTime()
        }
    }

    /**
     * The app came to the front: what was live as it was closed is live again, mine too (a share that ran as Android ended
     * the app), or over.
     */
    fun resume() {
        val now = link.now()
        if (!swept) {
            // A path whose message went as the app was closed.
            swept = true
            (link.paths.ids() - link.messageIds()).forEach(link.paths::remove)
        }
        for (message in link.live()) {
            if (message.id in _state.value.shares) continue
            val location = message.location ?: continue
            if (!location.live(now)) {
                if (location.here) {
                    link.paths.setOwed(message.id, true)
                    change(message.id) { it.copy(endedAt = it.until) }
                } else link.put(message.copy(location = location.copy(endedAt = location.until)))
            } else if (location.here && message.outgoing) {
                if (message.user !in _state.value.mine) begin(message.id)
            } else note(message)
        }
        frontChanged()
    }

    private companion object {
        /** My live shares among [holders]; the others are messages. */
        const val LIVE = "live"

        /** The same path is asked for at most this often. */
        const val ASK_EVERY_MS = 30_000L

        /** Places in one message of a path: about 20 KB of the 256 the server takes. */
        const val IN_MESSAGE = 1_000

        /** How long the path of a share that is over is waited for before it is asked for. */
        const val COMES_MS = 20_000L

        /** Pieces of a path nearer in time than this are shown together. */
        const val CAME_MS = 300L
    }
}
