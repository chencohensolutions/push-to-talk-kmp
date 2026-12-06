package com.chencohen.ptt.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.ui.style.InfoRow
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.SettingsScaffold
import com.chencohen.ptt.ui.talk.ChoiceRow
import com.chencohen.ptt.ui.talk.SwitchRow

/**
 * Settings › Notifications and sounds (2026-12-06, hen: the settings reorganization): how Talk gets your attention,
 * in one place. Sounds (the notification sound, the ringtone, Android's own settings for Talk); While I use the phone
 * (the two floating windows, named as the chat's menu names them); When the screen is off (opening over the lock
 * screen, and the two switches under it).
 */
@Composable
internal fun NotificationSettingsScreen(settings: TalkSettings, back: () -> Unit, change: (TalkSettings) -> Unit) {
    val context = LocalContext.current
    // What Android allows, read again each time the page comes back (from its settings).
    var resumed by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        resumed++
        onPauseOrDispose {}
    }
    val fullScreenAllowed = remember(resumed) {
        android.os.Build.VERSION.SDK_INT < 34 || context.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()
    }
    val overlayAllowed = remember(resumed) { android.provider.Settings.canDrawOverlays(context) }
    fun openOverlaySetting() = runCatching {
        context.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}")))
    }
    fun openFullScreenSetting() = runCatching {
        context.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, android.net.Uri.parse("package:${context.packageName}")))
    }
    SettingsScaffold(stringResource(R.string.notifications_title), back) {
        SectionTitle(stringResource(R.string.notifications_sounds))
        SettingsCard {
            // Talk's soft chime (the default) or the phone's sound, for messages, missed pushes and missed calls.
            val soft = stringResource(R.string.settings_message_sound_soft)
            val phone = stringResource(R.string.settings_message_sound_phone)
            PickRow(stringResource(R.string.settings_message_sound), if (settings.softMessage) soft else phone, "notifications-sound") { close ->
                ChoiceRow(soft, stringResource(R.string.settings_message_sound_soft_body), settings.softMessage) {
                    change(settings.copy(softMessage = true))
                    close()
                }
                RowDivider()
                ChoiceRow(phone, stringResource(R.string.settings_message_sound_phone_body), !settings.softMessage) {
                    change(settings.copy(softMessage = false))
                    close()
                }
            }
            RowDivider()
            // How an incoming call rings (2026-11-22, hen; from Settings › Calls since 2026-12-06).
            val ringSoft = stringResource(R.string.calls_ring_soft)
            val ringPhone = stringResource(R.string.calls_ring_phone)
            PickRow(stringResource(R.string.calls_ring_title), if (settings.softRing) ringSoft else ringPhone, "notifications-ringtone") { close ->
                ChoiceRow(ringSoft, stringResource(R.string.calls_ring_soft_body), settings.softRing) {
                    change(settings.copy(softRing = true))
                    close()
                }
                RowDivider()
                ChoiceRow(ringPhone, stringResource(R.string.calls_ring_phone_body), !settings.softRing) {
                    change(settings.copy(softRing = false))
                    close()
                }
            }
            RowDivider()
            InfoRow(stringResource(R.string.notifications_android), stringResource(R.string.notifications_android_body), onClick = {
                runCatching {
                    context.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                }
            })
        }
        SectionTitle(stringResource(R.string.notifications_in_use))
        SettingsCard {
            // The floating talk bar (was Reply bubble over other apps; on by default since 2026-11-22, hen).
            SwitchRow(stringResource(R.string.talk_reply_bubble), stringResource(R.string.talk_reply_bubble_body), settings.replyBubble) { on ->
                change(settings.copy(replyBubble = on))
                if (on && !overlayAllowed) openOverlaySetting()
            }
            if (settings.replyBubble && !overlayAllowed) {
                RowDivider()
                AllowRow(stringResource(R.string.talk_allow_overlay)) { openOverlaySetting() }
            }
            RowDivider()
            // The floating chat (was Quick reply window; on by default, 2026-11-23, hen). Each chat's menu can choose its own.
            SwitchRow(stringResource(R.string.talk_quick_reply), stringResource(R.string.talk_quick_reply_body), settings.quickReply) { on ->
                change(settings.copy(quickReply = on))
                if (on && !overlayAllowed) openOverlaySetting()
            }
            if (settings.quickReply && !settings.replyBubble && !overlayAllowed) {
                RowDivider()
                AllowRow(stringResource(R.string.talk_allow_overlay)) { openOverlaySetting() }
            }
        }
        SectionTitle(stringResource(R.string.notifications_screen_off))
        SettingsCard {
            SwitchRow(stringResource(R.string.talk_open_on_talk), stringResource(R.string.talk_open_on_talk_body), settings.openOnTalk) { on ->
                change(settings.copy(openOnTalk = on))
                // Turning it on asks Android for full-screen notifications when it needs to (Android 14+).
                // Either permission turns the screen on: over other apps (the floating window's), or full-screen intents.
                if (on && !fullScreenAllowed) openFullScreenSetting()
            }
            // Full-screen notifications turn the screen on over the lock screen most surely (2026-11-23).
            if (settings.openOnTalk && !fullScreenAllowed) {
                RowDivider()
                AllowRow(stringResource(R.string.talk_allow_full_screen)) { openFullScreenSetting() }
            }
            if (settings.openOnTalk) {
                RowDivider()
                SwitchRow(stringResource(R.string.talk_low_battery), stringResource(R.string.talk_low_battery_body), settings.lowBatteryNoWake) { on ->
                    change(settings.copy(lowBatteryNoWake = on))
                }
                RowDivider()
                // Turn the screen off right after talk: Android's device admin, force-lock only (2026-11-23, hen).
                var screenOff by remember(resumed) { mutableStateOf(com.chencohen.ptt.ScreenOff.on(context)) }
                val why = stringResource(R.string.talk_screen_off_why)
                SwitchRow(stringResource(R.string.talk_screen_off), stringResource(R.string.talk_screen_off_body), screenOff) { on ->
                    if (on) {
                        runCatching { context.startActivity(com.chencohen.ptt.ScreenOff.request(context, why)) }
                    } else {
                        com.chencohen.ptt.ScreenOff.off(context)
                        screenOff = false
                    }
                }
            }
        }
    }
}
