package com.chencohen.ptt.ui.onboarding

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.chencohen.ptt.R
import com.chencohen.ptt.TalkApp
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.PrimaryButton
import kotlinx.coroutines.launch

/**
 * Get ready to talk (docs/screens/enrollment.md, "Get ready to talk"; 2026-12-06, hen): right after this phone joins,
 * one checklist for what Android must allow before family can be heard, each with why, in place of asks that came in a
 * pile (notifications, over other apps) or never (the microphone until the first Push), with Your avatar first (an
 * illustrated avatar from one photo, hen 2026-12-06: "a selfie is too demanding"). Get messages right away (the
 * battery's Unrestricted) is a step too since 2026-12-10 (hen, after a Samsung that put Talk to sleep woke for pushes
 * minutes late); waking the screen is still asked later. It ends with saying hi to whoever invited this phone, in
 * their chat, where Push is.
 */
object GetReady {
    private fun prefs(context: Context) = context.getSharedPreferences("onboarding", Context.MODE_PRIVATE)

    /** This phone just joined: Get ready shows over home, ending on [inviter]'s chat (null: enrolled by a code). */
    fun begin(context: Context, inviter: String?, inviterName: String?) {
        prefs(context).edit().putBoolean(PENDING, true).putString(INVITER, inviter).putString(INVITER_NAME, inviterName ?: inviter).apply()
        // Its own steps cover these: the once-only asks on home stay quiet.
        context.getSharedPreferences("asked", Context.MODE_PRIVATE).edit().putBoolean("overlay", true).apply()
    }

    fun pending(context: Context): Boolean = prefs(context).getBoolean(PENDING, false)

    fun inviter(context: Context): String? = prefs(context).getString(INVITER, null)

    /** How the inviter shows ("Hen Cohen"), as the invite said. */
    fun inviterName(context: Context): String? = prefs(context).getString(INVITER_NAME, null)

    fun done(context: Context) {
        prefs(context).edit().putBoolean(PENDING, false).remove(INVITER).remove(INVITER_NAME).apply()
        // Your avatar was offered here: home's once-only Your picture page stays away.
        com.chencohen.ptt.ui.face.PictureAsked.mark(context)
    }

    private const val PENDING = "get_ready"
    private const val INVITER = "get_ready_inviter"
    private const val INVITER_NAME = "get_ready_inviter_name"

    internal fun notificationsOn(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    internal fun micOn(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    internal fun overlayOn(context: Context): Boolean = Settings.canDrawOverlays(context)

    internal fun photoOn(context: Context): Boolean = com.chencohen.ptt.ui.face.PictureAsked.chosen(context)

    /** Android lets Talk run in the background unrestricted (battery optimization off; Samsung's "Unrestricted"). */
    internal fun batteryOn(context: Context): Boolean =
        context.getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    /**
     * Asks Android to let Talk run unrestricted (its own "Allow" dialog); once it does, opens Talk's App info, where
     * Battery is, so the choice can be seen or undone. Falls back to the list of apps' battery settings.
     */
    internal fun openBattery(context: Context) {
        val app = Uri.parse("package:${context.packageName}")
        val intent = if (batteryOn(context)) Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)
        else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app)
        runCatching { context.startActivity(intent) }
            .recoverCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    }
}

/**
 * The checklist. [inviterName] is how the inviter shows ("Hen"); [sayHi] opens their chat, [finish] goes home. Each row
 * asks Android at once (notifications, microphone) or, for over other apps, says first what to do on Android's page.
 */
@Composable
fun GetReadyScreen(inviterName: String?, sayHi: () -> Unit, finish: () -> Unit) {
    val context = LocalContext.current
    // What Android allows, read again whenever the screen comes back (from Android's settings or a permission ask).
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumed++
        onPauseOrDispose {}
    }
    val notifications = remember(resumed) { GetReady.notificationsOn(context) }
    val mic = remember(resumed) { GetReady.micOn(context) }
    val overlay = remember(resumed) { GetReady.overlayOn(context) }
    val battery = remember(resumed) { GetReady.batteryOn(context) }
    // Your avatar (2026-12-06, hen: an illustrated avatar, "a selfie is too demanding"): the Your picture page over this one.
    var takingPhoto by remember { mutableStateOf(false) }
    val photo = remember(resumed, takingPhoto) { GetReady.photoOn(context) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        resumed++
        // The server learns that notifications are on, with the push token.
        (context.applicationContext as TalkApp).scope.launch { com.chencohen.ptt.Push.register(context) }
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { resumed++ }
    var explainOverlay by remember { mutableStateOf(false) }
    val steps = listOf(photo, notifications, mic, overlay, battery)
    val done = steps.count { it }

    Column(Modifier.fillMaxSize().background(LibraryColors.Background).statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(40.dp))
            Text(stringResource(R.string.getready_title), color = LibraryColors.OnBackground, style = LibraryType.ScreenTitle)
            Text(
                stringResource(R.string.getready_body, done, steps.size),
                color = LibraryColors.Muted, style = LibraryType.Body, modifier = Modifier.padding(top = 8.dp),
            )
            Column(Modifier.padding(top = 24.dp).fillMaxWidth().background(LibraryColors.Raised, LibraryShapes.Card)) {
                Step(LibraryIcons.Person, R.string.ready_photo, R.string.ready_photo_body, photo, "ready_photo", action = R.string.ready_photo_take) {
                    takingPhoto = true
                }
                Step(LibraryIcons.Bell, R.string.ready_notifications, R.string.ready_notifications_body, notifications, "ready_notifications") {
                    if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                Step(LibraryIcons.Mic, R.string.ready_mic, R.string.ready_mic_body, mic, "ready_mic") {
                    askMic.launch(Manifest.permission.RECORD_AUDIO)
                }
                Step(LibraryIcons.Stack, R.string.ready_overlay, R.string.ready_overlay_body, overlay, "ready_overlay") {
                    explainOverlay = true
                }
                Step(LibraryIcons.Clock, R.string.ready_battery, R.string.ready_battery_body, battery, "ready_battery", last = true) {
                    GetReady.openBattery(context)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (inviterName != null) {
                PrimaryButton(
                    stringResource(R.string.ready_say_hi, inviterName),
                    { GetReady.done(context); sayHi() },
                    Modifier.fillMaxWidth().testTag("ready_say_hi"),
                    icon = LibraryIcons.Talk,
                )
                Text(stringResource(R.string.ready_say_hi_body), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(top = 6.dp))
            } else {
                PrimaryButton(stringResource(R.string.ready_done), { GetReady.done(context); finish() }, Modifier.fillMaxWidth().testTag("ready_done"))
            }
            if (done < steps.size) {
                TextButton(onClick = { GetReady.done(context); finish() }) { Text(stringResource(R.string.ready_later)) }
            }
        }
    }
    if (takingPhoto) {
        androidx.activity.compose.BackHandler { takingPhoto = false }
        Box(Modifier.fillMaxSize().background(LibraryColors.Background)) {
            com.chencohen.ptt.ui.face.FacePickerScreen(onboarding = true, done = { takingPhoto = false })
        }
    }
    if (explainOverlay) {
        AlertDialog(
            onDismissRequest = { explainOverlay = false },
            title = { Text(stringResource(R.string.ready_overlay)) },
            text = { Text(stringResource(R.string.ready_overlay_how)) },
            confirmButton = {
                TextButton(onClick = {
                    explainOverlay = false
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                    }
                }) { Text(stringResource(R.string.ready_open_settings)) }
            },
            dismissButton = { TextButton(onClick = { explainOverlay = false }) { Text(stringResource(R.string.ready_later)) } },
        )
    }
}

/** One step: its icon, what and why, and Turn on, or a teal check once Android allows it. */
@Composable
private fun Step(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: Int,
    body: Int,
    on: Boolean,
    tag: String,
    last: Boolean = false,
    action: Int = R.string.ready_turn_on,
    turnOn: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(32.dp).then(
                if (on) Modifier.background(LibraryColors.Accent, CircleShape) else Modifier.border(2.dp, LibraryColors.Muted, CircleShape),
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (on) LibraryIcons.Check else icon, null, tint = if (on) LibraryColors.OnInverse else LibraryColors.Muted, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
            Text(stringResource(title), color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
            Text(stringResource(body), color = LibraryColors.Muted, style = LibraryType.Caption)
        }
        if (!on) PrimaryButton(stringResource(action), turnOn)
    }
    if (!last) com.chencohen.ptt.ui.style.RowDivider()
}
