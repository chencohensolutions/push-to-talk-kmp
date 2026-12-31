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
import com.chencohen.ptt.location.LocationState
import com.chencohen.ptt.location.TimeLeft
import com.chencohen.ptt.ui.location.clockTime
import com.chencohen.ptt.ui.location.timeLeft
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
 * coming with the screen off, and its notification says who it is shared with and how long is left, with Stop. What goes
 * out, and when it ends, is the shared logic's (LocationSharing); this ends with the last share.
 */
class LocationService : Service() {
    private var watching: Job? = null
    private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val app = application as TalkApp
        // In the foreground before anything else, even if the share ended already: Android requires it.
        try {
            startForeground(ID, base(this).setContentTitle(getString(R.string.location_notice_channel)).build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: Exception) {
            Log.w(TAG, "can't run in the foreground: the share goes on while the app does", e)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) app.scope.launch { stopLocations(app) }
        watching?.cancel()
        watching = app.scope.launch(Dispatchers.Main) {
            // Again when a share begins, ends or gets longer, and each minute for the time left.
            locationState(app).map { s -> s.mine.values.map { Shown(it.chat, it.until) } }.distinctUntilChanged().collectLatest { shares ->
                if (shares.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(lastStart)
                    return@collectLatest
                }
                while (true) {
                    show(app, shares, locationState(app).value)
                    delay(30_000)
                }
            }
        }
        return START_NOT_STICKY
    }

    private data class Shown(val chat: String, val until: Long)

    private suspend fun show(app: TalkApp, shares: List<Shown>, state: LocationState) {
        val names = shares.map { chatName(app, it.chat) }
        val until = shares.maxOf { it.until } - state.clock
        val left = TimeLeft.of(until - System.currentTimeMillis())
        val stop = PendingIntent.getService(app, 0, Intent(app, LocationService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        notify(
            app,
            base(app)
                .setContentTitle(getString(R.string.location_notice_title, names.joinToString(", ")))
                .setContentText(getString(R.string.location_notice_left, timeLeft(resources, left), clockTime(until)))
                .setOngoing(true)
                .setContentIntent(openChat(app, shares.first().chat))
                .addAction(0, getString(R.string.location_stop), stop)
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

        /** Starts the service when a share of mine begins (a tap in the app, so Android lets it start). */
        fun watch(app: TalkApp) {
            app.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.location_notice_channel), NotificationManager.IMPORTANCE_LOW))
            app.scope.launch {
                locationState(app).map { s -> s.mine.isNotEmpty() }.distinctUntilChanged().collect { going ->
                    if (!going) return@collect
                    runCatching { app.startForegroundService(Intent(app, LocationService::class.java)) }
                        .onFailure { Log.w(TAG, "no location service", it) }
                }
            }
        }
    }
}
