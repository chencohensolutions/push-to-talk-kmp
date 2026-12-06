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
import com.chencohen.ptt.media.MediaSend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * My pictures and videos on their way (2026-12-06, hen: "i want to be able to push send before everything uploaded and
 * forget about it"). Send keeps the message at once, dashed in the chat; its videos' clips are made and its previews
 * uploaded after it, and only then does the message go (Messaging.mediaSends). This keeps the process, and /ws, while
 * that runs, so leaving the app doesn't stop it, and shows how far it is, with Stop: the messages then fail, and Retry in
 * the chat goes on from what is already on the server. Android holds a foreground service's notification back for about
 * 10 seconds, so a picture that goes up quickly never shows one.
 */
class MediaSendService : Service() {
    private var watching: Job? = null
    private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val app = application as TalkApp
        // In the foreground before anything else, even if the send ended already: Android requires it.
        try {
            startForeground(ID, base(this).setContentTitle(getString(R.string.send_channel)).build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (e: Exception) {
            Log.w(TAG, "can't run in the foreground: the send goes on while the app does", e)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) app.scope.launch { stopMediaSends(app) }
        watching?.cancel()
        watching = app.scope.launch(Dispatchers.Main) {
            mediaSendProgress(app).collect { send -> show(app, send) }
        }
        return START_NOT_STICKY
    }

    private suspend fun show(app: TalkApp, send: MediaSend?) {
        if (send == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(lastStart)
            return
        }
        val percent = (send.done * 100).toInt().coerceIn(0, 100)
        val step = when (send.step) {
            MediaSend.Step.ENCODING -> getString(R.string.send_encoding, percent)
            MediaSend.Step.UPLOADING -> getString(R.string.send_uploading, percent)
        }
        val stop = PendingIntent.getService(app, 0, Intent(app, MediaSendService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val notification = base(app)
            .setContentTitle(getString(R.string.send_to, chatName(app, send.chat)))
            .setContentText(step)
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setContentIntent(openChat(app, send.chat))
            .addAction(0, getString(R.string.send_stop), stop)
            .build()
        notify(app, notification)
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

    private fun notify(context: Context, notification: Notification) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        NotificationManagerCompat.from(context).notify(ID, notification)
    }

    /** Android's limit on a data service's time in a day: the sends go on while the app is in front, or on its next start. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        watching?.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MediaSend"
        private const val CHANNEL = "sending"
        private const val ID = 71_002
        private const val ACTION_STOP = "com.chencohen.ptt.STOP_SENDING"

        /** Starts the service when a media send begins (Send is a tap in the app, so Android lets it start). */
        fun watch(app: TalkApp) {
            app.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.send_channel), NotificationManager.IMPORTANCE_LOW))
            app.scope.launch {
                mediaSendIds(app).map { it.isNotEmpty() }.distinctUntilChanged().collect { going ->
                    if (!going) return@collect
                    runCatching { app.startForegroundService(Intent(app, MediaSendService::class.java)) }
                        .onFailure { Log.w(TAG, "no sending service", it) }
                }
            }
        }
    }
}
