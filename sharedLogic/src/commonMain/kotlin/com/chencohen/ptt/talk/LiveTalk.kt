package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.Content
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.LiveToken
import com.chencohen.ptt.messaging.TalkKeyContent
import com.chencohen.ptt.relay.PushKind
import com.chencohen.ptt.store.MemoryStore
import com.chencohen.ptt.store.SecureStore
import com.chencohen.ptt.store.Spaces
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import com.chencohen.ptt.talk.live.RoomCapabilities
import com.chencohen.ptt.talk.live.RoomInputs
import com.chencohen.ptt.talk.live.RoomPlan
import com.chencohen.ptt.talk.live.RoomRole
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.random.Random

/**
 * The live path's carrier (the plan's `TalkTransport`): LiveKit on Android. Floor control, clips and FCM stay on the
 * clip path, so another transport (phase 7's QUIC) would only replace this.
 */
interface TalkTransport {
    /**
     * Joins a room at [url] (the server's own address; LiveKit's client adds the path) with [token], encrypting this
     * device's audio with [ownKey] (key index [ownIndex]) as [identity]. False when it can't.
     */
    suspend fun join(url: String, token: String, identity: String, ownKey: ByteArray, ownIndex: Int): Boolean

    fun leave()

    /** Another device's key ("user.device"), for its audio in the room. */
    fun setKey(identity: String, key: ByteArray, index: Int)

    /** The microphone goes out to the room (a press) or stops. */
    suspend fun setTalking(on: Boolean)

    /** The push-to-video camera goes out to the room too (a video burst) or stops. */
    suspend fun setVideo(on: Boolean) {}

    /** The camera is warm ([on]): the room's camera track reads it, muted, so a video burst only unmutes it. */
    suspend fun readyVideo(on: Boolean) {}

    /** The chat is on screen ([on]): the microphone's track waits in the room, muted, so a press only unmutes it. */
    suspend fun prepareAudio(on: Boolean) {}

    /** The microphone is someone else's now (a call, another app): a press is refused rather than taken. */
    fun micBusy(): Boolean = false

    /** A call in the room ([on]): the microphone (and the camera, [video]) stay unmuted, outside the floor. */
    suspend fun setCall(on: Boolean, video: Boolean) {
        setTalking(on)
        setVideo(on && video)
    }

    /** [identity]'s audio is coming through the room now, and opens (its key works). */
    fun hears(identity: String): Boolean

    /**
     * The room was joined for another way of playing than the phone has now (Android: as call audio while the app had
     * no right to play media from the background, and now it has): joined again when its chat comes on screen.
     */
    fun stale(): Boolean = false

    /** [identity]'s current live audio isn't played (its clip plays instead); its next burst is heard again. */
    fun silence(identity: String)

    /** [identity]'s next burst started: its live audio is played again if it was silenced ([silence]). */
    fun unsilence(identity: String) {}

    /**
     * [identity]'s live voice plays at [gain] (0 to 1) of its loudness here from now, until told otherwise (2026-12-16,
     * hen: a push sent as a whisper, Whisper.gain); null: as before (Boost voice too). Silenced and held voices stay
     * silent. The phone's volume is never touched.
     */
    fun soften(identity: String, gain: Double?) {}

    /**
     * The users next to this phone now (talk/Together.kt, 2026-12-10, hen): none of their devices' voice is played in
     * this room, from the first word of every push, until they are no longer in [users]. A recording of it still goes on.
     */
    fun holdUsers(users: Set<String>) {}

    /** Every voice of this room is silent here ([on]: I film, FilmHush), from the first word of every push, or as before. */
    fun hush(on: Boolean) {}

    /**
     * Keep [identity]'s incoming voice from now (and the moment before, so its first word is in it), as Opus packets of
     * the clip format, up to about a renewal's length (2026-11-29, hen: a push muted partway through is saved "so I
     * could hear the start of the message"). Again while it records: nothing changes.
     */
    fun recordVoice(identity: String) {}

    /** What was kept of [identity]'s voice since [recordVoice], and it stops; empty when nothing was. */
    fun takeVoice(identity: String): List<ByteArray> = emptyList()

    /** A sealed "still pushing" beat to the room's others (TalkBeat), over its data channel. */
    suspend fun sendBeat(bytes: ByteArray) {}

    /** A sealed "playing now" (RoomHeard) to the room's others, over its data channel. */
    suspend fun sendHeard(bytes: ByteArray) {}

    /** A sealed battery level (RoomBattery) to the room's others, over its data channel. */
    suspend fun sendBattery(bytes: ByteArray) {}

    /** A sealed "this is what I show of your video" (RoomView) to the room's others, over its data channel. */
    suspend fun sendView(bytes: ByteArray) {}

    /** The room's events: someone joined, someone's live audio started. */
    var listener: TalkTransportListener?

    /**
     * What the screens show, not what the transport believes: how long ago they last showed my voice going out (0:
     * now). A room whose audio leaves after that is made quiet (talk.live.AudioLeak). LiveTalk sets it.
     */
    var msSinceShownLive: () -> Long
        get() = { 0L }
        set(_) {}

    /** While in a room, the clip records from the room's own microphone (so it isn't opened twice). */
    val capture: TalkCapture

    /** The room's microphone track is there (published, muted until a press): [capture] has its samples. */
    val micReady: Boolean get() = true

    /** The microphone is unmuted in the room now: what is said is really going out through it ([setTalking]). */
    val talkingLive: Boolean get() = false

    /**
     * A press came while the room's microphone track wasn't there (no Push was on screen): published now, muted, as
     * [setTalking] would for the press. True when it is there after it.
     */
    suspend fun readyMic(): Boolean = micReady

    /**
     * This transport's room is only listened in from now ([on]: its microphone and camera are unpublished, and nothing
     * of the app-wide audio or video state is its), or it is the Main room again (RoomPlan, LiveTalk's reconciler):
     * the room itself stays joined either way, so its talkers are heard with no gap.
     */
    suspend fun listenOnly(on: Boolean) {}
}

interface TalkTransportListener {
    /** A device joined the room: it needs this device's key. */
    fun joined(identity: String)

    /** [identity] left the room. */
    fun gone(identity: String) {}

    /** [identity]'s "still pushing" beat came (TalkBeat, sealed with their key). */
    fun beat(identity: String, bytes: ByteArray) {}

    /** [identity]'s "playing now" (RoomHeard, sealed with this device's key) came. */
    fun heard(identity: String, bytes: ByteArray) {}

    /** [identity]'s battery (RoomBattery, sealed with this device's key) came. */
    fun battery(identity: String, bytes: ByteArray) {}

    /** What [identity] shows of my video (RoomView, sealed with this device's key) came. */
    fun view(identity: String, bytes: ByteArray) {}

    /** [identity]'s microphone went quiet in the room (muted or unpublished): they stopped transmitting. */
    fun stopped(identity: String) {}

    /** [identity]'s audio started coming through (unmuted and decrypting). */
    fun liveAudio(identity: String)

    /** The room was lost (the server took this device out, or the network). */
    fun left()

    /** My microphone's track was published, or let go ([TalkTransport.micReady] changed): read again. */
    fun micChanged() {}
}

/** Where the live path stands, for the debug readout and the Talk screen. */
data class LiveState(
    /** The chat whose room this phone is in; null when none. */
    val room: String? = null,
    /** From a burst's STARTED to its live audio: the press-to-hear on this phone (debug builds show it). */
    val lastLatencyMs: Long? = null,
    /** How many bursts were heard through the room (each one a new readout). */
    val heardCount: Int = 0,
    val joining: Boolean = false,
    /** Who else is in this phone's room now (users): the chat header's dashed ring (2026-11-25, hen). */
    val present: Set<String> = emptySet(),
    /** My microphone is published in [room] (muted), so a press goes live at once (TalkTransport.micReady). */
    val micReady: Boolean = false,
    /**
     * My microphone is live in [room] and its audio is going out (TalkTransport.talkingLive after a press's unmute;
     * 2026-12-01, hen: "show my avatar with grey dashes circle until the microphone is on and livekit sending audio",
     * prewarm on or off). My face's ring stays grey dashes until then (ChatLive.heardMe).
     */
    val sending: Boolean = false,
) {
    /**
     * The one answer to "a press here goes live at once" (2026-11-30, hen: "every chat should be a room"): the chat
     * whose room this phone is in, joined, with my microphone ready in it, whoever holds its Push (the chat screen or
     * the floating bar). Push's ring reads it (PushRing, LiveInputs.room); null: none.
     */
    val pushReadyIn: String? get() = room?.takeIf { !joining && micReady }
}

/**
 * Live talk (docs/design.md, "Phase 5b"; the server's docs/messaging.md, "Live talk"): one LiveKit room per
 * conversation. Which rooms the phone is in is RoomPlan's one rule (refactor step 4): one Main room (my push's chat,
 * the chat on screen, a warm one, the room of a burst that just came), left 60 s after the last burst once off screen,
 * and beside it rooms only listened in (other chats talking to me, my paused hands-free runs). Each device has its
 * own key for its audio in a chat's room, kept across joins ([ownKeyFor]: new when the chat's readers or their devices
 * change, or after [KEY_LIFE]), sent end to end to the conversation (a new one before the join) and again when someone
 * else joins, so LiveKit only relays ciphertext. The clip path still runs for every burst; a listener that hears the talker live
 * doesn't play the clip.
 */
internal class LiveTalk(
    private val scope: CoroutineScope,
    private val tokens: suspend (peer: String?, group: String?) -> LiveToken,
    private val available: suspend () -> Boolean,
    private val serverUrl: () -> String,
    private val sendContent: suspend (chat: String, content: Content, pushKind: Int) -> Unit,
    private val now: () -> Long,
    private val random: Random,
    /**
     * Talk's voice goes through the room too (off since 1.4.0: LIVE_TALK_AUDIO). Off, the room carries only
     * push-to-video's pictures (2026-11-24, hen): the voice stays on the clip path, from the first word to the last.
     */
    val audio: Boolean = true,
    /** A burst is going on now (heard or said): the room isn't left under it. */
    private val busy: () -> Boolean = { false },
    /** This phone's camera picture's shape, sent with its key (TalkKeyContent.cameraShape). */
    private val cameraShape: () -> Int = { 0 },
    /**
     * Who reads what this phone sends to [chat]: its readers and their devices (a group's) or the devices with a
     * session (a pair's). A change makes a new talk key, as it makes a new group sender key.
     */
    private val audience: (chat: String) -> String = { "" },
    /** Where the talk keys are kept (the encrypted store): a restart keeps them. */
    private val keyStore: SecureStore = MemoryStore(),
) {
    /** Another device's camera shape came with its key ("user.device", width per 1000 of height). */
    var onShape: ((String, Int) -> Unit)? = null

    /** A talker's "still pushing" beat: their "user.device", the burst, and whether it says hands-free (TalkBeat). */
    var onBeat: ((identity: String, beat: TalkBeat.Beat) -> Unit)? = null

    /** A listener's phone really plays my push, said through the room: the chat, their "user.device", the burst, the status (RoomHeard). */
    var onHeard: ((chat: String, identity: String, burstId: String, status: Int) -> Unit)? = null

    /** [user] is in [chat]'s room with this phone now (they joined it, or were in it as this phone joined). */
    var onJoined: ((chat: String, user: String) -> Unit)? = null

    /** A contact's battery, said through the room: the chat, their "user.device", the level (RoomBattery). */
    var onBattery: ((chat: String, identity: String, level: RoomBattery.Level) -> Unit)? = null

    /** What a viewer shows of my video, said through the room: the chat, their "user.device", the part (RoomView). */
    var onView: ((chat: String, identity: String, seen: RoomView.Seen) -> Unit)? = null

    /** A talker stopped transmitting in the room (their microphone muted, unpublished, or they left). */
    var onStopped: ((identity: String) -> Unit)? = null

    /** [chat]'s room was lost under this phone (the network, the server): a press going into it isn't any more. */
    var onLost: ((chat: String) -> Unit)? = null

    /**
     * This phone transmits [burstId] in [chat]'s room: one beat to the others (TalkBeat), and beside it the hands-free
     * one when [handsFree], and before that the one saying how long ago my run went hands-free ([handsFreeAgeMs], null:
     * unknown; TalkBeat.sealSince). False when not in that room.
     */
    suspend fun beat(chat: String, burstId: String, handsFree: Boolean = false, handsFreeAgeMs: Long? = null): Boolean {
        val t = transport ?: return false
        val key = ownKey ?: return false
        if (_state.value.room != chat) return false
        return runCatching {
            t.sendBeat(TalkBeat.seal(key, burstId, random))
            if (handsFree && handsFreeAgeMs != null) t.sendBeat(TalkBeat.sealSince(key, burstId, handsFreeAgeMs, random))
            if (handsFree) t.sendBeat(TalkBeat.seal(key, burstId, random, handsFree = true))
        }.isSuccess
    }

    /** My push [burstId] in [chat] really stopped: said to the room's others (TalkBeat). False when not in that room. */
    suspend fun stopped(chat: String, burstId: String): Boolean {
        val t = transport ?: return false
        val key = ownKey ?: return false
        if (_state.value.room != chat) return false
        return runCatching { t.sendBeat(TalkBeat.sealStopped(key, burstId, random)) }.isSuccess
    }

    /**
     * This phone really plays [talker]'s ("user.device") push [burstId] in [chat] ([status], HeardStatus.heard): said
     * through the room too, sealed with the talker's key (one copy per distinct key of theirs in this chat, normally one),
     * so their pill turns solid at once; the chat message goes as well (Talk.tell). False when not in that room or no key
     * of theirs is held, or nothing went.
     */
    suspend fun tellHeard(chat: String, talker: String, burstId: String, status: Int): Boolean {
        val t = transportIn(chat) ?: return false
        val me = (if (_state.value.room == chat) identity else listening[chat]?.identity) ?: return false
        val ring = keys[chat]?.get(talker)?.values ?: return false
        val distinct = mutableListOf<ByteArray>()
        ring.forEach { k -> if (distinct.none { it.contentEquals(k) }) distinct += k }
        if (distinct.isEmpty()) return false
        return runCatching { distinct.forEach { t.sendHeard(RoomHeard.seal(it, me, burstId, status, random)) } }.isSuccess
    }

    /**
     * What this phone shows of [talker]'s ("user.device") video in [chat] (RoomView), through the room, sealed with the
     * talker's key (one copy per distinct key of theirs in this chat). False when not in that room, no key of theirs is
     * held, or nothing went.
     */
    suspend fun tellView(chat: String, talker: String, seen: RoomView.Seen): Boolean {
        val t = transportIn(chat) ?: return false
        val me = (if (_state.value.room == chat) identity else listening[chat]?.identity) ?: return false
        val ring = keys[chat]?.get(talker)?.values ?: return false
        val distinct = mutableListOf<ByteArray>()
        ring.forEach { k -> if (distinct.none { it.contentEquals(k) }) distinct += k }
        if (distinct.isEmpty()) return false
        return runCatching { distinct.forEach { t.sendView(RoomView.seal(it, me, seen, random)) } }.isSuccess
    }

    /**
     * This phone's battery to [user] through [chat]'s room (RoomBattery), sealed with each distinct room key of theirs
     * held for that chat. False when [user] isn't in that room with this phone, no key of theirs is held, or nothing
     * went.
     */
    suspend fun tellBattery(chat: String, user: String, percent: Int, charging: Boolean): Boolean {
        if (!inRoomWith(chat, user)) return false
        val t = transportIn(chat) ?: return false
        val me = (if (_state.value.room == chat) identity else listening[chat]?.identity) ?: return false
        val distinct = mutableListOf<ByteArray>()
        keys[chat]?.filterKeys { com.chencohen.ptt.messaging.Identity.user(it) == user }?.values?.forEach { ring ->
            ring.values.forEach { k -> if (distinct.none { it.contentEquals(k) }) distinct += k }
        }
        if (distinct.isEmpty()) return false
        return runCatching { distinct.forEach { t.sendBattery(RoomBattery.seal(it, me, percent, charging, random)) } }.isSuccess
    }

    var transport: TalkTransport? = null
        set(value) {
            field = value
            value?.listener = events
            value?.msSinceShownLive = { msSinceShownLive() }
        }

    /** The users next to this phone ([holdUsers]): their voice isn't played in any group's room here. */
    private var heldUsers: Set<String> = emptySet()

    /**
     * Together with [users] now (Together.kt): their voice in every group's room here stays silent; anyone left out is
     * heard again. A one-to-one chat's room plays them as always (2026-12-12, hen: "i should be able to send her push in
     * the private one on one chat").
     */
    fun holdUsers(users: Set<String>) {
        if (users == heldUsers) return
        heldUsers = users
        transport?.let { holdIn(it, _state.value.room) }
        listening.values.forEach { holdIn(it.transport, it.chat) }
        spare.forEach { holdIn(it, null) }
    }

    /** Who [t], in [chat]'s room (null: none yet), keeps silent: the users next to me in a group's room, else nobody. */
    private fun holdIn(t: TalkTransport, chat: String?) {
        runCatching { t.holdUsers(if (chat != null && TogetherRules.appliesIn(chat)) heldUsers else emptySet()) }
        runCatching { t.hush(hushed && chat !in hushedNot) }
    }

    private var hushed = false
    private var hushedNot: Set<String> = emptySet()

    /** Every room is silent here ([on]: I film), but for those of the chats in [but] (FilmHush). */
    fun hush(on: Boolean, but: Set<String>) {
        if (on == hushed && but == hushedNot) return
        hushed = on
        hushedNot = but
        transport?.let { holdIn(it, _state.value.room) }
        listening.values.forEach { holdIn(it.transport, it.chat) }
        spare.forEach { holdIn(it, null) }
    }

    /** How long ago the screens last showed my voice going out (0: now): Talk's answer, for each room's [AudioLeak]. */
    var msSinceShownLive: () -> Long = { 0L }

    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state.asStateFlow()

    // ---- Rooms by plan (refactor step 4; docs/design.md, "Step 4, rooms by plan"): what each chat's room is to this
    // phone (Main, Listening, None) is worked out in one place, RoomPlan.of, from the inputs below; [reconcile] joins,
    // promotes, demotes and leaves to match it. A second room, only listening (2026-11-29, hen: two chats talking to me
    // at once; the second "isn't seconds late"), is joined without a microphone, a camera or a key of mine sent.

    /** Makes a transport for a second room, only listening; null: one room at a time (another chat by its clip). */
    var listenTransport: (() -> TalkTransport)? = null

    /** How many rooms this platform holds at once (RoomPlan): a few with [listenTransport] (Android), else one (iOS). */
    private val capabilities: RoomCapabilities get() = RoomCapabilities(if (listenTransport != null) MAX_ROOMS else 1)

    /**
     * A room only listened in: [key], [index] and [identity] are this phone's in it (a Main room demoted keeps its own,
     * which the others already have, so it can be Main again without a new join).
     */
    private inner class Listening(val chat: String, val transport: TalkTransport, val key: ByteArray?, val index: Int, val identity: String?) {
        var present = emptySet<String>()
    }

    private val listening = mutableMapOf<String, Listening>()
    private val listenJoining = mutableSetOf<String>()

    /** Transports in no room, kept for the next room (each one is made once, not once per room). */
    private val spare = ArrayDeque<TalkTransport>()

    /** The chats this phone only listens in now (their own rooms, beside [LiveState.room]). */
    val listeningIn: Set<String> get() = listening.keys.toSet()

    /** This phone is in [chat]'s room, its own or one it only listens in. */
    fun inRoom(chat: String): Boolean = _state.value.room == chat || chat in listening

    /** [chat]'s room is being joined only to listen: its push waits a moment for it (Talk.consider). */
    suspend fun awaitListening(chat: String) {
        var waited = 0
        while (chat in listenJoining && waited < JOIN_WAIT) {
            delay(50)
            waited += 50
        }
    }

    /** The transport of the room [chat] is in (its own, or the one only listening), if any. */
    private fun transportIn(chat: String): TalkTransport? = if (_state.value.room == chat) transport else listening[chat]?.transport

    // What the plan reads (RoomInputs), each set by the events below.
    private var onScreen: String? = null
    private var lastBurst = 0L
    /** The Main room lingers until then too (it was joined, its chat left the screen, a warm-up ended). */
    private var mainKeepUntil = 0L
    /** The app went to the back: the Main room no longer lingers (a press, a push, a chat shown undo it). */
    private var lingerOff = false
    /** Warmed (someone opened the chat): its room is kept until then (the sender refreshes it while open). */
    private var warmChat: String? = null
    private var warmUntil = 0L
    /** Chats with someone else's push live, until when (their push's end and [LISTEN_LINGER]), by start. */
    private val live = LinkedHashMap<String, Long>()
    /** A press of mine waiting for its room or going out in it (beside PushRuns' active run, [mineIn]). */
    private var myPress: String? = null
    /** Hung up here (Hang up, End call): left, and joined again only by a press, their next push, a warm-up or opening it. */
    private val hungUp = mutableSetOf<String>()
    /** The chat just shown, warmed or pressed in: its room, joined as call audio and stale now, is joined again. */
    private var freshen: String? = null
    /** A call in the room is on (its media stay open, whatever the floor does). */
    @kotlin.concurrent.Volatile private var inCall = false

    /**
     * The chat my own push's run has the microphone in now (PushRuns.activeChat), or null: its room is Main, never left
     * for another chat coming on screen or warmed: that chat is only listened in beside it (2026-11-30: opening another
     * chat while hands-free in a group left the group's room, and the hands-free run ended there).
     */
    var mineIn: () -> String? = { null }

    /**
     * The chats whose hands-free run of mine is paused for a push elsewhere (PushRuns.pausedChats): their rooms stay
     * joined, Listening, while my push is elsewhere (hen, 2026-11-30: "A's room stays joined listen-only").
     */
    var pausedIn: () -> List<String> = { emptyList() }

    /**
     * Chats whose pushes the user dismissed now (2026-11-29, hen: "dismissing is for 5 minutes"): their room isn't joined
     * from the background, so the server's talk buffer keeps their pushes for this phone, to play later.
     */
    var held: (chat: String) -> Boolean = { false }

    /**
     * A call of Calls' carries this phone's media now (CallStage.carriesMedia; refactor step 6, P9): the plan joins no
     * room until it ends ([RoomInputs.phoneCall]); Messaging asks for a new pass when it does.
     */
    var phoneCall: () -> Boolean = { false }

    /**
     * Rooms may be joined for others' sake now (HeardRules.roomsForOthers: on screen, or Talk may sound from the
     * background; 2026-11-30): without, no warm-up, no room for their push, no linger ([RoomInputs.forOthers]).
     */
    var forOthers: () -> Boolean = { true }

    /** This phone saves its battery in [chat] (Messaging.savesOwn), or a push from it going on now is saved (Talk.savingFrom). */
    var savingFor: (chat: String) -> Boolean = { false }

    /** What the plan reads now. */
    internal fun inputs(): RoomInputs {
        val t = now()
        live.entries.removeAll { it.value <= t }
        val room = _state.value.room
        val named = listOfNotNull(room, onScreen, pushShowing, warmChat, myPress) + live.keys + listening.keys
        return RoomInputs(
            call = room?.takeIf { inCall },
            mine = mineIn() ?: myPress,
            paused = pausedIn(),
            onScreen = onScreen,
            warm = warmChat?.takeIf { t < warmUntil },
            live = live.keys.toList(),
            room = room,
            roomLingers = room != null && !lingerOff && (t - lastBurst < STAY_AFTER_BURST || t < mainKeepUntil),
            muted = named.filter { held(it) }.toSet(),
            hungUp = hungUp.toSet(),
            phoneCall = phoneCall(),
            forOthers = forOthers(),
            // Not for a push being saved for this phone's battery: the bar shows its talker, which alone would join.
            pushShown = pushShowing?.takeIf { !savingFor(it) },
        )
    }

    /** The plan now: each chat's room's role (RoomPlan). */
    internal fun plan(): Map<String, RoomRole> = RoomPlan.of(inputs(), capabilities)

    private val reconciling = kotlinx.coroutines.sync.Mutex()
    private var again = false
    private var againJoins = false
    private var expiry: Job? = null
    private var leaving: Job? = null

    /** Something the plan reads changed outside LiveTalk (my runs, PushRuns): the rooms follow it. */
    fun replan() {
        scope.launch { reconcile() }
    }

    /**
     * The rooms are made to match the plan, one pass at a time (a pass asked for meanwhile runs after it). [joins] false
     * (a linger running out): rooms are only left, demoted or promoted, never joined.
     */
    private suspend fun reconcile(joins: Boolean = true) {
        if (!reconciling.tryLock()) {
            again = true
            againJoins = againJoins || joins
            return
        }
        try {
            var j = joins
            do {
                again = false
                apply(plan(), j)
                j = againJoins
                againJoins = false
            } while (again)
        } finally {
            reconciling.unlock()
        }
        scheduleExpiry()
    }

    private suspend fun apply(plan: Map<String, RoomRole>, joins: Boolean) {
        val main = plan.entries.firstOrNull { it.value == RoomRole.MAIN }?.key
        // Taken now: one set meanwhile is for the next pass.
        val fresh = freshen
        freshen = null
        // Listening rooms the plan no longer wants go (not one about to become Main).
        listening.keys.filter { plan[it] != RoomRole.LISTENING && it != main }.forEach { dropListening(it) }
        val t = transport
        val room = _state.value.room
        if (t != null) {
            // Joined as call audio and stale now: joined again as media when its chat is shown (not during a call).
            val stale = main != null && room == main && fresh == main && !inCall && t.stale()
            if (main != room || stale) {
                if (room != null) {
                    // My voice's last words leave first (the microphone mutes a moment after a release).
                    var waited = 0
                    while (t.talkingLive && waited < TAIL_WAIT) {
                        delay(50)
                        waited += 50
                    }
                    // Still live (the main room moved meanwhile, P7): kept, only listening, never left and joined again.
                    if (!stale && plan[room] == RoomRole.LISTENING && listenTransport != null) demote(room) else leaveMain()
                }
                if (main != null && _state.value.room == null) {
                    val l = listening.remove(main)
                    if (l != null) promote(l) else if (joins) joinMain(main)
                }
            }
        }
        if (joins && listenTransport != null) {
            plan.filter { it.value == RoomRole.LISTENING && it.key !in listening && it.key != _state.value.room }.keys.forEach { listen(it) }
        }
    }

    /** The next linger to run out (the Main room's, a warm-up's, a push's): the plan is looked at again then. */
    private fun scheduleExpiry() {
        expiry?.cancel()
        val t = now()
        val times = buildList {
            if (_state.value.room != null && !lingerOff) {
                add(lastBurst + STAY_AFTER_BURST)
                add(mainKeepUntil)
            }
            if (warmChat != null) add(warmUntil)
            addAll(live.values)
        }.filter { it > t }
        val next = times.minOrNull() ?: return
        expiry = scope.launch {
            delay(next - t)
            expiry = null
            // A clock that didn't move with the wait (a test's own): nothing ran out; the next event looks again.
            if (now() < next) return@launch
            reconcile(joins = false)
        }
    }

    /** The server has live talk (asked again after an error: only its own "no" is kept). */
    private suspend fun liveReady(): Boolean {
        // A failed ask used to count as "no" for the rest of the app's run, and every later push then went into no room.
        if (liveOn == null) liveOn = try {
            available()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return liveOn == true
    }

    /** [chat]'s room joined as Main, with my key in it sent to the chat (a new one before the join). */
    private suspend fun joinMain(chat: String) {
        val t = transport ?: return
        if (!liveReady()) return
        _state.update { it.copy(joining = true) }
        try {
            runCatching { t.listenOnly(false) }
            val group = Group.idOf(chat)
            val token = tokens(if (group == null) chat else null, group)
            val (own, made) = ownKeyFor(chat)
            ownKey = own.key
            ownIndex = own.index
            identity = token.identity
            // A new key goes to the chat before the join, so the others hold it before my first words (2026-11-30:
            // sent after it, a push right after opening the chat lost about its first second). A kept one they have.
            val told = made && sendKey(chat)
            holdIn(t, chat)
            if (!t.join(origin(serverUrl()), token.token, token.identity, own.key, own.index)) return
            setKeys(t, chat)
            _state.update { it.copy(room = chat) }
            joinedAt = now()
            lingerOff = false
            mainKeepUntil = now() + STAY_AFTER_BURST
            // Only listening unless its Push is on screen (2026-11-25, hen).
            if (audio && micWanted(chat)) scope.launch { prepareMic(t, true) } else micTold()
            if (!told) sendKey(chat)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // LIVE_OFF, not allowed, or LiveKit unreachable: talk goes by the clip path.
            if ((e as? com.chencohen.ptt.messaging.ApiException)?.code == "LIVE_OFF") liveOn = false
        } finally {
            _state.update { it.copy(joining = false) }
        }
    }

    private fun leaveMain() {
        runCatching { transport?.leave() }
        _state.update { it.copy(room = null, present = emptySet(), micReady = false, sending = false) }
    }

    /** My microphone in [t]'s room on or off ([TalkTransport.prepareAudio]), and whether it is ready now told. */
    private suspend fun prepareMic(t: TalkTransport?, on: Boolean) {
        runCatching { t?.prepareAudio(on) }
        micTold()
    }

    /** Whether my microphone is ready in the Main room now, into the state ([LiveState.pushReadyIn]). */
    private fun micTold() {
        val ready = _state.value.room != null && transport?.micReady == true
        if (ready != _state.value.micReady) _state.update { it.copy(micReady = ready) }
    }

    /**
     * The Main room in [chat] becomes one only listened in, without being left (2026-11-30, S25: a push in another
     * chat left it, and its talker was heard again only at their next renewal, ~20 s later): its transport stops
     * publishing and goes on hearing; another transport becomes the Main one, in no room yet.
     */
    private suspend fun demote(chat: String) {
        val old = transport ?: return
        val make = listenTransport ?: return leaveMain()
        val l = Listening(chat, old, ownKey, ownIndex, identity)
        l.present = _state.value.present
        runCatching { old.listenOnly(true) }
        old.listener = listenEvents(l)
        listening[chat] = l
        transport = spare.removeFirstOrNull() ?: make()
        _state.update { it.copy(room = null, present = emptySet(), micReady = false, sending = false) }
    }

    /** A room only listened in becomes Main (my paused run's chat again, the chat opened): no new join, no gap. */
    private suspend fun promote(l: Listening) {
        val idle = transport
        transport = l.transport
        runCatching { l.transport.listenOnly(false) }
        if (idle != null && idle !== l.transport) {
            idle.listener = null
            spare.addLast(idle)
        }
        ownKey = l.key ?: random.nextBytes(KEY_BYTES)
        ownIndex = l.index
        identity = l.identity
        _state.update { it.copy(room = l.chat, present = l.present) }
        joinedAt = now()
        lingerOff = false
        mainKeepUntil = now() + STAY_AFTER_BURST
        if (audio && micWanted(l.chat)) scope.launch { prepareMic(l.transport, true) } else micTold()
        sendKey(l.chat)
    }

    /** [chat]'s room joined only to listen, beside the one this phone is in. */
    private suspend fun listen(chat: String) {
        val make = listenTransport ?: return
        if (chat in listening || !listenJoining.add(chat)) return
        try {
            if (!liveReady()) return
            val group = Group.idOf(chat)
            val token = tokens(if (group == null) chat else null, group)
            val t = spare.removeFirstOrNull() ?: make()
            holdIn(t, chat)
            runCatching { t.listenOnly(true) }
            // The chat's own key (nothing of mine goes out here; sent when it becomes Main).
            val own = ownKeyFor(chat).first
            val l = Listening(chat, t, own.key, own.index, token.identity)
            t.listener = listenEvents(l)
            if (!t.join(origin(serverUrl()), token.token, token.identity, own.key, own.index)) {
                t.listener = null
                spare.addLast(t)
                return
            }
            setKeys(t, chat)
            listening[chat] = l
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        } finally {
            listenJoining.remove(chat)
        }
    }

    private fun dropListening(chat: String) {
        val l = listening.remove(chat) ?: return
        runCatching { l.transport.leave() }
        l.transport.listener = null
        spare.addLast(l.transport)
    }

    /**
     * Someone's push in [chat] ended: a room only listened in is left [LISTEN_LINGER] later, unless another push of the
     * chat comes meanwhile ([burst]); [now]: at once.
     */
    fun stopListening(chat: String, now: Boolean = false) {
        if (now) live.remove(chat) else if (chat in live) live[chat] = this.now() + LISTEN_LINGER
        scope.launch { reconcile() }
    }

    private fun listenEvents(l: Listening) = object : TalkTransportListener {
        override fun joined(identity: String) {
            val who = com.chencohen.ptt.messaging.Identity.user(identity)
            l.present = l.present + who
            scope.launch { onJoined?.invoke(l.chat, who) }
        }

        override fun liveAudio(identity: String) {}

        override fun gone(identity: String) {
            l.present = l.present - com.chencohen.ptt.messaging.Identity.user(identity)
            scope.launch { onStopped?.invoke(identity) }
        }

        override fun beat(identity: String, bytes: ByteArray) {
            scope.launch {
                val beat = readBeat(l.chat, identity, bytes) ?: return@launch
                onBeat?.invoke(identity, beat)
            }
        }

        override fun heard(identity: String, bytes: ByteArray) {
            val key = l.key ?: return
            val said = RoomHeard.open(key, identity, bytes) ?: return
            scope.launch { onHeard?.invoke(l.chat, identity, said.burstId, said.status) }
        }

        override fun battery(identity: String, bytes: ByteArray) {
            val key = l.key ?: return
            val level = RoomBattery.open(key, identity, bytes) ?: return
            scope.launch { onBattery?.invoke(l.chat, identity, level) }
        }

        override fun view(identity: String, bytes: ByteArray) {
            val key = l.key ?: return
            val seen = RoomView.open(key, identity, bytes) ?: return
            scope.launch { onView?.invoke(l.chat, identity, seen) }
        }

        override fun stopped(identity: String) {
            scope.launch { onStopped?.invoke(identity) }
        }

        override fun left() {
            scope.launch {
                if (listening[l.chat] === l) {
                    listening.remove(l.chat)
                    l.transport.listener = null
                    spare.addLast(l.transport)
                }
            }
        }
    }

    /**
     * Others' keys, by chat, then "user.device", then key index, as they last sent them (the key message is the chat's):
     * kept in the store, and on joining a chat's room only that chat's are set (2026-11-30: a device's keys in two
     * chats can share a slot, past 16 chats; set in one room, one overwrote the other). Older slots stay for pushes the
     * server kept under a key replaced since.
     */
    private val keys: MutableMap<String, MutableMap<String, MutableMap<Int, ByteArray>>> by lazy {
        val kept = mutableMapOf<String, MutableMap<String, MutableMap<Int, ByteArray>>>()
        runCatching {
            keyStore.entries(Spaces.TALK_KEYS_IN).forEach { (name, key) ->
                val index = name.substringAfterLast('/').toIntOrNull() ?: return@forEach
                val rest = name.substringBeforeLast('/')
                if ('/' !in rest) return@forEach
                kept.getOrPut(rest.substringBeforeLast('/')) { mutableMapOf() }
                    .getOrPut(rest.substringAfterLast('/')) { mutableMapOf() }[index] = key
            }
        }
        kept
    }

    /** The index of each device's key that came last, by chat and "user.device". */
    private val latest = mutableMapOf<Pair<String, String>, Int>()

    /** [identity]'s room key in [chat] (its raw bytes; the frames' key is derived from their base64), the last that came. */
    fun keyOf(chat: String, identity: String): ByteArray? {
        val ring = keys[chat]?.get(identity) ?: return null
        return ring[latest[chat to identity]] ?: ring.values.firstOrNull()
    }

    /** [identity]'s key in [chat] at [index] (a frame's last byte): a push the server kept under a key replaced since. */
    fun keyOf(chat: String, identity: String, index: Int): ByteArray? = keys[chat]?.get(identity)?.get(index)

    /** [chat]'s keys into its room's transport [t]; no other chat's. */
    private fun setKeys(t: TalkTransport, chat: String) =
        keys[chat]?.forEach { (who, ring) -> ring.forEach { (index, key) -> t.setKey(who, key, index) } }

    private fun readBeat(chat: String?, identity: String, bytes: ByteArray): TalkBeat.Beat? =
        chat?.let { keys[it]?.get(identity)?.values?.firstNotNullOfOrNull { k -> TalkBeat.read(k, bytes) } }

    /** My talk key in a chat, as kept (the store's TALK_KEYS, by chat). */
    @Serializable
    private class OwnKey(val key: String, val index: Int, val audience: String, val madeAt: Long, val order: Long = 0)

    private class ChatKey(val key: ByteArray, val index: Int)

    /**
     * My key in [chat]'s room, and whether it is new: one per chat, kept across joins (2026-11-30, hen: "use the chat
     * key also for voice"), new when there is none, when the chat's readers or their devices changed ([audience]: a
     * reader removed, a device lost, replaced or added), or once it is [KEY_LIFE] old. A new one takes the slot after my
     * newest, so my keys in different chats don't share a slot on a phone that has both.
     */
    private fun ownKeyFor(chat: String): Pair<ChatKey, Boolean> {
        val who = runCatching { audience(chat) }.getOrDefault("")
        val all = runCatching { keyStore.entries(Spaces.TALK_KEYS).mapNotNull { (c, v) -> readOwn(v)?.let { c to it } } }.getOrDefault(emptyList())
        all.firstOrNull { it.first == chat }?.second?.let { kept ->
            if (kept.audience == who && now() - kept.madeAt in 0 until KEY_LIFE) return ChatKey(Base64.decode(kept.key), kept.index) to false
        }
        val newest = all.maxByOrNull { it.second.order }?.second
        val index = ((newest?.index ?: 0) + 1) % KEY_RING
        val key = random.nextBytes(KEY_BYTES)
        val kept = OwnKey(Base64.encode(key), index, who, now(), (newest?.order ?: 0) + 1)
        runCatching { keyStore.put(Spaces.TALK_KEYS, chat, json.encodeToString(OwnKey.serializer(), kept).encodeToByteArray()) }
        return ChatKey(key, index) to true
    }

    private fun readOwn(bytes: ByteArray): OwnKey? = runCatching { json.decodeFromString(OwnKey.serializer(), bytes.decodeToString()) }.getOrNull()

    private val json = Json { ignoreUnknownKeys = true }

    private var ownKey: ByteArray? = null
    private var ownIndex = 0
    private var identity: String? = null

    /** When this phone joined its current room: whether it was in already when a burst started (the readout). */
    var joinedAt = 0L
        private set
    private var liveOn: Boolean? = null
    private val startedAt = mutableMapOf<String, Long>()

    /**
     * Someone opened [chat] (2026-11-24, hen: the silent warm-up): its room is joined quietly and kept for
     * WARM_FOR after each refresh, until [cool]: as long as their chat is on screen (2026-11-25, hen chose this over a
     * 10-minute cut-off without a burst, which let a long-open chat's push arrive cold). Beside a chat on screen or my
     * push elsewhere, it is only listened in (RoomPlan). True when it took.
     */
    fun warm(chat: String): Boolean {
        // Dismissed here: not joined quietly, so the server keeps their pushes for this phone (held).
        if (held(chat) && onScreen != chat) return false
        // Nothing of it could sound (no rights off screen): not joined, so a push of theirs is kept by the server and
        // plays by its clip, as on a cold wake (2026-11-30). Their next refresh warms it once Talk may sound.
        if (!forOthers() && onScreen != chat) return false
        warmChat = chat
        warmUntil = now() + WARM_FOR
        hungUp -= chat
        freshen = chat
        scope.launch { reconcile() }
        return true
    }

    /** The chat someone else's open chat keeps this phone warm in, or null. */
    fun warmIn(): String? = warmChat

    /** [chat]'s warm-up is over (they left the chat): its room goes as usual (60 s after the last burst). */
    fun cool(chat: String) {
        if (warmChat != chat) return
        warmChat = null
        warmUntil = 0
        mainKeepUntil = now() + STAY_AFTER_BURST
        scope.launch { reconcile(joins = false) }
    }

    /** Until when this phone stays warm (0: not warm): WARM_FOR after their last refresh. */
    fun warmFor(): Long {
        if (warmChat == null) return 0
        return warmUntil
    }

    /**
     * The app went to the back: the chat on screen is left. Its room goes now (a burst going on finishes first), unless
     * this phone is warm in it for someone else's open chat, or my push's run is in it (RoomPlan).
     */
    private var micLetGo: Job? = null

    fun background() {
        val room = _state.value.room
        onScreen = null
        // Not at once (2026-11-30, hen's S25: lock, background(), and the bar's pushShowing 20 ms later: the recorder was
        // closed and opened again): the floating bar's Push may follow.
        micLetGo?.cancel()
        micLetGo = scope.launch {
            delay(MIC_LET_GO_MS)
            if (audio && !micWanted(_state.value.room)) prepareMic(transport, false)
        }
        if (room == null || (warmChat == room && now() < warmFor())) return
        leaving?.cancel()
        leaving = scope.launch {
            // A burst still going (heard or said) ends first.
            while (busy() || now() - lastBurst < BACKGROUND_GRACE) delay(500)
            if (onScreen == room || (warmChat == room && now() < warmFor())) return@launch
            lingerOff = true
            reconcile(joins = false)
        }
    }

    /** The floating window's Push for [chat] is showing (null: none): [pushShowing]. */
    private var pushShowing: String? = null

    /** The chat the floating bar's Push shows for now (null: none). */
    val pushShown: String? get() = pushShowing

    /**
     * The floating bar's Push shows for [chat] (null: the bar went, or the screen turned off or locked under it): its
     * room is held as a chat on screen's is (RoomPlan, [RoomInputs.pushShown]), joined now if this phone isn't in it,
     * with the microphone ready, so a press there goes out at once and its ring says so ([LiveState.pushReadyIn]). When
     * it no longer shows, the room goes as the plan says: at once in the back, after its linger in the app.
     *
     * 2026-11-30, hen's S25: hands-free from the chat, Home, Stop on the bar; 0.4 s later the room was left (the app in
     * the back: no linger, and the bar's Push was no reason to stay), the ring went grey, and the next press had to
     * join the room again.
     */
    fun pushShowing(chat: String?) {
        pushShowing = chat
        scope.launch {
            reconcile(joins = chat != null)
            if (!audio) return@launch
            val room = _state.value.room
            if (chat != null && room == chat) prepareMic(transport, true)
            else if (onScreen == null || onScreen != room) prepareMic(transport, false)
        }
    }

    /** The microphone is wanted ready in [room]: its chat on screen, or the floating window's Push for it. */
    private fun micWanted(room: String?) = room != null && (onScreen == room || pushShowing == room)

    /** The chat on screen (a conversation, or its Talk mode); null when none is. Its room is joined (RoomPlan). */
    fun show(chat: String?) {
        if (chat == null && onScreen != null) mainKeepUntil = now() + STAY_AFTER_BURST
        onScreen = chat
        if (chat != null) {
            lingerOff = false
            hungUp -= chat
            freshen = chat
            scope.launch {
                reconcile()
                if (audio && _state.value.room == chat) prepareMic(transport, true)
            }
        } else {
            scope.launch { reconcile() }
            // Off screen (a warm room too): the microphone isn't kept open, unless the floating window's Push shows.
            if (audio && !micWanted(_state.value.room)) scope.launch { prepareMic(transport, false) }
        }
    }

    /**
     * A burst started in [chat] (someone else's, [talker], or this phone's own press, null): its room is joined for the
     * next one, Main or only listening beside another (RoomPlan).
     */
    fun burst(chat: String, talker: String?) {
        lastBurst = now()
        lingerOff = false
        hungUp -= chat
        if (talker != null) {
            startedAt[talker] = now()
            live.remove(chat)
            live[chat] = now() + STAY_AFTER_BURST
        } else {
            myPress = chat
        }
        scope.launch { reconcile() }
    }

    /**
     * In [chat]'s room, the microphone goes there too, and the camera with a video burst ([video]). True when this
     * phone's voice is live in that room after it (an "on" that took): a press that isn't (not in the room yet, the
     * room failed, no microphone track) must go by its clip instead (Talk), or nobody would get it. Only ever the Main
     * room: nothing is published in a room only listened in.
     */
    suspend fun talking(chat: String, on: Boolean, video: Boolean = false, still: () -> Boolean = { true }): Boolean {
        if (!on && myPress == chat) myPress = null
        val t = transport ?: return false
        // Only the newest say counts: an "on" still waiting for the room must not land after the "off" that followed
        // it (2026-11-25: Stop, then the room's microphone came on and stayed live for 20 s).
        val my = ++talkingSeq
        // A video burst from outside the chat (the floating window): the room is still being joined; wait a little.
        if (on && video && _state.value.room != chat) {
            var waited = 0
            while (_state.value.room != chat && waited < JOIN_WAIT && still()) {
                delay(100)
                waited += 100
            }
        }
        if (_state.value.room != chat) return false
        // A call in the room keeps its media whatever the floor does.
        if (inCall) return on && audio && t.talkingLive
        talkingLock.withLock {
            // On: only while its press is still live. Off: unless a newer press came on meanwhile.
            if (if (on) !still() else my != talkingSeq) return false
            if (audio) runCatching { t.setTalking(on) }
            // Let go while the microphone was still being readied (its track published for this press): not live
            // after the release.
            if (on && !still()) {
                if (audio) runCatching { t.setTalking(false) }
                return false
            }
        }
        if (on && video) camera(t, true) { still() } else if (!on) camera(t, false)
        val live = on && sendingLive(chat)
        _state.update { if (it.sending == live) it else it.copy(sending = live) }
        return live
    }

    /**
     * A push's voice can go through a room: there is a transport, the voice goes by it, and the server hasn't said it
     * has no live talk. Such a push goes into the room only (Talk, "LiveKit only").
     */
    val takesVoice: Boolean get() = transport != null && audio && liveOn != false

    /** The room path may come: audio on and the server's live talk not known to be off (only the transport missing yet). */
    val mayTakeVoice: Boolean get() = audio && liveOn != false

    /**
     * A press in [chat] before its room can take it (2026-11-27, hen: shown as connecting): the room is made Main
     * (RoomPlan: my push's chat), and its microphone's track published there, asked for again every PRESS_ASK while
     * [still] (the button held), for PRESS_WAIT at most. True once a press can go live in it by an unmute ([captureFor]).
     */
    suspend fun readyForPress(chat: String, still: () -> Boolean): Boolean {
        if (transport == null || !audio) return false
        myPress = chat
        freshen = chat
        var waited = 0L
        while (still() && waited < PRESS_WAIT) {
            if (captureFor(chat) != null) return true
            // The server has no live talk (it just said so): nothing to wait for.
            if (liveOn == false) break
            if (waited % PRESS_ASK == 0L) {
                // On their own, so that a press let go of doesn't cut a join or a publish half way.
                if (_state.value.room == chat && identity != null) scope.launch { runCatching { transport?.readyMic() }; micTold() }
                else scope.launch { reconcile() }
            }
            delay(PRESS_POLL)
            waited += PRESS_POLL
        }
        val ready = still() && captureFor(chat) != null
        if (!ready && myPress == chat) myPress = null
        return ready
    }

    /** This phone's voice is going into [chat]'s room now (in it, its microphone unmuted there). */
    fun sendingLive(chat: String): Boolean = audio && _state.value.room == chat && transport?.talkingLive == true

    /** Why [sendingLive] is what it is, for the log. */
    internal fun sendingState(chat: String): String =
        "room ${if (_state.value.room == chat) "its own" else if (_state.value.room == null) "none" else "another"}, microphone live ${transport?.talkingLive}"

    private var talkingSeq = 0
    private val talkingLock = kotlinx.coroutines.sync.Mutex()

    /**
     * The room's camera for a push or a call, on its own: never inside [talkingLock], and the voice never waits for it.
     * Putting its track in the room can take long or never return (2026-12-01, hen's S25): held inside the lock, that
     * left the microphone live after Stop, and from then on no push unmuted it, each switch to video ending as refused.
     * Nothing overlaps wrongly: the transport notes "wanted" or not before it first waits, and looks again after each
     * wait (TalkTransport.setVideo). Started in the order asked; one overtaken by a later ask, or no longer [wanted],
     * by its start does nothing.
     */
    private fun camera(t: TalkTransport, on: Boolean, wanted: () -> Boolean = { true }) {
        val my = ++cameraSeq
        scope.launch { if (my == cameraSeq && wanted()) runCatching { t.setVideo(on) } }
    }

    private var cameraSeq = 0

    /**
     * A room call's microphone and camera on or off: the microphone through the same lock as a push's ([talking]), the
     * camera on its own as a push's is ([camera]).
     */
    suspend fun callMedia(microphone: Boolean, camera: Boolean) {
        val t = transport ?: return
        talkingLock.withLock { runCatching { t.setTalking(microphone) } }
        camera(t, camera)
    }

    /** The camera is warm for [chat] (null: not): its room's camera track reads it, muted, ready for a video burst. */
    fun readyVideo(chat: String?) {
        val t = transport ?: return
        val on = chat != null && _state.value.room == chat
        scope.launch { runCatching { t.readyVideo(on) } }
    }

    /** The microphone of the room [chat] is in; null when not in it (the app's own recorder is used). */
    fun captureFor(chat: String): TalkCapture? = transport?.takeIf { audio && _state.value.room == chat && identity != null && it.micReady }?.capture

    /** [user] has a phone in [chat]'s room, where this phone is too: their live audio may come. */
    fun inRoomWith(chat: String, user: String): Boolean =
        _state.value.let { it.room == chat && user in it.present } || listening[chat]?.present?.contains(user) == true

    /** [identity] ("user.device") is heard live in [chat]'s room (its own or one only listened in): its clip needn't play. */
    fun hearsLive(chat: String, identity: String): Boolean = audio && transportIn(chat)?.hears(identity) == true

    /** The clip of [identity]'s burst plays: its live audio, if it comes late, isn't played over it. */
    fun silence(chat: String, identity: String) {
        if (audio) transportIn(chat)?.silence(identity)
    }

    /** [identity]'s voice in [chat]'s room is kept from its start (TalkTransport.recordVoice), while this phone is in it. */
    fun recordVoice(chat: String, identity: String) {
        if (audio) transportIn(chat)?.recordVoice(identity)
    }

    /** What was kept of [identity]'s voice, and it stops (TalkTransport.takeVoice), in whichever room it was. */
    fun takeVoice(identity: String): List<ByteArray> =
        transport?.takeVoice(identity).orEmpty().ifEmpty { listening.values.firstNotNullOfOrNull { l -> l.transport.takeVoice(identity).takeIf { it.isNotEmpty() } }.orEmpty() }

    /**
     * [identity]'s new burst in [chat] starts: what silenced their last one is undone, so this one is heard
     * (2026-11-27, hen: "audio not always working": a silenced talker stayed silent for every later push in the room).
     */
    fun unsilence(chat: String, identity: String) {
        // Someone next to this phone stays silent in a group's room (Together.kt): heard in person.
        if (TogetherRules.appliesIn(chat) && com.chencohen.ptt.messaging.Identity.user(identity) in heldUsers) return
        if (audio) transportIn(chat)?.unsilence(identity)
    }

    /** [identity]'s live voice in [chat]'s room at [gain] of its loudness (TalkTransport.soften; a whisper), or as before (null). */
    fun soften(chat: String, identity: String, gain: Double?) {
        if (audio) transportIn(chat)?.soften(identity, gain)
    }

    /** A call in [chat]'s room (both live became one): its media stay open; false when not in that room. */
    suspend fun call(chat: String, on: Boolean, video: Boolean): Boolean {
        val t = transport ?: return false
        if (on && _state.value.room != chat) return false
        inCall = on
        runCatching { t.setCall(on, video) }
        if (on) lastBurst = now()
        return true
    }

    /** A burst is heard through the room, [waitedMs] after its start came (the readout and the log). */
    fun heard(waitedMs: Long) {
        _state.update { it.copy(lastLatencyMs = waitedMs, heardCount = it.heardCount + 1) }
    }

    /**
     * [chat] was just dismissed: off screen and not in a call, its room is left now (RoomPlan: a muted chat is None
     * unless on screen or I talk in it), so the next pushes come through the server's buffer (saved, with what was
     * said) instead of the room (silenced, with nothing kept). The floating window's Push showing for it doesn't keep
     * the room (2026-11-29, hen muted Sharon from the floating bar: the room stayed, and her pushes were never kept); a
     * press of mine joins it again for itself. A room only listened in goes at once too.
     */
    fun holdOff(chat: String) {
        live.remove(chat)
        if (onScreen != chat && !inCall && warmChat == chat) {
            warmChat = null
            warmUntil = 0
        }
        scope.launch { reconcile() }
    }

    /**
     * Hang up (the floating bar, 2026-11-29, hen: "add a hang-up button in the floating bar"; End call): [chat]'s room
     * is left now, though its Push still shows; a press, their next push, a warm-up or the chat opened joins it again.
     * Not during a call in it.
     */
    fun hangUp(chat: String) {
        live.remove(chat)
        hungUp += chat
        if (myPress == chat) myPress = null
        if (warmChat == chat) {
            warmChat = null
            warmUntil = 0
        }
        scope.launch { reconcile() }
    }

    /** Another device's key in [chat] came (Content.talkKey): set in that chat's room only, if this phone is in it. */
    fun takeKey(chat: String, identity: String, key: TalkKeyContent) {
        if (key.cameraShape > 0) onShape?.invoke(identity, key.cameraShape)
        if (key.key.size != KEY_BYTES || key.index !in 0 until KEY_RING) return
        keys.getOrPut(chat) { mutableMapOf() }.getOrPut(identity) { mutableMapOf() }[key.index] = key.key
        latest[chat to identity] = key.index
        runCatching { keyStore.put(Spaces.TALK_KEYS_IN, "$chat/$identity/${key.index}", key.key) }
        if (_state.value.room == chat) transport?.setKey(identity, key.key, key.index)
        listening[chat]?.transport?.setKey(identity, key.key, key.index)
    }

    /** Sends my key in the Main room to [chat], end to end (no push: a sleeping phone has it from before). True: sent. */
    private suspend fun sendKey(chat: String): Boolean {
        val key = ownKey ?: return false
        return try {
            sendContent(chat, Content(talkKey = TalkKeyContent(key, ownIndex, runCatching { cameraShape() }.getOrDefault(0))), PushKind.NONE)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /** Leaves at once (the app's connection stopped for good, or revoked; a call): every room. */
    fun leaveNow() {
        leaving?.cancel()
        expiry?.cancel()
        listening.keys.toList().forEach { dropListening(it) }
        live.clear()
        myPress = null
        lingerOff = true
        transport?.leave()
        _state.update { it.copy(room = null, present = emptySet(), micReady = false, sending = false) }
    }

    private val events = object : TalkTransportListener {
        override fun joined(identity: String) {
            val who = com.chencohen.ptt.messaging.Identity.user(identity)
            _state.update { it.copy(present = it.present + who) }
            val room = _state.value.room ?: return
            scope.launch { sendKey(room) }
            scope.launch { onJoined?.invoke(room, who) }
        }

        override fun liveAudio(identity: String) {
            val user = com.chencohen.ptt.messaging.Identity.user(identity)
            val start = startedAt.remove(user) ?: return
            scope.launch { _state.update { it.copy(lastLatencyMs = now() - start) } }
        }

        override fun gone(identity: String) {
            val who = com.chencohen.ptt.messaging.Identity.user(identity)
            _state.update { it.copy(present = it.present - who) }
            scope.launch { onStopped?.invoke(identity) }
        }

        // Off LiveKit's threads, onto the talk's own (where keys and the floor's state live).
        override fun beat(identity: String, bytes: ByteArray) {
            scope.launch {
                val beat = readBeat(_state.value.room, identity, bytes) ?: return@launch
                onBeat?.invoke(identity, beat)
            }
        }

        override fun heard(identity: String, bytes: ByteArray) {
            val room = _state.value.room ?: return
            val key = ownKey ?: return
            val said = RoomHeard.open(key, identity, bytes) ?: return
            scope.launch { onHeard?.invoke(room, identity, said.burstId, said.status) }
        }

        override fun battery(identity: String, bytes: ByteArray) {
            val room = _state.value.room ?: return
            val key = ownKey ?: return
            val level = RoomBattery.open(key, identity, bytes) ?: return
            scope.launch { onBattery?.invoke(room, identity, level) }
        }

        override fun view(identity: String, bytes: ByteArray) {
            val room = _state.value.room ?: return
            val key = ownKey ?: return
            val seen = RoomView.open(key, identity, bytes) ?: return
            scope.launch { onView?.invoke(room, identity, seen) }
        }

        override fun stopped(identity: String) {
            scope.launch { onStopped?.invoke(identity) }
        }

        override fun micChanged() {
            scope.launch { micTold() }
        }

        override fun left() {
            scope.launch {
                val room = _state.value.room
                _state.update { it.copy(room = null, present = emptySet(), micReady = false, sending = false) }
                if (room != null) onLost?.invoke(room)
            }
        }
    }

    companion object {
        const val KEY_BYTES = 32

        /** How many keys of a device a room keeps (LiveKit's key ring); the key index goes round within it. */
        const val KEY_RING = 16

        /** A chat's talk key of mine is replaced after this long, even with nobody changed (2026-11-30, hen). */
        const val KEY_LIFE = 7 * 24 * 3_600_000L

        /** How long the room is kept after the last burst once the conversation is off screen. */
        const val STAY_AFTER_BURST = 60_000L

        /** Going to the back, the room is left once this long has passed since the last burst. */
        const val BACKGROUND_GRACE = 3_000L

        /** How long after the app goes to the back its microphone waits for the floating bar's Push before it goes. */
        const val MIC_LET_GO_MS = 1_000L

        /** A warm-up lasts this long after each refresh (the sender refreshes it every 5 min while the chat is open). */
        const val WARM_FOR = 6 * 60_000L

        /** A warm room nobody talks in is let go after this (2026-11-24, hen: battery). */

        /** A room only listened in is left this long after its chat's last push ended. */
        const val LISTEN_LINGER = 10_000L

        /** Rooms at once where a second can be listened in (Android): one Main and the rest only listening. */
        const val MAX_ROOMS = 4

        /** The Main room moving waits at most this long for my voice's last words to leave it (the mute after a release). */
        const val TAIL_WAIT = 1_000

        /** How long a video burst waits for the room to be joined before its pictures go by the clips only. */
        const val JOIN_WAIT = 3_000

        /** How long a press waits for its room before it is given up (shown as failed). */
        const val PRESS_WAIT = 10_000L

        /** How often a waiting press looks whether its room is ready, and how often it asks for it again. */
        const val PRESS_POLL = 50L
        const val PRESS_ASK = 500L

        /** `wss://host:port` of the GraphQL endpoint `https://host:port/query`. */
        fun origin(serverUrl: String): String = "wss://" + serverUrl.removePrefix("https://").substringBefore('/')
    }
}
