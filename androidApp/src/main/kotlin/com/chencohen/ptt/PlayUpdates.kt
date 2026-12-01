package com.chencohen.ptt

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.launch

/**
 * Updates of the Play build (2026-11-30, hen: Play's testing tracks now, the store later). Play's rules forbid it to
 * install its own updates, so the server's `app_update` push hands off to Play's in-app updates: when Play has a
 * newer build for this phone, a notification "Talk x is available. Tap to update." opens Talk, which starts Play's
 * own update screen (one tap; Play downloads, installs and restarts Talk). Opening Talk offers the same screen once
 * per version when nothing is going on, and again on the notification's tap. Every other build leaves this alone
 * (AppUpdates updates the GitHub build, a debug build never updates).
 */
object PlayUpdates {
    private const val TAG = "PlayUpdates"
    private const val PREFS = "app_updates"
    private const val KEY_OFFERED = "play_offered_code"
    private const val CHANNEL = "app_updates"
    private const val NOTIFICATION_ID = 51
    private const val REQUEST = 4711

    /** The Play build: not debuggable, and R.bool.self_update false. */
    fun applies(context: Context) =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0 && !AppUpdates.selfUpdating(context)

    /** An `app_update` push: when Play has a newer build for this phone, the notification. */
    fun onPush(app: TalkApp) {
        if (!applies(app)) return
        AppUpdateManagerFactory.create(app).appUpdateInfo.addOnSuccessListener { info ->
            if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE) {
                Log.i(TAG, "app_update push: Play has nothing newer for this phone yet")
                return@addOnSuccessListener
            }
            app.scope.launch {
                // The version's name, as the server read it from the release (Play gives only its code).
                val name = try { appRelease(app)?.version } catch (e: Exception) { null }
                notify(app, name)
            }
        }.addOnFailureListener { Log.w(TAG, "asking Play for updates", it) }
    }

    /**
     * Talk on screen: an update Play was installing goes on; a new one is offered once per version, when nothing is
     * going on ([fromNotification]: always, it was asked for).
     */
    fun onStart(activity: Activity, fromNotification: Boolean) {
        val app = activity.application as TalkApp
        if (!applies(app)) return
        if (fromNotification) NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
        val manager = AppUpdateManagerFactory.create(app)
        manager.appUpdateInfo.addOnSuccessListener { info ->
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val start = when (info.updateAvailability()) {
                UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS -> true
                UpdateAvailability.UPDATE_AVAILABLE ->
                    fromNotification || (prefs.getInt(KEY_OFFERED, 0) != info.availableVersionCode() && talkQuiet(app))
                else -> false
            }
            if (!start || !info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) || activity.isFinishing) return@addOnSuccessListener
            prefs.edit().putInt(KEY_OFFERED, info.availableVersionCode()).apply()
            try {
                manager.startUpdateFlowForResult(info, activity, AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build(), REQUEST)
            } catch (e: Exception) {
                Log.w(TAG, "starting Play's update", e)
            }
        }.addOnFailureListener { Log.w(TAG, "asking Play for updates", it) }
    }

    private fun notify(app: TalkApp, version: String?) {
        if (app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(
            app, NOTIFICATION_ID, Intent(app, MainActivity::class.java).setAction(AppUpdates.ACTION_UPDATE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = if (version != null) app.getString(R.string.update_available, version) else app.getString(R.string.update_available_play)
        val notification = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(app.getString(R.string.update_notification_body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(app).notify(NOTIFICATION_ID, notification)
    }
}
