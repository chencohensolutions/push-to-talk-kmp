package com.chencohen.ptt.ui.media

import android.Manifest
import android.content.Context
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
 * everyone in the chat). Android takes the place out of what a gallery or another app gives Talk until
 * ACCESS_MEDIA_LOCATION is allowed. Its question says "access photos and videos", but "Allow all" opens
 * nothing in the photo library to Talk ("limited access", the pictures chosen there). Asked for once, with the first thing shared, and again by the switch in Settings › Storage.
 */
internal object PhotoPlaces {
    const val PERMISSION = Manifest.permission.ACCESS_MEDIA_LOCATION
    private const val ASKED = "asked"

    private fun prefs(context: Context) = context.getSharedPreferences("talk_photo_places", Context.MODE_PRIVATE)

    /**
     * Whether Android leaves the place in. After "limited access" [PERMISSION] is gone once Talk stops, but the other one,
     * which Android gives with it by itself, stays, and is enough.
     */
    fun allowed(context: Context) = listOf(PERMISSION, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        .any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun asked(context: Context) = prefs(context).getBoolean(ASKED, false)

    fun markAsked(context: Context) = prefs(context).edit().putBoolean(ASKED, true).apply()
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
