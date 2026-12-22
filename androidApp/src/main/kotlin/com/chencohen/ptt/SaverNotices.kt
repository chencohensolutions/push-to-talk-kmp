package com.chencohen.ptt

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.chencohen.ptt.messaging.Group
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * This phone saves its battery (2026-12-22, hen; sharedLogic's BatterySaver.kt): one silent notification as it begins,
 * a heads-up when someone connects it all the same, with Disconnect, and the run that tells the server once it was
 * charged ([SaverCheck]).
 */
object SaverNotices {
    private const val SAVING = 9_200_001
    private const val TAG_CONNECTED = "saver-connected"
    private const val WORK = "saver-check"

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
                    schedule(app)
                } else {
                    app.getSharedPreferences("saver", Context.MODE_PRIVATE).edit().remove("told").apply()
                    manager(app).cancel(SAVING)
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
     * Once on a charger, with the app closed too: its saving ends above 15%, and the contacts may connect it again
     * (2026-12-22, hen: "the user should update the server also when charging").
     */
    private fun schedule(context: Context) {
        val request = OneTimeWorkRequestBuilder<SaverCheck>()
            .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 5, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request)
    }
}

/** On the charger: again every few minutes until the battery is above 15% and the server was told. */
class SaverCheck(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        if (savingEnded(applicationContext)) Result.success() else Result.retry()
    } catch (e: Exception) {
        Log.w("Saver", "charger check", e)
        Result.retry()
    }
}

/** Disconnect and Don't save this time, from the notifications. */
class SaverActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as TalkApp
        val chat = intent.getStringExtra(Notifications.EXTRA_USER).orEmpty()
        when (intent.action) {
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
        const val SKIP = "com.chencohen.ptt.SAVER_SKIP"
        const val DISCONNECT = "com.chencohen.ptt.SAVER_DISCONNECT"
    }
}
