package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.Content
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.LiveToken
import com.chencohen.ptt.messaging.TalkKeyContent
import com.chencohen.ptt.relay.PushKind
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

    /** The other side subscribed this phone's microphone ([video]: camera) track in the room. */
    fun subscribed(video: Boolean): Boolean = false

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
     * Keep [identity]'s incoming voice from now (and the moment before, so its first word is in it), as Opus packets of
     * the clip format, up to about a renewal's length (2026-11-29, hen: a push muted partway through is saved "so I
     * could hear the start of the message"). Again while it records: nothing changes.
     */
    fun recordVoice(identity: String) {}

    /** What was kept of [identity]'s voice since [recordVoice], and it stops; empty when nothing was. */
    fun takeVoice(identity: String): List<ByteArray> = emptyList()

    /** A sealed "still pushing" beat to the room's others (TalkBeat), over its data channel. */
    suspend fun sendBeat(bytes: ByteArray) {}

    /** The room's events: someone joined, someone's live audio started. */
    var listener: TalkTransportListener?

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
}

interface TalkTransportListener {
    /** A device joined the room: it needs this device's key. */
    fun joined(identity: String)

    /** [identity] left the room. */
    fun gone(identity: String) {}

    /** [identity]'s "still pushing" beat came (TalkBeat, sealed with their key). */
    fun beat(identity: String, bytes: ByteArray) {}

    /** [identity]'s microphone went quiet in the room (muted or unpublished): they stopped transmitting. */
    fun stopped(identity: String) {}

    /** [identity]'s audio started coming through (unmuted and decrypting). */
    fun liveAudio(identity: String)

    /** The room was lost (the server took this device out, or the network). */
    fun left()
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
)

/**
 * Live talk (docs/design.md, "Phase 5b"; the server's docs/messaging.md, "Live talk"): one LiveKit room per
 * conversation, at most one at a time. The phone joins the room of the conversation on screen, of Talk mode, or of a
 * burst that just came, and leaves 60 s after the last burst once that conversation is off screen. Each device has its
 * own key for its audio in a room, sent end to end to the conversation when it joins and when someone else joins, so
 * LiveKit only relays ciphertext. The clip path still runs for every burst; a listener that hears the talker live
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
) {
    /** Another device's camera shape came with its key ("user.device", width per 1000 of height). */
    var onShape: ((String, Int) -> Unit)? = null

    /** A talker's "still pushing" beat: their "user.device", the burst, and whether it says hands-free (TalkBeat). */
    var onBeat: ((identity: String, beat: TalkBeat.Beat) -> Unit)? = null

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

    var transport: TalkTransport? = null
        set(value) {
            field = value
            value?.listener = events
        }

    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state.asStateFlow()

    // ---- A second room, only listening (2026-11-29, hen: two chats talking to me at once; the second "isn't seconds
    // late"): while this phone is in one chat's room, another chat's push is heard through that chat's own room,
    // joined only to listen (no microphone, no camera, no key of mine sent), and left a while after its push ends.

    /** Makes a transport for a second room, only listening; null: one room at a time (another chat by its clip). */
    var listenTransport: (() -> TalkTransport)? = null

    private inner class Listening(val chat: String, val transport: TalkTransport) {
        var present = emptySet<String>()
        var leaving: kotlinx.coroutines.Job? = null
    }

    private val listening = mutableMapOf<String, Listening>()
    private val listenJoining = mutableSetOf<String>()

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

    /** [chat]'s room joined only to listen, beside the one this phone is in. */
    private suspend fun listen(chat: String) {
        val make = listenTransport ?: return
        listening[chat]?.let { l ->
            l.leaving?.cancel()
            return
        }
        if (!listenJoining.add(chat)) return
        try {
            if (held(chat) && onScreen != chat) return
            if (liveOn != true) return
            val group = Group.idOf(chat)
            val token = tokens(if (group == null) chat else null, group)
            val t = make()
            val l = Listening(chat, t)
            t.listener = listenEvents(l)
            if (!t.join(origin(serverUrl()), token.token, token.identity, random.nextBytes(KEY_BYTES), 0)) return
            keys.forEach { (who, k) -> t.setKey(who, k.first, k.second) }
            listening[chat] = l
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        } finally {
            listenJoining.remove(chat)
        }
    }

    /**
     * Someone's push in [chat] ended: a room only listened in is left [LISTEN_LINGER] later, unless another push of the
     * chat comes meanwhile ([burst]); [now]: at once (a mute, Hang up).
     */
    fun stopListening(chat: String, now: Boolean = false) {
        val l = listening[chat] ?: return
        l.leaving?.cancel()
        l.leaving = scope.launch {
            if (!now) delay(LISTEN_LINGER)
            if (listening[chat] === l) listening.remove(chat)
            runCatching { l.transport.leave() }
        }
    }

    private fun listenEvents(l: Listening) = object : TalkTransportListener {
        override fun joined(identity: String) {
            l.present = l.present + identity.substringBeforeLast('.')
        }

        override fun liveAudio(identity: String) {}

        override fun gone(identity: String) {
            l.present = l.present - identity.substringBeforeLast('.')
            scope.launch { onStopped?.invoke(identity) }
        }

        override fun beat(identity: String, bytes: ByteArray) {
            scope.launch {
                val key = keys[identity]?.first ?: return@launch
                val beat = TalkBeat.read(key, bytes) ?: return@launch
                onBeat?.invoke(identity, beat)
            }
        }

        override fun stopped(identity: String) {
            scope.launch { onStopped?.invoke(identity) }
        }

        override fun left() {
            scope.launch { if (listening[l.chat] === l) listening.remove(l.chat) }
        }
    }

    /** Others' keys, by "user.device", as they last sent them: set again on each join. */
    private val keys = mutableMapOf<String, Pair<ByteArray, Int>>()

    /** [identity]'s room key (its raw bytes; the frames' key is derived from their base64), for a buffered push. */
    fun keyOf(identity: String): ByteArray? = keys[identity]?.first
    private var ownKey: ByteArray? = null
    private var ownIndex = 0
    private var identity: String? = null
    private var leaving: Job? = null
    private var onScreen: String? = null
    private var lastBurst = 0L
    /** Warmed (someone opened the chat): its room is kept until then (the sender refreshes it while open). */
    private var warmChat: String? = null
    private var warmUntil = 0L
    private var warmSince = 0L
    /** A call in the room is on (its media stay open, whatever the floor does). */
    @kotlin.concurrent.Volatile private var inCall = false

    /** When this phone joined its current room: whether it was in already when a burst started (the readout). */
    var joinedAt = 0L
        private set
    private var liveOn: Boolean? = null
    private val startedAt = mutableMapOf<String, Long>()

    /**
     * Someone opened [chat] (2026-11-24, hen: the silent warm-up): its room is joined quietly and kept for
     * WARM_FOR after each refresh, until [cool]: as long as their chat is on screen (2026-11-25, hen chose this over a
     * 10-minute cut-off without a burst, which let a long-open chat's push arrive cold).
     * True when it took.
     */
    fun warm(chat: String): Boolean {
        // Dismissed here: not joined quietly, so the server keeps their pushes for this phone (held).
        if (held(chat) && onScreen != chat) return false
        val t = now()
        val fresh = warmChat != chat || t >= warmUntil
        if (fresh) warmSince = t
        warmChat = chat
        warmUntil = t + WARM_FOR
        scope.launch { enter(chat) }
        return true
    }

    /** [chat]'s warm-up is over (they left the chat): its room goes as usual (60 s after the last burst). */
    fun cool(chat: String) {
        if (warmChat != chat) return
        warmChat = null
        warmUntil = 0
        leaveLater()
    }

    /** Until when this phone stays warm (0: not warm): WARM_FOR after their last refresh. */
    fun warmFor(): Long {
        if (warmChat == null) return 0
        return warmUntil
    }

    /**
     * The app went to the back: the chat on screen is left. Its room goes now (a burst going on finishes first), unless
     * this phone is warm in it for someone else's open chat.
     */
    fun background() {
        val room = _state.value.room
        onScreen = null
        if (audio && !micWanted(_state.value.room)) scope.launch { runCatching { transport?.prepareAudio(false) } }
        if (room == null || (warmChat == room && now() < warmFor())) return
        leaving?.cancel()
        leaving = scope.launch {
            // A burst still going (heard or said) ends first.
            while (busy() || now() - lastBurst < BACKGROUND_GRACE) delay(500)
            if (onScreen == room || (warmChat == room && now() < warmFor())) return@launch
            transport?.leave()
            _state.update { it.copy(room = null, present = emptySet()) }
        }
    }

    /**
     * Everyone this push goes to hears it live in [chat]'s room (2026-11-25, hen: the clip copy only as a fallback):
     * one to one, they are in this phone's room and subscribed its microphone ([video]: and camera). A group always
     * gets the clip (who is in it isn't known here).
     */
    fun allHearing(chat: String, video: Boolean): Boolean {
        val t = transport ?: return false
        if (Group.idOf(chat) != null) return false
        val s = _state.value
        return s.room == chat && chat in s.present && t.subscribed(false) && (!video || t.subscribed(true))
    }

    /** The floating window's Push for [chat] is showing (null: none): the microphone is ready for it too. */
    private var pushShowing: String? = null

    fun pushShowing(chat: String?) {
        pushShowing = chat
        if (!audio) return
        scope.launch {
            val room = _state.value.room
            if (chat != null && room == chat) runCatching { transport?.prepareAudio(true) }
            else if (onScreen == null || onScreen != room) runCatching { transport?.prepareAudio(false) }
        }
    }

    /** The microphone is wanted ready in [room]: its chat on screen, or the floating window's Push for it. */
    private fun micWanted(room: String?) = room != null && (onScreen == room || pushShowing == room)

    /** The chat on screen (a conversation, or its Talk mode); null when none is. Its room is joined. */
    fun show(chat: String?) {
        onScreen = chat
        if (chat != null) {
            scope.launch {
                enter(chat)
                if (audio && _state.value.room == chat) runCatching { transport?.prepareAudio(true) }
            }
        } else {
            leaveLater()
            // Off screen (a warm room too): the microphone isn't kept open, unless the floating window's Push shows.
            if (audio && !micWanted(_state.value.room)) scope.launch { runCatching { transport?.prepareAudio(false) } }
        }
    }

    /** A burst started in [chat] (someone else's, or this phone's own press): its room is joined for the next one. */
    fun burst(chat: String, talker: String?) {
        lastBurst = now()
        if (talker != null) startedAt[talker] = now()
        val dismissed = talker != null && held(chat) && onScreen != chat
        val room = _state.value.room
        when {
            room == chat || dismissed -> Unit
            // In another chat's room already, and someone else talks here: this chat's room only to listen, beside it,
            // so neither is left (two chats talking to me at once).
            room != null && talker != null && listenTransport != null -> scope.launch { listen(chat) }
            else -> scope.launch { enter(chat, mine = talker == null) }
        }
        leaveLater()
    }

    /**
     * In [chat]'s room, the microphone goes there too, and the camera with a video burst ([video]). True when this
     * phone's voice is live in that room after it (an "on" that took): a press that isn't (not in the room yet, the
     * room failed, no microphone track) must go by its clip instead (Talk), or nobody would get it.
     */
    suspend fun talking(chat: String, on: Boolean, video: Boolean = false, still: () -> Boolean = { true }): Boolean {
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
            if (on && video) runCatching { t.setVideo(true) } else if (!on) runCatching { t.setVideo(false) }
        }
        return on && sendingLive(chat)
    }

    /**
     * A push's voice can go through a room: there is a transport, the voice goes by it, and the server hasn't said it
     * has no live talk. Such a push goes into the room only (Talk, "LiveKit only").
     */
    val takesVoice: Boolean get() = transport != null && audio && liveOn != false

    /**
     * A press in [chat] before its room can take it (2026-11-27, hen: shown as connecting): the room is joined, and
     * its microphone's track published there, asked for again every PRESS_ASK while [still] (the button held), for
     * PRESS_WAIT at most. True once a press can go live in it by an unmute ([captureFor]).
     */
    suspend fun readyForPress(chat: String, still: () -> Boolean): Boolean {
        val t = transport ?: return false
        if (!audio) return false
        var waited = 0L
        while (still() && waited < PRESS_WAIT) {
            if (captureFor(chat) != null) return true
            // The server has no live talk (it just said so): nothing to wait for.
            if (liveOn == false) return false
            if (waited % PRESS_ASK == 0L) {
                // On their own, so that a press let go of doesn't cut a join or a publish half way.
                if (_state.value.room == chat && identity != null) scope.launch { runCatching { t.readyMic() } }
                else if (!_state.value.joining) scope.launch { enter(chat, mine = true) }
            }
            delay(PRESS_POLL)
            waited += PRESS_POLL
        }
        return still() && captureFor(chat) != null
    }

    /** This phone's voice is going into [chat]'s room now (in it, its microphone unmuted there). */
    fun sendingLive(chat: String): Boolean = audio && _state.value.room == chat && transport?.talkingLive == true

    private var talkingSeq = 0
    private val talkingLock = kotlinx.coroutines.sync.Mutex()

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
        if (audio) transportIn(chat)?.unsilence(identity)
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
     * Chats whose pushes the user dismissed now (2026-11-29, hen: "dismissing is for 5 minutes"): their room isn't joined
     * from the background, so the server's talk buffer keeps their pushes for this phone, to play later.
     */
    var held: (chat: String) -> Boolean = { false }

    /**
     * The chat my own push's run has the microphone in now (PushRuns.activeChat), or null. Its room is never left for
     * another chat coming on screen or warmed: that chat is only listened in, beside it (2026-11-30: opening another
     * chat while hands-free in a group left the group's room, and the hands-free run ended there). Only a press of
     * mine elsewhere moves it.
     */
    var mineIn: () -> String? = { null }

    /**
     * [chat] was just dismissed: off screen and not in a call, its room is left now, so the next pushes come through
     * the server's buffer (saved, with what was said) instead of the room (silenced, with nothing kept).
     */
    fun holdOff(chat: String) {
        // The floating window's Push showing for it doesn't keep the room (2026-11-29, hen muted Sharon from the
        // floating bar: the room stayed, and her pushes were never kept); a press of mine joins it again for itself.
        // A room only listened in goes at once too (its mute is its own).
        stopListening(chat, now = true)
        if (_state.value.room != chat || onScreen == chat || inCall) return
        leaveNow(chat)
    }

    /**
     * Hang up (the floating bar, 2026-11-29, hen: "add a hang-up button in the floating bar"): [chat]'s room is left now,
     * though its Push still shows; a press joins it again. Not during a call in it.
     */
    fun hangUp(chat: String) {
        stopListening(chat, now = true)
        if (_state.value.room != chat || inCall) return
        leaveNow(chat)
    }

    private fun leaveNow(chat: String) {
        if (warmChat == chat) {
            warmChat = null
            warmUntil = 0
        }
        leaving?.cancel()
        scope.launch {
            runCatching { transport?.leave() }
            _state.update { it.copy(room = null, present = emptySet()) }
        }
    }

    /** Another device's key came (Content.talkKey). */
    fun takeKey(identity: String, key: TalkKeyContent) {
        if (key.cameraShape > 0) onShape?.invoke(identity, key.cameraShape)
        if (key.key.size != KEY_BYTES || key.index !in 0 until KEY_RING) return
        keys[identity] = key.key to key.index
        transport?.setKey(identity, key.key, key.index)
        listening.values.forEach { it.transport.setKey(identity, key.key, key.index) }
    }

    private suspend fun enter(chat: String, mine: Boolean = false) {
        val t = transport ?: return
        // Muted here (dismissed): its room is joined only for a press of mine or with the chat on screen, never for their
        // pushes, a warm-up or anything else, so the server keeps their pushes for this phone (held) and they are saved,
        // not heard (2026-11-29, hen: the room was joined again and again while Sharon was muted).
        if (!mine && held(chat) && onScreen != chat) return
        leaving?.cancel()
        if (_state.value.joining) return
        if (_state.value.room == chat && !t.stale()) return
        // Asked again after an error (offline, the server not found yet): only its own "no" is kept. A failed ask
        // used to count as "no" for the rest of the app's run, and every later push then went into no room.
        if (liveOn == null) liveOn = try {
            available()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (liveOn != true) return
        // Another ask got here first while the server was being asked (two joins at once left one room orphaned).
        if (_state.value.joining) return
        if (_state.value.room == chat && !t.stale()) return
        // My push is live in the room this phone is in: it stays, and [chat] is only listened in beside it.
        val keep = mineIn()
        if (!mine && keep != null && keep != chat && _state.value.room == keep) {
            listen(chat)
            return
        }
        _state.update { it.copy(joining = true) }
        // Its own room now (on screen, or a press of mine): one only listened in for it goes.
        stopListening(chat, now = true)
        try {
            if (_state.value.room != null) {
                t.leave()
                _state.update { it.copy(room = null, present = emptySet()) }
            }
            val group = Group.idOf(chat)
            val token = tokens(if (group == null) chat else null, group)
            val key = random.nextBytes(KEY_BYTES)
            ownKey = key
            ownIndex = (ownIndex + 1) % KEY_RING
            identity = token.identity
            if (!t.join(origin(serverUrl()), token.token, token.identity, key, ownIndex)) return
            keys.forEach { (who, k) -> t.setKey(who, k.first, k.second) }
            _state.update { it.copy(room = chat) }
            joinedAt = now()
            // Only listening unless its Push is on screen (2026-11-25, hen).
            if (audio && micWanted(chat)) scope.launch { runCatching { t.prepareAudio(true) } }
            sendKey(chat)
            leaveLater()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // LIVE_OFF, not allowed, or LiveKit unreachable: talk goes by the clip path.
            if ((e as? com.chencohen.ptt.messaging.ApiException)?.code == "LIVE_OFF") liveOn = false
        } finally {
            _state.update { it.copy(joining = false) }
        }
    }

    private suspend fun sendKey(chat: String) {
        val key = ownKey ?: return
        try {
            // Stale by the time a sleeping phone wakes: it gets a new one when it joins.
            sendContent(chat, Content(talkKey = TalkKeyContent(key, ownIndex, runCatching { cameraShape() }.getOrDefault(0))), PushKind.NONE)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun leaveLater() {
        leaving?.cancel()
        val room = _state.value.room ?: return
        leaving = scope.launch {
            while (true) {
                delay(STAY_AFTER_BURST)
                if (onScreen != room && now() - lastBurst >= STAY_AFTER_BURST && (warmChat != room || now() >= warmFor())) break
            }
            transport?.leave()
            _state.update { it.copy(room = null, present = emptySet()) }
        }
    }

    /** Leaves at once (the app's connection stopped for good, or revoked). */
    fun leaveNow() {
        leaving?.cancel()
        listening.keys.toList().forEach { stopListening(it, now = true) }
        transport?.leave()
        _state.update { it.copy(room = null, present = emptySet()) }
    }

    private val events = object : TalkTransportListener {
        override fun joined(identity: String) {
            val who = identity.substringBeforeLast('.')
            _state.update { it.copy(present = it.present + who) }
            val room = _state.value.room ?: return
            scope.launch { sendKey(room) }
        }

        override fun liveAudio(identity: String) {
            val user = identity.substringBeforeLast('.')
            val start = startedAt.remove(user) ?: return
            scope.launch { _state.update { it.copy(lastLatencyMs = now() - start) } }
        }

        override fun gone(identity: String) {
            val who = identity.substringBeforeLast('.')
            _state.update { it.copy(present = it.present - who) }
            scope.launch { onStopped?.invoke(identity) }
        }

        // Off LiveKit's threads, onto the talk's own (where keys and the floor's state live).
        override fun beat(identity: String, bytes: ByteArray) {
            scope.launch {
                val key = keys[identity]?.first ?: return@launch
                val beat = TalkBeat.read(key, bytes) ?: return@launch
                onBeat?.invoke(identity, beat)
            }
        }

        override fun stopped(identity: String) {
            scope.launch { onStopped?.invoke(identity) }
        }

        override fun left() {
            scope.launch {
                val room = _state.value.room
                _state.update { it.copy(room = null, present = emptySet()) }
                if (room != null) onLost?.invoke(room)
            }
        }
    }

    companion object {
        const val KEY_BYTES = 32

        /** How many keys of a device a room keeps (LiveKit's key ring); the key index goes round within it. */
        const val KEY_RING = 16

        /** How long the room is kept after the last burst once the conversation is off screen. */
        const val STAY_AFTER_BURST = 60_000L

        /** Going to the back, the room is left once this long has passed since the last burst. */
        const val BACKGROUND_GRACE = 3_000L

        /** A warm-up lasts this long after each refresh (the sender refreshes it every 5 min while the chat is open). */
        const val WARM_FOR = 6 * 60_000L

        /** A warm room nobody talks in is let go after this (2026-11-24, hen: battery). */

        /** A room only listened in is left this long after its chat's last push ended. */
        const val LISTEN_LINGER = 10_000L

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
