package com.chencohen.ptt.ui.onboarding

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.android.installreferrer.api.InstallReferrerClient
import com.android.installreferrer.api.InstallReferrerStateListener
import com.chencohen.ptt.AppLinks

/**
 * The invite a Play install carried (2026-12-06, onboarding). The invite page sends a phone without Talk to Play with
 * the invite in the install referrer; on Talk's first start, before it is set up, this reads it once and hands the
 * `ptt://invite` link to [open], so the join screen opens with everything filled in. A GitHub install, or a Play
 * install from the store's own page, has none: the welcome screen's Paste and Scan are the way in then.
 */
object InstallInvite {
    private const val PREFS = "onboarding"
    private const val CHECKED = "referrer_checked"

    fun check(context: Context, enrolled: Boolean, open: (String) -> Unit) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (enrolled || prefs.getBoolean(CHECKED, false)) return
        val client = runCatching { InstallReferrerClient.newBuilder(context.applicationContext).build() }.getOrNull() ?: return
        val main = Handler(Looper.getMainLooper())
        runCatching {
            client.startConnection(object : InstallReferrerStateListener {
                override fun onInstallReferrerSetupFinished(code: Int) {
                    // Asked once: OK, or an answer that won't change (no Play, an old Play). A busy Play is asked next start.
                    if (code != InstallReferrerClient.InstallReferrerResponse.SERVICE_UNAVAILABLE) prefs.edit().putBoolean(CHECKED, true).apply()
                    val link = if (code == InstallReferrerClient.InstallReferrerResponse.OK)
                        runCatching { client.installReferrer.installReferrer }.getOrNull()?.let(AppLinks::fromReferrer) else null
                    runCatching { client.endConnection() }
                    if (link != null) main.post { open(link) }
                }

                override fun onInstallReferrerServiceDisconnected() {}
            })
        }
    }
}
