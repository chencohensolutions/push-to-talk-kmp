package com.chencohen.ptt

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log

/**
 * After a restart or an update (Android 17 only): Talk is ready started from the background has no right to sound until
 * the app is opened. With the right to draw over other apps (the floating bar's), Talk may open a screen from the
 * background, so it opens [RightsActivity], an invisible one, for an instant: Talk is ready started from it gets the
 * rights, and it closes at once. Without that permission nothing happens (2026-11-30, hen: "launch the app in
 * background on boot or on update").
 */
class RightsOnBoot : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // After an update Talk installed itself: "Talk updated to …" (AppUpdates).
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) AppUpdates.onReplaced(context)
        if (!android.provider.Settings.canDrawOverlays(context)) {
            Log.i(TalkReady.TAG, "${intent.action}: no right to draw over apps, Talk is ready waits for the app")
            return
        }
        Log.i(TalkReady.TAG, "${intent.action}: opening for an instant so Talk is ready gets its rights")
        runCatching {
            context.startActivity(Intent(context, RightsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }.onFailure { Log.w(TalkReady.TAG, "couldn't open for the rights", it) }
    }
}

/** Invisible: starts Talk is ready from the screen, then closes. */
class RightsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TalkReadyService.set(this, true)
    }

    override fun onResume() {
        super.onResume()
        window.decorView.post {
            finish()
            overridePendingTransition(0, 0)
        }
    }
}
