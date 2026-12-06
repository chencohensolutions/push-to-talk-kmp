package com.chencohen.ptt.ui.settings

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chencohen.ptt.R
import com.chencohen.ptt.calls.CallVideo
import com.chencohen.ptt.messaging.RecommendedSettings
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.ui.style.InfoRow
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.SettingsScaffold
import com.chencohen.ptt.ui.talk.ChoiceRow
import com.chencohen.ptt.ui.talk.SwitchRow

/**
 * Settings › Advanced (2026-12-06, hen: the settings reorganization): Use recommended settings, which puts Talk's
 * settings back to today's defaults (a changed default doesn't reach a phone that saved the old value), then what is
 * for testing: video stats, the call video format, and on a Snapdragon 8 Elite the speech engine.
 */
@Composable
internal fun AdvancedSettingsScreen(settings: TalkSettings, back: () -> Unit, change: (TalkSettings) -> Unit, useRecommended: () -> Unit) {
    val speech = (androidx.compose.ui.platform.LocalContext.current.applicationContext as? com.chencohen.ptt.TalkApp)?.pushSpeech
    val speechState = speech?.state?.collectAsStateWithLifecycle()?.value
    androidx.lifecycle.compose.LifecycleResumeEffect(speech) {
        speech?.refresh()
        onPauseOrDispose {}
    }
    var asking by remember { mutableStateOf(false) }
    SettingsScaffold(stringResource(R.string.advanced_title), back) {
        SettingsCard {
            val recommended = RecommendedSettings.isRecommended(settings)
            InfoRow(
                stringResource(R.string.advanced_recommended),
                stringResource(if (recommended) R.string.advanced_recommended_now else R.string.advanced_recommended_body),
                onClick = if (recommended) null else ({ asking = true }),
            )
        }
        SectionTitle(stringResource(R.string.advanced_testing))
        SettingsCard {
            // Off by default (2026-11-22, hen): a Stats button in video calls.
            SwitchRow(stringResource(R.string.calls_video_stats), stringResource(R.string.calls_video_stats_body), settings.videoStats) { on ->
                change(settings.copy(videoStats = on))
            }
            RowDivider()
            // The codec this phone sends its camera in; H.265 only with a hardware encoder (2026-11-22, hen).
            val hevc = remember { com.chencohen.ptt.calls.LiveKitCallTransport.hasHevcEncoder() }
            val h265 = hevc && settings.callVideo == CallVideo.H265
            val vp8Words = stringResource(R.string.calls_video_vp8)
            val h265Words = stringResource(R.string.calls_video_h265)
            PickRow(
                stringResource(R.string.advanced_call_video),
                if (h265) h265Words else if (hevc) vp8Words else "$vp8Words · ${stringResource(R.string.calls_video_no_h265)}",
                "advanced-call-video",
            ) { close ->
                ChoiceRow(vp8Words, stringResource(R.string.calls_video_vp8_body), !h265) {
                    change(settings.copy(callVideo = CallVideo.VP8))
                    close()
                }
                if (hevc) {
                    RowDivider()
                    ChoiceRow(h265Words, stringResource(R.string.calls_video_h265_body), h265) {
                        change(settings.copy(callVideo = CallVideo.H265))
                        close()
                    }
                }
            }
            if (speechState != null && speechState.npuChip) {
                RowDivider()
                SpeechEngineRow(speechState) { speech?.choose(it) }
            }
        }
        PageNote(stringResource(R.string.advanced_testing_note))
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.advanced_recommended_confirm_title)) },
            text = { Text(stringResource(R.string.advanced_recommended_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    useRecommended()
                }) { Text(stringResource(R.string.advanced_recommended_confirm)) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.contact_rename_cancel)) } },
        )
    }
}
