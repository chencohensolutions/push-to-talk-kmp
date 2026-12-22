package com.chencohen.ptt.talk

import com.chencohen.ptt.crypto.DeviceAddress
import com.chencohen.ptt.discovery.KeptDiscovery
import com.chencohen.ptt.messaging.ClipKind
import com.chencohen.ptt.messaging.FakeCryptoEngine
import com.chencohen.ptt.messaging.FakeServer
import com.chencohen.ptt.messaging.MessageStatus
import com.chencohen.ptt.messaging.Messaging
import com.chencohen.ptt.messaging.MessagingController
import com.chencohen.ptt.talk.live.TalkTarget
import com.chencohen.ptt.messaging.MessagingStore
import com.chencohen.ptt.relay.TalkEvent
import com.chencohen.ptt.settings.EnrolledDevice
import com.chencohen.ptt.settings.KeyValueStore
import com.chencohen.ptt.settings.PttSettings
import com.chencohen.ptt.store.MemoryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The talk tests' phones and fakes (TalkTest, PushRunTest): two phones paired through a fake server, on virtual time.

internal class TalkPrefsStore : KeyValueStore {
    val values = mutableMapOf<String, String>()
    override fun getString(key: String) = values[key]
    override fun putString(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

/** A microphone the test speaks into: [say] gives packets as if recorded. */
internal class FakeCapture : TalkCapture {
    var onPacket: ((ByteArray) -> Unit)? = null
    override fun start(onPacket: (ByteArray) -> Unit): Boolean {
        this.onPacket = onPacket
        return true
    }

    override fun stop() {
        onPacket = null
    }

    fun say(from: Int, count: Int) = repeat(count) { i -> onPacket!!(byteArrayOf(7, ((from + i) and 0xff).toByte(), ((from + i) shr 8).toByte())) }
}

/** A camera the test films with: [film] gives encoded frames as if recorded. */
internal class FakeCamera : TalkVideoCapture {
    var onFrame: ((TalkVideo.Frame) -> Unit)? = null
    /** This many starts more find the camera not ready (still opening). */
    var notReady = 0
    override fun start(onFrame: (TalkVideo.Frame) -> Unit): Boolean {
        if (notReady > 0) {
            notReady--
            return false
        }
        this.onFrame = onFrame
        return true
    }

    override fun stop() {
        onFrame = null
    }

    /** Frame [i]: [size] bytes, all [i]; a key frame every 15th. */
    fun film(i: Int, size: Int) = onFrame!!(TalkVideo.Frame(i * 66L, i % 15 == 0, 90, ByteArray(size) { i.toByte() }, TalkVideo.H265))
}

/** A screen that keeps the pictures it was given. */
internal class FakeVideoOut : TalkVideoOut {
    val frames = mutableListOf<TalkVideo.Frame>()
    val begun = mutableListOf<String>()
    override fun begin(clip: String) {
        begun += clip
    }

    override fun frame(clip: String, frame: TalkVideo.Frame) {
        frames += frame
    }

    override fun end(clip: String) {}
}

/** A loudspeaker that keeps what it played. */
internal class FakePlayer : TalkPlayer {
    val played = mutableListOf<List<ByteArray>>()
    val live = mutableListOf<Boolean>()
    /** How each clip ended: "finish" (played out) or "stop" (cut). */
    val ends = mutableListOf<String>()
    /** Each gain a clip was softened to (Playback.soften; a whisper), in order. */
    val gains = mutableListOf<Double?>()
    /** Played out isn't told (a clip still playing), so a test can stop or replace it. */
    var holds = false
    override fun open(live: Boolean, catchUp: CatchUpMode, onProgress: (Long, Long) -> Unit, onDone: () -> Unit): Playback {
        val clip = mutableListOf<ByteArray>()
        played += clip
        this.live += live
        return object : Playback {
            override fun write(packets: List<ByteArray>) {
                clip += packets
            }

            override fun finish() {
                ends += "finish"
                if (!holds) onDone()
            }

            override fun stop() {
                ends += "stop"
                onDone()
            }

            override fun soften(gain: Double?) {
                gains += gain
            }
        }
    }
}

/** A talk room: the test says who is heard in it; [say] speaks into its microphone track. */
internal class FakeRoom : TalkTransport {
    override var listener: TalkTransportListener? = null
    val mic = FakeCapture()
    override val capture: TalkCapture get() = mic
    var joined = false
    var live = false
    /** How long joining takes (a real room: about a second). */
    var joinTakes = 0L
    val heard = mutableSetOf<String>()
    val silenced = mutableListOf<String>()

    override suspend fun join(url: String, token: String, identity: String, ownKey: ByteArray, ownIndex: Int): Boolean {
        if (joinTakes > 0) kotlinx.coroutines.delay(joinTakes)
        joined = true
        joins++
        return true
    }

    var joins = 0
    var leaves = 0

    /** Demoted to a room only listened in (LiveTalk's reconciler): nothing of mine goes out there. */
    var onlyListening = false
    override suspend fun listenOnly(on: Boolean) {
        onlyListening = on
        if (on) live = false
    }

    override fun leave() {
        if (joined) leaves++
        joined = false
        live = false
    }

    override fun setKey(identity: String, key: ByteArray, index: Int) {}

    /** Each "playing now" the phone sent through this room (RoomHeard, sealed). */
    val heardSent = mutableListOf<ByteArray>()
    override suspend fun sendHeard(bytes: ByteArray) {
        heardSent += bytes
    }

    /** Each battery the phone sent through this room (RoomBattery, sealed). */
    val batterySent = mutableListOf<ByteArray>()
    override suspend fun sendBattery(bytes: ByteArray) {
        batterySent += bytes
    }
    override var msSinceShownLive: () -> Long = { 0L }

    /** The mute never takes (2026-12-01: held back behind a hung camera). */
    var muteStuck = false

    /** How long an unmute takes (2026-12-01, hen's S25: 315 ms, and more while the lock was held). */
    var unmuteTakes = 0L
    override suspend fun setTalking(on: Boolean) {
        if (!on && muteStuck) return
        if (on && unmuteTakes > 0) kotlinx.coroutines.delay(unmuteTakes)
        live = on && joined && !onlyListening
    }

    /** Publishing the camera's track never returns (2026-12-01, hen's S25). */
    var cameraStuck = false
    /** The room's camera goes out. */
    var video = false
    override suspend fun setVideo(on: Boolean) {
        if (on && cameraStuck) kotlinx.coroutines.awaitCancellation()
        video = on && joined && !onlyListening
    }

    override val talkingLive get() = live
    override fun hears(identity: String) = identity in heard
    override fun silence(identity: String) {
        silenced += identity
    }

    /** Every voice here is silent (I film; FilmHush). */
    var hushed = false
    override fun hush(on: Boolean) {
        hushed = on
    }

    /** Whose voice is being kept now (recordVoice), and what of it. */
    val recording = mutableSetOf<String>()
    private val recorded = mutableMapOf<String, MutableList<ByteArray>>()

    override fun recordVoice(identity: String) {
        if (identity in recording) return
        recording += identity
        recorded[identity] = mutableListOf()
    }

    override fun takeVoice(identity: String): List<ByteArray> {
        recording -= identity
        return recorded.remove(identity).orEmpty()
    }

    /** [identity]'s voice comes through the room ([packets], as the transport would encode it). */
    fun says(identity: String, packets: List<ByteArray>) {
        if (identity in recording) recorded.getValue(identity) += packets
    }

    /** The room is lost under the phone (the network), as LiveKit says it. */
    fun lose() {
        leave()
        listener!!.left()
    }
}

internal class FakeHost(var allow: Boolean) : TalkHost {
    /** How long readying to play off screen takes (a talk session: seconds). */
    var takes = 0L
    val notified = mutableListOf<String>()
    /** What the talk logged (the PushRuns lines). */
    val logged = mutableListOf<String>()
    override fun log(line: String) {
        logged += line
    }
    /** Each notification's HeardStatus (0 for a plain missed push). */
    val notifiedWhy = mutableListOf<Int>()
    var prepared = 0
    override suspend fun prepareToPlay(chat: String, from: String): Boolean {
        prepared++
        if (takes > 0) kotlinx.coroutines.delay(takes)
        return allow
    }

    override fun talkNotify(chat: String, from: String, clip: String, video: Boolean, status: Int) {
        notified += clip
        notifiedWhy += status
    }

    override fun idle() {}

    /** What the push store asked of the background microphone: (on, camera), in order. */
    val micKept = mutableListOf<Pair<Boolean, Boolean>>()
    override fun keepMic(on: Boolean, camera: Boolean) {
        micKept += on to camera
    }
}

/** What the platform says of Talk's right to sound: the test sets it. */
internal class FakeRights(var granted: Boolean = true, var muted: Boolean = false) : SoundRights {
    override fun granted() = granted
    override fun mutedNow() = muted
}

/** [prefs]: what the phone kept, from an older app too (a saved value of a setting since removed). */
internal class TalkPhone(val server: FakeServer, val user: String, scope: TestScope, seed: Int, prefs: TalkPrefsStore = TalkPrefsStore()) {
    /** The phone's clock (ms). */
    var clock = 1_000_000L
    val settings = PttSettings(prefs).apply {
        serverUrl = "https://203.0.113.7:56400/query"
        identityAlias = "ptt-device-$user-1"
        serverDiscovery = KeptDiscovery(fingerprint = "ab".repeat(32), id = "ID")
        device = EnrolledDevice(user, 1, "Pixel")
        // Live typing is on by default (2026-12-04): off here, as the tests that use it turn it on.
        liveTyping = false
        // My pushes as text is on by default (2026-12-10): off here, as the tests that use it turn it on.
        pushWords = false
    }
    val address = DeviceAddress(user, 1)
    private val job = SupervisorJob()
    val work = CoroutineScope(scope.coroutineContext + job)
    val files = MemoryClipFiles()
    val messaging = Messaging(
        settings, FakeCryptoEngine(Random(seed)), MessagingStore(MemoryStore()), server.api(address), server.connector(address), work,
        now = { clock }, random = Random(seed), clipFiles = files, blobApi = server.blobs(address),
    )
    val dispatcher = StandardTestDispatcher(scope.testScheduler)
    val controller = MessagingController(messaging, dispatcher, main = dispatcher)
    val mic = FakeCapture()
    val speaker = FakePlayer()
    val host = FakeHost(allow = true)
    val camera = FakeCamera()
    val screen = FakeVideoOut()
    val rights = FakeRights()

    init {
        messaging.soundRights = rights
        messaging.talk.capture = mic
        messaging.talk.player = speaker
        // Its player turns whispers down (FakePlayer.gains), as Android's does.
        messaging.talk.playsWhispers = true
        messaging.talk.host = host
        messaging.talk.videoCapture = camera
        messaging.talk.videoOut = screen
    }

    val talk get() = messaging.talk
    val state get() = messaging.state.value
    fun chat(with: String) = state.conversations[with].orEmpty()

    fun stop() {
        controller.close()
        job.cancel()
    }
}

/** hen and [other], paired through one fake server, both started. */
internal suspend fun TestScope.pairedPhones(other: String = "dana", henPrefs: TalkPrefsStore = TalkPrefsStore()): Triple<FakeServer, TalkPhone, TalkPhone> {
    val server = FakeServer()
    val hen = TalkPhone(server, "hen", this, 1, henPrefs)
    val dana = TalkPhone(server, other, this, 2)
    hen.controller.start()
    dana.controller.start()
    advanceUntilIdle()
    val (code, _) = hen.messaging.newPairCode()
    dana.messaging.pairWith(code, verified = true)
    advanceUntilIdle()
    assertTrue(hen.messaging.accept(other))
    advanceUntilIdle()
    return Triple(server, hen, dana)
}

