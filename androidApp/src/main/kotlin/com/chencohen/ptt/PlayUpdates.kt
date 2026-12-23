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
import com.chencohen.ptt.update.PlayProgress
import com.chencohen.ptt.update.PlayStep
import com.chencohen.ptt.update.PlayUpdate
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Updates of the Play build (2026-11-30, hen: Play's testing tracks now, the store later). Play's rules forbid it to
 * install its own updates, so it updates through Play's in-app updates (2026-12-04, hen: "make the one tap to install"
 * instead of waiting hours for Play's own auto-update; then "download in background": Play's flexible flow).
 *
 * The server says when a new version is out (its `app_update` push, its `appRelease`); Play's cache on the phone often
 * learns of the build only hours later. So what the server says is shown at once: the notification "Talk x is
 * available. Tap to update.", the home card and Settings › App updates. The tap opens Play's "Update?" dialog when
 * Play has the build (one tap; Play downloads in the background while Talk goes on), else Talk's page in the Play
 * Store, which makes Play look again and whose Update is the one tap ([PlayUpdate.asked]). Once downloaded it installs
 * by itself (2026-12-23, hen: no second tap), at once or as soon as it cuts nothing off ([installWhenFree],
 * [PlayUpdate.downloaded]); until then the card and Settings say "Talk x is ready to install", and Restart installs it
 * now. Opening Talk offers Play's dialog by itself
 * once per version when nothing is going on. Every other build leaves this alone (AppUpdates updates the GitHub build,
 * a debug build never updates).
 */
object PlayUpdates {
    private const val TAG = "PlayUpdates"
    private const val PREFS = "app_updates"
    private const val KEY_OFFERED = "play_offered_code"
    private const val NOTIFICATION_ID = 51
    private const val REQUEST = 4711
    private const val LOOK_AGAIN_MS = 2_000L

    private val _state = MutableStateFlow(PlayProgress.NONE)

    /** The server's newer release and Play's download: the home card and Settings show it. */
    val state: StateFlow<PlayProgress> = _state.asStateFlow()
    val currentState: PlayProgress get() = _state.value

    @Volatile private var manager: AppUpdateManager? = null

    /** Home or App updates is the page in front, with nothing unsent on it: a restart there loses nothing (HomeApp). */
    @Volatile var restPage = false

    /** The wait for a moment to install the downloaded build ([installWhenFree]). */
    private var waiting: Job? = null

    /** The Play build: not debuggable, and R.bool.self_update false. */
    fun applies(context: Context) =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0 && !AppUpdates.selfUpdating(context)

    /** Play's update manager, with the download's listener (one for the process). */
    private fun manager(app: TalkApp): AppUpdateManager = synchronized(this) {
        manager ?: AppUpdateManagerFactory.create(app).also {
            it.registerListener(InstallStateUpdatedListener { state ->
                when (state.installStatus()) {
                    InstallStatus.PENDING, InstallStatus.DOWNLOADING -> {
                        val total = state.totalBytesToDownload()
                        val percent = if (total > 0) (state.bytesDownloaded() * 100 / total).toInt() else 0
                        _state.update { s -> s.copy(percent = percent, downloaded = false) }
                    }
                    InstallStatus.DOWNLOADED -> {
                        _state.update { s -> s.copy(percent = null, downloaded = true) }
                        Log.i(TAG, "Play downloaded the update")
                        installWhenFree(app, onScreenToo = true)
                    }
                    InstallStatus.FAILED, InstallStatus.CANCELED -> {
                        Log.w(TAG, "Play's download ended: ${state.installStatus()} (${state.installErrorCode()})")
                        _state.update { s -> s.copy(percent = null) }
                    }
                    else -> Unit
                }
            })
            manager = it
        }
    }

    /**
     * Installs the downloaded build as soon as [PlayUpdate.downloaded] lets it, looking again every two seconds: the
     * user already said yes in Play's dialog, so nothing asks again. [onScreenToo] false: only once Talk is left (a
     * build found waiting as Talk opens: whoever opens Talk wants to use it).
     */
    private fun installWhenFree(app: TalkApp, onScreenToo: Boolean): Unit = synchronized(this) {
        if (waiting?.isActive == true) return
        waiting = app.scope.launch {
            while (_state.value.downloaded) {
                val rest = onScreenToo && restPage && MainActivity.onScreen
                if (PlayUpdate.downloaded(AppUpdates.onScreen(), rest, talkQuiet(app)) == PlayStep.INSTALL) {
                    Log.i(TAG, "installing Play's update by itself")
                    install(app)
                    return@launch
                }
                delay(LOOK_AGAIN_MS)
            }
        }
    }

    /** Asks the server for its release, and keeps it if it is newer. */
    fun refresh(app: TalkApp, then: (AppRelease?) -> Unit = {}) {
        if (!applies(app)) return
        app.scope.launch {
            val release = try {
                appRelease(app)
            } catch (e: Exception) {
                Log.w(TAG, "asking the server for its release", e)
                then(_state.value.release)
                return@launch
            }
            val newer = PlayUpdate.newer(release, AppUpdates.currentVersion(app))
            _state.update { it.copy(release = newer) }
            then(newer)
        }
    }

    /** An `app_update` push: the server has a newer release, so the notification, whatever Play's cache says yet. */
    fun onPush(app: TalkApp) {
        if (!applies(app)) return
        refresh(app) { newer ->
            when {
                newer == null -> Log.i(TAG, "app_update push: nothing newer than this build")
                _state.value.percent != null || _state.value.downloaded -> Log.i(TAG, "app_update push: Play has it in hand")
                else -> notify(app, newer.version, ready = false)
            }
        }
    }

    /** Update (or Restart) asked for from a screen (the home card, Settings). */
    fun update(context: Context) {
        val activity = context.activity() ?: return
        onStart(activity, asked = true)
    }

    /**
     * Talk on screen ([asked]: the notification's tap, Update or Restart): [PlayUpdate.asked]. By itself: a downloaded
     * build shows Restart and installs once Talk is left, a new build is offered once per version when nothing is going on, [PlayUpdate.opened].
     */
    fun onStart(activity: Activity, asked: Boolean) {
        val app = activity.application as TalkApp
        if (!applies(app)) return
        if (asked) NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID) else refresh(app)
        val manager = manager(app)
        manager.appUpdateInfo.addOnSuccessListener { info ->
            if (activity.isFinishing) return@addOnSuccessListener
            val answer = answerOf(info)
            _state.update { it.copy(downloaded = answer == PlayAnswer.DOWNLOADED, percent = if (answer == PlayAnswer.DOWNLOADING) it.percent ?: 0 else null) }
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val step = if (asked) {
                PlayUpdate.asked(answer)
            } else {
                PlayUpdate.opened(answer, info.availableVersionCode(), prefs.getInt(KEY_OFFERED, 0), talkQuiet(app))
            }
            Log.i(TAG, "Play answered $answer (version ${info.availableVersionCode()}): ${step.name.lowercase()}")
            when (step) {
                PlayStep.NOTHING -> Unit
                PlayStep.SHOW_READY -> installWhenFree(app, onScreenToo = false)
                PlayStep.STORE_PAGE -> openStore(activity)
                PlayStep.INSTALL -> install(app)
                PlayStep.PLAY_SCREEN -> {
                    prefs.edit().putInt(KEY_OFFERED, info.availableVersionCode()).apply()
                    try {
                        manager.startUpdateFlowForResult(info, activity, AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build(), REQUEST)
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

    private fun answerOf(info: AppUpdateInfo): PlayAnswer = when {
        info.installStatus() == InstallStatus.DOWNLOADED -> PlayAnswer.DOWNLOADED
        info.installStatus() == InstallStatus.DOWNLOADING || info.installStatus() == InstallStatus.PENDING -> PlayAnswer.DOWNLOADING
        info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE && info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> PlayAnswer.AVAILABLE
        else -> PlayAnswer.NONE
    }

    /**
     * Installs the downloaded build: Play restarts Talk on it (off screen, it installs with nothing to see). When Play
     * can't, the card's Restart tries again, and off screen a notification says so.
     */
    private fun install(app: TalkApp) {
        NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
        manager(app).completeUpdate().addOnFailureListener {
            Log.w(TAG, "installing Play's update", it)
            if (!AppUpdates.onScreen()) notify(app, _state.value.release?.version, ready = true)
        }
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

    /** "Talk x is available. Tap to update.", or when installing by itself failed "Talk x is ready to install. Tap to restart Talk." */
    private fun notify(app: TalkApp, version: String?, ready: Boolean) {
        if (app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(
            app, NOTIFICATION_ID, Intent(app, MainActivity::class.java).setAction(AppUpdates.ACTION_UPDATE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = when {
            ready && version != null -> app.getString(R.string.update_play_ready, version)
            ready -> app.getString(R.string.update_play_ready_any)
            version != null -> app.getString(R.string.update_available, version)
            else -> app.getString(R.string.update_available_play)
        }
        val notification = NotificationCompat.Builder(app, AppUpdates.CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(app.getString(if (ready) R.string.update_play_restart_tap else R.string.update_notification_body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(app).notify(NOTIFICATION_ID, notification)
    }
}
