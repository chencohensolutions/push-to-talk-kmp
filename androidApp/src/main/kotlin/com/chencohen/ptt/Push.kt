package com.chencohen.ptt

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.google.android.gms.tasks.Task
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The app's process: notifications for texts that come in (Notifications), and FCM's pushes (docs/design.md,
 * "Push"). From phase 3 the phone holds no socket in the background: the server's push wakes it ([TalkMessagingService]),
 * it connects, takes its queue, and closes again.
 */
class TalkApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Voice bubbles as text: Settings › Talk shows its model and engine. */
    var pushSpeech: com.chencohen.ptt.speech.PushSpeech? = null
        private set

    override fun onCreate() {
        super.onCreate()
        // The debug build's UI lab runs in a process of its own and uses none of this (docs/screens/ui-lab.md).
        if (getProcessName().endsWith(":uilab")) return
        // Test builds: receipts and the faces they move, in the log (ReceiptTrace; docs/emulator-driving.md).
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            com.chencohen.ptt.messaging.ReceiptTrace.sink = { android.util.Log.i("TalkReceipt", it) }
        }
        TalkMuteWatch.start(this)
        Notifications.createChannel(this)
        TalkNotifications.createChannels(this)
        val notifications = Notifications(this)
        setMessageNotifier(this, notifications)
        SaverNotices.watch(this)
        setOriginalUploadsScheduler(this) { either -> OriginalUploads.schedule(this, either) }
        QuickReplyWindow.notifications = notifications
        TalkPlaying.onQuietEnd = { notifications.postQuietly() }
        com.chencohen.ptt.talk.AndroidTalkVideoOut.onStep = { WakeTimeline.mark(it) }
        setTalkHost(this, AndroidTalkHost(this))
        // The one answer to "may Talk sound from the background now" (2026-11-30): a service with while-in-use rights,
        // and Android's own mute reports on the app's players.
        setSoundRights(this, object : com.chencohen.ptt.talk.SoundRights {
            override fun granted() = StayConnectedService.running || (TalkReadyService.running && TalkReadyService.withRights)
            override fun mutedNow() = TalkMuteWatch.mutedNow

            // As AndroidTalkHost.prepareToPlay does it: with the screen off Talk opens by itself and plays; else it is late.
            override fun playsLate(chat: String) = !granted() &&
                (getSystemService(android.os.PowerManager::class.java).isInteractive || !TalkPlaying.canOpen(this@TalkApp, chat))
        })
        // Voice bubbles as text (2026-11-30, hen; 2026-12-01: each phone for itself): written out here; a missed push's words go in its notification.
        val speech = com.chencohen.ptt.speech.PushSpeech(this).also { pushSpeech = it }
        setPushSpeech(this, speech) { chat, _, clip, text -> scope.launch { TalkNotifications.words(this@TalkApp, chat, clip, text) } }
        messagingState(this).value.talkSettings.let { talk ->
            if (talk.writeOutPushes) speech.prepare(talk.speechLanguagesInUse(java.util.Locale.getDefault().language))
        }
        // The passport portrait on the S25's NPU (2026-12-14, hen); the CPU elsewhere. Nothing is downloaded here.
        com.chencohen.ptt.face.QnnPortrait.register(this)
        CallNotifications.createChannels(this)
        // Driving (2026-12-05, hen: "only when android auto is connected or disconnected"; Status.kt): Android Auto's own
        // word that the phone is projected or in a car with Android Automotive. Only told to contacts it's shared with.
        runCatching {
            androidx.car.app.connection.CarConnection(this).type.observeForever { type ->
                val car = type == androidx.car.app.connection.CarConnection.CONNECTION_TYPE_PROJECTION ||
                    type == androidx.car.app.connection.CarConnection.CONNECTION_TYPE_NATIVE
                setDriving(this, car)
            }
        }
        CallNotifications.createChannels(this)
        AppUpdates.createChannel(this)
        OriginalDownloadService.watch(this)
        MediaSendService.watch(this)
        LocationReader.start(this)
        LocationService.watch(this)
        // LiteRT from Play services for the car's speech detector (Android Auto); Silero in Kotlin without it.
        com.chencohen.ptt.talk.LiteRtSpeechDetector.initialize(this)
        setCallHost(this, AndroidCallHost(this))
        // A hands-free call listened to at the ear (2026-12-31, hen), whatever screen is up, or none.
        EarWatch.start(this)
        // The room heard from the background without media rights: as call audio (TalkAudio.playAsCall). The same
        // rule as for clips (AndroidTalkHost.prepareToPlay): media whenever Android lets it sound (TalkSound.kind).
        com.chencohen.ptt.talk.TalkAudio.playAsCall = {
            // Or the call volume chosen (Settings › Talk › Play voice on).
            com.chencohen.ptt.talk.TalkAudio.chosenCall || com.chencohen.ptt.talk.TalkSound.kind(
                onScreen = TalkReadyService.appOnScreen(),
                readyWithRights = TalkReadyService.running && TalkReadyService.withRights,
                stayConnected = StayConnectedService.running,
            ) == com.chencohen.ptt.talk.TalkSound.Kind.Call
        }
        com.chencohen.ptt.talk.TalkAudio.boost = { messagingState(this).value.talkSettings.boostVoice }
        com.chencohen.ptt.talk.TalkAudio.output = { messagingState(this).value.talkSettings.talkOutput }
        // Not while this phone saves its battery (BatterySaver): a press opens it then.
        com.chencohen.ptt.talk.TalkAudio.keepMicReady = { messagingState(this).value.let { it.talkSettings.keepMicReady && !it.saver.own } && !com.chencohen.ptt.talk.TalkAudio.filmCamera }
        // Open and muted for 10 s after a push (MicLinger): only with Talk on the screen, and never saving the battery.
        com.chencohen.ptt.talk.TalkAudio.lingerMic = { MainActivity.onScreen && !messagingState(this).value.saver.own && !com.chencohen.ptt.talk.TalkAudio.filmCamera }
        // The switch turned on or off, or the saving begun or over: the recorder opens or closes at once
        // (LiveKitTalkTransport.keepReadyChanged).
        scope.launch {
            messagingState(this@TalkApp).map { it.talkSettings.keepMicReady && !it.saver.own }.distinctUntilChanged().drop(1)
                .collect { com.chencohen.ptt.talk.TalkAudio.keepReadyChanged() }
        }
        // The silent warm-up (2026-11-24, hen): someone opened a chat with this user; the room is joined quietly, the
        // process kept by Talk's quiet service (its notification is the least important and silent; nothing lights).
        setWarmHost(this, object : com.chencohen.ptt.messaging.WarmHost {
            override fun warm(chat: String?, on: Boolean) {
                Log.i("Warm", if (on) "warm for $chat: in the room quietly" else "warm-up over")
                // What comes through the room shows as any push does (the floating window).
                if (on) TalkPlaying.watch(this@TalkApp)
                if (on && !TalkReadyService.running) {
                    runCatching { startForegroundService(android.content.Intent(this@TalkApp, TalkReadyService::class.java)) }
                        .onFailure { Log.w("Warm", "no quiet service: the room lasts while the process does", it) }
                }
            }
        })
        // Show in Android Contacts: the entries follow Talk's contacts (names, added, removed).
        scope.launch {
            messagingState(this@TalkApp).map { s -> s.contacts.filter { it.paired && !it.blocked }.map { Triple(it.user, it.name, it.shownEmail) } }
                .distinctUntilChanged()
                .collect { AndroidContacts.sync(this@TalkApp, messagingState(this@TalkApp).value.contacts) }
        }
        // A push whose room couldn't be reached, or was lost under it: one short buzz as it falls back to ready, and
        // no words (2026-11-27, hen: "show connection indication without words, only visual").
        scope.launch {
            messagingState(this@TalkApp)
                .map { s -> s.talk.own?.takeIf { it.phase == com.chencohen.ptt.talk.TalkPhase.REFUSED && it.refusal == com.chencohen.ptt.talk.OwnTalk.ROOM }?.startedAt }
                .distinctUntilChanged()
                .collect { failed ->
                    if (failed != null) runCatching {
                        getSystemService(android.os.Vibrator::class.java)
                            ?.vibrate(android.os.VibrationEffect.createOneShot(70, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                    }
                }
        }
        // Download saved calls automatically (Settings › Calls › Save calls › Download saved calls, 2026-11-23, hen):
        // when a call this phone saved ends, CallDownloads schedules the fetch under the chosen Wi-Fi/charging terms.
        scope.launch {
            var savedCall: String? = null
            callState(this@TalkApp).collect { call ->
                when {
                    call == null -> savedCall = null
                    call.saving -> savedCall = call.id
                    call.phase == com.chencohen.ptt.calls.CallPhase.ENDED && call.id == savedCall -> {
                        CallDownloads.schedule(this@TalkApp, call.id)
                        savedCall = null
                    }
                }
            }
        }
    }
}

/** This phone's FCM registration with the server. */
object Push {
    private const val TAG = "Push"

    /**
     * Gives the server this phone's FCM token and whether notifications are on, when either changed ([token]: a new
     * one from FCM). Called when the app comes to the front and when FCM makes a new token. A phone without Google
     * Play services gets no token: it receives only while the app is open.
     */
    suspend fun register(context: Context, token: String? = null) {
        val current = token ?: runCatching { FirebaseMessaging.getInstance().token.await() }
            .onFailure { Log.w(TAG, "no FCM token", it) }.getOrNull()
        val enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        runCatching { registerPush(context, current, enabled) }
            .onSuccess { Log.i(TAG, "registered: token ${if (current != null) "yes" else "no"}, notifications $enabled") }
            .onFailure { Log.w(TAG, "registerPush", it) }
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnCompleteListener { task ->
        val error = task.exception
        when {
            error != null -> cont.resumeWithException(error)
            task.isCanceled -> cont.cancel()
            else -> cont.resume(task.result)
        }
    }
}

/**
 * The server's pushes: a data message with {"kind": ...} ("message", "sync", "talk", "call", ...) and "where", the
 * server's address record sealed for its phones. Each one means "connect and take your queue": what came in is shown
 * by Notifications as it is read. "moved" (the server's address changed) only brings the new addresses and connects.
 */
class TalkMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val kind = message.data["kind"] ?: return
        // Android may demote a high-priority push that ends in no notification (the warm-up's): logged as it came.
        Log.i("Push", "woken: $kind (priority ${message.priority}, sent ${message.originalPriority})")
        WakeTimeline.begin("push ($kind)")
        val app = applicationContext as TalkApp
        // Where the server is now: kept first, so this wake-up (or the next try) reaches it even after it moved.
        message.data["where"]?.let { runCatching { serverRecordFromPush(app, it) }.onFailure { e -> Log.w("Push", "where", e) } }
        // A new app release on the server's GitHub watch: no queue to take (docs/design.md, "App updates").
        if (kind == "app_update") {
            AppUpdates.onPush(app)
            PlayUpdates.onPush(app)
            return
        }
        // onMessageReceived runs on its own thread, with about 20 seconds before Android may stop the process. A burst
        // that plays starts a talk session (a phone-call service), which keeps the process for it: the wake-up goes
        // on past those seconds then, until the session's reply time is over.
        val wake = app.scope.launch { wakeForPush(app) }
        runBlocking {
            withTimeoutOrNull(18_000) {
                // A ringing call (a Telecom call) keeps the process too.
                while (wake.isActive && !TalkReady.active && !TalkSession.active && !callKeepsProcess()) kotlinx.coroutines.delay(100)
            }
        }
    }

    override fun onNewToken(token: String) {
        val app = applicationContext as TalkApp
        app.scope.launch { Push.register(app, token) }
    }
}
