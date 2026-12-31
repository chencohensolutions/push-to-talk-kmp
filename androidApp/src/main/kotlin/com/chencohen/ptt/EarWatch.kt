package com.chencohen.ptt

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.chencohen.ptt.talk.CallSpeaker
import com.chencohen.ptt.talk.SpeakerphoneMic
import com.chencohen.ptt.talk.TalkAudio
import com.chencohen.ptt.talk.live.EarCall
import com.chencohen.ptt.talk.live.EarListen
import com.chencohen.ptt.talk.live.LockKind
import com.chencohen.ptt.talk.live.PushMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Listening at the ear in a hands-free call (2026-12-31, hen: "when both hands free, i want to be able to talk without
 * speaker while listening closely like a phone call"). The rule is shared ([EarListen]); this gives it what the phone
 * knows (the call, the proximity sensor, the screen, headphones, who has the audio) and does what it says: the earpiece
 * (SpeakerphoneMic.ear), the dark screen, my camera. One for the whole app and not a screen's, so it works on the lock
 * view, over other apps and with nothing of Talk's open: what keeps the call going there (TalkReadyService) keeps the
 * process. It costs nothing until I am hands-free, and the sensor runs only in a call.
 */
object EarWatch {
    private const val TAG = "EarWatch"

    /** How often it looks with nothing having told of a change: a held gap running out, the audio's owner or mode. */
    private const val TICK_MS = 1_000L

    /** The room joined again or a press's microphone tuning going makes the earpiece unavailable for a moment: not at once. */
    private const val GRACE_MS = 1_500L

    /** The call's switch: in which chat's call, and whether it is on. */
    data class Switch(val chat: String, val kept: Boolean)

    private val shown = MutableStateFlow<Switch?>(null)

    /** The switch at the end of the call's pill; null: none (no call, no earpiece, headphones on). */
    val switch: StateFlow<Switch?> = shown

    /** One at a time: the rule isn't thread safe. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val sound = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())

    private lateinit var app: Context
    private val audio by lazy { app.getSystemService(AudioManager::class.java) }
    private val power by lazy { app.getSystemService(PowerManager::class.java) }

    /** Dark while the sensor is covered; null on a phone that can't. */
    private val dark: PowerManager.WakeLock? by lazy {
        if (!power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) null
        else power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "talk:ear").apply { setReferenceCounted(false) }
    }

    private val rule = EarListen()
    private var calls = EarCall()
    private var watching = false
    private var headset = false
    private var availableAt = Long.MIN_VALUE / 2

    @Volatile private var near: Boolean? = null

    /** Where the sound should be; [follow] brings it there. */
    private val wanted = MutableStateFlow(false)

    fun start(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        TalkAudio.onEar += { talkRouteChanged(app) }
        scope.launch {
            messagingState(app).map { it.talk.myHandsFreeSince.isNotEmpty() }.distinctUntilChanged().collectLatest { handsFree ->
                if (!handsFree) {
                    calls = EarCall()
                    look()
                    return@collectLatest
                }
                coroutineScope {
                    launch { messagingState(app).distinctUntilChangedBy { it.talk }.collect { look() } }
                    while (true) {
                        delay(TICK_MS)
                        look()
                    }
                }
            }
        }
        sound.launch { follow() }
    }

    /** A tap on the switch of [chat]'s call. */
    fun tap(chat: String) {
        scope.launch {
            rule.tap(chat)
            look()
        }
    }

    /** What the phone knows now, through the rule, done. On [scope]. */
    private fun look() {
        val now = SystemClock.elapsedRealtime()
        val state = messagingState(app).value
        val view = if (state.talk.myHandsFreeSince.isEmpty()) null else liveView(app, state)
        val call = view?.let { calls.at(it, now) }
        watch(call != null)
        val had = headset
        headset = call != null && CallSpeaker.elsewhere(audio)
        if (call != null && had && !headset) sound.launch { SpeakerphoneMic.locked { CallSpeaker.again(audio) } }
        if (call != null && SpeakerphoneMic.earpiece(app)) availableAt = now
        val mine = call?.let { view.chats[it] }?.takeIf { !it.paused }?.mine?.takeIf { it.handsFree }
        val out = rule.next(
            EarListen.Now(
                call = call,
                earpiece = now - availableAt < GRACE_MS && !TalkAudio.callHasAudio && !TalkAudio.inCallSession,
                headset = headset,
                near = near,
                lit = power.isInteractive,
                camera = mine?.mode == PushMode.HANDS_FREE_VIDEO,
            ),
            now,
        )
        darken(out.screenOff)
        wanted.value = out.atEar
        shown.value = out.switchIn?.let { Switch(it, out.kept) }
        when (out.camera) {
            EarListen.Camera.PAUSE -> {
                Log.i(TAG, "at the ear: my camera pauses")
                lockPush(app, LockKind.VOICE)
            }
            // Only into my own run going on here: Lock is for the push that has the microphone.
            EarListen.Camera.RESUME -> if (mine != null) {
                Log.i(TAG, "lowered: my camera is back")
                lockPush(app, LockKind.VIDEO)
            }
            null -> Unit
        }
    }

    /**
     * The sound to where it is wanted, one change after the other and off the main thread. At the ear it is asked for
     * again every second: the mode may not have been ours to set yet, or a call took it back for a moment.
     */
    private suspend fun follow() {
        wanted.collectLatest { ear -> while (!SpeakerphoneMic.ear(app, ear) || ear) delay(TICK_MS) }
    }

    /** The screen dark while covered. Given back against the cheek (the call ended), it stays dark until uncovered. */
    private fun darken(on: Boolean) {
        val lock = dark ?: return
        if (on == lock.isHeld) return
        runCatching { if (on) lock.acquire() else lock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) }
            .onFailure { Log.w(TAG, "the screen can't follow the sensor", it) }
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = lookSoon()
    }

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = lookSoon()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = lookSoon()
    }

    private fun lookSoon() {
        scope.launch { look() }
    }

    /** The sensor, the screen and the headphones, while in a call. */
    private fun watch(on: Boolean) {
        if (on == watching) return
        watching = on
        main.post {
            if (on) {
                Proximity.watch(app, this) { covered ->
                    near = covered
                    lookSoon()
                }
                app.registerReceiver(
                    screen,
                    IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) },
                    Context.RECEIVER_NOT_EXPORTED,
                )
                audio.registerAudioDeviceCallback(devices, main)
            } else {
                Proximity.unwatch(app, this)
                near = null
                app.unregisterReceiver(screen)
                audio.unregisterAudioDeviceCallback(devices)
            }
        }
    }
}
