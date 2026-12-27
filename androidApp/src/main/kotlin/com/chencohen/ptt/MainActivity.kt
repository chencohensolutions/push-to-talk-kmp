package com.chencohen.ptt

import android.Manifest
import com.chencohen.ptt.calls.callStage
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.background
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.chencohen.ptt.enrollment.parseEnrollmentLink
import com.chencohen.ptt.ui.EnrollmentWizard
import com.chencohen.ptt.ui.TalkTheme
import com.chencohen.ptt.ui.home.HomeApp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: PttViewModel by viewModels()

    /** Set when an enrollment link arrives, to open the wizard on it. */
    private var linkOpened by mutableStateOf(false)

    /** An invite link or an Add contact code opened on an enrolled phone, for Add contact. */
    private var openedPairLink by mutableStateOf<String?>(null)

    /** The Journal app's link (Settings › Backup), until the page took it. */
    private var openedJournalLink by mutableStateOf<com.chencohen.ptt.backup.JournalLink?>(null)

    /** A conversation to open: a notification was tapped. */
    private var openedChat by mutableStateOf<String?>(null)
    /** With [openedChat]: the live film to open over it ("message/item"). */
    private var openedFilm by mutableStateOf<String?>(null)
    /** Pictures, videos or files shared to Talk (2026-11-28, hen), until Send to took them. */
    private var openedShare by mutableStateOf<List<String>?>(null)

    /** Shown as a small floating window (picture-in-picture) during a video call. */
    private var inPip by mutableStateOf(false)

    /** A call asked from Android Contacts: the user, and video. */
    private var openedCall by mutableStateOf<Pair<String, Boolean>?>(null)

    /** A talk notification's Play: the clip to play. */
    private var openedClip by mutableStateOf<String?>(null)

    /** The lock view is up: opened over the lock screen for a push (Open Talk when someone talks to me). */
    private var wokeForTalk by mutableStateOf(false)
    /** When the lock view came up (0: not up). */
    private var lockSince = 0L
    /** Dismiss or Hang up was tapped on the lock view. */
    private var lockActed = false

    /** The burst that woke the phone is over: the dim "after talk" screen shows for [wokenChat] until the screen goes off. */
    private var afterTalk by mutableStateOf(false)
    private var wokenChat: String? = null
    private var touched = false

    /**
     * Opened from the floating chat, which covers the screen until this chat is drawn (QuickReplyWindow, ChatHandover;
     * 2026-11-26, hen: "an expanding transformation"): the chat to say "drawn" for, once the app is in front and its
     * way in is over.
     */
    private var landing: String? = null
    private var enterDone = true
    private var started = false
    private var resumed = false
    /** The chat opened from the floating chat over another app: Back from it goes back to floating there. */
    private var fromWindow: String? = null

    /** The app is in front and the chat composed: two frames on, it is drawn, and the floating window is told. */
    private fun landSoon() {
        val chat = landing ?: return
        if (!resumed || !enterDone) return
        landing = null
        val view = window.decorView
        var frames = 0
        val choreographer = android.view.Choreographer.getInstance()
        choreographer.postFrameCallback(object : android.view.Choreographer.FrameCallback {
            override fun doFrame(nanos: Long) {
                if (++frames < 3) {
                    choreographer.postFrameCallback(this)
                    return
                }
                var told = false
                val tell = Runnable {
                    if (!told) {
                        told = true
                        com.chencohen.ptt.ui.contacts.ChatHandover.onLanded?.invoke(chat)
                    }
                }
                runCatching { view.viewTreeObserver.registerFrameCommitCallback { view.post(tell) } }
                view.invalidate()
                view.postDelayed(tell, 200)
            }
        })
    }

    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        enterDone = true
        landSoon()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (landing != null) {
            landSoon()
            // Android never said the way in was over: on anyway.
            window.decorView.postDelayed({
                enterDone = true
                landSoon()
            }, 700)
        }
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    /**
     * Back from [chat], opened from the floating chat over another app: the floating chat again, there (it covers the
     * screen, this app leaves under it, and it shrinks back). False: Back as always.
     */
    private fun leaveToWindow(chat: String): Boolean {
        if (fromWindow != chat) return false
        return QuickReplyWindow.shrinkFrom(this, chat) {
            fromWindow = null
            moveTaskToBack(true)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
    }

    /** A volume key held down for talk, not yet let go. */
    private var volumeTalk = false
    private var volumeDownAt = 0L

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }

    /**
     * Whether to ask for notifications as the app opens: only on a phone already set up. A new one asks in Get ready to
     * talk, with why (2026-12-06, hen: the asks used to come in a pile, before the Welcome screen even).
     */
    private fun askNotificationsNow(): Boolean =
        viewModel.connection.currentState.enrolled && !com.chencohen.ptt.ui.onboarding.GetReady.pending(this) &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    private fun pipParams(on: Boolean): android.app.PictureInPictureParams {
        val hangUp = android.app.RemoteAction(
            android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_bubble_close),
            getString(R.string.call_hang_up), getString(R.string.call_hang_up),
            android.app.PendingIntent.getBroadcast(
                this, 7, Intent(this, CallActionReceiver::class.java).setAction(CallNotifications.ACTION_HANG_UP),
                android.app.PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        return android.app.PictureInPictureParams.Builder()
            .setAutoEnterEnabled(on)
            .setAspectRatio(android.util.Rational(3, 4))
            .setActions(listOf(hangUp))
            .build()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The navigation bar is see-through in every mode (2026-11-28, hen, on a phone with buttons or an older
        // Android: "the navigation gesture area is not transparent"): no scrim, no contrast veil. The screens draw
        // their own strip in the page's colour behind it where they need one.
        enableEdgeToEdge(navigationBarStyle = androidx.activity.SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        super.onCreate(savedInstanceState)
        // The app's own Hebrew addresses this user in their form (Settings › Profile; Android 14+).
        Gendered.applyMine(this, getSharedPreferences("ptt_prefs", MODE_PRIVATE).getString("my_gender", null)?.toIntOrNull() ?: 0)
        // Only on a fresh start: after a rotation the link was handled already.
        if (savedInstanceState == null) openLink(intent)
        // A Play install from an invite: the join screen opens with it (InstallInvite; read once, before setting up).
        if (savedInstanceState == null) com.chencohen.ptt.ui.onboarding.InstallInvite.check(this, viewModel.connection.currentState.enrolled) { link ->
            if (!viewModel.connection.currentState.enrolled) openLink(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link)))
        }

        setContent {
            TalkTheme {
                // Android 17 blocks connections to local network addresses (a home server) without this.
                // Then notifications for texts (Android 13+ asks); the answer goes to the server with the push token.
                val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    (application as TalkApp).scope.launch { Push.register(this@MainActivity) }
                }
                val localNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    if (askNotificationsNow()) {
                        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= 37 && checkSelfPermission(LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) {
                        localNetwork.launch(LOCAL_NETWORK)
                    } else if (askNotificationsNow()) {
                        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                LaunchedEffect(wokeForTalk) { if (wokeForTalk) backAfterWake() }
                LaunchedEffect(afterTalk) { if (afterTalk) watchAfterTalk() }
                // A call rings or runs: the app shows over the lock screen and wakes the screen for it.
                // Only whether a call is on is read here: the whole state changing would rebuild the whole app.
                val callNow = { m: com.chencohen.ptt.messaging.MessagingState ->
                    // The one "in a call" (CallStage, refactor step 6): the call screen shows (ringing, on, ended, a room call).
                    m.callStage.screen to (m.call?.let { it.video && it.phase == com.chencohen.ptt.calls.CallPhase.ACTIVE } == true)
                }
                val callFlow = androidx.compose.runtime.remember { viewModel.messaging.state.map(callNow).distinctUntilChanged() }
                val callState by callFlow.collectAsStateWithLifecycle(androidx.compose.runtime.remember { callNow(viewModel.messaging.currentState) })
                val callOn = callState.first
                // Also while woken for a burst: this used to set both back to false as soon as the screen composed,
                // undoing the wake-up's (2026-11-23, hen: "when the phone is sleeping I don't see the PTT screen").
                LaunchedEffect(callOn, wokeForTalk) {
                    setShowWhenLocked(callOn || wokeForTalk)
                    setTurnScreenOn(callOn || wokeForTalk)
                    // Kept on while the burst that woke it goes on (2026-11-25, hen: "the video appeared and in 2 s the
                    // screen turned off": the lock screen's own short timeout); let go the moment it ends.
                    if (wokeForTalk) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else if (!callOn) window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                // A video call goes on in a small floating window (picture-in-picture) when the app is left: it can be
                // dragged and resized, and Hang up is on it (2026-11-22, hen).
                val activeVideo = callState.second
                LaunchedEffect(activeVideo) { setPictureInPictureParams(pipParams(activeVideo)) }
                // Without an identity the phone has to be registered first.
                var showWizard by rememberSaveable { mutableStateOf(!viewModel.connection.currentState.enrolled) }
                // An enrollment QR code scanned with the camera: register (again) with its code.
                LaunchedEffect(linkOpened) {
                    if (linkOpened) {
                        showWizard = true
                        linkOpened = false
                    }
                }
                // Get ready to talk (2026-12-06, hen): over home right after joining, until done or Later.
                var getReady by rememberSaveable { mutableStateOf(com.chencohen.ptt.ui.onboarding.GetReady.pending(this@MainActivity)) }
                if (showWizard) {
                    EnrollmentWizard(
                        controller = viewModel.enrollment,
                        onOpenApp = {
                            getReady = com.chencohen.ptt.ui.onboarding.GetReady.pending(this@MainActivity)
                            showWizard = false
                            viewModel.enrollment.reset()
                            viewModel.connection.connect()
                            viewModel.messaging.start()
                            (application as TalkApp).scope.launch { Push.register(this@MainActivity) }
                        },
                    )
                } else {
                    // Under the lock view and the curtain nothing of the app is read, by TalkBack either.
                    androidx.compose.foundation.layout.Box(
                        if (wokeForTalk || afterTalk) androidx.compose.ui.Modifier.fillMaxSize().clearAndSetSemantics {}
                        else androidx.compose.ui.Modifier.fillMaxSize(),
                        propagateMinConstraints = true,
                    ) {
                    HomeApp(
                        connection = viewModel.connection,
                        settings = viewModel.settings,
                        messaging = viewModel.messaging,
                        pairing = viewModel.pairing,
                        onRegisterAgain = {
                            viewModel.enrollment.reset()
                            showWizard = true
                        },
                        openedPairLink = openedPairLink,
                        onPairLinkTaken = { openedPairLink = null },
                        openedJournalLink = openedJournalLink,
                        onJournalLinkTaken = { openedJournalLink = null },
                        openedChat = openedChat,
                        openedFilm = openedFilm,
                        onChatTaken = {
                            openedChat = null
                            openedFilm = null
                        },
                        openedShare = openedShare,
                        onShareTaken = { openedShare = null },
                        openedCall = openedCall,
                        onCallTaken = { openedCall = null },
                        inPip = inPip,
                        wokeForTalk = wokeForTalk,
                        onTalkSettings = { new ->
                            viewModel.messaging.setTalkSettings(new)
                            StayConnectedService.set(this@MainActivity, new.stayConnected)
                        },
                        openedClip = openedClip,
                        leaveToWindow = ::leaveToWindow,
                    )
                    }
                    if (getReady && !wokeForTalk && !afterTalk) {
                        val inviter = com.chencohen.ptt.ui.onboarding.GetReady.inviter(this@MainActivity)
                        com.chencohen.ptt.ui.onboarding.GetReadyScreen(
                            inviterName = inviter?.let { com.chencohen.ptt.ui.onboarding.GetReady.inviterName(this@MainActivity) ?: it },
                            sayHi = {
                                getReady = false
                                openedChat = inviter
                            },
                            finish = { getReady = false },
                        )
                    }
                    if (wokeForTalk) {
                        val connection by viewModel.connection.state.collectAsStateWithLifecycle()
                        com.chencohen.ptt.ui.talk.LockPushScreen(viewModel.messaging, connection.device?.user, ::lockBack)
                    }
                    if (afterTalk) {
                        // The black curtain: nothing but black; a tap goes to the lock screen.
                        androidx.compose.foundation.layout.Box(
                            androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)
                                .clickable(onClick = ::curtainTapped),
                        )
                    }
                }
            }
        }
    }

    // Each time the app comes to the front it checks the connection (and finds the server if it moved), checks the
    // keys and opens /ws; in the back it stops checking again while offline and closes /ws. Staying connected in the
    // background is a setting in phase 5 (FCM wakes the phone in phase 3).
    override fun onStart() {
        super.onStart()
        started = true
        onScreen = true
        // On screen: the floating window shows only what isn't on screen (FloatingStore, from AppFront: messaging.start
        // below). Its collector runs from here on (once).
        TalkBubble.follow(application as TalkApp)
        // On screen talk is media on the loudspeaker: a talk session still open from a woken push (its 20 s for a
        // reply) would keep the phone in a call, and what plays here would sound like one (TalkSound).
        // A clip playing in it now ends first (AndroidTalkHost.idle ends the session then).
        if (TalkSession.active && com.chencohen.ptt.talk.TalkAudio.clipsPlaying.get() == 0) TalkSession.leave()
        // A newer release of the app, as the server read it from GitHub (docs/design.md, "App updates").
        AppUpdates.checkIfDue(application as TalkApp)
        // The Play build: Play's own update screen, for a build Play has (the notification's tap starts it in openLink).
        if (intent?.action != AppUpdates.ACTION_UPDATE) PlayUpdates.onStart(this, asked = false)
        // Shown over the lock screen (a woken push's lock view, a call): the chat left open under it isn't seen, so it
        // isn't read and doesn't say "in the chat" until the phone is unlocked (2026-12-17, hen: Sharon asleep).
        viewModel.messaging.setLocked(getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked)
        if (!unlockWatch.registered) {
            androidx.core.content.ContextCompat.registerReceiver(
                this, unlockWatch, android.content.IntentFilter(Intent.ACTION_USER_PRESENT), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            unlockWatch.registered = true
        }
        if (viewModel.connection.currentState.enrolled) {
            viewModel.connection.connect()
            viewModel.messaging.start()
            // The push token and the notifications setting, told to the server when they changed.
            (application as TalkApp).scope.launch { Push.register(this@MainActivity) }
            // Stay connected after a restart: nothing may start at boot, so it resumes when the app is opened.
            if (viewModel.messaging.talkSettings.stayConnected && !StayConnectedService.running) StayConnectedService.set(this, true)
            // "Talk is ready": started from the screen, so woken bursts may play as media (Android 17).
            TalkReadyService.set(this, true)
        }
    }

    /**
     * Hardware buttons (Settings › Talk): a held volume key talks in the default conversation while the app is on
     * screen (a short press still changes the volume); a headset's or Bluetooth talk button presses and releases.
     *
     * RestrictedApi is suppressed because lint misreads this: androidx.core's ComponentActivity marks its own
     * dispatchKeyEvent restricted, but this overrides (and calls super on) the public Activity.dispatchKeyEvent,
     * which is how a key event is meant to be seen before the focused view takes it.
     */
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val talk = viewModel.messaging.talkSettings
        if (!talk.hardwareButtons || talk.defaultChat == null) return super.dispatchKeyEvent(event)
        val app = application as TalkApp
        val code = event.keyCode
        if (HardwareButtons.isTalkKey(code)) {
            if (event.repeatCount == 0) app.scope.launch { talkButton(app, event.action == android.view.KeyEvent.ACTION_DOWN) }
            return true
        }
        if (HardwareButtons.isVolumeKey(code)) {
            when (event.action) {
                android.view.KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount == 0) volumeDownAt = event.eventTime
                    // Held past a moment: it is a talk press, not a volume change.
                    if (!volumeTalk && event.eventTime - volumeDownAt > 350) {
                        volumeTalk = true
                        app.scope.launch { talkButton(app, true) }
                    }
                    return true
                }
                android.view.KeyEvent.ACTION_UP -> {
                    if (volumeTalk) {
                        volumeTalk = false
                        app.scope.launch { talkButton(app, false) }
                    } else {
                        val audio = getSystemService(android.media.AudioManager::class.java)
                        audio.adjustSuggestedStreamVolume(
                            if (code == android.view.KeyEvent.KEYCODE_VOLUME_UP) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER,
                            android.media.AudioManager.USE_DEFAULT_STREAM_TYPE, android.media.AudioManager.FLAG_SHOW_UI,
                        )
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        touched = true
    }

    /** The phone unlocked while the app is in front: the chat on screen is seen now (Messaging.setLocked). */
    private val unlockWatch = object : android.content.BroadcastReceiver() {
        var registered = false
        override fun onReceive(context: android.content.Context, intent: Intent) {
            if (intent.action == Intent.ACTION_USER_PRESENT) viewModel.messaging.setLocked(false)
        }
    }

    /** The lock view comes up: the floating window's pieces inside this window ([FloatingWindows.enterLock]). */
    private fun startLockView() {
        lockActed = false
        touched = false
        lockSince = android.os.SystemClock.uptimeMillis()
        viewModel.messaging.lockView(true)
        pocketWatch(true)
        val decor = window.decorView
        // Once the window is there: the pieces hang on it.
        decor.post {
            val token = decor.windowToken
            if (!wokeForTalk || token == null || FloatingWindows.lockHost?.token == token) return@post
            FloatingWindows.enterLock(applicationContext, FloatingWindows.LockHost(token, touched = { touched = true }, acted = { lockActed = true }))
        }
    }

    /**
     * The proximity sensor while the lock view is up (2026-12-21, hen: Push on the lock screen is dangerous without a
     * gesture): covered, as in a pocket, Push does nothing there (FloatingBar.pocket).
     */
    private val pocketListener = object : android.hardware.SensorEventListener {
        override fun onSensorChanged(event: android.hardware.SensorEvent) {
            val range = event.sensor.maximumRange
            val near = event.values.firstOrNull()?.let { it < range && it < 5f } == true
            if (near != FloatingBar.pocket) android.util.Log.i("MainActivity", "lock view: ${if (near) "covered" else "uncovered"}")
            FloatingBar.pocket = near
        }

        override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) = Unit
    }

    private fun pocketWatch(on: Boolean) {
        val sensors = getSystemService(android.hardware.SensorManager::class.java) ?: return
        sensors.unregisterListener(pocketListener)
        FloatingBar.pocket = false
        if (!on) return
        val proximity = sensors.getDefaultSensor(android.hardware.Sensor.TYPE_PROXIMITY) ?: return
        sensors.registerListener(pocketListener, proximity, android.hardware.SensorManager.SENSOR_DELAY_NORMAL)
    }

    /** The lock view goes: its pieces at once. Safe to call when it isn't up. */
    private fun endLockView() {
        if (lockSince == 0L) return
        lockSince = 0L
        TalkPlaying.debugHold = false
        FloatingWindows.leaveLock(applicationContext)
        pocketWatch(false)
        viewModel.messaging.lockView(false)
    }

    /** The lock view closed to the lock screen: the app behind it. */
    private fun toLockScreen() {
        wokeForTalk = false
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        endLockView()
        setTurnScreenOn(false)
        setShowWhenLocked(false)
        moveTaskToBack(true)
    }

    /** Back on the lock view: the lock screen, to unlock from. */
    private fun lockBack() {
        android.util.Log.i("MainActivity", "lock view: back to the lock screen")
        toLockScreen()
    }

    /**
     * The lock view while it is up (LockWake): closed at once on Dismiss or Hang up, and once nothing of talk goes on
     * (NoticeRules.wokenScreenStays: the burst, any beside it or queued, someone talking, my own push running or
     * connecting) unless touched (2026-11-23, hen: "close and turn off the screen immediately"): off the lock screen,
     * so the phone is back on it and Android turns the screen off after its short lock-screen timeout. Unlocked, the
     * push's chat opens.
     */
    private suspend fun backAfterWake() {
        WakeTimeline.mark("Talk screen up")
        // Since when nothing of talk goes on (0: something does), and whether what went on last was video.
        var quietSince = 0L
        var video = false
        while (wokeForTalk) {
            kotlinx.coroutines.delay(100)
            val state = viewModel.messaging.state.value
            // A call rings or runs: its own screen takes over.
            if (state.callStage.screen) {
                wokeForTalk = false
                endLockView()
                break
            }
            val locked = getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
            val goingOn = com.chencohen.ptt.talk.NoticeRules.wokenScreenStays(state.talk) || TalkPlaying.debugHold
            val now = android.os.SystemClock.uptimeMillis()
            quietSince = if (goingOn) 0L else quietSince.takeIf { it > 0 } ?: now
            talkingNow(state)?.let { video = it.video }
            val quiet = if (quietSince > 0) now - quietSince else 0L
            when (com.chencohen.ptt.talk.live.LockWake.next(locked, lockActed, touched, goingOn, quiet, video)) {
                // Kept on while the push that woke it goes on (2026-11-25, hen: "the video appeared and in 2 s the
                // screen turned off": the lock screen's own short timeout); let go the moment it ends.
                com.chencohen.ptt.talk.live.LockWake.Next.STAY ->
                    if (goingOn) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                com.chencohen.ptt.talk.live.LockWake.Next.UNLOCKED -> {
                    android.util.Log.i("MainActivity", "lock view: unlocked, the chat")
                    openedChat = wokenChat
                    wokeForTalk = false
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    endLockView()
                }
                com.chencohen.ptt.talk.live.LockWake.Next.CLOSE -> {
                    wokeForTalk = false
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    endLockView()
                    if (ScreenOff.lockNow(this)) {
                        // Turn the screen off right after talk: locked now; the screen goes off at once.
                        setTurnScreenOn(false)
                        setShowWhenLocked(false)
                        moveTaskToBack(true)
                        android.util.Log.i("MainActivity", "woken burst over: screen off now (device admin)")
                    } else {
                        // A black curtain over the lock screen until the screen goes off (2026-11-23, hen: "the screen
                        // should be blank on video end"): nothing lit, the bars hidden, the brightness at its lowest.
                        setTurnScreenOn(false)
                        setShowWhenLocked(true)
                        window.attributes = window.attributes.apply { screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF }
                        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                        }
                        afterTalk = true
                        android.util.Log.i("MainActivity", "woken burst over: black curtain until the screen goes off")
                    }
                }
            }
        }
    }

    /** What someone says to me now: the clip that plays, else the push heard through the talk room (it never "plays"). */
    private fun talkingNow(state: com.chencohen.ptt.messaging.MessagingState) =
        state.talk.playing ?: com.chencohen.ptt.liveView(applicationContext, state).heard

    /** While the dim after-talk screen shows: a new burst brings the Talk screen back, full screen. */
    private suspend fun watchAfterTalk() {
        while (afterTalk) {
            kotlinx.coroutines.delay(300)
            val state = viewModel.messaging.state.value
            val talk = state.talk
            // A video heard only through the room brings the view back too (2026-12-01, hen).
            val playing = talkingNow(state)
            // Not a dismissed or muted chat's.
            if (playing != null && !talk.muted(playing.chat, System.currentTimeMillis())) {
                android.util.Log.i("MainActivity", "after talk: a new burst, back to the lock view")
                dimEnd()
                wokenChat = playing.chat
                wokeForTalk = true
                setShowWhenLocked(true)
                setTurnScreenOn(true)
                startLockView()
                break
            }
        }
    }

    /** The curtain goes: normal brightness and bars. */
    private fun dimEnd() {
        afterTalk = false
        window.attributes = window.attributes.apply { screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
    }

    /** A tap on the curtain: the normal lock screen (the app goes behind). */
    private fun curtainTapped() {
        android.util.Log.i("MainActivity", "curtain tapped: to the lock screen")
        dimEnd()
        setShowWhenLocked(false)
        moveTaskToBack(true)
    }

    override fun onStop() {
        // The screen went off over the lock view (a touched one stays until then): it goes, and the app with it. Not in
        // the first moments: Android may stop and start an activity again while it turns the screen on.
        if (wokeForTalk && !isChangingConfigurations && android.os.SystemClock.uptimeMillis() - lockSince > 2_000) {
            android.util.Log.i("MainActivity", "lock view: screen off, closing")
            toLockScreen()
        }
        // The screen went off (or the lock screen came) over the dim after-talk screen: it goes, and the app with it.
        if (afterTalk) {
            android.util.Log.i("MainActivity", "after talk: screen off, closing")
            dimEnd()
            setShowWhenLocked(false)
            moveTaskToBack(true)
        }
        viewModel.messaging.stop()
        viewModel.connection.stop()
        if (unlockWatch.registered) {
            runCatching { unregisterReceiver(unlockWatch) }
            unlockWatch.registered = false
        }
        super.onStop()
        started = false
        onScreen = false
        fromWindow = null
        // The floating chat covering this app (Back to floating) may shrink now: the app is off the screen.
        com.chencohen.ptt.ui.contacts.ChatHandover.onLeft?.invoke()
        // Their live video goes on in the floating window: AppFront(false) (messaging.stop above), FloatingStore.
    }

    override fun onDestroy() {
        endLockView()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openLink(intent)
    }

    private fun openLink(intent: Intent?) {
        // Opened again from Recents, Android hands back the intent the task started with: a link used long ago.
        if (intent != null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        // Answer on a ringing call's notification: the app opens on the call screen and answers.
        if (intent?.action == CallNotifications.ACTION_ANSWER) {
            viewModel.messaging.acceptCall()
            return
        }
        // Shared to Talk from another app's Share menu: Send to picks the chat (2026-11-28, hen).
        if (intent?.action == Intent.ACTION_SEND || intent?.action == Intent.ACTION_SEND_MULTIPLE) {
            val uris = com.chencohen.ptt.ui.media.urisOf(intent)
            uris.forEach { com.chencohen.ptt.ui.media.keep(this, it) }
            if (uris.isNotEmpty()) openedShare = uris.map { it.toString() }
            return
        }
        if (intent?.action == AppUpdates.ACTION_UPDATE) {
            AppUpdates.updateFromNotification(application as TalkApp)
            PlayUpdates.onStart(this, asked = true)
            return
        }
        if (intent?.action == ACTION_CALL) {
            val user = intent.getStringExtra(Notifications.EXTRA_USER) ?: return
            openedCall = user to intent.getBooleanExtra(EXTRA_VIDEO, false)
            return
        }
        // A Talk contact's Message, Voice call or Video call in Android Contacts.
        AndroidContacts.opened(this, intent)?.let { (user, kind) ->
            when (kind) {
                AndroidContacts.MESSAGE -> openedChat = user
                // Their chat: push-to-talk lives there now (2026-11-23, hen: no Talk screen).
                AndroidContacts.TALK -> openedChat = user
                else -> openedCall = user to (kind == AndroidContacts.VIDEO)
            }
            return
        }
        openedFilm = null
        if (intent?.action == Notifications.ACTION_OPEN) {
            val chat = intent.getStringExtra(Notifications.EXTRA_USER)
            openedChat = chat
            if (chat != null && intent.getBooleanExtra(EXTRA_FROM_WINDOW, false)) {
                // The floating chat covers the screen until this one is drawn. Already on screen (the window floated
                // over this app): no way in to wait for, and Back stays this app's.
                val overAnother = intent.getBooleanExtra(EXTRA_OVER_ANOTHER, false)
                landing = chat
                enterDone = !overAnother
                fromWindow = if (overAnother) chat else null
                landSoon()
            }
            return
        }
        // A live film's notification (LiveNotices): the film, over its chat.
        if (intent?.action == Notifications.ACTION_WATCH) {
            val chat = intent.getStringExtra(Notifications.EXTRA_USER) ?: return
            openedFilm = intent.getStringExtra(Notifications.EXTRA_FILM)
            openedChat = chat
            return
        }
        // A talk notification: Play plays the burst in its chat; Reply opens Talk mode there.
        if (intent?.action == TalkNotifications.ACTION_PLAY || intent?.action == TalkNotifications.ACTION_TALK) {
            val chat = intent.getStringExtra(Notifications.EXTRA_USER) ?: return
            if (intent.getBooleanExtra(EXTRA_WAKE, false)) {
                // The screen on, over the lock screen, for this burst only.
                setShowWhenLocked(true)
                setTurnScreenOn(true)
                wokenChat = chat
                if (afterTalk) dimEnd()
                WakeTimeline.mark("Talk screen opening")
                TalkPlaying.wokenShown(this)
                // Locked: the lock view, and the chat only once unlocked. Not locked yet: the chat, as below.
                if (getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) {
                    wokeForTalk = true
                    startLockView()
                    return
                }
            }
            // Talk back from a notification or the bubble: the chat, where push-to-talk is (no Talk screen any more).
            openedChat = chat
            // The reply bubble's Video without the camera allowed yet: Android asks here.
            if (intent.getBooleanExtra(EXTRA_ASK_CAMERA, false) && checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.CAMERA), 41)
            }
            if (intent.action == TalkNotifications.ACTION_PLAY) openedClip = intent.getStringExtra(TalkNotifications.EXTRA_CLIP)
            return
        }
        // A web-form link (https://chencohensolutions.github.io/talk/…#…) reads as its ptt:// link (AppLinks).
        val data = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString?.let(com.chencohen.ptt.AppLinks::toApp) ?: return
        // Where it goes is shared (AppLinks.route): an invite of this server or an Add contact code opens Add contact
        // on it, any other invite enrolls with it, a Link a phone code or an enrollment link only while not enrolled
        // (an old enrollment link handed back after an update); a contact code before enrolling says what it is for.
        when (val route = viewModel.pairing.route(data, viewModel.connection.currentState.enrolled)) {
            is com.chencohen.ptt.LinkRoute.Pair, is com.chencohen.ptt.LinkRoute.Contact -> {
                openedPairLink = data
                return
            }
            is com.chencohen.ptt.LinkRoute.Journal -> {
                openedJournalLink = route.link
                return
            }
            com.chencohen.ptt.LinkRoute.ContactBeforeEnrolling -> viewModel.enrollment.openContactCode()
            is com.chencohen.ptt.LinkRoute.EnrollWithInvite -> viewModel.enrollment.openInvite(route.invite)
            is com.chencohen.ptt.LinkRoute.LinkPhone -> viewModel.enrollment.openLinkCode(route.code)
            is com.chencohen.ptt.LinkRoute.Enroll -> viewModel.enrollment.openLink(route.link)
            is com.chencohen.ptt.LinkRoute.SignIn -> viewModel.enrollment.openSignIn(route.link)
            // A contact's approval link (2026-12-04, hen: "opening the link will make the approval"): approved here when
            // its key is the one the server announced, then their chat opens.
            is com.chencohen.ptt.LinkRoute.Approve -> {
                val user = route.link.user
                viewModel.messaging.approveByLink(route.link) { result ->
                    val words = when (result) {
                        com.chencohen.ptt.messaging.ApproveResult.APPROVED -> getString(R.string.approve_done, user)
                        com.chencohen.ptt.messaging.ApproveResult.ALREADY -> getString(R.string.approve_already, user)
                        com.chencohen.ptt.messaging.ApproveResult.MISMATCH -> getString(R.string.approve_mismatch, user)
                        com.chencohen.ptt.messaging.ApproveResult.UNKNOWN -> getString(R.string.approve_unknown)
                    }
                    com.chencohen.ptt.ui.style.AppMessages.post(words)
                    if (result != com.chencohen.ptt.messaging.ApproveResult.UNKNOWN) openedChat = user
                }
                return
            }
            com.chencohen.ptt.LinkRoute.Ignore -> return
        }
        linkOpened = true
    }

    companion object {
        /** A talk notification's full-screen intent: show over the lock screen and turn the screen on. */
        const val EXTRA_WAKE = "wake"
        /** With ACTION_TALK: ask for the camera (the reply bubble's Video, 2026-11-23). */
        const val EXTRA_ASK_CAMERA = "ask_camera"
        /** With Notifications.ACTION_OPEN: the floating chat grew into this chat and waits to be told it is drawn. */
        const val EXTRA_FROM_WINDOW = "from_window"
        /** With [EXTRA_FROM_WINDOW]: the window floated over another app (this one was off the screen). */
        const val EXTRA_OVER_ANOTHER = "over_another"

        /** This app's screen is showing (between onStart and onStop). */
        @Volatile var onScreen = false
            private set

        /** A call from the reply bubble: [EXTRA_VIDEO], to Notifications.EXTRA_USER. */
        const val ACTION_CALL = "com.chencohen.ptt.CALL_FROM_BUBBLE"
        const val EXTRA_VIDEO = "video"
    }
}

/** `Manifest.permission.ACCESS_LOCAL_NETWORK`, API 37. */
private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
