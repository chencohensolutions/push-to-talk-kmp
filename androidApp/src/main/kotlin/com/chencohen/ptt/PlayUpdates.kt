package com.chencohen.ptt

import android.app.Activity
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.chencohen.ptt.update.AppRelease
import com.chencohen.ptt.update.PlayAnswer
import com.chencohen.ptt.update.PlayStep
import com.chencohen.ptt.update.PlayUpdate
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Updates of the Play build (2026-11-30, hen: Play's testing tracks now, the store later). Play's rules forbid it to
 * install its own updates, so it updates through Play's in-app updates, one tap (2026-12-04, hen: "make the one tap
 * to install" instead of waiting hours for Play's own auto-update).
 *
 * The server says when a new version is out (its `app_update` push, its `appRelease`); Play's cache on the phone often
 * learns of the build only hours later. So what the server says is shown at once: the notification "Talk x is
 * available. Tap to update.", the home card and Settings › App updates. The tap starts Play's own update screen
 * (immediate: one tap, Play downloads, installs and restarts Talk) when Play has the build, else opens Talk's page in
 * the Play Store, which makes Play look again and whose Update is the one tap ([PlayUpdate.asked]). Opening Talk offers
 * Play's screen by itself once per version when nothing is going on, and resumes an update Play was installing. Every
 * other build leaves this alone (AppUpdates updates the GitHub build, a debug build never updates).
 */
object PlayUpdates {
    private const val TAG = "PlayUpdates"
    private const val PREFS = "app_updates"
    private const val KEY_OFFERED = "play_offered_code"
    private const val NOTIFICATION_ID = 51
    private const val REQUEST = 4711

    private val _state = MutableStateFlow<AppRelease?>(null)

    /** The server's release when it is newer than this build: the home card and Settings show it. */
    val state: StateFlow<AppRelease?> = _state.asStateFlow()
    val currentState: AppRelease? get() = _state.value

    /** The Play build: not debuggable, and R.bool.self_update false. */
    fun applies(context: Context) =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0 && !AppUpdates.selfUpdating(context)

    /** Asks the server for its release, and keeps it if it is newer. */
    fun refresh(app: TalkApp, then: (AppRelease?) -> Unit = {}) {
        if (!applies(app)) return
        app.scope.launch {
            val release = try {
                appRelease(app)
            } catch (e: Exception) {
                Log.w(TAG, "asking the server for its release", e)
                then(_state.value)
                return@launch
            }
            _state.value = PlayUpdate.newer(release, AppUpdates.currentVersion(app))
            then(_state.value)
        }
    }

    /** An `app_update` push: the server has a newer release, so the notification, whatever Play's cache says yet. */
    fun onPush(app: TalkApp) {
        if (!applies(app)) return
        refresh(app) { newer ->
            if (newer != null) notify(app, newer.version) else Log.i(TAG, "app_update push: nothing newer than this build")
        }
    }

    /** Update asked for from a screen (the home card, Settings): Play's screen, or the Store page. */
    fun update(context: Context) {
        val activity = context.activity() ?: return
        onStart(activity, asked = true)
    }

    /**
     * Talk on screen ([asked]: the notification's tap or an Update): Play's screen or the Store page, [PlayUpdate.asked].
     * By itself: an update Play was installing goes on, a new build is offered once per version when nothing is going
     * on, [PlayUpdate.opened].
     */
    fun onStart(activity: Activity, asked: Boolean) {
        val app = activity.application as TalkApp
        if (!applies(app)) return
        if (asked) NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID) else refresh(app)
        val manager = AppUpdateManagerFactory.create(app)
        manager.appUpdateInfo.addOnSuccessListener { info ->
            if (activity.isFinishing) return@addOnSuccessListener
            val answer = answerOf(info)
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val step = if (asked) {
                PlayUpdate.asked(answer)
            } else {
                PlayUpdate.opened(answer, info.availableVersionCode(), prefs.getInt(KEY_OFFERED, 0), talkQuiet(app))
            }
            Log.i(TAG, "Play answered $answer (version ${info.availableVersionCode()}): ${step.name.lowercase()}")
            when (step) {
                PlayStep.NOTHING -> Unit
                PlayStep.STORE_PAGE -> openStore(activity)
                PlayStep.PLAY_SCREEN -> {
                    prefs.edit().putInt(KEY_OFFERED, info.availableVersionCode()).apply()
                    try {
                        manager.startUpdateFlowForResult(info, activity, AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build(), REQUEST)
                    } catch (e: Exception) {
                        Log.w(TAG, "starting Play's update", e)
                        if (asked) openStore(activity)
                    }
                }
            }
        }.addOnFailureListener {
            Log.w(TAG, "asking Play for updates", it)
            if (asked && !activity.isFinishing) openStore(activity)
        }
    }

    private fun answerOf(info: AppUpdateInfo): PlayAnswer = when (info.updateAvailability()) {
        UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS -> PlayAnswer.IN_PROGRESS
        UpdateAvailability.UPDATE_AVAILABLE ->
            if (info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)) PlayAnswer.AVAILABLE else PlayAnswer.NONE
        else -> PlayAnswer.NONE
    }

    /** Talk's page in the Play Store app (the browser's when there is none): its Update is the one tap. */
    private fun openStore(activity: Activity) {
        val page = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${activity.packageName}")).setPackage("com.android.vending")
        try {
            activity.startActivity(page)
        } catch (e: ActivityNotFoundException) {
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${activity.packageName}")))
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "no Play Store and no browser", e)
            }
        }
    }

    private fun Context.activity(): Activity? {
        var context: Context? = this
        while (context is ContextWrapper) {
            if (context is Activity) return context
            context = context.baseContext
        }
        return null
    }

    private fun notify(app: TalkApp, version: String) {
        if (app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(
            app, NOTIFICATION_ID, Intent(app, MainActivity::class.java).setAction(AppUpdates.ACTION_UPDATE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(app, AppUpdates.CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(app.getString(R.string.update_available, version))
            .setContentText(app.getString(R.string.update_notification_body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(app).notify(NOTIFICATION_ID, notification)
    }
}
