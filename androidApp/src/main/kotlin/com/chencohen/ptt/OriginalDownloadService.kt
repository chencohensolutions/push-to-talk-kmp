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
import com.chencohen.ptt.media.OriginalState
import com.chencohen.ptt.messaging.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Shared originals on their way (2026-12-01, hen: "show download in notification so i could leave the app while it
 * downloads"). The download itself is MediaSharing's; this keeps the process (and so /ws, for the sender's answer) while
 * one is asked for or coming, and shows how far it is. Android holds a foreground service's notification back for about
 * 10 seconds, so a picture that comes quickly never shows one. Done or given up with the app off screen, a notification
 * says so.
 */
class OriginalDownloadService : Service() {
    private var watching: Job? = null
    private var lastStart = 0

    /** The ones this run saw on their way, by "message/item": each is told about once when it ends. */
    private val seen = mutableSetOf<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val app = application as TalkApp
        // In the foreground before anything else, even if the download ended already: Android requires it.
        try {
            startForeground(ID, base(this).setContentTitle(getString(R.string.download_channel)).build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (e: Exception) {
            Log.w(TAG, "can't run in the foreground: the download lasts while the app does", e)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_CANCEL) app.scope.launch { cancelGettingOriginals(app) }
        watching?.cancel()
        watching = app.scope.launch(Dispatchers.Main) {
            originalStates(app).collect { states -> show(app, states) }
        }
        return START_NOT_STICKY
    }

    private suspend fun show(app: TalkApp, states: Map<String, OriginalState>) {
        val getting = states.filterValues { it.busy }
        val ended = seen.filter { it !in getting }
        seen.removeAll(ended.toSet())
        seen.addAll(getting.keys)
        for (key in ended) tell(app, key, states[key])
        if (getting.isEmpty()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(lastStart)
            return
        }
        notify(app, ID, progress(app, getting))
    }

    private suspend fun progress(app: TalkApp, getting: Map<String, OriginalState>): Notification {
        val key = getting.keys.first()
        val message = mediaMessageOf(app, key.substringBefore('/'))
        val coming = getting.values.filterIsInstance<OriginalState.Coming>()
        val done = coming.sumOf { it.done }
        val total = coming.sumOf { it.total }
        val title = if (getting.size == 1) titleOf(app, key) else resources.getQuantityString(R.plurals.download_many, getting.size, getting.size)
        val text = if (coming.isEmpty() || total <= 0) getString(R.string.media_original_asking)
        else getString(R.string.media_original_coming, com.chencohen.ptt.util.ByteSizes.mb(done), com.chencohen.ptt.util.ByteSizes.mb(total))
        val cancel = PendingIntent.getService(app, 0, Intent(app, OriginalDownloadService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE)
        return base(app)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(100, if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0, total <= 0)
            .setOngoing(true)
            .setContentIntent(message?.let { openChat(app, it.user) })
            .addAction(0, getString(R.string.download_cancel), cancel)
            .build()
    }

    /** [key] ended as [state]: said only when nobody is looking. Cancelled or streamed: nothing to say. */
    private suspend fun tell(app: TalkApp, key: String, state: OriginalState?) {
        val text = when (state) {
            is OriginalState.Ready -> R.string.download_done
            OriginalState.Failed -> R.string.media_original_failed
            OriginalState.Gone -> R.string.media_original_gone
            OriginalState.Changed -> R.string.media_original_changed
            else -> return
        }
        if (TalkReadyService.appOnScreen()) return
        val message = mediaMessageOf(app, key.substringBefore('/')) ?: return
        val notification = base(app)
            .setContentTitle(titleOf(app, key))
            .setContentText(getString(text))
            .setContentIntent(openChat(app, message.user))
            .setAutoCancel(true)
            .build()
        notify(app, key.hashCode(), notification, TAG)
    }

    /** "Video from Sharon". */
    private suspend fun titleOf(app: TalkApp, key: String): String {
        val message = mediaMessageOf(app, key.substringBefore('/')) ?: return getString(R.string.download_channel)
        val item = message.media?.items?.firstOrNull { it.id == key.substringAfter('/') }
        val title = when {
            item?.kind == MediaKind.VIDEO || item?.mime?.startsWith("video/") == true -> R.string.download_video_from
            item?.kind == MediaKind.IMAGE -> R.string.download_photo_from
            else -> R.string.download_file_from
        }
        val from = message.author?.takeIf { !message.outgoing } ?: message.user
        return getString(title, chatName(app, from))
    }

    private fun openChat(context: Context, chat: String) = PendingIntent.getActivity(
        context, chat.hashCode(),
        Intent(context, MainActivity::class.java).setAction(Notifications.ACTION_OPEN).putExtra(Notifications.EXTRA_USER, chat)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        // Its own data, so it never takes another notification's intent (a message's, with the same chat).
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun base(context: Context) = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setOnlyAlertOnce(true)

    private fun notify(context: Context, id: Int, notification: Notification, tag: String? = null) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        NotificationManagerCompat.from(context).notify(tag, id, notification)
    }

    /** Android's limit on a data service's time in a day: stopped; what came is kept, and asking again goes on from it. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        val app = application as TalkApp
        app.scope.launch { cancelGettingOriginals(app) }
        stopSelf()
    }

    override fun onDestroy() {
        watching?.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "OriginalDownload"
        private const val CHANNEL = "downloads"
        private const val ID = 71_001
        private const val ACTION_CANCEL = "com.chencohen.ptt.CANCEL_DOWNLOADS"

        /** Starts the service when an original is newly asked for (a tap in the app, so Android lets it start). */
        fun watch(app: TalkApp) {
            app.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.download_channel), NotificationManager.IMPORTANCE_LOW))
            app.scope.launch {
                originalStates(app).map { states -> states.filterValues { it.busy }.keys }.distinctUntilChanged().collect { getting ->
                    if (getting.isEmpty()) return@collect
                    runCatching { app.startForegroundService(Intent(app, OriginalDownloadService::class.java)) }
                        .onFailure { Log.w(TAG, "no download service", it) }
                }
            }
        }
    }
}
