package com.chencohen.ptt.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.chencohen.ptt.R
import com.chencohen.ptt.calls.SaveCalls
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.SettingsScaffold
import com.chencohen.ptt.ui.talk.ChoiceRow

/**
 * Settings › Calls (docs/screens/settings.md): the video call layout and a row to Saving calls. The ringtone is on
 * Notifications and sounds, the video format and video stats on Advanced (2026-12-06, hen: the settings reorganization).
 */
@Composable
internal fun CallSettingsScreen(settings: TalkSettings, back: () -> Unit, change: (TalkSettings) -> Unit, openSaving: () -> Unit = {}, openLayout: () -> Unit = {}) {
    SettingsScaffold(stringResource(R.string.settings_calls_title), back) {
        // How a video call looks (2026-11-23, hen): its own screen with a small picture of it.
        SectionTitle(stringResource(R.string.layout_section_calls))
        SettingsCard {
            com.chencohen.ptt.ui.style.InfoRow(stringResource(R.string.layout_title), stringResource(R.string.layout_row_body), onClick = openLayout)
        }
        // Saving calls has its own screen (2026-11-22, hen), under a header of its own like the others.
        SectionTitle(stringResource(R.string.calls_saving_section))
        SettingsCard {
            com.chencohen.ptt.ui.style.InfoRow(stringResource(R.string.calls_save_title), stringResource(savingWords(settings.saveCalls)), onClick = openSaving)
        }
    }
}

private fun savingWords(mode: SaveCalls): Int = when (mode) {
    SaveCalls.OFF -> R.string.calls_save_off
    SaveCalls.ASK -> R.string.calls_save_ask
    SaveCalls.ALWAYS -> R.string.calls_save_always
}

/** Settings › Call settings › Saving calls (docs/screens/settings.md): Off, Ask each time or Always, and where to. */
@Composable
internal fun SavingCallsScreen(settings: TalkSettings, back: () -> Unit, change: (TalkSettings) -> Unit) {
    SettingsScaffold(stringResource(R.string.calls_save_title), back) {
        SettingsCard {
            val modes = listOf(
                SaveCalls.OFF to (R.string.calls_save_off to R.string.calls_save_off_body),
                SaveCalls.ASK to (R.string.calls_save_ask to R.string.calls_save_ask_body),
                SaveCalls.ALWAYS to (R.string.calls_save_always to R.string.calls_save_always_body),
            )
            modes.forEachIndexed { i, (mode, words) ->
                if (i > 0) RowDivider()
                ChoiceRow(stringResource(words.first), stringResource(words.second), settings.saveCalls == mode) { change(settings.copy(saveCalls = mode)) }
            }
        }
        PageNote(stringResource(R.string.calls_save_note))
        // Download saved calls to the phone automatically (2026-11-23, hen): on call end, under the chosen conditions.
        SectionTitle(stringResource(R.string.calls_autodl_title))
        SettingsCard {
            com.chencohen.ptt.ui.talk.SwitchRow(
                stringResource(R.string.calls_autodl),
                stringResource(R.string.calls_autodl_body),
                settings.autoDownloadCalls,
            ) { on -> change(settings.copy(autoDownloadCalls = on)) }
            if (settings.autoDownloadCalls) {
                RowDivider()
                com.chencohen.ptt.ui.talk.SwitchRow(
                    stringResource(R.string.calls_autodl_wifi),
                    stringResource(R.string.calls_autodl_wifi_body),
                    settings.autoDownloadWifiOnly,
                ) { on -> change(settings.copy(autoDownloadWifiOnly = on)) }
                RowDivider()
                com.chencohen.ptt.ui.talk.SwitchRow(
                    stringResource(R.string.calls_autodl_charging),
                    stringResource(R.string.calls_autodl_charging_body),
                    settings.autoDownloadChargingOnly,
                ) { on -> change(settings.copy(autoDownloadChargingOnly = on)) }
            }
        }
        // Where Save as file puts a kept call: a folder picked with Android's picker (SD card and USB drives too).
        SectionTitle(stringResource(R.string.calls_folder_title))
        val context = androidx.compose.ui.platform.LocalContext.current
        var label by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(com.chencohen.ptt.ui.calls.CallsFolder.label(context)) }
        var chosen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(com.chencohen.ptt.ui.calls.CallsFolder.tree(context) != null) }
        val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { tree ->
            if (tree != null) {
                com.chencohen.ptt.ui.calls.CallsFolder.set(context, tree)
                label = com.chencohen.ptt.ui.calls.CallsFolder.label(context)
                chosen = true
            }
        }
        SettingsCard {
            ChoiceRow(stringResource(R.string.calls_folder_pick), label, false) { pick.launch(null) }
            if (chosen) {
                RowDivider()
                ChoiceRow(stringResource(R.string.calls_folder_use_default), stringResource(R.string.calls_folder_default), false) {
                    com.chencohen.ptt.ui.calls.CallsFolder.set(context, null)
                    label = com.chencohen.ptt.ui.calls.CallsFolder.label(context)
                    chosen = false
                }
            }
        }
        PageNote(stringResource(R.string.calls_folder_note))
    }
}
