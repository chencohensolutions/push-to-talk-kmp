package com.chencohen.ptt.ui.media

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * Where a picked picture or video was taken (2026-12-26, hen: "the preview in talk will also have the location", for
 * everyone in the chat). Android takes the place out of what it gives Talk until ACCESS_MEDIA_LOCATION is allowed; that
 * permission opens no picture by itself. Asked for once, with the first thing shared, and again by the switch in
 * Settings › Storage. Android's own photo picker hides the place whatever is allowed.
 */
internal object PhotoPlaces {
    const val PERMISSION = Manifest.permission.ACCESS_MEDIA_LOCATION
    private const val ASKED = "asked"

    private fun prefs(context: Context) = context.getSharedPreferences("talk_photo_places", Context.MODE_PRIVATE)

    fun allowed(context: Context) = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun asked(context: Context) = prefs(context).getBoolean(ASKED, false)

    fun markAsked(context: Context) = prefs(context).edit().putBoolean(ASKED, true).apply()

    /**
     * Gives the permission back, so that an original can't carry a place either: Android takes it only as the app stops,
     * so Talk starts again. Call it once the switch was kept.
     */
    fun giveBack(activity: Activity) {
        if (!allowed(activity)) return
        activity.revokeSelfPermissionOnKill(PERMISSION)
        val again = activity.packageManager.getLaunchIntentForPackage(activity.packageName)?.component ?: return
        // What was set is written to the phone as the activity stops; the process goes only after that.
        activity.window.decorView.postDelayed({
            activity.applicationContext.startActivity(Intent.makeRestartActivityTask(again))
            Runtime.getRuntime().exit(0)
        }, RESTART_MS)
    }

    private const val RESTART_MS = 700L
}

/** Runs what it is given, after asking for [PhotoPlaces.PERMISSION] the first time when [on]; whatever is answered, it goes on. */
@Composable
internal fun rememberPlacesFirst(on: Boolean): (then: () -> Unit) -> Unit {
    val context = LocalContext.current
    val wanted by rememberUpdatedState(on)
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        val then = waiting
        waiting = null
        then?.invoke()
    }
    return { then ->
        if (!wanted || PhotoPlaces.allowed(context) || PhotoPlaces.asked(context) || waiting != null) then() else {
            PhotoPlaces.markAsked(context)
            waiting = then
            ask.launch(PhotoPlaces.PERMISSION)
        }
    }
}
