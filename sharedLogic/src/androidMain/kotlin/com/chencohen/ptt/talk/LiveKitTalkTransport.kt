package com.chencohen.ptt.talk

import com.chencohen.ptt.talk.live.AudioLeak
import com.chencohen.ptt.talk.live.VideoGate
import com.chencohen.ptt.talk.live.VideoLeak
import com.chencohen.ptt.util.logFailures
import android.content.Context
import android.util.Base64
import android.util.Log
import io.livekit.android.AudioOptions
import io.livekit.android.AudioType
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.RoomOptions
import io.livekit.android.audio.NoAudioHandler
import io.livekit.android.e2ee.BaseKeyProvider
import io.livekit.android.e2ee.E2EEOptions
import io.livekit.android.e2ee.E2EEState
import io.livekit.android.events.RoomEvent
import io.livekit.android.room.Room
import io.livekit.android.room.track.LocalAudioTrack
import io.livekit.android.room.track.RemoteAudioTrack
import io.livekit.android.room.track.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import livekit.org.webrtc.AudioTrackSink
import livekit.org.webrtc.audio.JavaAudioDeviceModule
import okhttp3.OkHttpClient
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

/**
 * The live path on Android (docs/design.md, "Phase 5b"): LiveKit's client, its signalling over the server's `/rtc`
 * through the same mTLS OkHttp client as everything else, its audio encrypted per sender with the talk keys.
 *
 * - The microphone is published for a burst only and unpublished (and stopped) after it, so the system's microphone
 *   indicator shows only while talking (the plan's R3), and a listener's "a track of theirs is subscribed and opens"
 *   means "heard live now".
 * - Frames are dropped, never sent in the clear, while a cryptor isn't ready (`discardFrameWhenCryptorNotReady`).
 * - No audio handler: the room takes no audio focus and doesn't change the phone's audio mode while it only listens
 *   (the app's player keeps the focus for clips). The microphone is the voice-call one, with the system's echo
 *   canceller.
 * - [capture] encodes the published microphone's own samples to Opus for the clip, so the microphone isn't opened
 *   twice.
 */
class LiveKitTalkTransport(
    context: Context,
    /** The mTLS client (blocks: Keystore), called off the main thread. */
    private val okHttp: () -> OkHttpClient,
    /**
     * A second room, only to listen to another chat while this phone is in its own (2026-11-29, hen: two chats talking
     * to me at once, the second "isn't seconds late"): no microphone or camera ever, and nothing of the app-wide
     * state (the talk video's room, the speakerphone's tuning, the microphone guard) is touched by it.
     */
    listenOnly: Boolean = false,
) : TalkTransport {
    /** Only listening now: made so ([listenOnly]), or a Main room demoted (LiveTalk's reconciler, [listenOnly]). */
    @Volatile private var onlyListening = listenOnly
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + logFailures)

    @Volatile override var msSinceShownLive: () -> Long = { 0L }

    override var listener: TalkTransportListener? = null

    private var room: Room? = null
    private var keys: BaseKeyProvider? = null
    private var events: Job? = null
    private var mic: LocalAudioTrack? = null
    /** The camera published for a push-to-video burst (2026-11-24, hen: push-to-video through LiveKit). */
    private var camera: io.livekit.android.room.track.LocalVideoTrack? = null

    /** Keys set before the room was there: set again on each join. */
    private val pendingKeys = ConcurrentHashMap<String, Pair<String, Int>>()

    /** Remote "user.device" whose current audio track decrypts. */
    private val decrypting = ConcurrentHashMap.newKeySet<String>()

    /** The first buffer of a published microphone track makes it quiet (the recorder starts after the publish). */
    private val quietOnBuffer = QuietOnFirstBuffer()
    private val sampleCapture = SampleCapture {
        // Nothing is read from a microphone, which is what keeps the recorder's loop to real time.
        if (micShut) Thread.sleep(10)
        if (quietOnBuffer.onBuffer(talkingNow)) {
            // Off the recorder's thread: the edges stop that very recorder.
            val track = mic
            if (track != null) scope.launch { if (mic === track) quietNow() }
        }
    }
    override val capture: TalkCapture get() = sampleCapture

    /** The speakerphone's microphone tuning while the button is held, as for clips (SpeakerphoneMic). */
    private val speakerphone = SpeakerphoneMic(appContext)

    override suspend fun join(url: String, token: String, identity: String, ownKey: ByteArray, ownIndex: Int): Boolean =
        withContext(Dispatchers.IO) {
            leave()
            // The key provider is native WebRTC code: load the library first (LiveKit.create would, but only after it).
            LiveKit.init(appContext)
            val provider = BaseKeyProvider(
                enableSharedKey = false,
                keyRingSize = LiveTalk.KEY_RING,
                discardFrameWhenCryptorNotReady = true,
            )
            provider.setKey(encode(ownKey), identity, ownIndex)
            // No press is on: a communication-mode request left behind would make the room sound like a phone call.
            if (!onlyListening) SpeakerphoneMic.settle(appContext)
            val asCall = TalkAudio.playAsCall()
            joinedAsCall = asCall
            if (asCall) Log.i(TAG, "joining with the room's audio as call audio (no background media rights)")
            pendingKeys.forEach { (who, k) -> provider.setKey(k.first, who, k.second) }
            // Before the room's audio starts, which is before it is joined (CallSpeaker: the music went to the earpiece).
            if (asCall) callSpeaker(true)
            val room = LiveKit.create(
                appContext,
                RoomOptions(
                    // A weak link gets a lower simulcast layer instead of a growing lag (push-to-video): the server picks
                    // the layer by the link (dynacast pauses layers nobody takes). Not adaptive stream: it pauses a
                    // track no visible view shows, and the frames are watched (LiveTalkVideo) before one does.
                    adaptiveStream = false,
                    dynacast = true,
                    e2eeOptions = E2EEOptions(keyProvider = provider),
                ),
                LiveKitOverrides(
                    okHttpClient = okHttp(),
                    audioOptions = AudioOptions(
                        // As media normally (or the assistant, Settings › Talk › Play on the assistant volume); as call
                        // audio while the app may not play media from the background.
                        // Media is LiveKit's media type said to be speech, so the Talk volume tells it from other
                        // apps' music (AndroidTalkVolume.othersPlaying).
                        audioOutputType = if (asCall) {
                            AudioType.CallAudioType()
                        } else {
                            AudioType.CustomAudioType(android.media.AudioManager.MODE_NORMAL, AndroidTalkVolume.roomAudio(), android.media.AudioManager.STREAM_MUSIC)
                        },
                        audioHandler = NoAudioHandler(),
                        // Both talk at once (2026-11-25, hen: "my mic will not send the other person's voice from my
                        // speaker"): WebRTC's own echo canceller (AEC3) and noise suppression, which take what this
                        // room plays as their reference. The phone's built-in ones are made for call mode; the room
                        // plays as media (the speaker, normal mode), where they don't see it.
                        // No microphone opened ahead of a track (a phone warmed in the background only listens).
                        disableAudioPrewarming = true,
                        javaAudioDeviceModuleCustomizer = { builder ->
                            builder.setUseHardwareAcousticEchoCanceler(false)
                            builder.setUseHardwareNoiseSuppressor(false)
                        },
                    ),
                ),
            )
            this@LiveKitTalkTransport.room = room
            TalkAudio.onEar += regain
            if (!onlyListening) LiveTalkVideo.room = room
            keys = provider
            events = scope.launch { room.events.events.collect { onEvent(it) } }
            probe = scope.launch { probeAudio(room) }
            try {
                room.connect(url, token)
                // Who is in the room already (the chat header's ring).
                room.remoteParticipants.values.forEach { p -> p.identity?.value?.let { listener?.joined(it) } }
                // Joined listen-only (2026-11-25, hen: "don't open microphone if the user entered the room in the
                // background"): no microphone or camera track until this phone's chat is on screen (prepareAudio).
                Log.i(TAG, if (onlyListening) "in a second room, listening only" else "in the room, listening only")
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "the room didn't open", e)
                leave()
                false
            }
        }

    /** This room's name as a holder of CallSpeaker: its own, or the Main room, left first, took the speaker from under one only listened in. */
    private val speakerHolder = "room-${System.identityHashCode(this)}"

    /** The room's audio plays as call audio (TalkAudio.playAsCall when it was joined). */
    @Volatile private var joinedAsCall = false

    override fun stale(): Boolean = room != null && joinedAsCall && !TalkAudio.playAsCall()

    override fun leave() {
        stopLinger()
        talkingNow = false
        liveNow = false
        // After talkingNow: a tuning still on its way for a press (tune) finds the press over and doesn't begin.
        synchronized(tuning) { speakerphone.end() }
        if (!onlyListening) SpeakerphoneMic.settle(appContext)
        silenced.clear()
        if (!onlyListening) MicGuard.roomClosed()
        sampleCapture.detach()
        if (mic != null) room?.let { deviceModule(it)?.requestStopRecording() }
        mic = null
        muting?.cancel()
        stopping?.cancel()
        camera?.let { c -> runCatching { c.stop() } }
        camera = null
        capturing = false
        liveVideo = false
        videoWanted = false
        ready = false
        if (onlyListening) {
            // Only its own talkers' pictures go.
            room?.remoteParticipants?.values?.forEach { p -> p.identity?.value?.let { LiveTalkVideo.gone(it) } }
        } else {
            LiveTalkVideo.local.value = null
            LiveTalkVideo.watchLocal(null)
            LiveTalkVideo.gone(null)
            LiveTalkVideo.room = null
        }
        events?.cancel()
        events = null
        probe?.cancel()
        probe = null
        volumes.clear()
        TalkAudio.onEar -= regain
        room?.let { r ->
            runCatching { r.disconnect() }
            runCatching { r.release() }
        }
        // Only now that its audio stopped (CallSpeaker).
        callSpeaker(false)
        room = null
        keys = null
        decrypting.clear()
        // Their voices' taps off the tracks; what a recording kept is still taken (takeVoice).
        taps.values.forEach { it.detach() }
    }

    /**
     * Each talker's voice as it comes through the room, decoded (2026-11-29, hen: a push muted partway through is saved
     * "so I could hear the start of the message"): a tap on their track, keeping the moment before as it plays and,
     * once asked ([recordVoice]), all of it as Opus packets of the clip format.
     */
    private val taps = java.util.concurrent.ConcurrentHashMap<String, VoiceTap>()

    override fun recordVoice(identity: String) {
        val tap = taps.getOrPut(identity) { VoiceTap() }
        // Their track may be here already (subscribed before the ask). One track only: they can have more than one
        // publication, an old one left beside the one they talk on.
        room?.remoteParticipants?.values?.firstOrNull { it.identity?.value == identity }?.audioTrackPublications
            ?.mapNotNull { (pub, t) -> (t as? RemoteAudioTrack)?.let { it to pub.muted } }
            ?.let { voiceTrack(it) }?.let { tap.attach(it) }
        tap.start()
    }

    override fun takeVoice(identity: String): List<ByteArray> = taps[identity]?.take().orEmpty()

    override fun setKey(identity: String, key: ByteArray, index: Int) {
        val k = encode(key)
        pendingKeys[identity] = k to index
        keys?.setKey(k, identity, index)
    }

    /**
     * The microphone's track (2026-11-25, hen: voice back in the room): published once, muted, while the chat is on
     * screen ([prepareAudio]), so a press only unmutes it (the first words go at once) and the release mutes it
     * [TAIL_MS] later (the last ones leave). The clip records the same samples, with the last [SampleCapture.BEFORE_MS]
     * before the press.
     */
    private val preparingMic = kotlinx.coroutines.sync.Mutex()
    @Volatile private var talkingNow = false
    private var muting: Job? = null

    /** The microphone's track is unmuted in the room now: a press is really going out through it. */
    @Volatile private var liveNow = false

    override val talkingLive: Boolean get() = liveNow && mic != null && room != null

    /** One begin or end of the speakerphone tuning at a time, and none begun once its press is over. */
    private val tuning = Any()

    /**
     * The speakerphone tuning for a press, after the microphone is live and off the caller's thread (2026-11-27, hen:
     * "sometimes the partner doesn't hear my first words"): the audio mode and route change takes Android a few
     * hundred ms, and it used to come before the unmute, on the thread that also asks for the floor, so the first
     * words were said into a muted track.
     */
    private fun tune(room: Room) {
        scope.launch(Dispatchers.IO) {
            val started = android.os.SystemClock.elapsedRealtime()
            synchronized(tuning) {
                if (!talkingNow || this@LiveKitTalkTransport.room !== room) return@launch
                speakerphone.begin()
            }
            Log.i(TAG, "speakerphone tuning took ${android.os.SystemClock.elapsedRealtime() - started} ms (after the unmute)")
        }
    }

    /** The muted microphone is wanted ready (the chat or the floating window's Push on screen). */
    @Volatile private var micWanted = false
    private var micRetry: Job? = null

    init {
        MicGuard.init(appContext)
        // The Main room's (a room only listened in takes it when it becomes Main: listenOnly).
        if (!onlyListening) TalkAudio.roomHearing = { room?.let(::othersLive) == true }
        if (!onlyListening) TalkAudio.roomAsCall = { if (room != null) joinedAsCall else TalkAudio.chosenCall }
        // Another app (or a call) takes the microphone while ours is open and idle: ours goes at once, and comes back
        // once it is free and still wanted (2026-11-25, hen: "don't hijack it").
        MicGuard.onChange {
            if (mic != null && !talkingNow && MicGuard.takenFromIdle()) {
                Log.i(TAG, "the microphone is wanted elsewhere: ours let go")
                scope.launch { releaseMic() }
                retryMic(taken = true)
            }
        }
    }

    /** How long the next try waits after the microphone was taken from us; doubles each time it is taken again. */
    private var micBackoff = MIC_RETRY_MS

    /**
     * Tries again to have the microphone ready while it is wanted. After it was [taken] by another app that Android
     * doesn't report as busy (2026-11-29, S25 log: an app in front held it, and ours was published and taken back every
     * 2 s for as long as the floating bar showed), each try waits twice as long as the last, up to a minute; a press
     * still asks for it at once.
     */
    private fun retryMic(taken: Boolean = false) {
        micRetry?.cancel()
        if (taken) micBackoff = (micBackoff * 2).coerceAtMost(MIC_RETRY_MAX_MS) else micBackoff = MIC_RETRY_MS
        val wait = micBackoff
        micRetry = scope.launch {
            while (micWanted && mic == null) {
                kotlinx.coroutines.delay(wait)
                val r = room ?: break
                if (micWanted && !MicGuard.busy()) prepareMic(r)
            }
        }
    }

    /** The gain on what the room plays: Boost voice, and always while it plays as call audio, but never at the ear (TalkSound.boost). */
    private fun roomGain(): Double {
        val kind = TalkSound.heard(if (joinedAsCall) TalkSound.Kind.Call else TalkSound.Kind.Media, CallSpeaker.atEar)
        return if (TalkSound.boost(TalkAudio.boost(), kind)) VoiceBoost.GAIN else 1.0
    }

    /** Someone else's microphone is live in the room now (their press; it is muted otherwise). */
    private fun othersLive(room: Room): Boolean =
        room.remoteParticipants.values.any { p -> p.audioTrackPublications.any { (pub, _) -> !pub.muted } }

    /** The microphone can't be had now (a call, another app): a press is refused, not taken. */
    override fun micBusy(): Boolean = mic == null && MicGuard.busy() || mic != null && !talkingNow && MicGuard.takenFromIdle()

    private suspend fun releaseMic() {
        val room = room ?: return
        val track = mic ?: return
        if (talkingNow) return
        stopLinger()
        mic = null
        liveNow = false
        MicGuard.roomClosed()
        sampleCapture.detach()
        liveEdge = android.os.SystemClock.elapsedRealtime()
        deviceModule(room)?.requestStopRecording()
        runCatching { room.localParticipant.unpublishTrack(track, true) }
        listener?.micChanged()
    }

    /** The room's audio device module (LiveKit 2.30.0: `Room.lkObjects`), when it is the Java one. */
    private fun deviceModule(room: Room): JavaAudioDeviceModule? =
        runCatching { room.lkObjects.audioDeviceModule as? JavaAudioDeviceModule }.getOrNull()

    /**
     * The engine's recorder may not open the phone's microphone ([micOpens]): it hands out silence instead. WebRTC starts
     * the recorder for a track as it is published, without looking at its mute, so the microphone (and Android's green
     * dot) came on for a moment at each chat opened (2026-12-24, hen: "why the mic is opening for a brief time when
     * opening a chat?" "fix it").
     */
    @Volatile private var micShut = false

    /** Only a press and [prewarm] open the microphone; a recorder that runs shut opens it at once. Under [quietLock]. */
    private fun micOpens(room: Room, on: Boolean) {
        val adm = deviceModule(room) ?: return
        micShut = !on
        adm.setAudioRecordEnabled(on)
    }

    /** Open but muted for a while after a push ([MicLinger]). Its job closes the recorder as the time ends, or as the app is left. */
    private val linger = MicLinger()
    private var cooling: Job? = null

    /** The recorder may be open with no push on: Keep the microphone ready, or a push that just ended. */
    private fun holdsMic() = linger.holds(android.os.SystemClock.elapsedRealtime(), TalkAudio.keepMicReady(), TalkAudio.lingerMic())

    /** A push ended with the chat still on screen: the recorder stays open [MicLinger.LINGER_MS] more, sending nothing. */
    private fun lingerMic() {
        if (!micWanted || TalkAudio.keepMicReady() || !TalkAudio.lingerMic()) return
        linger.pushed(android.os.SystemClock.elapsedRealtime())
        cooling?.cancel()
        cooling = scope.launch {
            // Looked at often, so the green dot goes with the app (left, or the phone locked).
            while (holdsMic() && mic != null) kotlinx.coroutines.delay(LINGER_LOOK_MS)
            linger.drop()
            val room = room ?: return@launch
            synchronized(quietLock) {
                if (mic == null || talkingNow || liveNow) return@launch
                micOpens(room, false)
                deviceModule(room)?.requestStopRecording()
            }
            Log.i(TAG, "microphone closed: no push for a while, or the app left")
        }
    }

    private fun stopLinger() {
        cooling?.cancel()
        linger.drop()
    }

    private val prewarming = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Opens LiveKit's recorder ahead of a press ([holdsMic]): the device module's
     * prewarmRecording starts the Java AudioRecord and its thread without the native and client flags, so no sample
     * reaches the engine or the encoder until a press starts native recording (and a native stop, such as the one a
     * disable brings, closes a prewarmed recorder again). Never while a push is on; one call at a time. The quiet
     * lock is not held: the call can block for hundreds of milliseconds.
     */
    private fun prewarm(why: String) {
        val room = room ?: return
        val track = mic ?: return
        if (!holdsMic() || talkingNow || liveNow) return
        if (!prewarming.compareAndSet(false, true)) return
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                if (mic !== track || talkingNow || liveNow || !holdsMic()) return@launch
                val t0 = android.os.SystemClock.elapsedRealtime()
                synchronized(quietLock) { micOpens(room, true) }
                val ok = runCatching { deviceModule(room)?.prewarmRecording() }.getOrNull()
                Log.i(TAG, "microphone prewarmed ($why): $ok, ${android.os.SystemClock.elapsedRealtime() - t0} ms")
                // The microphone was let go while the call ran (releaseMic, leave): the recorder it opened goes too.
                if (mic !== track) runCatching { deviceModule(room)?.requestStopRecording() }
            } finally {
                prewarming.set(false)
            }
        }
    }

    /** Settings › Talk › Keep the microphone ready was switched: off closes the recorder at once, on opens it. */
    fun keepReadyChanged() {
        stopLinger()
        if (talkingNow || liveNow) return
        if (TalkAudio.keepMicReady()) prewarm("switch on")
        else room?.let { r -> if (mic != null) deviceModule(r)?.requestStopRecording() }
    }

    /** Taken by [quietNow]'s edges and by a press's enable, so neither lands in the middle of the other. */
    private val quietLock = Any()

    /** When this phone last was, or could have been, live (a press, its tail, the microphone's release), for the watchdog. */
    @Volatile private var liveEdge = 0L

    /**
     * Makes the microphone's track silent for good while nothing is pushed (hen's rule, 2026-11-30: no audio packet,
     * not even Opus silence, unless the UI shows me live). The engine opens its recorder and sends when the send stream
     * starts, even for a track that was disabled before the publish; a second enabled edge makes it stop the native
     * recording. The device module's mute keeps the samples that pass in between zeros. Never while a press is on.
     */
    private fun quietNow() {
        val room = room ?: return
        val track = mic ?: return
        val adm = deviceModule(room)
        synchronized(quietLock) {
            if (talkingNow || liveNow) return
            // The edges start a recorder that was stopped already: not with the microphone.
            micOpens(room, false)
            runCatching { adm?.setMicrophoneMute(true) }
            try {
                track.enabled = true
                track.enabled = false
            } finally {
                runCatching { adm?.setMicrophoneMute(false) }
            }
        }
        Log.i(TAG, "microphone made quiet (enabled edge, device module muted around it)")
        // The edges' native stop lands on WebRTC's own thread after this call: a prewarm before it is closed by it.
        scope.launch {
            kotlinx.coroutines.delay(PREWARM_AFTER_QUIET_MS)
            prewarm("after quiet")
        }
    }

    private suspend fun prepareMic(room: Room, press: Boolean = false): LocalAudioTrack? = preparingMic.withLock {
        mic?.let { return@withLock it }
        if (this.room !== room) return@withLock null
        // Not ahead of a press while it's someone else's; a press itself is refused before this (micBusy).
        if (!press && MicGuard.busy()) {
            Log.i(TAG, "microphone not opened ahead: in use elsewhere")
            return@withLock null
        }
        MicGuard.roomOpening()
        val local = room.localParticipant
        // LiveKit's own capture options: echo cancelling, noise suppression and automatic gain control (WebRTC's).
        val track = local.createAudioTrack(
            "talk",
            io.livekit.android.room.track.LocalAudioTrackOptions(
                noiseSuppression = true, echoCancellation = true, autoGainControl = true, highPassFilter = true, typingNoiseDetection = true,
            ),
        )
        Log.i(TAG, "microphone in the room: echo cancelling and noise suppression on (WebRTC's own, the room's playback as reference)")
        // Test phones without a microphone (debug builds, turned on with adb): a test tune in its place.
        if (FakeMic.enabled(appContext)) track.setAudioBufferCallback(FakeMic.callback())
        sampleCapture.attach(track)
        quietOnBuffer.arm()
        synchronized(quietLock) { micOpens(room, press) }
        // Silent from before it is published: nothing of the microphone leaves the phone between the publish and the
        // mute below (2026-11-27: the server's recorder kept audio that came with no press, right as a track was
        // published). The publication's mute then only tells the room; a press enables it again.
        track.enabled = false
        if (!local.publishAudioTrack(track)) {
            Log.w(TAG, "the microphone wasn't published")
            sampleCapture.detach()
            runCatching { track.stop() }
            MicGuard.roomClosed()
            return@withLock null
        }
        local.getTrackPublication(Track.Source.MICROPHONE)?.muted = true
        mic = track
        Log.i(TAG, "microphone track ready in the room (muted)")
        listener?.micChanged()
        // The stream start opens the recorder after the mute above: closed again once it is up.
        scope.launch {
            kotlinx.coroutines.delay(QUIET_AFTER_PUBLISH_MS)
            if (mic !== track) return@launch
            // The first buffer may have done it already (quietOnBuffer); this is the fallback.
            if (quietOnBuffer.timerDue()) quietNow()
        }
        track
    }

    override suspend fun prepareAudio(on: Boolean) {
        if (onlyListening) return
        val room = room ?: return
        micWanted = on
        if (on) {
            micBackoff = MIC_RETRY_MS
            // The chat or the floating window's Push on screen: the microphone published muted (a press only unmutes
            // it), and the camera's track ready for a video burst; not while it's someone else's.
            if (prepareMic(room) != null) Log.i(TAG, "Push on screen: microphone published (muted)") else retryMic()
            // The camera's track is not published here (2026-12-01, hen: the camera was on while nothing was pushed):
            // only the slide up ([readyVideo]) or live video ([setVideo]) does.
        } else {
            micRetry?.cancel()
            closeVideo()
            // Off screen: the microphone goes (nothing of it stays open).
            releaseMic()
        }
    }

    override suspend fun setTalking(on: Boolean) {
        if (onlyListening) return
        val room = room ?: return
        val publication = { room.localParticipant.getTrackPublication(Track.Source.MICROPHONE) }
        if (on) {
            muting?.cancel()
            stopLinger()
            talkingNow = true
            val pressed = android.os.SystemClock.elapsedRealtime()
            val ready = mic != null
            val track = prepareMic(room, press = true) ?: return
            // Let go while the track was being published: it stays muted.
            if (!talkingNow) return
            // The unmute first: the first words go out at once. The tuning follows (tune).
            val pub = publication() ?: return
            synchronized(quietLock) { micOpens(room, true) }
            pub.muted = false
            // The publication enables its track only when its own mute changes: said outright, whatever it believed.
            synchronized(quietLock) { track.enabled = true }
            liveNow = true
            Log.i(TAG, "microphone live in the room, ${android.os.SystemClock.elapsedRealtime() - pressed} ms after the press reached it${if (ready) "" else " (its track was published for this press)"}")
            // Not while someone else is live here: communication mode makes what the room plays sound like a phone
            // call (2026-11-27, hen: "sometimes sound very low", both talking at once; TalkSound.micTuning). One who
            // goes live during the press ends it (onEvent, TrackUnmuted).
            if (othersLive(room)) Log.i(TAG, "someone is live here: no speakerphone tuning for this press")
            tune(room)
        } else {
            talkingNow = false
            muting?.cancel()
            muting = scope.launch {
                kotlinx.coroutines.delay(TAIL_MS)
                if (talkingNow) return@launch
                publication()?.muted = true
                synchronized(quietLock) {
                    if (!talkingNow) {
                        mic?.enabled = false
                        micOpens(room, false)
                    }
                }
                liveNow = false
                liveEdge = android.os.SystemClock.elapsedRealtime()
                synchronized(tuning) { if (!talkingNow) speakerphone.end() }
                // Not chosen at the join (a headset was on, gone since): asked again.
                if (joinedAsCall && this@LiveKitTalkTransport.room != null) callSpeaker(true)
                // Every end of a push (release, Mute, hands-free stop): the recorder opens again, nothing is sent; with
                // Keep the microphone ready off, for [MicLinger.LINGER_MS].
                lingerMic()
                prewarm("after a push")
            }
        }
    }

    /**
     * The push-to-video camera's track: published muted from the start of the slide up ([readyVideo]) or when video goes
     * live ([setVideo]), never before (2026-12-01, hen: the camera was on while nothing was pushed; before, the track
     * was published at the room's join). It is closed again by [closeVideo] as nothing wants it. Reading starts at the
     * slide up, so a burst only unmutes.
     */
    private val preparing = kotlinx.coroutines.sync.Mutex()

    private suspend fun prepareVideo(room: Room): io.livekit.android.room.track.LocalVideoTrack? = preparing.withLock { prepareVideoNow(room) }

    private suspend fun prepareVideoNow(room: Room): io.livekit.android.room.track.LocalVideoTrack? {
        camera?.let { return it }
        if (this.room !== room) return null
        val local = room.localParticipant
        Log.i(TAG, "camera track: making and publishing it")
        val track = runCatching {
            local.createVideoTrack(
                "talk-camera",
                TalkCameraCapturer { com.chencohen.ptt.talkVideoCapture },
                io.livekit.android.room.track.LocalVideoTrackOptions(captureParams = io.livekit.android.room.track.VideoCaptureParameter(AndroidTalkVideoCapture.WIDTH, AndroidTalkVideoCapture.HEIGHT, AndroidTalkVideoCapture.FPS)),
                null,
            )
        }.getOrElse {
            Log.w(TAG, "no camera track for the room", it)
            return null
        }
        // Never waited for without an end: it holds [preparing], which every later camera ask goes through (2026-12-01,
        // hen's S25: a publish that never returned, and no camera in any room until the app was stopped).
        val published = runCatching {
            withTimeoutOrNull(PUBLISH_CAMERA_MS) {
                local.publishVideoTrack(
                    track,
                    io.livekit.android.room.participant.VideoTrackPublishOptions(
                        name = "talk-camera",
                        simulcast = true,
                        source = Track.Source.CAMERA,
                        degradationPreference = livekit.org.webrtc.RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE,
                    ),
                )
            }
        }.getOrNull() ?: false
        if (!published) {
            Log.w(TAG, "the camera wasn't published")
            runCatching { track.stop() }
            return null
        }
        local.getTrackPublication(Track.Source.CAMERA)?.muted = true
        camera = track
        Log.i(TAG, "camera track ready in the room (muted)")
        return track
    }

    /**
     * The push-to-video camera goes to the room too ([on]) or stops: the same camera as the clip's (TalkCameraCapturer),
     * 640×480 in simulcast layers, so a weak link gets a lower one instead of falling behind.
     */
    /** The camera is warm: read into the muted track ([ready]), so a video burst only unmutes. */
    private var ready = false
    private var liveVideo = false
    /** A video burst is on as the screen has it (set before the track is ready; [liveVideo] once it sends). */
    private var videoWanted = false
    private var capturing = false

    /** When [VideoGate] last allowed the camera (elapsed ms): the watchdog's clock ([probeAudio]). */
    @Volatile private var videoWantedAt = 0L

    private fun gate() = VideoGate.of(sliding = ready, live = liveVideo || videoWanted)

    /**
     * Nothing wants the camera: its track goes from the room (muted, not enabled, not read, unpublished, stopped) and
     * the pictures of my own box with it. Under the same locks as [prepareVideo] and [capture], so it never races a
     * start. A new slide up publishes it anew.
     */
    private suspend fun closeVideo() {
        val room = room
        preparing.withLock {
            val track = camera ?: return@withLock
            if (gate().publish) return@withLock
            stopping?.cancel()
            runCatching { room?.localParticipant?.getTrackPublication(Track.Source.CAMERA)?.muted = true }
            runCatching { track.enabled = false }
            capture(track, false)
            runCatching { room?.localParticipant?.unpublishTrack(track, true) }
            runCatching { track.stop() }
            camera = null
            LiveTalkVideo.local.value = null
            LiveTalkVideo.watchLocal(null)
            Log.i(TAG, "camera track closed in the room (nothing wants it)")
        }
    }

    /** One start or stop of the camera's reading at a time: a quick stop and start again raced, and the box went black. */
    private val capturingLock = kotlinx.coroutines.sync.Mutex()

    private suspend fun capture(track: io.livekit.android.room.track.LocalVideoTrack, on: Boolean) = capturingLock.withLock {
        if (on == capturing) return@withLock
        capturing = on
        if (!on) {
            LiveTalkVideo.local.value = null
            LiveTalkVideo.watchLocal(null)
        }
        withContext(Dispatchers.IO) { runCatching { if (on) track.startCapture() else track.stopCapture() } }
        if (on) {
            LiveTalkVideo.local.value = track
            LiveTalkVideo.watchLocal(track)
        }
    }

    override suspend fun readyVideo(on: Boolean) {
        // Nothing of mine is published in a room only listened in.
        if (onlyListening) return
        val room = room ?: return
        ready = on
        if (on) videoWantedAt = android.os.SystemClock.elapsedRealtime()
        if (on) {
            stopping?.cancel()
            val track = prepareVideo(room) ?: return
            // Let go while the track was being published (a slide up and back in the chat's first moments): the camera
            // isn't read, or its reading would stay on with no hint on the screen (2026-11-29, hen: "the scroll is
            // still janky", no work when nothing is shown).
            if (!ready && !liveVideo && !videoWanted) {
                closeVideo()
                return
            }
            capture(track, true)
            // Let go while the reading started: the stop that came then found nothing to stop yet.
            if (!ready && !liveVideo && !videoWanted) closeVideo()
        } else if (!liveVideo && !videoWanted) {
            // Slid back, or let go, with no video live: the track goes (not only the reading).
            closeVideo()
        }
    }

    /** A pending stop of the camera's reading ([LINGER_MS] after the last release), let go by a new press. */
    private var stopping: Job? = null

    /**
     * Stops reading the camera a little after a release: a quick press again uses the camera as it runs (2026-11-25,
     * hen: "quick press should reuse the running camera"), instead of closing it and opening it anew.
     */
    private fun stopLater() {
        stopping?.cancel()
        stopping = scope.launch {
            kotlinx.coroutines.delay(LINGER_MS)
            if (!ready && !liveVideo) camera?.let { capture(it, false) }
        }
    }

    override suspend fun setVideo(on: Boolean) {
        // Nothing of mine is published in a room only listened in.
        if (onlyListening) return
        val room = room ?: return
        val publication = { room.localParticipant.getTrackPublication(Track.Source.CAMERA) }
        if (on) {
            stopping?.cancel()
            videoWanted = true
            videoWantedAt = android.os.SystemClock.elapsedRealtime()
            val track = prepareVideo(room) ?: return
            // The video ended while the track was being published: nothing goes live after its end (2026-11-29; the
            // track stayed unmuted and read, with nothing live on the screen).
            if (!videoWanted) {
                if (!ready) closeVideo()
                return
            }
            liveVideo = true
            capture(track, true)
            if (!videoWanted) {
                if (!ready) closeVideo()
                return
            }
            publication()?.muted = false
            Log.i(TAG, "camera live in the room")
        } else {
            videoWanted = false
            liveVideo = false
            val track = camera ?: return
            publication()?.muted = true
            if (!ready) closeVideo() else if (track === camera) stopLater()
        }
    }

    /**
     * Demoted to a room only listened in ([on], refactor step 4: my push moved to another chat, this one's talker still
     * heard) or made the Main room again: the room stays joined. Demoted, the microphone and the camera are
     * unpublished here, and the app-wide state (the talk video's room, the speakerphone's tuning, the
     * microphone guard) is let go for the Main room's; made Main, it takes them.
     */
    override suspend fun listenOnly(on: Boolean) {
        if (on == onlyListening) return
        val room = room
        if (on) {
            talkingNow = false
            micWanted = false
            stopLinger()
            micRetry?.cancel()
            muting?.cancel()
            stopping?.cancel()
            synchronized(tuning) { speakerphone.end() }
            mic?.let { track ->
                mic = null
                liveNow = false
                sampleCapture.detach()
                room?.let { deviceModule(it)?.requestStopRecording() }
                runCatching { room?.localParticipant?.unpublishTrack(track, true) }
            }
            camera?.let { c ->
                capture(c, false)
                runCatching { room?.localParticipant?.unpublishTrack(c, true) }
                runCatching { c.stop() }
            }
            camera = null
            ready = false
            liveVideo = false
            videoWanted = false
            SpeakerphoneMic.settle(appContext)
            MicGuard.roomClosed()
            if (room != null && LiveTalkVideo.room === room) LiveTalkVideo.room = null
            onlyListening = true
            Log.i(TAG, "the room is only listened in now (my push is in another chat's)")
        } else {
            onlyListening = false
            TalkAudio.roomHearing = { this.room?.let(::othersLive) == true }
            TalkAudio.roomAsCall = { if (this.room != null) joinedAsCall else TalkAudio.chosenCall }
            if (room != null) {
                SpeakerphoneMic.settle(appContext)
                LiveTalkVideo.room = room
                Log.i(TAG, "the room is the main one again (kept joined)")
            }
        }
    }

    /** Their microphone's audio decrypts and is unmuted (a press), not just published and waiting. */
    override val micReady: Boolean get() = mic != null

    /** A press before the microphone's track was there: published now, muted (the press's unmute follows). */
    override suspend fun readyMic(): Boolean {
        // Nothing of mine is published in a room only listened in.
        if (onlyListening) return false
        val room = room ?: return false
        return prepareMic(room, press = true) != null
    }

    override fun hears(identity: String): Boolean {
        if (identity !in decrypting) return false
        val p = room?.remoteParticipants?.values?.firstOrNull { it.identity?.value == identity } ?: return false
        return p.audioTrackPublications.any { (pub, _) -> !pub.muted }
    }

    override suspend fun sendBeat(bytes: ByteArray) {
        val room = room ?: return
        room.localParticipant.publishData(bytes, io.livekit.android.room.track.DataPublishReliability.RELIABLE, TalkBeat.TOPIC)
    }

    override suspend fun sendHeard(bytes: ByteArray) {
        val room = room ?: return
        val result = room.localParticipant.publishData(bytes, io.livekit.android.room.track.DataPublishReliability.RELIABLE, RoomHeard.TOPIC)
        result.exceptionOrNull()?.let { Log.w(TAG, "the heard signal didn't go: ${it.message}") }
    }

    override suspend fun sendView(bytes: ByteArray) {
        val room = room ?: return
        val result = room.localParticipant.publishData(bytes, io.livekit.android.room.track.DataPublishReliability.LOSSY, RoomView.TOPIC)
        result.exceptionOrNull()?.let { Log.w(TAG, "the view didn't go: ${it.message}") }
    }

    override suspend fun sendBattery(bytes: ByteArray) {
        val room = room ?: return
        val result = room.localParticipant.publishData(bytes, io.livekit.android.room.track.DataPublishReliability.RELIABLE, RoomBattery.TOPIC)
        result.exceptionOrNull()?.let { Log.w(TAG, "the battery didn't go: ${it.message}") }
    }

    /** The volume set on each talker's audio track here (WebRTC's own gain: 0 silenced, 1, or the boost). */
    private val volumes = java.util.concurrent.ConcurrentHashMap<String, Double>()
    private var probe: kotlinx.coroutines.Job? = null

    /**
     * The room's audio as numbers, in the log every 2 s while it flows (2026-11-27, hen: "check the microphone and
     * audio"): for each talker heard, the packets that came, their level and energy, what was concealed, and the
     * volume set on their track; for this phone, the packets sent and the microphone's level.
     */
    private suspend fun probeAudio(room: io.livekit.android.room.Room) {
        val last = mutableMapOf<String, Double>()
        val debug = appContext.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        while (true) {
            kotlinx.coroutines.delay(2_000)
            if (talkingNow || liveNow) liveEdge = android.os.SystemClock.elapsedRealtime()
            fun num(s: livekit.org.webrtc.RTCStats, k: String) = (s.members[k] as? Number)?.toDouble()
            room.remoteParticipants.values.forEach { p ->
                val who = p.identity?.value ?: return@forEach
                p.audioTrackPublications.forEach { (pub, track) ->
                    val t = track as? RemoteAudioTrack ?: return@forEach
                    // Counted per publication: a talker can have more than one (an old one left behind).
                    val key = "in:$who:${pub.sid}"
                    val report = runCatching { t.getRTCStats() }.getOrNull() ?: return@forEach
                    report.statsMap.values.filter { it.type == "inbound-rtp" }.forEach { s ->
                        val packets = num(s, "packetsReceived") ?: 0.0
                        val delta = packets - (last.put(key, packets) ?: packets)
                        if (delta > 0) {
                            Log.i(PROBE, "in $who ${pub.sid}: +${delta.toInt()} packets, level ${num(s, "audioLevel")}, energy ${num(s, "totalAudioEnergy")}, concealed ${num(s, "concealedSamples")}, muted ${pub.muted}, volume ${volumes[who] ?: 1.0}${if (who in silenced) " (silenced)" else ""}")
                        }
                    }
                }
            }
            // The same for the camera: nothing may leave while nothing wants video (2026-12-01, hen: the camera was on
            // while I wasn't live; the room's video channel kept sending).
            if (gate().publish) videoWantedAt = android.os.SystemClock.elapsedRealtime()
            room.localParticipant.videoTrackPublications.forEach { (_, track) ->
                val t = track as? io.livekit.android.room.track.LocalVideoTrack ?: return@forEach
                val report = runCatching { t.getRTCStats() }.getOrNull() ?: return@forEach
                val out = report.statsMap.values.firstOrNull { it.type == "outbound-rtp" } ?: return@forEach
                val packets = num(out, "packetsSent") ?: 0.0
                val bytes = num(out, "bytesSent") ?: 0.0
                val frames = num(out, "framesEncoded") ?: 0.0
                val grew = packets - (last.put("vout", packets) ?: packets) > 0 || bytes - (last.put("voutBytes", bytes) ?: bytes) > 0 ||
                    frames - (last.put("voutFrames", frames) ?: frames) > 0
                if (VideoLeak.leaked(grew, android.os.SystemClock.elapsedRealtime(), videoWantedAt, gate().publish)) {
                    Log.w(TAG, "video left while nothing is pushed: +${packets.toInt()} packets, +${bytes.toInt()} bytes; closed")
                    scope.launch { closeVideo() }
                }
            }
            room.localParticipant.audioTrackPublications.forEach { (pub, track) ->
                val t = track as? io.livekit.android.room.track.LocalAudioTrack ?: return@forEach
                val report = runCatching { t.getRTCStats() }.getOrNull() ?: return@forEach
                val out = report.statsMap.values.firstOrNull { it.type == "outbound-rtp" } ?: return@forEach
                val source = report.statsMap.values.firstOrNull { it.type == "media-source" }
                val packets = num(out, "packetsSent") ?: 0.0
                val bytes = num(out, "bytesSent") ?: 0.0
                val delta = packets - (last.put("out", packets) ?: packets)
                val bytesDelta = bytes - (last.put("outBytes", bytes) ?: bytes)
                if (delta > 0 && !pub.muted) Log.i(PROBE, "out: +${delta.toInt()} packets, microphone level ${source?.let { num(it, "audioLevel") }}")
                // First by what the screens show, whatever this transport believes (AudioLeak; 2026-12-01: a stuck mute
                // left [liveNow] set, so the look below saw nothing wrong while the microphone sent for minutes).
                if (!onlyListening && AudioLeak.leaked(delta > 0 && !pub.muted, msSinceShownLive())) {
                    Log.w(TAG, "audio left while the screen shows nothing live: +${delta.toInt()} packets (talking $talkingNow, live $liveNow); muted")
                    muteUnshown()
                    return@forEach
                }
                // Nothing may leave while nothing is pushed: more than a tick since the last live moment and still it grew.
                val quiet = !talkingNow && !liveNow && android.os.SystemClock.elapsedRealtime() - liveEdge > 2_500
                if (quiet && (delta > 0 || bytesDelta > 0)) {
                    Log.w(TAG, "audio left while nothing is pushed: +${delta.toInt()} packets, +${bytesDelta.toInt()} bytes (muted ${pub.muted}); made quiet")
                    quietNow()
                } else if (quiet && debug) {
                    Log.i(PROBE, "quiet: +${delta.toInt()} packets, +${bytesDelta.toInt()} bytes")
                }
            }
        }
    }

    /**
     * Mutes the microphone at once, past every flag and lock a press goes through ([AudioLeak]): what the screens show
     * is the rule. A press shown live by now is left alone.
     */
    private fun muteUnshown() {
        val room = room ?: return
        if (!AudioLeak.leaked(true, msSinceShownLive())) return
        talkingNow = false
        muting?.cancel()
        room.localParticipant.getTrackPublication(Track.Source.MICROPHONE)?.muted = true
        synchronized(quietLock) { mic?.enabled = false }
        liveNow = false
        liveEdge = android.os.SystemClock.elapsedRealtime()
        synchronized(tuning) { if (!talkingNow) speakerphone.end() }
        quietNow()
    }

    /** Talkers whose live audio is silenced now (their clip plays instead), until their next burst. */
    private val silenced = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** Talkers whose push here is a whisper (2026-12-16, hen; Whisper.gain): their voice's gain, until told otherwise. */
    private val softened = java.util.concurrent.ConcurrentHashMap<String, Double>()

    /** [who]'s gain here when heard (not silenced or held): a whisper's, else the room's (the boost or 1). */
    private fun heardGain(who: String): Double = if (hushed) 0.0 else softened[who] ?: roomGain()

    /** I film: every voice here at 0 (FilmHush). */
    @Volatile private var hushed = false

    override fun hush(on: Boolean) {
        if (on == hushed) return
        hushed = on
        if (room == null) return
        setGains()
        Log.i(TAG, if (on) "silent: a film is being made" else "heard again")
    }

    /** Talk went to the ear or back (TalkAudio.onEar): the boost is off there. */
    private val regain: () -> Unit = { setGains() }

    /** Every voice heard here at its gain again. */
    private fun setGains() {
        val room = room ?: return
        room.remoteParticipants.values.forEach { p ->
            val who = p.identity?.value ?: return@forEach
            if (who in silenced || userOf(who) in heldUsers) return@forEach
            val gain = heardGain(who)
            p.audioTrackPublications.forEach { (_, track) -> (track as? RemoteAudioTrack)?.setVolume(gain) }
            volumes[who] = gain
        }
    }

    override fun soften(identity: String, gain: Double?) {
        val before = softened[identity]
        if (gain == null) softened.remove(identity) else softened[identity] = gain.coerceIn(0.0, 1.0)
        if (before == softened[identity]) return
        if (identity in silenced || userOf(identity) in heldUsers) return
        val room = room ?: return
        val volume = heardGain(identity)
        room.remoteParticipants.values.filter { it.identity?.value == identity }.forEach { p ->
            p.audioTrackPublications.forEach { (_, track) -> (track as? RemoteAudioTrack)?.setVolume(volume) }
        }
        volumes[identity] = volume
        Log.i(TAG, "$identity: ${if (gain == null) "no longer a whisper" else "a whisper, at $volume"}")
    }

    override fun silence(identity: String) {
        val room = room ?: return
        silenced += identity
        room.remoteParticipants.values.filter { it.identity?.value == identity }.forEach { p ->
            p.audioTrackPublications.forEach { (_, track) -> (track as? RemoteAudioTrack)?.setVolume(0.0) }
        }
        volumes[identity] = 0.0
        Log.i(TAG, "$identity: live audio silenced (its clip plays)")
    }

    /** Users next to this phone (Together.kt): every device of theirs stays at 0 here. */
    private val heldUsers = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private fun userOf(identity: String): String = com.chencohen.ptt.messaging.Identity.user(identity)

    override fun holdUsers(users: Set<String>) {
        val before = synchronized(heldUsers) { heldUsers.toSet() }
        synchronized(heldUsers) {
            heldUsers.clear()
            heldUsers += users
        }
        val room = room ?: return
        room.remoteParticipants.values.forEach { p ->
            val who = p.identity?.value ?: return@forEach
            val user = userOf(who)
            if (user !in users && user !in before) return@forEach
            val gain = if (user in users || who in silenced) 0.0 else heardGain(who)
            p.audioTrackPublications.forEach { (_, track) -> (track as? RemoteAudioTrack)?.setVolume(gain) }
            volumes[who] = gain
            Log.i(TAG, "$who: ${if (user in users) "together: not played here" else "no longer together: heard again"}")
        }
    }

    override fun unsilence(identity: String) {
        if (!silenced.remove(identity)) return
        if (userOf(identity) in heldUsers) return
        val room = room ?: return
        val volume = heardGain(identity)
        room.remoteParticipants.values.filter { it.identity?.value == identity }.forEach { p ->
            p.audioTrackPublications.forEach { (_, track) -> (track as? RemoteAudioTrack)?.setVolume(volume) }
        }
        volumes[identity] = volume
        Log.i(TAG, "$identity: live audio heard again")
    }

    /**
     * Joined as call audio (from the background with no media rights, or the call volume chosen): it plays as a voice
     * call, which in the normal mode goes to the earpiece, hardly heard (2026-11-27, hen: "sometimes sound very low");
     * the built-in speaker is made the communication device for it while the room is so joined, as long as no headset
     * is on (CallSpeaker, shared with the clips).
     */
    private fun callSpeaker(on: Boolean) {
        if (on) CallSpeaker.take(appContext, speakerHolder) else CallSpeaker.release(appContext, speakerHolder)
    }

    private fun onEvent(event: RoomEvent) {
        when (event) {
            is RoomEvent.ParticipantConnected -> event.participant.identity?.value?.let { listener?.joined(it) }
            is RoomEvent.TrackE2EEStateEvent -> {
                val who = event.participant.identity?.value ?: return
                if (event.participant == room?.localParticipant || event.track?.kind != Track.Kind.AUDIO) return
                // Why a voice isn't heard live can only be told from this (2026-12-01: nothing said so in the log).
                Log.i(TAG, "$who ${event.publication.sid}: decryption ${event.state}")
                if (event.state == E2EEState.OK) {
                    if (decrypting.add(who)) listener?.liveAudio(who)
                } else if (event.state != E2EEState.NEW && event.state != E2EEState.KEY_RATCHETED) {
                    // Its key is missing or wrong: what it says is heard by the clip.
                    decrypting.remove(who)
                }
            }
            // Push-to-video through the room: their camera is watched for frames (LiveTalkVideo).
            is RoomEvent.TrackSubscribed -> {
                val who = event.participant.identity?.value ?: return
                // Boost voice: WebRTC's own gain for their voice (its mixer saturates, no soft limiter there).
                (event.track as? RemoteAudioTrack)?.let {
                    // Their voice tapped from the start: the moment before a recording is always there.
                    taps.getOrPut(who) { VoiceTap() }.attach(it)
                    // Live already as they are first heard here, during this phone's own press: as media too.
                    if (!event.publication.muted) SpeakerphoneMic.yieldToTalk(appContext)
                    // Silenced for this burst (its clip plays) before their track was here: still not played over it.
                    val gain = if (who in silenced || userOf(who) in heldUsers) 0.0 else heardGain(who)
                    if (gain != 1.0) it.setVolume(gain)
                    volumes[who] = gain
                }
                (event.track as? io.livekit.android.room.track.VideoTrack)?.let {
                    // The full layer for the box on screen (2026-11-25, hen: "very blocky": the low one, 180×240, shown
                    // large); the server still drops to a lower one when the link can't carry it.
                    (event.publication as? io.livekit.android.room.track.RemoteTrackPublication)?.setVideoQuality(io.livekit.android.room.track.VideoQuality.HIGH)
                    LiveTalkVideo.subscribed(who, it)
                }
            }
            is RoomEvent.TrackUnsubscribed -> event.participant.identity?.value?.let {
                if (event.track.kind == Track.Kind.VIDEO) LiveTalkVideo.gone(it) else {
                    decrypting.remove(it)
                    (event.track as? RemoteAudioTrack)?.let { t -> taps[it]?.detach(t) }
                }
            }
            is RoomEvent.TrackUnpublished -> event.participant.identity?.value?.let {
                if (event.publication.kind == Track.Kind.VIDEO) LiveTalkVideo.gone(it) else {
                    decrypting.remove(it)
                    listener?.stopped(it)
                }
            }
            // Their microphone muted (released, after its tail): they stopped transmitting (2026-11-25, hen).
            is RoomEvent.TrackMuted -> {
                val who = event.participant.identity?.value
                if (who != null && event.participant != room?.localParticipant && event.publication.kind == Track.Kind.AUDIO) listener?.stopped(who)
            }
            // Their microphone went live during this phone's own press (both talking, hands-free): the press's
            // communication mode goes, so they are heard as media on the loudspeaker (SpeakerphoneMic).
            is RoomEvent.TrackUnmuted -> {
                if (event.participant != room?.localParticipant && event.publication.kind == Track.Kind.AUDIO) {
                    // Their voice is taken from the track they talk on now.
                    val who = event.participant.identity?.value
                    (event.publication.track as? RemoteAudioTrack)?.let { t -> who?.let { taps[it]?.attach(t) } }
                    SpeakerphoneMic.yieldToTalk(appContext)
                }
            }
            // "Still pushing" (TalkBeat), sealed with their room key.
            is RoomEvent.DataReceived -> when (event.topic) {
                TalkBeat.TOPIC -> event.participant?.identity?.value?.let { listener?.beat(it, event.data) }
                // "Playing now" (RoomHeard), sealed with the receiver's key.
                RoomHeard.TOPIC -> event.participant?.identity?.value?.let { listener?.heard(it, event.data) }
                // A contact's battery (RoomBattery), sealed with the receiver's key.
                RoomBattery.TOPIC -> event.participant?.identity?.value?.let { listener?.battery(it, event.data) }
                // What a viewer shows of my video (RoomView), sealed with the receiver's key.
                RoomView.TOPIC -> event.participant?.identity?.value?.let { listener?.view(it, event.data) }
                else -> {}
            }
            is RoomEvent.ParticipantDisconnected -> event.participant.identity?.value?.let {
                listener?.gone(it)
                decrypting.remove(it)
                LiveTalkVideo.gone(it)
            }
            is RoomEvent.Disconnected -> {
                // The room is gone (the network, the server, this device joined again elsewhere): everything of it
                // goes here too, as when it is left, so no press stays "live" into nothing, the speakerphone tuning
                // doesn't stay on (the next room would sound like a phone call) and the room itself is released.
                Log.i(TAG, "the room was lost (${event.reason})")
                // Only the room this phone is in: an older one's late end says nothing about the one joined since.
                if (room === event.room) {
                    leave()
                    listener?.left()
                }
            }
            else -> {}
        }
    }

    /**
     * The published microphone's samples, encoded to Opus for the clip: 16-bit PCM from the track's sink, mixed to
     * mono and brought to 48 kHz when the microphone gives something else.
     */
    private class SampleCapture(private val onBuffer: () -> Unit) : TalkCapture {
        private val lock = Any()
        private var onPacket: ((ByteArray) -> Unit)? = null
        private var encoder: OpusEncoder? = null
        private var track: LocalAudioTrack? = null
        private val frame = ShortArray(TalkAudioFormat.SAMPLES_PER_FRAME)
        private var filled = 0
        private var resampleAt = 0.0
        /** The last [BEFORE_MS] before a press, kept while the microphone runs muted: the clip starts with them. */
        private val before = ShortArray(TalkAudioFormat.SAMPLE_RATE * BEFORE_MS / 1000)
        private var beforeAt = 0
        private var beforeFull = false

        private val sink = AudioTrackSink { data, bits, rate, channels, frames, _ -> take(data, bits, rate, channels, frames) }

        override fun start(onPacket: (ByteArray) -> Unit): Boolean = synchronized(lock) {
            if (this.onPacket != null) return false
            encoder = try {
                OpusEncoder()
            } catch (e: Exception) {
                Log.w(TAG, "no Opus encoder", e)
                return false
            }
            this.onPacket = onPacket
            filled = 0
            // The moment before the press first (kept from [take] while the recorder is warm).
            val enc = encoder!!
            val n = if (beforeFull) before.size else beforeAt
            val start = if (beforeFull) beforeAt else 0
            for (k in 0 until n) {
                frame[filled++] = before[(start + k) % before.size]
                if (filled == frame.size) {
                    enc.encode(frame).forEach(onPacket)
                    filled = 0
                }
            }
            beforeAt = 0
            beforeFull = false
            true
        }

        override fun stop() {
            synchronized(lock) {
                val enc = encoder ?: return
                val out = onPacket
                encoder = null
                onPacket = null
                if (out != null) {
                    if (filled > 0) enc.encode(frame, filled).forEach(out)
                    enc.finish().forEach(out)
                }
                filled = 0
                enc.release()
            }
        }

        fun attach(track: LocalAudioTrack) {
            synchronized(lock) { this.track = track }
            track.addSink(sink)
        }

        fun detach() {
            val t = synchronized(lock) { track.also { track = null } } ?: return
            runCatching { t.removeSink(sink) }
        }

        private fun take(data: ByteBuffer, bits: Int, rate: Int, channels: Int, frames: Int) {
            if (bits != 16 || channels < 1 || rate <= 0) return
            onBuffer()
            synchronized(lock) {
                val enc = encoder
                val out = onPacket
                val pcm = data.duplicate().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val step = rate.toDouble() / TalkAudioFormat.SAMPLE_RATE
                if (enc == null || out == null) {
                    // Not recording a clip: the ring of the moment before keeps going.
                    var at = resampleAt
                    while (at < frames) {
                        val i = at.toInt()
                        var sum = 0
                        for (c in 0 until channels) sum += pcm.get(i * channels + c)
                        before[beforeAt++] = (sum / channels).toShort()
                        if (beforeAt == before.size) {
                            beforeAt = 0
                            beforeFull = true
                        }
                        at += step
                    }
                    resampleAt = at - frames
                    return
                }
                // Picks the nearest input sample for each 48 kHz output sample (the microphone is 48 kHz on phones,
                // so this is normally a straight copy).
                while (resampleAt < frames) {
                    val i = resampleAt.toInt()
                    var sum = 0
                    for (c in 0 until channels) sum += pcm.get(i * channels + c)
                    frame[filled++] = (sum / channels).toShort()
                    if (filled == frame.size) {
                        // The echo catch hears it too (Together.kt).
                        MicTap.sink?.invoke(frame, frame.size)
                        enc.encode(frame).forEach(out)
                        filled = 0
                    }
                    resampleAt += step
                }
                resampleAt -= frames
            }
        }
    }

    /**
     * One talker's voice from the room's track: 16-bit PCM from the track's sink, mixed to mono and brought to 48 kHz,
     * the last [VOICE_BEFORE_MS] always kept; recording ([start]), encoded to Opus as this phone's own clips are, up to
     * [VOICE_MAX_MS] (about a renewal's length: memory stays bounded), until [take]. The sink gets their voice whatever
     * its volume here (a silenced talker is still recorded).
     */
    private class VoiceTap {
        /** Taken by the sink on the audio thread: never held while calling into WebRTC ([SinkSlot]). */
        private val lock = Any()
        private var encoder: OpusEncoder? = null
        private var packets = mutableListOf<ByteArray>()
        private val frame = ShortArray(TalkAudioFormat.SAMPLES_PER_FRAME)
        private var filled = 0
        private var encodedFrames = 0
        private var resampleAt = 0.0
        private val before = ShortArray(TalkAudioFormat.SAMPLE_RATE * VOICE_BEFORE_MS / 1000)
        private var beforeAt = 0
        private var beforeFull = false
        private val sink = AudioTrackSink { data, bits, rate, channels, frames, _ -> take(data, bits, rate, channels, frames) }

        private val slot = SinkSlot<RemoteAudioTrack>(add = { it.addSink(sink) }, remove = { it.removeSink(sink) })

        fun attach(t: RemoteAudioTrack) = slot.attach(t)

        fun detach(only: RemoteAudioTrack? = null) = slot.detach(only)

        fun start() = synchronized(lock) {
            if (encoder != null) return
            encoder = try {
                OpusEncoder()
            } catch (e: Exception) {
                Log.w(TAG, "no Opus encoder for a talker's voice", e)
                return
            }
            packets = mutableListOf()
            encodedFrames = 0
            filled = 0
            // The moment before first: the burst's first word.
            val n = if (beforeFull) before.size else beforeAt
            val from = if (beforeFull) beforeAt else 0
            for (k in 0 until n) push(before[(from + k) % before.size])
            beforeAt = 0
            beforeFull = false
        }

        /** What was recorded, and recording stops. */
        fun take(): List<ByteArray> = synchronized(lock) {
            val enc = encoder ?: return emptyList()
            encoder = null
            if (filled > 0 && encodedFrames < MAX_FRAMES) packets += enc.encode(frame, filled)
            packets += enc.finish()
            enc.release()
            filled = 0
            packets.also { packets = mutableListOf() }
        }

        private fun push(sample: Short) {
            frame[filled++] = sample
            if (filled == frame.size) {
                filled = 0
                if (encodedFrames >= MAX_FRAMES) return
                encodedFrames++
                packets += encoder?.encode(frame).orEmpty()
            }
        }

        private fun take(data: ByteBuffer, bits: Int, rate: Int, channels: Int, frames: Int) {
            if (bits != 16 || channels < 1 || rate <= 0) return
            synchronized(lock) {
                val pcm = data.duplicate().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val step = rate.toDouble() / TalkAudioFormat.SAMPLE_RATE
                val recording = encoder != null
                while (resampleAt < frames) {
                    val i = resampleAt.toInt()
                    var sum = 0
                    for (c in 0 until channels) sum += pcm.get(i * channels + c)
                    val sample = (sum / channels).toShort()
                    if (recording) push(sample) else {
                        before[beforeAt++] = sample
                        if (beforeAt == before.size) {
                            beforeAt = 0
                            beforeFull = true
                        }
                    }
                    resampleAt += step
                }
                resampleAt -= frames
            }
        }

        companion object {
            const val VOICE_BEFORE_MS = 1_000
            const val VOICE_MAX_MS = 60_000
            val MAX_FRAMES = VOICE_MAX_MS / TalkAudioFormat.FRAME_MS
        }
    }

    private companion object {
        const val MIC_RETRY_MS = 2_000L
        const val MIC_RETRY_MAX_MS = 60_000L
        const val PROBE = "TalkAudioProbe"
        const val TAG = "LiveKitTalk"
        /** The longest the camera's track may take to be published into the room. */
        const val PUBLISH_CAMERA_MS = 10_000L

        /** How much of the moment before a press the clip starts with, while the recorder is warm. */
        const val BEFORE_MS = 300

        /** The microphone stays unmuted this long after the release, so the last words still on their way leave. */
        const val TAIL_MS = 300L

        /**
         * How long after [quietNow] the recorder is prewarmed: the second enabled edge's native stop lands after the
         * call returns and closes a recorder prewarmed before it (seen closed 1 of 5 on the emulator, 2026-12-01).
         */
        const val PREWARM_AFTER_QUIET_MS = 100L

        /** How often the microphone held open after a push is looked at ([lingerMic]). */
        const val LINGER_LOOK_MS = 250L

        /**
         * How long after a publish the microphone is made quiet when no buffer of its recorder came by then
         * (QuietOnFirstBuffer). Well after it: 150 ms ran beside the first buffer, and the second quiet, on a recorder
         * the first had just stopped, opened the microphone again (2 of 3 chats opened on the S25, 2026-12-24).
         */
        const val QUIET_AFTER_PUBLISH_MS = 1_000L

        /**
         * How long the camera keeps reading into the room after a release: none (2026-11-25, hen: the camera only from
         * the start of the slide up, PushGesture's Warm, or while video is live). A quick press again opens it anew, one step at a time
         * (capturingLock), so it never comes up black.
         */
        const val LINGER_MS = 0L

        /** LiveKit takes the key as a string it derives the AES key from: the 32 random bytes, in base64. */
        fun encode(key: ByteArray): String = Base64.encodeToString(key, Base64.NO_WRAP)
    }
}
