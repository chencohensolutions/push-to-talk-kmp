package com.chencohen.ptt

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import com.chencohen.ptt.messaging.Group
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * This phone saves its battery (2026-12-22, hen; sharedLogic's BatterySaver.kt): one silent notification as it begins,
 * a heads-up when someone connects it all the same, with Disconnect, and the look that tells the server once it was
 * charged ([look]).
 */
object SaverNotices {
    private const val SAVING = 9_200_001
    private const val TAG_CONNECTED = "saver-connected"

    fun watch(app: TalkApp) {
        app.scope.launch {
            messagingState(app).map { it.saver.own }.distinctUntilChanged().collect { own ->
                if (own) {
                    // Begun before the app was started again: told already.
                    val told = app.getSharedPreferences("saver", Context.MODE_PRIVATE)
                    if (!told.getBoolean("told", false)) {
                        told.edit().putBoolean("told", true).apply()
                        saving(app)
                    }
                    lookAgain(app, plugged = false)
                } else {
                    app.getSharedPreferences("saver", Context.MODE_PRIVATE).edit().remove("told").apply()
                    manager(app).cancel(SAVING)
                    app.getSystemService(AlarmManager::class.java).cancel(action(app, SaverActionReceiver.LOOK, ""))
                }
            }
        }
        app.scope.launch {
            var shown = emptyMap<String, String>()
            messagingState(app).map { it.saver.connectedBy }.distinctUntilChanged().collect { now ->
                (shown.keys - now.keys).forEach { manager(app).cancel(TAG_CONNECTED, it.hashCode()) }
                now.filterKeys { it !in shown }.forEach { (chat, who) -> connected(app, chat, who) }
                shown = now
            }
        }
    }

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    private fun saving(context: Context) {
        val percent = messagingState(context).value.saver.percent
        val open = PendingIntent.getActivity(context, SAVING, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val body = context.getString(R.string.saver_own_body, percent)
        post(context, null, SAVING, NotificationCompat.Builder(context, Notifications.QUIET_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.saver_own_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setSilent(true)
            .addAction(0, context.getString(R.string.saver_own_skip), action(context, SaverActionReceiver.SKIP, "")))
    }

    /** "Sharon connected your phone", on the messages' channel: a heads-up with its sound. */
    private fun connected(context: Context, chat: String, who: String) {
        val state = messagingState(context).value
        val name = state.contacts.firstOrNull { it.user == who }?.name ?: who
        val body = if (Group.idOf(chat) == null) Gendered.string(context, R.string.saver_connected_you_body, who)
        else context.getString(R.string.saver_connected_you_group, state.groups.firstOrNull { it.chat == chat }?.name.orEmpty())
        val open = PendingIntent.getActivity(
            context, chat.hashCode() + 2,
            Intent(context, MainActivity::class.java).setAction(TalkNotifications.ACTION_TALK).putExtra(Notifications.EXTRA_USER, chat)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        post(context, TAG_CONNECTED, chat.hashCode(), NotificationCompat.Builder(context, Notifications.SOFT_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(Gendered.string(context, R.string.saver_connected_you, who, name))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, context.getString(R.string.saver_disconnect), action(context, SaverActionReceiver.DISCONNECT, chat)))
    }

    private fun post(context: Context, tag: String?, id: Int, notification: NotificationCompat.Builder) {
        runCatching { manager(context).notify(tag, id, notification.build()) }.onFailure { Log.w("Saver", "notification", it) }
    }

    private fun action(context: Context, action: String, chat: String) = PendingIntent.getBroadcast(
        context, (action + chat).hashCode(),
        Intent(context, SaverActionReceiver::class.java).setAction(action).putExtra(Notifications.EXTRA_USER, chat),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun dismiss(context: Context, chat: String?) =
        if (chat == null) manager(context).cancel(SAVING) else manager(context).cancel(TAG_CONNECTED, chat.hashCode())

    /**
     * Its saving ends on a charger above 15%, with the app closed too, and the contacts may connect it again (2026-12-22,
     * hen: "the user should update the server also when charging"). An alarm looks every [AWAY], and every [PLUGGED] on a
     * charger. Not WorkManager: its charging constraint waits 15 minutes on the charger and until Android's low battery
     * warning ends (20% on the S25), and without it the job of an app not in use waits for others, up to half an hour.
     */
    private fun lookAgain(context: Context, plugged: Boolean) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val at = SystemClock.elapsedRealtime() + if (plugged) PLUGGED else AWAY
        // Away from a charger the phone isn't woken for it: plugging it in wakes it.
        val type = if (plugged) AlarmManager.ELAPSED_REALTIME_WAKEUP else AlarmManager.ELAPSED_REALTIME
        alarms.setAndAllowWhileIdle(type, at, action(context, SaverActionReceiver.LOOK, ""))
    }

    /** The alarm's look: told to the server when the saving ended, else again later. */
    suspend fun look(context: Context) {
        val ended = runCatching { savingEnded(context) }.onFailure { Log.w("Saver", "battery check", it) }.getOrDefault(false)
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        Log.i("Saver", "looked at the battery: ${if (ended) "no longer saving" else "still saving"}, plugged $plugged")
        if (!ended) lookAgain(context, plugged)
    }

    private const val AWAY = 15 * 60_000L
    private const val PLUGGED = 5 * 60_000L
}

/** Disconnect and Don't save this time, from the notifications, and the alarm's look at the battery. */
class SaverActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as TalkApp
        val chat = intent.getStringExtra(Notifications.EXTRA_USER).orEmpty()
        when (intent.action) {
            LOOK -> {
                val pending = goAsync()
                app.scope.launch {
                    try {
                        SaverNotices.look(app)
                    } finally {
                        pending.finish()
                    }
                }
            }
            SKIP -> {
                skipSaving(app)
                SaverNotices.dismiss(app, null)
            }
            DISCONNECT -> {
                SaverNotices.dismiss(app, chat)
                val pending = goAsync()
                app.scope.launch {
                    try {
                        disconnectSaving(app, chat)
                        // Their phone is told on the connection still open: a moment for it.
                        kotlinx.coroutines.delay(1_500)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        /** The alarm's look at the battery ([SaverNotices.look]). */
        const val LOOK = "com.chencohen.ptt.SAVER_LOOK"
        const val SKIP = "com.chencohen.ptt.SAVER_SKIP"
        const val DISCONNECT = "com.chencohen.ptt.SAVER_DISCONNECT"
    }
}
