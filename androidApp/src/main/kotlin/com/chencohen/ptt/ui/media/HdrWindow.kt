package com.chencohen.ptt.ui.media

import android.app.Activity
import android.content.pm.ActivityInfo
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

/**
 * The window shows HDR while [on]: a photo with a gain map (Ultra HDR) and an HDR film glow as in the gallery (hen, 2026-12-28: "does the
 * images viewed in hdr?"), in the chat too. What isn't HDR on it, the bars and the words, stays as it was. Several may ask at once, as the
 * pictures of a chat do, and it turns back only a while after the last one is gone, so scrolling past them doesn't turn it over and over.
 */
@Composable
internal fun HdrWindow(on: Boolean) {
    val activity = LocalActivity.current ?: return
    if (on) DisposableEffect(activity) {
        HdrWindows.ask(activity)
        onDispose { HdrWindows.done(activity) }
    }
}

private object HdrWindows {
    private const val STAYS_MS = 2_000L
    private val asked = java.util.WeakHashMap<Activity, Int>()

    fun ask(activity: Activity) = count(activity, 1)

    fun done(activity: Activity) {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ count(activity, -1) }, STAYS_MS)
    }

    private fun count(activity: Activity, by: Int) {
        val was = asked[activity] ?: 0
        val now = was + by
        asked[activity] = now
        if ((was > 0) == (now > 0)) return
        activity.window.colorMode = if (now > 0) ActivityInfo.COLOR_MODE_HDR else ActivityInfo.COLOR_MODE_DEFAULT
        Log.i("TalkMedia", if (now > 0) "The window shows HDR (the screen ${if (activity.display?.isHdr == true) "can" else "can't"})" else "The window is ordinary again")
    }
}
