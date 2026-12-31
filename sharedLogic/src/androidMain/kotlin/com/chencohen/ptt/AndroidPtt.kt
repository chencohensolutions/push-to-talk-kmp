package com.chencohen.ptt

import com.chencohen.ptt.util.logFailures
import android.content.Context
import android.os.Build
import com.chencohen.ptt.connection.ConnectionController
import com.chencohen.ptt.crypto.DeviceAddress
import com.chencohen.ptt.crypto.LibsignalCryptoEngine
import com.chencohen.ptt.messaging.filmedNow
import com.chencohen.ptt.messaging.ApolloMessagingApi
import com.chencohen.ptt.messaging.Messaging
import com.chencohen.ptt.messaging.MessagingController
import com.chencohen.ptt.messaging.MessagingStore
import com.chencohen.ptt.talk.live.liveInputs
import com.chencohen.ptt.messaging.PairingController
import com.chencohen.ptt.relay.KtorFrameConnector
import com.chencohen.ptt.store.SqlCipherStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.withContext
import kotlin.random.asKotlinRandom
import com.chencohen.ptt.messaging.MessageNotifier
import com.chencohen.ptt.enrollment.AndroidDeviceKeyStore
import com.chencohen.ptt.enrollment.CertificateRenewal
import com.chencohen.ptt.enrollment.EnrollmentController
import com.chencohen.ptt.enrollment.HttpRenewApi
import com.chencohen.ptt.network.AndroidMtlsHttpClientFactory
import com.chencohen.ptt.server.ServerHttp
import com.chencohen.ptt.settings.PttSettings
import com.chencohen.ptt.settings.SettingsController
import com.chencohen.ptt.settings.SharedPreferencesStore

// Android entry points into the shared logic (journal's AndroidJournal.kt): the controllers the app keeps alive.

private fun settings(context: Context) = PttSettings(SharedPreferencesStore(context))

private var serverHttp: ServerHttp? = null

/** The app's one client for the server; one per process. */
@Synchronized
private fun serverHttp(context: Context): ServerHttp =
    serverHttp ?: ServerHttp(settings(context), AndroidMtlsHttpClientFactory(context)).also { serverHttp = it }

/** The connection to the server: home's status, and finding the server when its address changes. */
fun createConnectionController(context: Context): ConnectionController =
    ConnectionController(settings = settings(context), http = serverHttp(context))

/** The enrollment wizard; a successful enrollment switches [connection] to the new identity. */
fun createEnrollmentController(context: Context, connection: ConnectionController): EnrollmentController =
    EnrollmentController(
        settings = settings(context),
        clientFactory = AndroidMtlsHttpClientFactory(context),
        keyStore = AndroidDeviceKeyStore(),
        defaultDeviceName = Build.MODEL,
        onEnrolled = {
            connection.useEnrolledIdentity(it.serverUrl, it.identityAlias, it.discovery, it.serverCa, it.device)
        },
        random = java.security.SecureRandom().asKotlinRandom(),
    )

/** Renews this device's certificate in its last 30 days; a renewal switches [connection] to the new identity. */
fun createCertificateRenewal(context: Context, connection: ConnectionController): CertificateRenewal {
    val settings = settings(context)
    return CertificateRenewal(
        settings = settings,
        keyStore = AndroidDeviceKeyStore(),
        api = HttpRenewApi(serverHttp(context)),
        test = CertificateRenewal.connectionTest(settings, AndroidMtlsHttpClientFactory(context)),
        onRenewed = connection::useRenewedIdentity,
    )
}

/** The Settings screen: the server, this device, and Register again. */
fun createSettingsController(context: Context, connection: ConnectionController): SettingsController =
    SettingsController(settings(context), connection.state)

/** Messaging's own thread: the crypto engine and the encrypted database run on it one thing at a time. */
@OptIn(ExperimentalCoroutinesApi::class)
private val messagingWork = Dispatchers.IO.limitedParallelism(1)

/** Work nobody waits for, on Messaging's thread (a notification's action, the floating window's): a failure is logged. */
private val background = CoroutineScope(SupervisorJob() + messagingWork + logFailures)

/** The encrypted database: one per process, opened on [messagingWork] at first use. */
private var secureStore: SqlCipherStore? = null

/** The one hub of the process: the screens' controllers and the push service share it. */
private var hub: Messaging? = null

/** Push-to-video's camera, for the Talk screen's preview. */
var talkVideoCapture: com.chencohen.ptt.talk.AndroidTalkVideoCapture? = null
    private set

private fun hasDecoder(mime: String): Boolean = runCatching {
    android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
        !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
    }
}.getOrDefault(false)

/** What a revoked device does: the screens' connection checks again, so home shows Register again. */
@Volatile
private var onRevokedNow: () -> Unit = {}

/**
 * Keys, /ws, pairing and contacts, for the screens' two controllers: the process's one hub, with [connection] told
 * when the device is revoked (close code 4003).
 */
private fun messaging(context: Context, connection: ConnectionController): Messaging {
    onRevokedNow = { connection.connect() }
    return hub(context)
}

/** The roads' two threads. */
@OptIn(ExperimentalCoroutinesApi::class)
private val roadsWork = Dispatchers.IO.limitedParallelism(1)

@OptIn(ExperimentalCoroutinesApi::class)
private val planningWork = Dispatchers.IO.limitedParallelism(1)

/** Wi-Fi, or another network that isn't paid by the megabyte. */
private fun unmetered(context: Context): Boolean = runCatching {
    val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java)
    connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
}.getOrDefault(false)

@Synchronized
private fun hub(context: Context): Messaging {
    hub?.let { return it }
    val settings = settings(context)
    val http = serverHttp(context)
    val store = secureStore ?: SqlCipherStore(context.applicationContext).also { secureStore = it }
    // The roads on this phone (2026-12-31, hen), got from the server when a meeting needs them. Getting and checking
    // them, and planning by them, each have their own thread: neither may hold up the messages.
    val roads = com.chencohen.ptt.location.meet.Roads(
        com.chencohen.ptt.location.meet.ServerRoadsApi(http), com.chencohen.ptt.location.AndroidRoadFiles(context.applicationContext), settings,
        CoroutineScope(SupervisorJob() + roadsWork + logFailures), unmetered = { unmetered(context.applicationContext) }, now = { System.currentTimeMillis() },
    )
    return Messaging(
        settings = settings,
        engine = LibsignalCryptoEngine(store) { settings.device?.let { DeviceAddress(it.user, it.deviceNumber) } },
        store = MessagingStore(store),
        api = ApolloMessagingApi(http),
        connector = KtorFrameConnector { http.client() },
        scope = CoroutineScope(SupervisorJob() + messagingWork + logFailures),
        now = { System.currentTimeMillis() },
        // Pair, invite and link secrets, clip keys: from the system's secure generator.
        random = java.security.SecureRandom().asKotlinRandom(),
        onRevoked = { onRevokedNow() },
        clipFiles = com.chencohen.ptt.talk.AndroidClipFiles(context.applicationContext),
        blobApi = com.chencohen.ptt.talk.KtorBlobApi(http),
        mediaFiles = com.chencohen.ptt.media.AndroidMediaFiles(context.applicationContext),
        routePlanner = com.chencohen.ptt.location.meet.RoadPlanner(roads, CoroutineScope(SupervisorJob() + planningWork + logFailures)) { path ->
            com.chencohen.ptt.location.ValhallaEngine(context.applicationContext, path)
        },
        roads = roads,
    ).also {
        // Shared media (2026-11-28, hen): previews as wide as each screen, so this one's is told to contacts.
        it.media.preparer = com.chencohen.ptt.media.AndroidMediaPreparer(context) { settings.sendPlaces }
        runCatching {
            val bounds = context.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
            it.screenWidthPx = minOf(bounds.width(), bounds.height())
            it.screenHeightPx = maxOf(bounds.width(), bounds.height())
        }
        it.phoneLanguage = { java.util.Locale.getDefault().language }
        // Originals of what this phone shares go up at once on Wi-Fi (2026-11-28, hen).
        val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java)
        it.unmetered = { unmetered(context.applicationContext) }
        // This phone's battery, for the chats it is shared with (2026-11-30, hen; BatteryContent): the system's sticky
        // news of it, as it changes.
        runCatching {
            val hub = it
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context, intent: android.content.Intent) {
                    val level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                    val plugged = intent.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0
                    if (level >= 0) hub.setBattery(level * 100 / scale, plugged)
                }
            }
            context.applicationContext.registerReceiver(receiver, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
                ?.let { sticky -> receiver.onReceive(context.applicationContext, sticky) }
        }
        // This phone's volumes as they change (PeerVolume.kt; 2026-12-13, hen): a contact in our chat now hears the
        // volume their pushes play at here. Android's own news of a stream's volume change (not in its public API, but
        // sent to registered receivers since Android 1).
        runCatching {
            val hub = it
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context, intent: android.content.Intent) = hub.volumeChanged()
            }
            androidx.core.content.ContextCompat.registerReceiver(
                context.applicationContext, receiver, android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION"),
                // Exported: sent by the system; another app sending it only makes the level be looked at again.
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
            )
        }
        // Home (2026-12-05, hen; Status.kt): the Wi-Fi this phone is on, by name, as it changes. Android gives the name
        // only with location permission (FLAG_INCLUDE_LOCATION_INFO; Settings › Status asks for it); without it the
        // name comes hidden and Home stays as it was. The name is only compared on this phone, never sent.
        runCatching {
            val hub = it
            val wifiWatch = object : android.net.ConnectivityManager.NetworkCallback(android.net.ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
                override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
                    val wifi = caps.transportInfo as? android.net.wifi.WifiInfo
                    hub.setWifi(if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) wifi?.ssid ?: com.chencohen.ptt.messaging.StatusRules.HIDDEN_SSID else null)
                }

                override fun onLost(network: android.net.Network) = hub.setWifi(null)
            }
            connectivity.registerDefaultNetworkCallback(wifiWatch)
            wifiWatchers += wifiWatch
        }
        // This phone's app version, told to contacts (AboutContent).
        it.appVersion = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
        it.talk.capture = com.chencohen.ptt.talk.AndroidTalkCapture(com.chencohen.ptt.talk.SpeakerphoneMic(context))
        com.chencohen.ptt.talk.MicGuard.init(context)
        val micHub = it
        it.talk.micBusy = { micHub.live.transport?.micBusy() ?: com.chencohen.ptt.talk.MicGuard.busy() }
        com.chencohen.ptt.talk.TalkAudio.appContext = context.applicationContext
        // One side sets the audio mode at a time (refactor step 6, P9): talk's audio follows the shared owner.
        it.onAudioOwner = { owner -> com.chencohen.ptt.talk.TalkAudio.follow(owner) }
        it.talk.player = com.chencohen.ptt.talk.AndroidTalkPlayer()
        // Whispers are turned down here (AndroidTalkPlayer, LiveKitTalkTransport; 2026-12-16, hen).
        it.talk.playsWhispers = true
        // This phone's time zone, for Whisper's until 7:00 (2026-12-16, hen).
        it.localOffset = { at -> java.util.TimeZone.getDefault().getOffset(at).toLong() }
        it.talk.volume = com.chencohen.ptt.talk.AndroidTalkVolume(context)
        // Headphones on or off (PeerPhone.kt; 2026-12-31, hen): a contact in our chat now hears where their push would play.
        val routeHub = it
        runCatching {
            context.getSystemService(android.media.AudioManager::class.java).registerAudioDeviceCallback(object : android.media.AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>?) = routeHub.phoneChanged()
                override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>?) = routeHub.phoneChanged()
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        }
        // Other apps dimmed while a push is heard in the live room (TalkDuck; the focus shared with TalkReady).
        it.talk.duck = com.chencohen.ptt.talk.AndroidTalkFocus.roomDuck(context)
        // Who can hear you (2026-11-25, hen): Do Not Disturb, silent, a call; and Do Not Disturb opened for urgent pushes.
        it.talk.dndGate = com.chencohen.ptt.talk.AndroidDndGate(context)
        val hearHub = it
        runCatching { com.chencohen.ptt.talk.AndroidHear(context, { settings.unmuteForTalk }) { h -> hearHub.setHear(h) }.start() }
        // The live path (phase 5b): LiveKit over the server's /rtc, with the same mTLS client as the rest.
        val mtls = AndroidMtlsHttpClientFactory(context)
        val mainTransport = com.chencohen.ptt.talk.LiveKitTalkTransport(context, okHttp = { mtls.okHttpClient(settings.identityAlias, emptyList()) })
        it.live.transport = mainTransport
        com.chencohen.ptt.talk.TalkAudio.keepReadyChanged = { mainTransport.keepReadyChanged() }
        // A second chat talking to me at once is heard through its own room, only listening (LiveTalk.listen).
        it.live.listenTransport = { com.chencohen.ptt.talk.LiveKitTalkTransport(context, { mtls.okHttpClient(settings.identityAlias, emptyList()) }, listenOnly = true) }
        // The server buffer's pushes (2026-11-25): read and opened here, played as their bursts.
        it.talk.bufferReader = com.chencohen.ptt.talk.AndroidBufferReader(it.blobs, it.live)
        it.live.onShape = { identity, shape -> com.chencohen.ptt.talk.LiveTalkVideo.shapes.update { m -> m + (identity to shape) } }
        // Push-to-video: this phone's camera, and where bursts' video shows; and what it can play, said to the others.
        it.talk.videoCapture = com.chencohen.ptt.talk.AndroidTalkVideoCapture(
            context,
            wantH265 = { com.chencohen.ptt.talk.AndroidTalkVideoCapture.hasEncoder(android.media.MediaFormat.MIMETYPE_VIDEO_HEVC) && it.videoH265For(it.talk.videoChat) },
        ).also { capture -> talkVideoCapture = capture }
        it.talk.videoOut = com.chencohen.ptt.talk.AndroidTalkVideoOut
        // Push-to-video's delay by each path (2026-11-24, hen: compare LiveKit and the clips), in the log: from the
        // server's floor start to the first picture through the room, and to the clip path's first picture.
        val messaging = it
        CoroutineScope(SupervisorJob() + kotlinx.coroutines.Dispatchers.Default + logFailures).launch {
            messaging.live.state.distinctUntilChangedBy { it.heardCount }.collect { s ->
                if (s.heardCount > 0) android.util.Log.i("TalkDelay", "voice through the room, unmuted ${s.lastLatencyMs} ms after the burst's start came (#${s.heardCount})")
            }
        }
        CoroutineScope(SupervisorJob() + kotlinx.coroutines.Dispatchers.Default + logFailures).launch {
            val said = HashSet<String>()
            kotlinx.coroutines.flow.combine(messaging.state, com.chencohen.ptt.talk.LiveTalkVideo.arriving, com.chencohen.ptt.talk.AndroidTalkVideoOut.shown) { st, room, shown ->
                Triple(st.talk.talking.values.flatten(), room, shown)
            }.collect { (talkers, room, shown) ->
                talkers.forEach { t ->
                    room["${t.user}.${t.device}"]?.let { live ->
                        val before = messaging.live.joinedAt in 1..t.since
                        if (said.add("room:" + t.clip) && live.firstFrameAt >= t.since - 5_000) android.util.Log.i("TalkDelay", "LiveKit first picture +${live.firstFrameAt - t.since} ms (${t.user}, ${t.clip.take(8)}; ${if (before) "in the room before the push" else "joined the room for it"})")
                    }
                    if (shown?.clip == t.clip && said.add("clip:" + t.clip)) android.util.Log.i("TalkDelay", "clips first picture +${System.currentTimeMillis() - t.since} ms (${t.user}, ${t.clip.take(8)})")
                }
            }
        }
        // H.265 said only when a decoder is there and it never failed here (remembered: 2026-11-26, hen: one phone that
        // can't play it makes everyone send it VP8).
        val codecPrefs = context.getSharedPreferences("codec", Context.MODE_PRIVATE)
        com.chencohen.ptt.messaging.ContentCodec.myCaps = com.chencohen.ptt.messaging.ContentCodec.CAPS_SAID or com.chencohen.ptt.messaging.ContentCodec.CAPS_UNPACKS or
            (if (hasDecoder(android.media.MediaFormat.MIMETYPE_VIDEO_HEVC) && !codecPrefs.getBoolean("h265_failed", false)) com.chencohen.ptt.messaging.ContentCodec.CAPS_H265 else 0)
        com.chencohen.ptt.messaging.ContentCodec.onH265Failed = {
            android.util.Log.w("TalkVideo", "H.265 failed to decode here: VP8 from everyone from now on")
            codecPrefs.edit().putBoolean("h265_failed", true).apply()
        }
        it.calls.transport = com.chencohen.ptt.calls.LiveKitCallTransport(
            context,
            // H.265 unless VP8 was chosen (the default since 2026-11-22, hen), where the phone has an encoder for it.
            // And only when everyone else in the call said they decode it (2026-11-26, hen): otherwise VP8 for all.
            videoCodec = {
                val chat = it.calls.state.value?.chat
                if (settings.callVideo != com.chencohen.ptt.calls.CallVideo.VP8.name && com.chencohen.ptt.calls.LiveKitCallTransport.hasHevcEncoder() && it.videoH265For(chat)) "h265" else "vp8"
            },
        ) { mtls.okHttpClient(settings.identityAlias, emptyList()) }
        hub = it
    }
}

// --- For the push service and the notifications (androidApp), which run without a screen -----------------------

/** Who shows notifications for texts that come in, and takes them down when read. */
fun setMessageNotifier(context: Context, notifier: MessageNotifier) {
    hub(context).notifier = notifier
}

/** Who runs the originals that wait for Wi-Fi and a charger when both are there, or (either) one (WorkManager, OriginalUploads.kt). */
fun setOriginalUploadsScheduler(context: Context, schedule: (either: Boolean) -> Unit) {
    hub(context).scheduleOriginalUploads = schedule
}

/** Don't save this time, on home's card and the notification (BatterySaver; 2026-12-22, hen). */
fun skipSaving(context: Context) {
    val messaging = hub(context)
    kotlinx.coroutines.CoroutineScope(messagingWork).launch { messaging.skipSaving() }
}

/** Disconnect on "Sharon connected your phone": this phone leaves [chat]'s room and goes on saving its battery. */
suspend fun disconnectSaving(context: Context, chat: String) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.disconnectSaving(chat) }
}

/**
 * The look at the battery with the app closed (SaverNotices.look): true once this phone no longer saves its battery, and the server was told on a
 * short connection. Its level comes from the receiver above, read as the app started.
 */
suspend fun savingEnded(context: Context): Boolean {
    val messaging = hub(context)
    // The level's first news is taken on Messaging's own thread.
    withContext(messagingWork) { kotlinx.coroutines.delay(500) }
    if (messaging.state.value.saver.own) return false
    withContext(messagingWork) { messaging.wake(15_000) }
    return true
}

/** The background run for originals that waited for Wi-Fi and a charger: they go up, the connection kept for them. */
suspend fun uploadOriginalsFromWorker(context: Context) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.uploadOriginalsNow() }
}

/** Whether originals of mine still wait for this background run, [either] or both (it tries again while they do). */
suspend fun originalsWaiting(context: Context, either: Boolean): Boolean {
    val messaging = hub(context)
    return withContext(messagingWork) { messaging.media.leftFor(either) }
}

/**
 * Send now, On Wi-Fi while charging, or Don't send on the notification of requests for my originals in [chat]
 * (2026-12-06, hen), with a short connection to tell them.
 */
suspend fun answerOriginalsFromNotification(context: Context, chat: String, now: Boolean, decline: Boolean) {
    val messaging = hub(context)
    withContext(messagingWork) {
        messaging.media.answerRequests(chat, now, decline)
        messaging.wake()
    }
}

/** Whether Talk may sound from the background now (2026-11-30, Android 17's while-in-use rights; HeardRules). */
fun setSoundRights(context: Context, rights: com.chencohen.ptt.talk.SoundRights) {
    hub(context).soundRights = rights
}

/** Who plays talk when the app isn't on screen (a Telecom talk session) and shows talk notifications. */
fun setTalkHost(context: Context, host: com.chencohen.ptt.talk.TalkHost) {
    hub(context).talk.host = host
}

/**
 * Speech to text for my pushes (2026-11-30, hen: the app's sherpa-onnx Zipformer), and [onText]: a missed push's words
 * came, for its notification (chat, talker, clip, words).
 */
fun setPushSpeech(context: Context, speech: com.chencohen.ptt.talk.SpeechToText, onText: (chat: String, from: String, clip: String, text: String) -> Unit) {
    val talk = hub(context).talk
    talk.texts.speech = speech
    talk.texts.onText = onText
}

/** The words of push [clip] as this phone wrote them, if they came (for its notification). */
fun pushTextOf(context: Context, clip: String): String? {
    val store = hub(context).store
    return store.message(clip)?.clip?.text
}

/** Who keeps the process, quietly, while another phone has a chat with this one open (the silent warm-up). */
fun setWarmHost(context: Context, host: com.chencohen.ptt.messaging.WarmHost) {
    hub(context).host = host
}

/** Who rings and keeps the call session (phase 6). */
fun setCallHost(context: Context, host: com.chencohen.ptt.calls.CallHost) {
    hub(context).calls.host = host
}

/** The call room, for the call screen's video. */
fun callTransport(context: Context): com.chencohen.ptt.calls.LiveKitCallTransport =
    hub(context).calls.transport as com.chencohen.ptt.calls.LiveKitCallTransport

/** Answer, Decline or Hang up from the call's notification or Telecom (a headset button). */
suspend fun callAction(context: Context, action: String) {
    val messaging = hub(context)
    withContext(messagingWork) {
        when (action) {
            "accept" -> messaging.calls.accept()
            "decline" -> messaging.calls.decline()
            "hang_up" -> messaging.calls.hangUp()
            "mute" -> messaging.calls.setMicrophone(false)
            "unmute" -> messaging.calls.setMicrophone(true)
        }
    }
}

/** Stay connected's service started or stopped. */
suspend fun keepConnected(context: Context, on: Boolean) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.keepConnected(on) }
}

/** Stay connected turned off from its notification. */
suspend fun setStayConnectedSetting(context: Context, on: Boolean) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.setTalkSettings(messaging.talkSettings().copy(stayConnected = on)) }
}

/**
 * The reply window (docs/screens/notifications.md, "Talk"): for 30 s after a burst played in the background, a
 * hardware talk button talks back to [replyTo] instead of the default conversation.
 */
object TalkReply {
    @Volatile
    var replyTo: String? = null

    @Volatile
    var until: Long = 0

    fun open(chat: String, now: Long = System.currentTimeMillis()) {
        replyTo = chat
        until = now + 30_000
    }

    fun chat(now: Long = System.currentTimeMillis()): String? = replyTo?.takeIf { now < until }
}

/** Talk from a hardware button: [down] pressed, or let go; in the reply window to its sender, else the default conversation. */
suspend fun talkButton(context: Context, down: Boolean): Boolean {
    val messaging = hub(context)
    return withContext(messagingWork) {
        if (!down) {
            if (messaging.talk.runs.activeChat == null && messaging.talk.state.value.own == null) return@withContext false
            messaging.talk.letGo(true)
            return@withContext true
        }
        val chat = TalkReply.chat() ?: messaging.talkSettings().takeIf { it.hardwareButtons }?.defaultChat ?: return@withContext false
        messaging.talk.send(com.chencohen.ptt.talk.live.PushEvent.PushDown(chat, null))
        true
    }
}

/** A push from the floating bar's face reads [chat], as sending from the floating chat does (Messaging.pushedIn). */
fun pushedFromWindow(context: Context, chat: String) {
    hub(context).pushedIn(chat)
}

/** Talk back from a notification: start talking in [chat], or end it ([send] false drops it). */
suspend fun talkBack(context: Context, chat: String?, down: Boolean, send: Boolean = true, video: Boolean? = null) {
    val messaging = hub(context)
    // Connected for the burst (the wake-up's own /ws may have closed), without waiting for it here.
    if (down) background.launch { messaging.wake() }
    withContext(messagingWork) {
        if (down) chat?.let { messaging.talk.send(com.chencohen.ptt.talk.live.PushEvent.PushDown(it, video)) } else messaging.talk.letGo(send)
    }
}

/**
 * My push from outside the screens (the floating bar, the services; refactor step 2): went hands-free ([kind]), or
 * switches voice and video. The shared store (PushRuns) renews it, pauses it for a push elsewhere, and ends it.
 */
fun lockPush(context: Context, kind: com.chencohen.ptt.talk.live.LockKind) {
    val messaging = hub(context)
    background.launch { messaging.talk.send(com.chencohen.ptt.talk.live.PushEvent.Lock(kind)) }
}

/** Talk plays elsewhere now with no headphones on or off: at the ear, or back on the speaker. Contacts in our chat hear of it. */
fun talkRouteChanged(context: Context) = hub(context).phoneChanged()

/**
 * The live talk full screen opens on [chat] from outside the screens (the floating window's Full screen; refactor step
 * 6): the store's (Messaging.openFullScreen), on its thread, before the app comes up to draw it.
 */
fun openFullScreen(context: Context, chat: String, fromFloating: Boolean) {
    val messaging = hub(context)
    background.launch { messaging.openFullScreen(chat, fromFloating) }
}

/** What this phone shows of [talker]'s ("user.device") video in [chat], told to them through the room (RoomView). */
fun showView(context: Context, chat: String, talker: String, seen: com.chencohen.ptt.talk.RoomView.Seen) {
    val messaging = hub(context)
    background.launch { messaging.showView(chat, talker, seen) }
}

/** Stop sending in [chat] from outside the screens (the floating bar's Stop): final. */
fun stopPush(context: Context, chat: String) {
    val messaging = hub(context)
    background.launch { messaging.talk.send(com.chencohen.ptt.talk.live.PushEvent.Stop(chat)) }
}

/**
 * Send (or Cancel, [send] false) on the "Talking to" notification for [chat]: a hands-free run there stops, a held
 * press is let go (null [chat]: whatever goes on).
 */
suspend fun endPush(context: Context, chat: String?, send: Boolean) {
    val messaging = hub(context)
    withContext(messagingWork) {
        val run = chat?.let { messaging.talk.state.value.runs[it] }
        if (run?.handsFree == true) messaging.talk.send(com.chencohen.ptt.talk.live.PushEvent.Stop(run.chat)) else messaging.talk.letGo(send)
    }
}

/**
 * Talk from the car (Android Auto): [capture] (the car's microphone) for this burst in [chat]; [down] false ends it
 * ([send] false drops it) and puts the phone's microphone back.
 */
suspend fun carTalk(context: Context, chat: String?, capture: com.chencohen.ptt.talk.TalkCapture?, down: Boolean, send: Boolean = true) {
    val messaging = hub(context)
    if (down) background.launch { messaging.wake() }
    withContext(messagingWork) {
        if (down) {
            messaging.talk.captureOverride = capture
            chat?.let { messaging.talk.send(com.chencohen.ptt.talk.live.PushEvent.PushDown(it, null)) }
        } else {
            messaging.talk.letGo(send)
            messaging.talk.captureOverride = null
        }
    }
}

/** Stop from the playing notification: what plays, and what waits. */
suspend fun stopTalkPlayback(context: Context) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.talk.stopPlaying() }
}

/**
 * Mute from outside the screens (2026-11-29, hen: "dismiss the incoming voice just like muting incoming phone calls"):
 * the playing notification's Dismiss · 5 min and Mute 1 h, a volume key while a push plays, the floating bar's Mute.
 * [chat]'s pushes are saved for [length] (one mute with a duration, refactor step 7), its talkers told.
 */
suspend fun dismissTalk(context: Context, chat: String, length: com.chencohen.ptt.talk.MuteLength) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.talk.dismiss(chat, length.ms) }
}

/** Mute in the floating bar with nothing of mine going on (2026-11-29, hen): [chat]'s live room is left now. */
suspend fun hangUpTalk(context: Context, chat: String) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.live.hangUp(chat) }
}

/**
 * End call in [chat] from outside the screens (the floating bar's one button): Talk.endCall, the one way a call ends,
 * in its own order (my push let go, theirs stopped, the room left, they told); nobody is muted. The screens go through
 * MessagingController.endCall, the same.
 */
fun endCall(context: Context, chat: String) {
    val messaging = hub(context)
    background.launch { messaging.talk.endCall(chat) }
}

/** Undo on the dismissed notification: [chat]'s pushes play again. */
suspend fun undismissTalk(context: Context, chat: String) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.talk.undismiss(chat) }
}

// What the views outside the screens say (the floating window, the services) goes to Messaging's thread, in the order
// said, as the screens' controller does (2026-11-30, refactor step 0: these ran on the main thread beside it).

/** The reply bubble for [chat] is open (null: closed): the other user's phone is told ("here"). */
fun setHere(context: Context, chat: String?) {
    val messaging = hub(context)
    background.launch {
        messaging.setHere(chat, com.chencohen.ptt.messaging.Messaging.HERE_BUBBLE)
        // The floating window's Push shows for [chat]: its room is held, the microphone ready for it (and only then,
        // 2026-11-25, hen), and /ws open under it (Messaging.pushShowing).
        messaging.pushShowing(chat)
    }
}

/**
 * The floating bar's Push for [chat] can be pressed now, or can't (null: the screen turned off or locked, the bar still
 * there): only while it can does it hold its chat's room and the connection (Messaging.pushShowing).
 */
fun pushShowing(context: Context, chat: String?) {
    val messaging = hub(context)
    background.launch { messaging.pushShowing(chat) }
}

/**
 * [surface] shows [chat] now (null: none, or it closed), from outside the screens' controller (the floating chat):
 * Messaging.showing, on its thread (refactor step 3, FrontEvent.Showing).
 */
fun showing(context: Context, surface: com.chencohen.ptt.talk.live.Surface, chat: String?) {
    val messaging = hub(context)
    background.launch {
        messaging.showing(surface, chat)
        // Without the floating bar (FloatingView.BAR_SHOWN, 2026-12-19: "C, no bar") the floating chat's room and
        // connection are held by the floating window with whatever else floats (FloatingWindows.holdWhileFloating).
    }
}

/** The camera kept warm for push-to-video to [chat] from outside the screens (the reply bubble); null: let go. */
fun warmTalkCamera(context: Context, chat: String?) {
    val messaging = hub(context)
    background.launch { messaging.warmCamera(chat) }
}

/**
 * "Make it a call" from outside the app's screens (the floating window, the quick-reply window): the talk room with
 * [chat] becomes the call, no ringing (2026-11-25, hen). [done] gets false when there is no shared room to turn (the
 * caller then says so briefly instead of ringing).
 */
fun startRoomCall(context: Context, chat: String, video: Boolean, done: (Boolean) -> Unit = {}) {
    val messaging = hub(context)
    background.launch {
        val ok = runCatching { messaging.startRoomCall(chat, video) }.getOrDefault(false)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { done(ok) }
    }
}

/**
 * Test builds (TestPair): pairs with the user whose pairing link or code [text] is, as a scan of it would, so
 * emulators can be paired without a camera. True when it went out.
 */
suspend fun testPairWith(context: Context, text: String): Boolean {
    val parsed = com.chencohen.ptt.messaging.PairCode.parse(com.chencohen.ptt.AppLinks.toApp(text))
    android.util.Log.i("TestPair", "parsed ${parsed::class.simpleName} from ${text.length} characters: ${com.chencohen.ptt.AppLinks.toApp(text).substringBefore('&')}")
    val code = (parsed as? com.chencohen.ptt.messaging.PairCodeParse.Code)?.code ?: return false
    return withContext(messagingWork) { hub(context).pairWith(code, verified = true) }
}

/** The live path's state: this phone's room and who else is in it (the chat header's ring). */
fun liveState(context: Context): kotlinx.coroutines.flow.StateFlow<com.chencohen.ptt.talk.LiveState> = hub(context).live.state

/** Typing to [chat] started or stopped, from outside the screens (the quick-reply window). */
fun sendTyping(context: Context, chat: String, typing: Boolean) {
    val messaging = hub(context)
    background.launch { messaging.typing(chat, typing, com.chencohen.ptt.messaging.Messaging.WRITES_WINDOW) }
}

/** Live typing from the quick-reply window: its line to [chat] is [text] now ("" when sent or emptied). */
fun sendDraft(context: Context, chat: String, text: String, selStart: Int = -1, selEnd: Int = -1) {
    val messaging = hub(context)
    background.launch { if (text.isEmpty()) messaging.draftDone(chat, com.chencohen.ptt.messaging.Messaging.WRITES_WINDOW) else messaging.draft(chat, text, selStart, selEnd) }
}

/** A comment on live film [film]'s [item] in [chat], from the film's own screens: a reply in its thread, answering [comment] there ("" none). */
fun sendComment(context: Context, chat: String, body: String, film: String, item: String, comment: String) {
    val messaging = hub(context)
    background.launch { messaging.sendReply(chat, body, film, item, comment) }
}

/** Edit my sent text from the quick-reply window (2026-11-24, hen). */
fun editText(context: Context, id: String, body: String) {
    val messaging = hub(context)
    background.launch { messaging.editText(id, body) }
}

/** The quick-reply window was answered in [chat] (null: it closed): what comes in there is read at once, and they're told it's in view. */
fun setWindowChat(context: Context, chat: String?) {
    val messaging = hub(context)
    background.launch { messaging.windowChat = chat }
}

/** Delete messages for everyone (mine only) or for me, from the quick-reply window. */
fun deleteMessages(context: Context, ids: List<String>, forEveryone: Boolean) {
    val messaging = hub(context)
    background.launch { if (forEveryone) messaging.deleteMessages(ids) else messaging.deleteForMe(ids) }
}

/** Undo of a delete (or of an item taken out of ids[0]) from the quick-reply window. */
fun undoDelete(context: Context, ids: List<String>, item: String?) {
    val messaging = hub(context)
    kotlinx.coroutines.CoroutineScope(messagingWork).launch { if (item != null) messaging.undoRemoval(ids.first(), item) else messaging.undoDelete(ids) }
}

/** Ends an Undo now (its delete done at once), from the quick-reply window. */
fun deleteNow(context: Context, ids: List<String>, item: String?) {
    val messaging = hub(context)
    kotlinx.coroutines.CoroutineScope(messagingWork).launch { if (item != null) messaging.removeNow(ids.first(), item) else messaging.deleteNow(ids) }
}

/** Editing live from the quick-reply window (null: cancelled). */
fun editLive(context: Context, id: String, text: String?, selStart: Int = -1, selEnd: Int = -1) {
    val messaging = hub(context)
    background.launch { messaging.editLive(id, text, selStart, selEnd) }
}

/** The press going on now became urgent (the floating window's red bell; 2026-11-25, hen). */
fun markUrgent(context: Context) {
    val messaging = hub(context)
    background.launch { messaging.talk.send(com.chencohen.ptt.talk.live.PushEvent.MarkUrgent) }
}

/** Changes Talk's settings from outside the screens (the reply bubble's Video). */
/** The Wi-Fi watches registered, to read the name again once location is allowed (Settings › Status). */
private val wifiWatchers = mutableListOf<android.net.ConnectivityManager.NetworkCallback>()

/**
 * Reads the Wi-Fi's name again (location was just allowed, Settings › Status): the watch is registered anew, which
 * tells the network now with its name.
 */
fun rereadWifi(context: Context) {
    val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java)
    for (watch in wifiWatchers) runCatching {
        connectivity.unregisterNetworkCallback(watch)
        connectivity.registerDefaultNetworkCallback(watch)
    }
}

/** Android Auto connected or disconnected (2026-12-05, hen: Driving only from that). */
fun setDriving(context: Context, connected: Boolean) {
    hub(context).setDriving(connected)
}

fun setTalkSettings(context: Context, talk: com.chencohen.ptt.messaging.TalkSettings) {
    val messaging = hub(context)
    background.launch { messaging.setTalkSettings(talk) }
}

/** How a text's notification sounds now ([com.chencohen.ptt.messaging.Messaging.noticeTone]). */
fun noticeTone(context: Context, chat: String, from: String, tone: Int): Int = hub(context).noticeTone(chat, from, tone)

/** Whether a chat's newest message beeps, or comes silently after another within five minutes ([com.chencohen.ptt.messaging.ChatBeeps]). */
fun chatBeeps(context: Context, chat: String): Boolean = hub(context).chatBeeps(chat)

fun messagingState(context: Context): kotlinx.coroutines.flow.StateFlow<com.chencohen.ptt.messaging.MessagingState> = hub(context).state

/** The call on this phone now (its state flow), for background work such as auto-downloading a saved call. */
fun callState(context: Context): kotlinx.coroutines.flow.StateFlow<com.chencohen.ptt.calls.CallUi?> = hub(context).calls.state

/** A kept call's tracks on the server (callRecording), for downloading it. */
suspend fun keptCallTracks(context: Context, message: com.chencohen.ptt.messaging.TextMessage): com.chencohen.ptt.messaging.KeptCall =
    withContext(messagingWork) { hub(context).keptCall(message) }

/** Reads blob [id]'s bytes (a kept call's track), still ciphertext end to end. */
suspend fun readCallBlob(context: Context, id: String, onBytes: suspend (ByteArray) -> Unit) =
    withContext(messagingWork) { hub(context).readBlob(id, onBytes) }

/** The chat entry of call [id]; its CallEntry carries keptKey once the server kept the call. */
fun callMessage(context: Context, id: String): com.chencohen.ptt.messaging.TextMessage? = hub(context).store.message(id)

/** Records that a kept call was downloaded from the server, so its Download button is gone. */
fun markCallDownloaded(context: Context, id: String) {
    val messaging = hub(context)
    background.launch { messaging.markCallDownloaded(id) }
}

/**
 * The preview of item [itemId] of message [messageId] (fetched as the chat fetches it, MessagingController.mediaPreview),
 * for the floating chat's picture over other apps (FloatingPictures), which has no controller of its own.
 */
suspend fun mediaPreview(context: Context, messageId: String, itemId: String): ByteArray? =
    withContext(messagingWork) { hub(context).media.preview(messageId, itemId) }

/** A talk notification's Play: the burst from the chat's history. */
suspend fun playClip(context: Context, id: String) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.talk.play(id) }
}

/** Film live: the films this phone sends while it films them, and watches. */
fun liveFilms(context: Context): com.chencohen.ptt.media.live.LiveFilms = hub(context).films

/** The original of [film] is whole, at [source]: those who saw the film can ask for it. */
fun filmSaved(context: Context, film: com.chencohen.ptt.media.live.LiveFilm, source: String) {
    val messaging = hub(context)
    background.launch { messaging.films.original(film, source) }
}

/** Each chat's photo series (docs/screens/series.md), for its camera. */
fun photoSeries(context: Context): kotlinx.coroutines.flow.StateFlow<Map<String, com.chencohen.ptt.media.SeriesView>> = hub(context).series.views

private fun onSeries(context: Context, work: suspend (com.chencohen.ptt.media.PhotoSeries) -> Unit) {
    val messaging = hub(context)
    background.launch { work(messaging.series) }
}

/** The series' camera opened in [chat], with the [words] written for it; [adds]: for more photos in the message that can still grow. */
fun seriesOpen(context: Context, chat: String, adds: Boolean, words: String) = onSeries(context) { it.open(chat, adds, words) }

fun seriesLeave(context: Context, chat: String) = onSeries(context) { it.leave(chat) }

/** Photo [source] was taken for [chat]'s series: it goes at once. */
fun seriesPhoto(context: Context, chat: String, source: String, words: String) = onSeries(context) { it.take(chat, source, words) }

/** Takes photo [source] back, for everyone. */
fun seriesTakeBack(context: Context, chat: String, source: String) = onSeries(context) { it.takeBack(chat, source) }

/** The words that go with [chat]'s series. */
fun seriesWords(context: Context, chat: String, words: String) = onSeries(context) { it.write(chat, words) }

/** Photo [source], taken while film [messageId] is streamed to [chat], joins the film's message. */
fun filmPhoto(context: Context, chat: String, messageId: String, source: String) {
    val messaging = hub(context)
    background.launch { messaging.joinFilm(chat, messageId, source) }
}

/** The preview of item [itemId] of message [messageId], opened; null: can't be had now. */
suspend fun sentPreview(context: Context, messageId: String, itemId: String): ByteArray? {
    val messaging = hub(context)
    return withContext(messagingWork) { messaging.media.preview(messageId, itemId) }
}

/** A film is being made now ([on]), or no longer: pushes are silent meanwhile (FilmHush). */
fun filming(context: Context, on: Boolean) {
    val messaging = hub(context)
    background.launch { withContext(messagingWork) { messaging.talk.filming(on) } }
}

/** I film live for [chat] and its pushes play on this phone's speaker; null: they don't. */
fun filmAloud(context: Context, chat: String?) {
    val messaging = hub(context)
    background.launch { withContext(messagingWork) { messaging.talk.filmAloud(chat) } }
}

/** The sound goes to earphones now ([on]): pushes play as always, also while filming. */
fun filmEarphones(context: Context, on: Boolean) {
    val messaging = hub(context)
    background.launch { withContext(messagingWork) { messaging.talk.earphones(on) } }
}

/** [chat]'s pushes sound while I film ([on]), or are silent again. */
fun hearWhileFilming(context: Context, chat: String, on: Boolean) {
    val messaging = hub(context)
    background.launch { withContext(messagingWork) { messaging.talk.hearWhileFilming(chat, on) } }
}

/** Film live's camera opened ([on]) or closed. */
fun filmCamera(context: Context, on: Boolean) {
    com.chencohen.ptt.talk.TalkAudio.filmCamera = on
    val messaging = hub(context)
    background.launch { messaging.filmCamera(on) }
}

/** The originals asked for on this phone, by "message/item" (OriginalDownloadService's notification). */
fun originalStates(context: Context): kotlinx.coroutines.flow.StateFlow<Map<String, com.chencohen.ptt.media.OriginalState>> = hub(context).media.originals

/** My media messages being encoded and uploaded now, before they go (MediaSendService starts on them). */
fun mediaSendIds(context: Context): kotlinx.coroutines.flow.StateFlow<Set<String>> = hub(context).mediaSends

/** What the sending notification shows of [mediaSendIds]: the step and how far; null: nothing going. */
fun mediaSendProgress(context: Context): kotlinx.coroutines.flow.Flow<com.chencohen.ptt.media.MediaSend?> {
    val messaging = hub(context)
    return kotlinx.coroutines.flow.combine(messaging.mediaSends, messaging.media.encoding, messaging.media.uploads) { ids, encoding, uploads ->
        com.chencohen.ptt.media.MediaSend.of(ids.mapNotNull { messaging.store.message(it) }, encoding, uploads)
    }.flowOn(messagingWork)
}

/** The sending notification's Stop: those messages fail, with Retry in the chat. */
suspend fun stopMediaSends(context: Context) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.stopMediaSends() }
}

/** A kept message with shared media; null: not kept. */
suspend fun mediaMessageOf(context: Context, id: String): com.chencohen.ptt.messaging.TextMessage? {
    val messaging = hub(context)
    return withContext(messagingWork) { messaging.media.message(id) }
}

/** Stops every original still being asked for or coming (the notification's Cancel); what came is kept. */
suspend fun cancelGettingOriginals(context: Context) {
    val messaging = hub(context)
    withContext(messagingWork) {
        messaging.media.originals.value.filterValues { it.busy }.keys.forEach { key ->
            messaging.media.cancelOriginal(key.substringBefore('/'), key.substringAfter('/'))
        }
    }
}

/** The name to show for a chat: a contact's name, or a group's. */
suspend fun chatName(context: Context, chat: String): String {
    val messaging = hub(context)
    return withContext(messagingWork) {
        com.chencohen.ptt.messaging.Group.idOf(chat)?.let { id -> messaging.store.group(id)?.name?.takeIf { it.isNotBlank() } }
            ?: messaging.store.contact(chat)?.name ?: chat
    }
}

/** A push's `where`: the server's sealed record of where it is now, kept first among the addresses tried. */
fun serverRecordFromPush(context: Context, where: String) {
    com.chencohen.ptt.discovery.takePushedRecord(settings(context), where)
        ?.let { android.util.Log.i("Push", "the server is at ${it.joinToString()}") }
}

/** A push came: connects, takes the queue, sends the outbox, and closes again unless the app is on screen. */
suspend fun wakeForPush(context: Context) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.wake() }
}

/** Tells the server this phone's FCM token (null: the one kept) and whether it shows notifications, if that changed. */
suspend fun registerPush(context: Context, token: String?, notificationsEnabled: Boolean) {
    val messaging = hub(context)
    // A debug build is a test build: the server pushes it for main's new build (AppUpdates).
    val testBuild = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
    withContext(messagingWork) { messaging.registerPush(token, notificationsEnabled, testBuild) }
}

/** A reply typed in a notification: read, sent (or kept in the outbox), with a connection opened for it. */
suspend fun replyFromNotification(context: Context, user: String, body: String) {
    val messaging = hub(context)
    withContext(messagingWork) {
        messaging.markRead(user)
        messaging.sendText(user, body)
        messaging.wake()
    }
}

/**
 * "Not them? Remove" on a joined notice (2026-12-06, hen): takes out [user], who joined by this user's invite. Throws
 * when the server refused or couldn't be reached.
 */
suspend fun removeInvitedFromNotification(context: Context, user: String) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.removeInvited(user) }
}

/**
 * Add or Ignore on "<user> wants to add you" (2026-12-06, hen: Add someone by email): confirms or forgets their ask,
 * with a short connection.
 */
suspend fun answerPairFromNotification(context: Context, user: String, add: Boolean) {
    val messaging = hub(context)
    withContext(messagingWork) {
        if (add) messaging.accept(user) else messaging.decline(user)
        messaging.wake()
    }
}

/**
 * OK on a contact's "has a new phone" notice (2026-12-06, hen: one tap): their new key accepted, and their history
 * sent to the new phone, as Accept in the chat does.
 */
suspend fun acceptKeyFromNotification(context: Context, user: String) {
    val messaging = hub(context)
    withContext(messagingWork) {
        messaging.acceptKeyChange(user)
        messaging.wake()
    }
}

/** Undo on "<user> added you" (one scan in person): unpairs them. */
suspend fun undoAddedFromNotification(context: Context, user: String) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.unpair(user) }
}

/** Leave on "<owner> added you to <group>": leaves the group this phone joined by itself. */
suspend fun leaveGroupFromNotification(context: Context, group: String) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.groups.leave(group) }
}

/** What became of a film between its message and its notification ([liveFilmNotice]). */
enum class LiveFilmNow { LIVE, OVER, SEEN }

/**
 * Before the notification of live film [messageId]: its first picture (given up on after a few seconds, null then), and
 * whether it is still filmed and not seen. Messages that waited for this phone come right after each other, so a film
 * whose end waited too isn't told as live. [post] runs before anything else of the chat's is taken.
 */
suspend fun liveFilmNotice(context: Context, messageId: String, post: (LiveFilmNow, ByteArray?) -> Unit) {
    val messaging = hub(context)
    withContext(messagingWork) {
        val item = messaging.media.message(messageId)?.media?.items?.let { all -> all.firstOrNull { it.filmedNow } ?: all.firstOrNull { it.live != null } }
        val picture = item?.let { kotlinx.coroutines.withTimeoutOrNull(4_000) { runCatching { messaging.media.preview(messageId, it.id) }.getOrNull() } }
        val message = messaging.media.message(messageId)
        post(
            when {
                message == null || message.deleted || message.read -> LiveFilmNow.SEEN
                message.filmedNow -> LiveFilmNow.LIVE
                else -> LiveFilmNow.OVER
            },
            picture,
        )
    }
}

/** Mark as read, from a notification: all of the chat, whatever the floating chat revealed. */
suspend fun markReadFromNotification(context: Context, user: String) {
    val messaging = hub(context)
    withContext(messagingWork) {
        messaging.markAllRead(user)
        messaging.wake()
    }
}

/** Sending or talking from the floating chat reads [user]'s chat: only what it revealed (Messaging.floatingRevealed). */
suspend fun readFromWindow(context: Context, user: String) {
    val messaging = hub(context)
    withContext(messagingWork) {
        messaging.markRead(user)
        messaging.wake()
    }
}

/** The floating chat shows [chat] (null: none) and has revealed [ids] of it: what it sends reads only those. */
fun floatingRevealed(context: Context, chat: String?, ids: Set<String>) {
    val messaging = hub(context)
    background.launch { messaging.floatingRevealed(chat, ids) }
}

/** Keys, /ws, contacts and pair requests (docs/screens/contacts.md). */
fun createMessagingController(context: Context, connection: ConnectionController): MessagingController =
    MessagingController(messaging(context, connection), messagingWork)

/** The Add contact screen: this phone's code and scanning theirs (docs/screens/add-contact.md). */
fun createPairingController(context: Context, connection: ConnectionController): PairingController =
    PairingController(messaging(context, connection), messagingWork, now = { System.currentTimeMillis() })

/**
 * The latest app release the server read from GitHub (`appRelease`; docs/design.md, "App updates"); null when the
 * server has none, or this phone isn't enrolled. Throws when the server can't be reached.
 */
suspend fun appRelease(context: Context): com.chencohen.ptt.update.AppRelease? {
    val response = serverHttp(context).graphql { it.query(com.chencohen.ptt.graphql.AppReleaseQuery()).execute() } ?: return null
    response.exception?.let { throw it }
    response.errors?.firstOrNull()?.let { throw IllegalStateException(it.message) }
    val r = response.data?.appRelease ?: return null
    return com.chencohen.ptt.update.AppRelease(r.version, r.apkUrl, r.size.toLong(), r.sha256, r.notes.orEmpty())
}

/**
 * Settings › Delete my account (2026-11-30, hen; Google Play asks for it in the app): the server removes this user and
 * everything it keeps of them (deleteAccount, as `ptt-server user remove`). Throws when the server didn't; the caller
 * wipes the phone after.
 */
suspend fun deleteAccount(context: Context) {
    val response = serverHttp(context).graphql { it.mutation(com.chencohen.ptt.graphql.DeleteAccountMutation()).execute() }
        ?: error("the server can't be reached")
    response.exception?.let { throw it }
    response.errors?.firstOrNull()?.let { throw IllegalStateException(it.message) }
    check(response.data?.deleteAccount == true) { "the server didn't delete the account" }
}

/** Nothing is going on that an app update would cut off: no call, talk or live room (AppUpdate.quiet). */
fun talkQuiet(context: Context): Boolean = com.chencohen.ptt.update.AppUpdate.quiet(hub(context).state.value)

/**
 * The conversations a talk widget can be set up for (chat key and name), by name: paired contacts not
 * blocked, and groups this user reads (TalkWidgetChoices).
 */
suspend fun talkWidgetChoices(context: Context): List<Pair<String, String>> {
    val messaging = hub(context)
    val me = settings(context).device?.user.orEmpty()
    return withContext(messagingWork) {
        val contacts = messaging.store.contacts().filter { it.paired && !it.blocked }
            .map { it.user to it.name }
        val groups = messaging.store.groups().filter { !it.gone && it.isReader(me) }.map { it.chat to it.name.ifBlank { it.chat } }
        com.chencohen.ptt.talk.TalkWidgetChoices.order(contacts + groups)
    }
}

/** This phone's user name (empty before enrolling). */
/** Talk's contacts as kept on this phone (not the screens' state, which is empty until it loads). */
fun storedContacts(context: Context): List<com.chencohen.ptt.messaging.Contact> = hub(context).store.contacts()

/**
 * The live view now (refactor step 1: what every screen shows as live, worked out once in shared code), from [state],
 * this phone and the pictures arriving through the room (LiveTalkVideo).
 */
fun liveView(context: Context, state: com.chencohen.ptt.messaging.MessagingState = messagingState(context).value, now: Long = System.currentTimeMillis()): com.chencohen.ptt.talk.live.LiveView =
    com.chencohen.ptt.talk.live.LiveView.of(state.talk, liveInputs(context, state, now))

/** The live view's inputs now ([liveView]). */
fun liveInputs(context: Context, state: com.chencohen.ptt.messaging.MessagingState = messagingState(context).value, now: Long = System.currentTimeMillis()): com.chencohen.ptt.talk.live.LiveInputs =
    state.liveInputs(com.chencohen.ptt.talk.live.LiveMe(myUser(context), myDevice(context)), now, com.chencohen.ptt.talk.LiveTalkVideo.arriving.value.keys)

fun myUser(context: Context): String = settings(context).device?.user.orEmpty()

/** This phone's device number (0 before enrollment). */
fun myDevice(context: Context): Int = settings(context).device?.deviceNumber ?: 0

/** The conversation open on the app's screen while it is in front (QuickReply leaves that one alone). */
fun chatInFront(context: Context): String? = hub(context).chatInFront

/** [chat]'s last [count] messages, oldest first (the quick-reply window). */
fun recentMessages(context: Context, chat: String, count: Int = 12): List<com.chencohen.ptt.messaging.TextMessage> =
    hub(context).store.messagesWith(chat).takeLast(count)

/** A burst or voice message opened, for Save as file. */
suspend fun clipContents(context: Context, id: String): com.chencohen.ptt.talk.ClipContents? {
    val messaging = hub(context)
    return withContext(messagingWork) { messaging.talk.clipContents(id) }
}

/** [user]'s picture (this user's own: ""), a small WebP with a clear background; null: none (2026-11-24, hen). */
suspend fun pictureOf(context: Context, user: String): ByteArray? {
    val messaging = hub(context)
    return withContext(messagingWork) { messaging.picture(user) }
}

/** This user's picture ([image] null: none), end to end to their contacts and groups. */
fun setMyPicture(context: Context, image: ByteArray?) {
    val messaging = hub(context)
    background.launch { messaging.setMyPicture(image) }
}

/** [user]'s face in expression [code] (this user's own: ""); null: none (2026-11-24, hen: faces as emoticons). */
suspend fun faceImageOf(context: Context, user: String, code: Int): ByteArray? {
    val messaging = hub(context)
    return withContext(messagingWork) { messaging.face(user, code) }
}

/** This user's picture and its expressions, end to end to their contacts and groups. */
fun setMyFaces(context: Context, image: ByteArray?, faces: Map<Int, ByteArray>, full: Map<Int, ByteArray> = emptyMap()) {
    val messaging = hub(context)
    background.launch { messaging.setMyPicture(image, faces, full) }
}

/**
 * Sends [user] a face this user made for them from a photo ([image] and its expressions; 2026-12-07, hen): their phone
 * takes it as their own picture unless they have one. Older apps show [fallback].
 */
fun sendFaceGift(context: Context, user: String, image: ByteArray, faces: Map<Int, ByteArray>, fallback: String, full: Map<Int, ByteArray> = emptyMap()) {
    val messaging = hub(context)
    background.launch { messaging.sendFaceGift(user, image, faces, fallback, full) }
}

/** Keep it, on the card of a face a contact made for this user ([id]). */
fun keepFaceGift(context: Context, id: String) {
    val messaging = hub(context)
    background.launch { messaging.keepFaceGift(id) }
}

/** Let contacts make me a face ([on]; on by default). */
fun setFaceGiftsAllowed(context: Context, on: Boolean) {
    val messaging = hub(context)
    background.launch { messaging.setFaceGiftsAllowed(on) }
}

/** Sends this user's face [code] to [user] (a contact or a group's chat), from the quick-reply window. */
fun sendFace(context: Context, user: String, code: Int, fallback: String) {
    val messaging = hub(context)
    background.launch { messaging.sendFace(user, code, fallback) }
}

/** Reacts to message [id] with this user's face [code]; null takes it back. */
fun react(context: Context, id: String, code: Int?) {
    val messaging = hub(context)
    background.launch { messaging.react(id, code) }
}

/** [chat]'s writing bubble answers message [id] (its item [item], "" the whole), or nothing ([id] null). */
fun replyTo(context: Context, chat: String, id: String?, item: String) {
    val messaging = hub(context)
    kotlinx.coroutines.CoroutineScope(messagingWork).launch { messaging.replyTo(chat, id, item) }
}

/** Folds the sub-thread under message [id] (its item [item], "" the whole) to one line, or opens it. */
fun foldReplies(context: Context, id: String, item: String, folded: Boolean) {
    val messaging = hub(context)
    kotlinx.coroutines.CoroutineScope(messagingWork).launch { messaging.foldReplies(id, item, folded) }
}

/** The expressions this user has faces for. */
suspend fun myFaceCodes(context: Context): List<Int> {
    val messaging = hub(context)
    return withContext(messagingWork) { messaging.faceCodes("") }
}

/** Live locations, mine and theirs, and how often this phone's place is needed (docs/screens/location.md). */
fun locationState(context: Context): kotlinx.coroutines.flow.StateFlow<com.chencohen.ptt.location.LocationState> = hub(context).location.state

/** Where this phone is, as Android just read it. */
suspend fun locationHere(context: Context, at: android.location.Location) {
    val messaging = hub(context)
    val age = (android.os.SystemClock.elapsedRealtimeNanos() - at.elapsedRealtimeNanos) / 1_000_000
    withContext(messagingWork) {
        messaging.placeHere(
            com.chencohen.ptt.location.Place(
                at.latitude, at.longitude, if (at.hasAccuracy()) at.accuracy else 0f,
                speed = if (at.hasSpeed()) at.speed else null, heading = if (at.hasBearing()) at.bearing else null,
                altitude = if (at.hasAltitude()) at.altitude.toFloat() else null,
                altitudeAccuracy = if (at.hasVerticalAccuracy()) at.verticalAccuracyMeters else null,
                speedAccuracy = if (at.hasSpeedAccuracy()) at.speedAccuracyMetersPerSecond else null,
                headingAccuracy = if (at.hasBearingAccuracy()) at.bearingAccuracyDegrees else null,
            ),
            age,
        )
    }
}

/** My live location in [chat] doesn't stop for being in the same place any more (the notification's Keep going). */
suspend fun keepLocationGoing(context: Context, chat: String) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.location.keepGoing(chat) }
}

/** This phone has a motion sensor that says when it begins to move ([on]), so my place may be read seldom while I stand still. */
suspend fun locationWakes(context: Context, on: Boolean) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.location.wakes(on) }
}

/** That sensor says so. */
suspend fun locationMoves(context: Context) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.location.moves() }
}

/** Stops every live location of mine (the notification's Stop). */
suspend fun stopLocations(context: Context) {
    val messaging = hub(context)
    withContext(messagingWork) { messaging.location.stopAll() }
}
