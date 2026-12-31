package com.chencohen.ptt

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.chencohen.ptt.location.ShareEnd
import com.chencohen.ptt.location.ShareNotice
import com.chencohen.ptt.ui.location.clockTime
import com.chencohen.ptt.ui.location.countdown
import com.chencohen.ptt.ui.location.timeLeft
import com.chencohen.ptt.ui.location.untilChoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * My location goes out live (2026-12-31, hen; docs/screens/location.md): a foreground service of Android's `location` type,
 * started by the tap that made it live, so "While using the app" is all it needs. It keeps the process and its places
 * coming with the screen off, and its notification says who it is shared with and how long is left, with Stop; before it
 * stops by itself for being in the same place it counts down, with Keep going (the chat itself doesn't show that). What goes
 * out, and when it ends, is the shared logic's (LocationSharing); this ends with the last share.
 *
 * A location just sent, not live, runs it too for the minute its place still gets better (2026-12-31, hen): Android gives an
 * app off the screen no place otherwise. Its notification says only that, and goes by itself.
 */
class LocationService : Service() {
    private var watching: Job? = null
    private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val app = application as TalkApp
        // In the foreground before anything else, even if the share ended already: Android requires it.
        if (!front(if (locationState(app).value.mine.isEmpty()) improving() else sharing())) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) app.scope.launch { stopLocations(app) }
        val going = intent?.takeIf { it.action == ACTION_KEEP }?.getStringExtra(EXTRA_CHAT)
        if (going != null) app.scope.launch { keepLocationGoing(app, going) }
        watching?.cancel()
        watching = app.scope.launch(Dispatchers.Main) {
            // Again when a share begins, ends or gets longer, or a countdown starts or stops; each second while one runs,
            // else twice a minute for the time left.
            var live = false
            locationState(app).map { s -> s.reads to s.mine.values.map { Shown(it.chat, it.until, it.stopsAt, it.ends) } }.distinctUntilChanged().collectLatest { (reads, shares) ->
                if (!reads) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(lastStart)
                    return@collectLatest
                }
                // From one to the other through the service: a notification held back shows now that where I am goes out live.
                if (live != shares.isNotEmpty()) {
                    live = shares.isNotEmpty()
                    front(if (live) sharing() else improving())
                }
                if (!live) return@collectLatest
                while (true) {
                    val state = locationState(app).value
                    val notice = ShareNotice.of(state, System.currentTimeMillis() + state.clock)
                    if (notice != null) show(app, notice, state.clock)
                    delay(if (notice == null || notice.stopping != null) 1_000 else 30_000)
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Runs in the foreground with [notification]; false: Android doesn't let it, and the place is read only while the app is there. */
    private fun front(notification: Notification): Boolean = try {
        startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        true
    } catch (e: Exception) {
        Log.w(TAG, "can't run in the foreground: my place goes on while the app does", e)
        false
    }

    /** Until [show] says with whom. */
    private fun sharing() = base(this).setContentTitle(getString(R.string.location_notice_channel)).build()

    /** Finding my exact place: Android may hold it back for its ten seconds, so one that is done by then never shows. */
    private fun improving() = base(this)
        .setContentTitle(getString(R.string.location_notice_improving))
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
        .setContentIntent(
            PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .build()

    private data class Shown(val chat: String, val until: Long, val stopsAt: Long, val ends: ShareEnd)

    /** [clock]: the server's clock less this phone's. */
    private suspend fun show(app: TalkApp, notice: ShareNotice, clock: Long) {
        val names = notice.chats.map { chatName(app, it) }
        val stop = PendingIntent.getService(app, 0, Intent(app, LocationService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val stopping = notice.stopping
        val text = if (stopping == null && notice.ends != ShareEnd.TIME) getString(R.string.location_until_most, getString(untilChoice(notice.ends)))
        else if (stopping == null) getString(R.string.location_notice_left, timeLeft(resources, notice.left), clockTime(notice.until - clock))
        // Shared in several chats: which one is about to stop.
        else (if (names.size > 1) chatName(app, stopping) + " · " else "") + getString(R.string.location_same_place, countdown(notice.stopsIn))
        val keep = stopping?.let {
            PendingIntent.getService(app, 1, Intent(app, LocationService::class.java).setAction(ACTION_KEEP).putExtra(EXTRA_CHAT, it), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        notify(
            app,
            base(app)
                .setContentTitle(getString(R.string.location_notice_title, names.joinToString(", ")))
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(openChat(app, stopping ?: notice.chats.first()))
                .addAction(0, getString(R.string.location_stop), stop)
                .apply { if (keep != null) addAction(0, getString(R.string.location_keep_going), keep) }
                .build(),
        )
    }

    private fun openChat(context: Context, chat: String) = PendingIntent.getActivity(
        context, chat.hashCode(),
        Intent(context, MainActivity::class.java).setAction(Notifications.ACTION_OPEN).putExtra(Notifications.EXTRA_USER, chat)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun base(context: Context) = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setOnlyAlertOnce(true)
        // At once: Android may hold a service's notification back for ten seconds, and this one says where I am goes out.
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

    private fun notify(context: Context, notification: Notification) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        NotificationManagerCompat.from(context).notify(ID, notification)
    }

    override fun onDestroy() {
        watching?.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "TalkLocation"
        private const val CHANNEL = "location"
        private const val ID = 71_003
        private const val ACTION_STOP = "com.chencohen.ptt.STOP_LOCATION"
        private const val ACTION_KEEP = "com.chencohen.ptt.KEEP_LOCATION_GOING"
        private const val EXTRA_CHAT = "chat"

        /** Starts the service when a location of mine is found and sent, or goes live (a tap in the app, so Android lets it start). */
        fun watch(app: TalkApp) {
            app.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.location_notice_channel), NotificationManager.IMPORTANCE_LOW))
            app.scope.launch {
                locationState(app).map { s -> s.reads }.distinctUntilChanged().collect { going ->
                    if (!going) return@collect
                    runCatching { app.startForegroundService(Intent(app, LocationService::class.java)) }
                        .onFailure { Log.w(TAG, "no location service", it) }
                }
            }
        }
    }
}
