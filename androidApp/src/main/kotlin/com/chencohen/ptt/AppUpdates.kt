package com.chencohen.ptt

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.chencohen.ptt.update.AppRelease
import com.chencohen.ptt.update.AppUpdate
import com.chencohen.ptt.update.UpdateMachine
import com.chencohen.ptt.update.UpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * App updates (docs/design.md, "App updates"). The server watches the GitHub releases and pushes `app_update` when a
 * new one is out; the phone reads the server's `appRelease` then (a notification, "Talk 1.3.0 is available. Tap to
 * update."), each time the app comes to the screen (the card), and on Check now. It never asks GitHub for releases
 * itself and never looks on a timer. Update downloads the APK, checks its SHA-256, that it is this app, newer, and
 * signed with the same key, then installs it with PackageInstaller. Android asks the user once per phone, to turn on
 * Install unknown apps for Talk; after that an update goes through without a tap (Android 12+: the session's
 * USER_ACTION_NOT_REQUIRED, which needs UPDATE_PACKAGES_WITHOUT_USER_ACTION in the manifest and Talk updating itself).
 *
 * A test (debug) build updates itself too (2026-12-12, hen), from CI's rolling `debug-latest` prerelease, the newest
 * build of main, signed with the same debug key ([testBuildRelease], [AppUpdate.testBuildOffer]). It looks there on the
 * server's `app_update` push (the server sends one when debug-latest changes too), each hour and when it comes to the
 * screen. Releases never install over it (another key). A build of a branch, put on the phone to try something main
 * doesn't have yet, waits for the user's tap instead ([branchBuild]; 2026-12-23, hen).
 */
object AppUpdates {
    private const val TAG = "AppUpdates"
    private const val PREFS = "app_updates"
    private const val KEY_LAST_CHECK = "last_check"
    private const val KEY_NOTIFIED = "notified_version"
    private const val KEY_AUTO = "install_automatically"
    /** The version an install session was committed for: "Talk updated to …" once Android has replaced the app. */
    private const val KEY_INSTALLING = "installing_version"
    private const val PROGRESS_ID = 53
    private const val UPDATED_ID = 54
    private const val WORK = "app_update"
    private const val TEST_WORK = "test_build_update"
    /** Where a test build looks for main's newest build (build.yml's debug-latest job). */
    private const val TEST_RELEASE = "https://api.github.com/repos/chencohensolutions/push-to-talk-kmp/releases/tags/debug-latest"
    private const val ACTION_INSTALLED = "com.chencohen.ptt.UPDATE_INSTALLED"
    const val ACTION_UPDATE = "com.chencohen.ptt.UPDATE"
    /** Always Talk's sound (2026-12-02, hen); a new id since a channel's sound can't change. PlayUpdates posts on it too. */
    internal const val CHANNEL = "app_updates_chime"
    private val OLD_CHANNELS = listOf("app_updates_tone", "app_updates")
    private const val NOTIFICATION_ID = 51

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Latest(0))
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _automatic = MutableStateFlow(true)
    /** Settings › App updates › Install updates automatically (on unless turned off). */
    val automatic: StateFlow<Boolean> = _automatic.asStateFlow()

    /** The install session now in flight was started by UpdateWorker, with nobody looking: never pop Android's screen. */
    @Volatile
    private var unattended = false

    fun loadAutomatic(context: Context) {
        _automatic.value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO, true)
    }

    fun setAutomatic(app: TalkApp, on: Boolean) {
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO, on).apply()
        _automatic.value = on
        if (on) {
            (_state.value as? UpdateState.Available)?.let { schedule(app) }
            scheduleTestBuildChecks(app)
        } else {
            androidx.work.WorkManager.getInstance(app).cancelUniqueWork(WORK)
            androidx.work.WorkManager.getInstance(app).cancelUniqueWork(TEST_WORK)
        }
    }

    /**
     * Updates with nobody's help (2026-11-22, hen): UpdateWorker downloads and installs in the background once the
     * network is there and nothing is going on (AppUpdate.quiet, the app not on screen), and tries again later
     * otherwise.
     */
    fun schedule(app: TalkApp) {
        if (leavesUpdatesAlone(app) || !_automatic.value || branchBuild(app)) return
        val request = androidx.work.OneTimeWorkRequestBuilder<UpdateWorker>()
            .setConstraints(workConstraints())
            .setBackoffCriteria(androidx.work.BackoffPolicy.LINEAR, 2, java.util.concurrent.TimeUnit.MINUTES)
            .build()
        androidx.work.WorkManager.getInstance(app).enqueueUniqueWork(WORK, androidx.work.ExistingWorkPolicy.KEEP, request)
        Log.i(TAG, "automatic update scheduled")
    }

    private fun workConstraints() = androidx.work.Constraints.Builder()
        .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    /**
     * A test build's hourly look at debug-latest (no push tells it of a new main build): UpdateWorker, which downloads
     * and installs as for a release when there is a newer build, or on a branch's build says so once.
     */
    private fun scheduleTestBuildChecks(app: TalkApp) {
        if (!testBuild(app) || leavesUpdatesAlone(app) || !_automatic.value) return
        val request = androidx.work.PeriodicWorkRequestBuilder<UpdateWorker>(1, java.util.concurrent.TimeUnit.HOURS)
            .setConstraints(workConstraints())
            .build()
        androidx.work.WorkManager.getInstance(app).enqueueUniquePeriodicWork(TEST_WORK, androidx.work.ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** What is offered: the server's release, or for a test build main's newest build on debug-latest. */
    private suspend fun findOffer(app: TalkApp): AppRelease? =
        if (testBuild(app)) withContext(Dispatchers.IO) { testBuildRelease(app) } else AppUpdate.offer(appRelease(app), currentVersion(app))

    /**
     * debug-latest as GitHub's API gives it (unauthenticated: 60 requests an hour per address, one an hour here), if it
     * is a newer test build than this one: its notes carry its version code, its asset its SHA-256.
     */
    private fun testBuildRelease(app: TalkApp): AppRelease? {
        val connection = (URL(TEST_RELEASE).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Talk-Android")
        }
        val body = try {
            when (val code = connection.responseCode) {
                404 -> return null
                !in 200..299 -> error("HTTP $code")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        val json = org.json.JSONObject(body)
        val notes = json.optString("body")
        val assets = json.optJSONArray("assets") ?: return null
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
        val name = Regex("""\(version ([^)]+)\)""").find(notes)?.groupValues?.get(1).orEmpty()
        return AppUpdate.testBuildOffer(
            name, AppUpdate.testBuildCode(notes), apk.optString("browser_download_url"), apk.optLong("size"),
            apk.optString("digest").takeIf { it.isNotEmpty() }, notes, packageInfo(app).longVersionCode,
        )
    }

    /** UpdateWorker's run: false to try again later. */
    internal suspend fun installUnattended(app: TalkApp): Boolean {
        if (leavesUpdatesAlone(app) || !_automatic.value) return true
        val offer = findOffer(app)
        // The next step is shared (UpdateMachine.unattended); here only the phone's readings.
        when (UpdateMachine.unattended(branchBuild(app), _automatic.value, offer, app.packageManager.canRequestPackageInstalls(), busy()) { onScreen() || !talkQuiet(app) }) {
            com.chencohen.ptt.update.UnattendedStep.NOTHING -> return true
            // Install unknown apps is off, which only the user can turn on, or this is a branch's build. Tell them once.
            com.chencohen.ptt.update.UnattendedStep.NOTIFY_ONCE -> {
                notifyOnce(app, offer!!)
                return true
            }
            com.chencohen.ptt.update.UnattendedStep.LATER -> {
                if (!busy()) Log.i(TAG, "automatic update waits: the app is in use")
                return false
            }
            com.chencohen.ptt.update.UnattendedStep.DOWNLOAD -> {}
        }
        offer!!
        _state.value = UpdateState.Downloading(offer, 0)
        val file = try {
            withContext(Dispatchers.IO) { download(app, offer) }
        } catch (e: Exception) {
            _state.value = UpdateState.Available(offer)
            throw e
        }
        if (onScreen() || !talkQuiet(app)) {
            _state.value = UpdateState.Available(offer)
            return false
        }
        _state.value = UpdateState.Installing(offer)
        unattended = true
        withContext(Dispatchers.IO) { install(app, file, offer) }
        Log.i(TAG, "automatic update to ${offer.version} committed")
        return true
    }

    internal fun onScreen(): Boolean {
        val info = android.app.ActivityManager.RunningAppProcessInfo()
        android.app.ActivityManager.getMyMemoryState(info)
        return info.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    private fun notifyOnce(app: TalkApp, offer: AppRelease) {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (AppUpdate.notify(offer, prefs.getString(KEY_NOTIFIED, null))) {
            notify(app, offer)
            prefs.edit().putString(KEY_NOTIFIED, offer.version).apply()
        }
    }

    fun currentVersion(context: Context): String = packageInfo(context).versionName.orEmpty()

    /**
     * Whether this build leaves updates alone: the Play build (R.bool.self_update false: Play updates it, and Play's
     * rules forbid installing its own updates).
     */
    private fun leavesUpdatesAlone(context: Context) = !selfUpdating(context)

    /** A debug build: it updates from debug-latest, never from a release (another key). */
    private fun testBuild(context: Context) = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** A test build of a branch (AppUpdate.branchBuild): main's next build is offered, and installs on a tap only. */
    private fun branchBuild(context: Context) = testBuild(context) && AppUpdate.branchBuild(packageInfo(context).longVersionCode)

    /** False in the Play build, which never updates itself (src/play/AndroidManifest.xml has no install permissions). */
    fun selfUpdating(context: Context): Boolean = context.resources.getBoolean(R.bool.self_update)

    /** When the app comes to the screen: what the server has (no request to GitHub, no timer). */
    fun checkIfDue(app: TalkApp) {
        if (leavesUpdatesAlone(app)) {
            _state.value = UpdateState.DebugBuild
            return
        }
        loadAutomatic(app)
        scheduleTestBuildChecks(app)
        val last = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_CHECK, 0)
        _state.value = UpdateMachine.cameToFront(_state.value, last)
        check(app) { offer -> if (offer != null) schedule(app) }
    }

    /** Check now (Settings), and when the app comes to the screen: the server's appRelease. */
    fun check(app: TalkApp, then: (AppRelease?) -> Unit = {}) {
        if (leavesUpdatesAlone(app)) {
            _state.value = UpdateState.DebugBuild
            return
        }
        if (busy()) return
        val before = _state.value
        _state.value = UpdateState.Checking
        app.scope.launch {
            val offer = try {
                val found = findOffer(app)
                val now = System.currentTimeMillis()
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_LAST_CHECK, now).apply()
                found.also {
                    _state.value = UpdateMachine.checked(it, now)
                    if (it != null) Log.i(TAG, "update available: ${it.version}")
                }
            } catch (e: Exception) {
                Log.w(TAG, "asking the server for the app release", e)
                _state.value = UpdateMachine.checkFailed(before, app.getString(R.string.update_failed_check))
                null
            }
            then(offer)
        }
    }

    /**
     * An `app_update` push: read the server's release; with Install updates automatically, UpdateWorker installs it,
     * else (or when Android needs the user, or on a branch's build) a notification once per version.
     */
    fun onPush(app: TalkApp) {
        if (leavesUpdatesAlone(app)) {
            Log.i(TAG, "app_update push: the Play build doesn't update itself")
            return
        }
        loadAutomatic(app)
        check(app) { offer ->
            if (offer == null) return@check
            if (UpdateMachine.onPush(_automatic.value && !branchBuild(app)) == com.chencohen.ptt.update.UnattendedStep.DOWNLOAD) schedule(app) else notifyOnce(app, offer)
        }
    }

    /** The notification's tap (MainActivity): update to what is offered, or look again first. */
    fun updateFromNotification(app: TalkApp) {
        if (leavesUpdatesAlone(app)) return
        NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
        val offered = (_state.value as? UpdateState.Available)?.release
        if (offered != null) update(app, offered) else check(app) { offer -> if (offer != null) update(app, offer) }
    }

    fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        // What the user set on the earlier channel carries over, then those go (2026-12-02, hen).
        val old = OLD_CHANNELS.firstNotNullOfOrNull { manager.getNotificationChannel(it) }
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.update_channel), old?.importance ?: NotificationManager.IMPORTANCE_DEFAULT)
            .apply { useTalkTone(context, old) }
        manager.createNotificationChannel(channel)
        OLD_CHANNELS.forEach { id -> if (manager.getNotificationChannel(id) != null) manager.deleteNotificationChannel(id) }
    }

    private fun notify(app: TalkApp, release: AppRelease) {
        val open = PendingIntent.getActivity(
            app, NOTIFICATION_ID, Intent(app, MainActivity::class.java).setAction(ACTION_UPDATE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(app.getString(R.string.update_available, release.version))
            .setContentText(app.getString(R.string.update_notification_body))
            .setContentIntent(open)
            .setAutoCancel(true)
            // A newer version while this one still shows only changes its words.
            .setOnlyAlertOnce(true)
            .build()
        if (app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            Log.i(TAG, "notifications are off: the update shows as a card")
            return
        }
        NotificationManagerCompat.from(app).notify(NOTIFICATION_ID, notification)
    }

    /** Update: download, verify and install [release]. */
    fun update(app: TalkApp, release: AppRelease) {
        // The Play build never updates itself: it offers nothing, and nothing starts it here.
        if (leavesUpdatesAlone(app)) {
            _state.value = UpdateState.DebugBuild
            return
        }
        if (busy()) return
        _state.value = UpdateMachine.update(release, app.packageManager.canRequestPackageInstalls())
        if (_state.value is UpdateState.NeedsPermission) {
            app.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        unattended = false
        app.scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { download(app, release) }
                _state.value = UpdateState.Installing(release)
                withContext(Dispatchers.IO) { install(app, file, release) }
            } catch (e: Exception) {
                Log.w(TAG, "updating to ${release.version}", e)
                _state.value = UpdateState.Failed(e.message ?: app.getString(R.string.update_failed_install), release)
            }
        }
    }

    private fun busy() = UpdateMachine.busy(_state.value)

    private fun download(app: TalkApp, release: AppRelease): File {
        val expected = release.sha256
        val dir = File(app.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, release.apkName)
        val digest = MessageDigest.getInstance("SHA-256")
        val connection = open(release.apkUrl)
        try {
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: release.size
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var shown = -1
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        done += n
                        val percent = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
                        if (percent != shown) {
                            shown = percent
                            _state.value = UpdateState.Downloading(release, percent)
                            notifyProgress(app, release, percent)
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
            NotificationManagerCompat.from(app).cancel(PROGRESS_ID)
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != expected) {
            file.delete()
            error(app.getString(R.string.update_failed_checksum))
        }
        // The same app, newer, and signed with the same key: Android would refuse it otherwise, after asking.
        val archive = app.packageManager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: error(app.getString(R.string.update_failed_install))
        val own = packageInfo(app, PackageManager.GET_SIGNING_CERTIFICATES)
        val sameKey = archive.signingInfo?.apkContentsSigners?.map { it.toByteArray().contentHashCode() }?.toSet() ==
            own.signingInfo?.apkContentsSigners?.map { it.toByteArray().contentHashCode() }?.toSet()
        if (archive.packageName != app.packageName || archive.longVersionCode <= own.longVersionCode || !sameKey) {
            file.delete()
            error(app.getString(R.string.update_failed_signature))
        }
        return file
    }

    /**
     * The download's progress in a quiet notification (2026-12-12, hen: "can i see the download progress?"), so a
     * background update shows too; it goes when the download ends.
     */
    private fun notifyProgress(app: TalkApp, release: AppRelease, percent: Int) {
        if (app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val notification = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(app.getString(R.string.update_downloading, release.version, percent))
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        NotificationManagerCompat.from(app).notify(PROGRESS_ID, notification)
    }

    /**
     * Android replaced the app (MY_PACKAGE_REPLACED, RightsOnBoot): after an update this app installed, "Talk updated
     * to …" (2026-12-12, hen: "i want to be notified after the update"). An update by hand (adb, a browser) shows nothing.
     */
    fun onReplaced(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val version = prefs.getString(KEY_INSTALLING, null) ?: return
        prefs.edit().remove(KEY_INSTALLING).apply()
        Log.i(TAG, "updated to $version")
        if (context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(
            context, UPDATED_ID, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.update_done, version))
            .setContentText(context.getString(R.string.update_done_body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(UPDATED_ID, notification)
    }

    private fun install(app: TalkApp, file: File, release: AppRelease) {
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_INSTALLING, release.version).apply()
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(file.length())
            // No confirmation (2026-11-28, hen: updates with no interaction): Android grants it to an app updating
            // itself that holds UPDATE_PACKAGES_WITHOUT_USER_ACTION and targets a recent SDK, even when a browser or
            // Files installed the version on the phone. Without the permission it was ignored and Android asked.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            if (Build.VERSION.SDK_INT >= 33) setPackageSource(PackageInstaller.PACKAGE_SOURCE_OTHER)
            // Talk keeps owning its updates, so no other installer takes them over (Android 14+).
            if (Build.VERSION.SDK_INT >= 34) setRequestUpdateOwnership(true)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("talk.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(app, UpdateInstallReceiver::class.java).setAction(ACTION_INSTALLED)
            val pending = PendingIntent.getBroadcast(app, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            session.commit(pending.intentSender)
        }
        Log.i(TAG, "install session $id committed")
    }

    /** PackageInstaller's answer: Android's confirm screen to show, or the result (on success the app restarts). */
    internal fun installed(context: Context, intent: Intent) {
        val status = when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> com.chencohen.ptt.update.InstallerStatus.NEEDS_USER
            PackageInstaller.STATUS_SUCCESS -> com.chencohen.ptt.update.InstallerStatus.SUCCESS
            PackageInstaller.STATUS_FAILURE_ABORTED -> com.chencohen.ptt.update.InstallerStatus.ABORTED
            else -> com.chencohen.ptt.update.InstallerStatus.FAILED
        }
        val confirm = if (status == com.chencohen.ptt.update.InstallerStatus.NEEDS_USER) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) ?: return
        } else {
            null
        }
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        if (status == com.chencohen.ptt.update.InstallerStatus.SUCCESS) Log.i(TAG, "updated")
        else if (status != com.chencohen.ptt.update.InstallerStatus.NEEDS_USER) Log.w(TAG, "install failed: ${intent.getIntExtra(PackageInstaller.EXTRA_STATUS, 0)} $message")
        // A session that failed or was cancelled installed nothing: no "updated" for it.
        if (status == com.chencohen.ptt.update.InstallerStatus.ABORTED || status == com.chencohen.ptt.update.InstallerStatus.FAILED) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_INSTALLING).apply()
        }
        // The next state is shared (UpdateMachine.installed).
        val release = (_state.value as? UpdateState.Installing)?.release
        val (next, by) = UpdateMachine.installed(_state.value, status, unattended, message ?: context.getString(R.string.update_failed_install))
        next?.let { _state.value = it }
        when (by) {
            // In the background Android's screen isn't popped: the notification opens it.
            com.chencohen.ptt.update.ConfirmBy.NOTIFICATION -> {
                Log.i(TAG, "Android wants the user to confirm the update: notification")
                notifyConfirm(context, release!!, confirm!!)
            }
            com.chencohen.ptt.update.ConfirmBy.SCREEN -> context.startActivity(confirm!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            com.chencohen.ptt.update.ConfirmBy.NONE -> {}
        }
    }

    /** "Talk x is available. Tap to update." opening Android's own confirm screen for the session waiting on it. */
    private fun notifyConfirm(context: Context, release: AppRelease, confirm: Intent) {
        if (context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(context, NOTIFICATION_ID + 1, confirm, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.update_available, release.version))
            .setContentText(context.getString(R.string.update_notification_body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    private fun packageInfo(context: Context, flags: Int = 0): PackageInfo =
        context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        instanceFollowRedirects = true
        setRequestProperty("Accept", "application/octet-stream")
        setRequestProperty("User-Agent", "Talk-Android")
        if (responseCode !in 200..299) {
            disconnect()
            error("HTTP $responseCode")
        }
    }
}

/** PackageInstaller's results for an update session (AppUpdates.install). */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = AppUpdates.installed(context, intent)
}

/** Installs an app update in the background when nothing is going on (AppUpdates.schedule). */
class UpdateWorker(context: Context, params: androidx.work.WorkerParameters) : androidx.work.CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as TalkApp
        AppUpdates.loadAutomatic(app)
        return try {
            if (AppUpdates.installUnattended(app)) Result.success() else Result.retry()
        } catch (e: Exception) {
            Log.w("AppUpdates", "automatic update", e)
            if (runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }
}
