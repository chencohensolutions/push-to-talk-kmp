package com.chencohen.ptt.talk.live

/**
 * The hands-free call drawn at the top of every screen (CallCard), from the live view (2026-12-09, hen: "build this up
 * for the real app"): a chat's people as CallCard sees them, and which chat's call the app shows over its other
 * screens.
 */
object CallOfLive {
    /** My own key among a chat's people (the user ids never are empty). */
    const val ME = ""

    /**
     * [live]'s people for CallCard: each one talking to me (by user; their newest push), hands-free on voice or with
     * their camera, or only holding Push; and me ([ME]) from my push there (a paused or refused run is no one).
     * Hands-free people come in the order they went hands-free; push-only ones by their press.
     */
    fun people(live: ChatLive): List<CallCard.Person> {
        val them = live.talkers.groupBy { it.user }.map { (user, pushes) ->
            val t = pushes.maxBy { it.since }
            val way = when {
                !t.handsFree -> CallCard.Way.PUSH
                t.video -> CallCard.Way.VIDEO
                else -> CallCard.Way.VOICE
            }
            CallCard.Person(user, way, if (t.handsFree && t.handsFreeSince > 0) t.handsFreeSince else t.since)
        }
        val mine = live.mine?.takeIf { !live.paused }?.let { m ->
            val way = when {
                !m.handsFree -> CallCard.Way.PUSH
                m.mode == PushMode.HANDS_FREE_VIDEO -> CallCard.Way.VIDEO
                else -> CallCard.Way.VOICE
            }
            CallCard.Person(ME, way, if (m.handsFree) live.myHandsFreeSince ?: m.handsFreeSince.takeIf { it > 0 } ?: m.since else m.since, mine = true)
        }
        return them + listOfNotNull(mine)
    }

    /** [live]'s plan (CallCard.plan of [people]). */
    fun plan(live: ChatLive): CallCard.Plan = CallCard.plan(people(live))

    /**
     * The call at the top draws [live] in its chat (2026-12-09, hen: "there is still the legacy chat pill sometimes":
     * two pills overlapping): anyone hands-free, or a push held with nobody hands-free (mine or theirs: one small round
     * pill there, its face and ring, no clock, growing into the hands-free pill with the clock at the lock). The chat's
     * own live row then draws nothing. Only a push with its camera on (push-to-video) is still the row's, its video
     * box: the call has no tile for a push.
     */
    fun onTop(live: ChatLive): Boolean {
        val plan = plan(live)
        if (plan.kind != CallCard.Kind.NONE) return true
        if (plan.pushers.isEmpty()) return false
        val theirVideo = live.talkers.any { !it.handsFree && it.video }
        val myVideo = live.mine?.let { !it.handsFree && it.video } == true
        return !theirVideo && !myVideo
    }

    /**
     * [live] with their push still playing here though nobody talks any more (it reached this phone late, asleep, and is
     * played from behind) as someone talking: over other apps without the bar it gets the same pill as one heard live,
     * which then stays in its place for my answer ([FloatChip]). [live] itself with anyone talking, or nothing of theirs heard.
     */
    fun withPlaying(live: ChatLive): ChatLive {
        val p = live.playing
        if (p == null || live.talkers.isNotEmpty() || !HangUps.liveToMe(live)) return live
        return live.copy(talkers = listOf(LiveTalker(p.from, 0, p.clip, 0L, handsFree = false, handsFreeSince = 0L, urgent = false, video = p.video)))
    }

    /**
     * The chat whose call the app draws over its other screens: the one where I am hands-free, else one where two or
     * more are (the earliest call), else one where someone alone is hands-free to me, else (with [pushes]) a voice push
     * alone, mine first. Null: none.
     */
    fun shown(view: LiveView, pushes: Boolean = true): String? {
        val plans = view.chats.values.associate { it.chat to plan(it) }
        fun since(c: String) = view.chats[c]?.callSince ?: Long.MAX_VALUE
        // A push alone (no one hands-free anywhere) is the call's too, its round pill, on every screen as in the UI
        // lab (2026-12-09, hen: "I don't think it is exactly animation logic as the ui-lab"): mine first, else the
        // newest of theirs. Not a push with a camera on: that is the chat's video box.
        // [pushes] false: a screen where the floating bar draws pushes (the app's other screens while it floats there).
        val alone = if (!pushes) emptyList() else view.chats.values.filter { plans.getValue(it.chat).kind == CallCard.Kind.NONE && onTop(it) }
        return plans.entries.firstOrNull { (_, p) -> p.tiles.any { it.mine } }?.key
            ?: plans.entries.filter { it.value.call }.minByOrNull { since(it.key) }?.key
            ?: plans.entries.filter { it.value.kind == CallCard.Kind.SOLO }.minByOrNull { since(it.key) }?.key
            ?: alone.firstOrNull { it.mine != null }?.chat
            ?: alone.maxByOrNull { c -> c.talkers.maxOfOrNull { it.since } ?: 0L }?.chat
    }

    /** The call's time in [live]: the chat's call time, else the first hands-free start (CallCard.started). */
    fun since(live: ChatLive): Long? = live.callSince ?: CallCard.started(null, people(live))
}

/**
 * Someone's hands-free push renews every so often and is gone between two bursts for a moment (2 to 3 s on a phone,
 * up to 7 s on a slow emulator): the call keeps them through that gap ([HOLD_MS]) so the pill or card doesn't shrink and grow back. Mine
 * isn't held (my Stop takes me out at once), nor someone who hung up ([hungUpAt]: their End call after they were
 * last seen), nor a push-only press. One per screen that draws the call.
 */
class CallHold {
    private val seen = LinkedHashMap<String, Pair<CallCard.Person, Long>>()

    /** [people] now at [now], with the others hands-free a moment ago still in. */
    fun people(people: List<CallCard.Person>, now: Long, hungUpAt: (String) -> Long? = { null }): List<CallCard.Person> {
        for (p in people) if (!p.mine && p.handsFree) seen[p.user] = p to now
        val here = people.map { it.user }.toSet()
        seen.entries.removeAll { (user, s) ->
            user !in here && (now - s.second > HOLD_MS || (hungUpAt(user) ?: Long.MIN_VALUE) >= s.second - 1_000)
        }
        return people + seen.filterKeys { it !in here }.values.map { it.first }
    }

    companion object {
        const val HOLD_MS = 8_000L
    }
}

/**
 * Which chat a screen draws the call for, kept through a renewal's gap: one rule for the app's call at the top
 * (HomeApp) and the call over other apps (FloatingCall), which each carried their own copy (2026-12-09, the call
 * refactor). A chat found now is drawn; one that stops being found stays [CallHold.HOLD_MS] only to ride over someone
 * else's gap: only if someone other than me was hands-free in it while it was found ([theirs]), and never once the call
 * there ended ([keepable] false: hung up by me or by them, so after my own Hang up and after the call-ended pill;
 * 2026-12-09: "full screen closes at once when I hang up"), nor once it is no longer shown there.
 */
class CallChatKeep {
    /** The chat drawn now (after the last [at]). */
    var chat: String? = null
        private set
    private var goneAt = 0L
    private var theirsWere = false
    /** Gone because the call there is over (nothing of it left to draw): kept [LEAVE_MS] for its leaving move. */
    private var leaving = false

    /** The chat to draw at [now]: [found], else the one drawn before for the rest of its hold. */
    fun at(
        found: String?, now: Long, theirs: (String) -> Boolean = { true }, keepable: (String) -> Boolean = { true },
        over: (String) -> Boolean = { false },
    ): String? {
        if (found != null) {
            goneAt = 0L
            leaving = false
            // Someone else in it since it was found (their hang-up's last moment may no longer list them).
            theirsWere = theirs(found) || (found == chat && theirsWere)
            chat = found
            return found
        }
        if (chat != null && goneAt == 0L) {
            goneAt = now
            leaving = over(chat!!)
        }
        chat = chat?.takeIf {
            val gone = now - goneAt
            (leaving && gone < LEAVE_MS) || (theirsWere && gone < CallHold.HOLD_MS && keepable(it))
        }
        if (chat == null) forget()
        return chat
    }

    /** Drawn nowhere after all (its window couldn't open): nothing kept. */
    fun forget() {
        chat = null
        goneAt = 0L
        theirsWere = false
        leaving = false
    }

    /** How long from [now] until a kept chat should be looked at again (its leaving move or its hold over). */
    fun nextLook(now: Long): Long {
        val gone = now - goneAt
        return (if (leaving && gone < LEAVE_MS) LEAVE_MS - gone else CallHold.HOLD_MS - gone).coerceAtLeast(0L) + 50
    }

    /** Kept though not found: look again when the hold ends. */
    val holding: Boolean get() = chat != null && goneAt != 0L

    companion object {
        /** Someone other than me is hands-free in [live]: a gap of theirs is worth riding over. */
        fun theirs(live: ChatLive): Boolean = CallOfLive.people(live).any { !it.mine && it.handsFree }

        /**
         * The call in [live] is over at [now]: it ended (hung up by me or by them) and no call-ended pill of it is
         * drawn any more (CallEnded.drawn): nothing of it is kept.
         */
        fun over(live: ChatLive, now: Long): Boolean =
            (live.hungUp != null && CallEnded.drawn(live, now) == null) ||
                // They said they stopped (not a renewal): nothing to ride over.
                (!CallOfLive.onTop(live) && live.stoppedAt.values.any { now - it < CallHold.HOLD_MS })

        /** When [user] said they stopped, or hung up, in [live] (null: neither): CallHold lets them go then. */
        fun leftAt(live: ChatLive, user: String): Long? =
            listOfNotNull(live.hungUp?.takeIf { it.by == user || it.by.isEmpty() }?.at, live.stoppedAt[user]).maxOrNull()

        /**
         * How long a call that is over everywhere (the last one stopped, hung up, or left: nothing of it to draw)
         * stays drawn, so its people leave and its pill goes in the one 300 ms move, as in the UI lab (2026-12-09, hen:
         * "when stopping hands-free there is no fade-out like in ui-lab"), whoever ended it.
         */
        const val LEAVE_MS = 350L

        /** Nothing of [live]'s call is left to draw (no one hands-free, no voice push, no call-ended pill). */
        fun ended(live: ChatLive, now: Long): Boolean = !CallOfLive.onTop(live) && CallEnded.drawn(live, now) == null
    }
}
