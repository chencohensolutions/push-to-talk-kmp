package com.chencohen.ptt.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.ui.media.PhotoPlaces
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.SettingsScaffold
import com.chencohen.ptt.ui.talk.SwitchRow

/** The cache limits a slider stops at, in GB (1 GB at least, 10 GB by default; 2026-11-28, hen). */
private val CACHE_STEPS = listOf(1, 2, 3, 5, 10, 20, 30, 50, 100)

/**
 * Settings › Storage (docs/screens/settings.md): how much this phone keeps of the pictures and videos it got, what was
 * read longest ago going first; clearing it when the phone runs low; streaming original videos.
 */
@Composable
internal fun StorageSettingsScreen(
    settings: TalkSettings,
    used: suspend () -> Long,
    back: () -> Unit,
    openServer: () -> Unit,
    change: (TalkSettings) -> Unit,
    waiting: suspend () -> List<com.chencohen.ptt.media.WaitingUpload> = { emptyList() },
    openWaiting: () -> Unit = {},
    inCall: Boolean = false,
) {
    SettingsScaffold(stringResource(R.string.storage_title), back) {
        var usedBytes by remember { mutableLongStateOf(-1L) }
        LaunchedEffect(settings.mediaCacheGb, settings.clearCacheWhenLow) { usedBytes = used() }
        SectionTitle(stringResource(R.string.storage_cache_section))
        SettingsCard {
            val chosen = CACHE_STEPS.indexOfFirst { it >= settings.mediaCacheGb }.takeIf { it >= 0 } ?: CACHE_STEPS.lastIndex
            var at by remember(chosen) { mutableFloatStateOf(chosen.toFloat()) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.storage_cache_limit), color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
                    Text(stringResource(R.string.storage_gb, CACHE_STEPS[at.toInt().coerceIn(0, CACHE_STEPS.lastIndex)]), color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
                }
                Slider(
                    value = at,
                    onValueChange = { at = it },
                    onValueChangeFinished = { change(settings.copy(mediaCacheGb = CACHE_STEPS[at.toInt().coerceIn(0, CACHE_STEPS.lastIndex)])) },
                    valueRange = 0f..CACHE_STEPS.lastIndex.toFloat(),
                    steps = CACHE_STEPS.size - 2,
                )
                if (usedBytes >= 0) {
                    Text(stringResource(R.string.storage_cache_used, gb(usedBytes)), color = LibraryColors.Muted, style = LibraryType.Caption)
                }
            }
            RowDivider()
            SwitchRow(stringResource(R.string.storage_clear_low), stringResource(R.string.storage_clear_low_body), settings.clearCacheWhenLow) { on ->
                change(settings.copy(clearCacheWhenLow = on))
            }
        }
        PageNote(stringResource(R.string.storage_cache_note))
        SectionTitle(stringResource(R.string.storage_videos_section))
        SettingsCard {
            SwitchRow(stringResource(R.string.storage_original_videos), stringResource(R.string.storage_original_videos_body), settings.originalVideosAtOnce) { on ->
                change(settings.copy(originalVideosAtOnce = on))
            }
            RowDivider()
            SwitchRow(stringResource(R.string.storage_stream_videos), stringResource(R.string.storage_stream_videos_body), settings.streamVideos) { on ->
                change(settings.copy(streamVideos = on))
            }
        }
        PageNote(stringResource(R.string.storage_stream_note))
        // My originals: when they go up to the server (2026-12-06, hen: by default only when someone asks, on Wi-Fi
        // or while charging since 2026-12-22; "the upload can be stopped and resume").
        SectionTitle(stringResource(R.string.storage_mine_section))
        SettingsCard {
            // Pictures' originals go up at once by default (2026-12-11, hen: "images should upload the original by
            // default"); the switch below is then for videos and files.
            SwitchRow(stringResource(R.string.storage_upload_pictures), stringResource(R.string.storage_upload_pictures_body), settings.uploadPictures) { on ->
                change(settings.copy(uploadPictures = on))
            }
            RowDivider()
            SwitchRow(stringResource(R.string.storage_upload_originals), stringResource(R.string.storage_upload_originals_body), settings.uploadOriginals) { on ->
                change(settings.copy(uploadOriginals = on))
            }
            if (settings.uploadOriginals) {
                RowDivider()
                SwitchRow(stringResource(R.string.storage_upload_wifi_charging), stringResource(R.string.storage_upload_wifi_charging_body), settings.uploadWifiCharging) { on ->
                    change(settings.copy(uploadWifiCharging = on))
                }
            }
            RowDivider()
            val R2 = com.chencohen.ptt.media.RequestedOriginals
            val choices = listOf(
                Triple(R2.WIFI_OR_CHARGING, stringResource(R.string.storage_requests_either), stringResource(R.string.storage_requests_either_body)),
                Triple(R2.WIFI_CHARGING, stringResource(R.string.storage_requests_wifi_charging), stringResource(R.string.storage_requests_wifi_charging_body)),
                Triple(R2.AT_ONCE, stringResource(R.string.storage_requests_at_once), stringResource(R.string.storage_requests_at_once_body)),
                Triple(R2.ASK, stringResource(R.string.storage_requests_ask), stringResource(R.string.storage_requests_ask_body)),
            )
            PickRow(stringResource(R.string.storage_requests), choices.firstOrNull { it.first == settings.requestedOriginals }?.second, "storage-requests") { close ->
                choices.forEachIndexed { i, (value, title, body) ->
                    if (i > 0) RowDivider()
                    com.chencohen.ptt.ui.talk.ChoiceRow(title, body, settings.requestedOriginals == value) {
                        change(settings.copy(requestedOriginals = value))
                        close()
                    }
                }
            }
            RowDivider()
            var list by remember { mutableStateOf<List<com.chencohen.ptt.media.WaitingUpload>?>(null) }
            LaunchedEffect(settings.uploadOriginals, settings.uploadWifiCharging, settings.requestedOriginals) { list = runCatching { waiting() }.getOrNull() }
            val now = list.orEmpty()
            com.chencohen.ptt.ui.style.InfoRow(
                stringResource(R.string.storage_waiting, now.size),
                if (now.isEmpty()) stringResource(R.string.storage_waiting_none)
                else stringResource(R.string.storage_waiting_body, com.chencohen.ptt.util.ByteSizes.mb(now.sumOf { it.bytes })),
                onClick = openWaiting,
            )
        }
        PageNote(stringResource(R.string.storage_mine_note))
        PlacesSection(settings, change, inCall)
        // What I share stays on the server (2026-11-28, hen: "keep forever everything").
        SectionTitle(stringResource(R.string.storage_server_section))
        // What of mine the server keeps, and deleting it (2026-11-30, hen: "with ability to manage it from client").
        SettingsCard {
            com.chencohen.ptt.ui.style.InfoRow(stringResource(R.string.storage_server_open), stringResource(R.string.storage_server_open_body), onClick = openServer)
        }
        PageNote(stringResource(R.string.storage_server_note))
    }
}

/**
 * Where my pictures were taken (2026-12-26, hen: for everyone in the chat, with a switch). On, it needs Android's leave,
 * asked for here again; off, that is given back, and Talk starts again for it (not during a call).
 */
@Composable
private fun PlacesSection(settings: TalkSettings, change: (TalkSettings) -> Unit, inCall: Boolean) {
    val activity = androidx.activity.compose.LocalActivity.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var refused by remember { mutableStateOf(false) }
    var turningOff by remember { mutableStateOf(false) }
    // Before the first picture it hasn't been asked for yet: on is then what will be.
    var allowed by remember { mutableStateOf(PhotoPlaces.allowed(context) || !PhotoPlaces.asked(context)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        allowed = PhotoPlaces.allowed(context) || !PhotoPlaces.asked(context)
        onPauseOrDispose {}
    }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted
        refused = !granted
    }
    SectionTitle(stringResource(R.string.storage_places_section))
    SettingsCard {
        SwitchRow(stringResource(R.string.storage_places), stringResource(R.string.storage_places_body), settings.sendPlaces && allowed) { on ->
            when {
                on -> {
                    change(settings.copy(sendPlaces = true))
                    if (!PhotoPlaces.allowed(context)) {
                        PhotoPlaces.markAsked(context)
                        ask.launch(PhotoPlaces.PERMISSION)
                    }
                }
                PhotoPlaces.allowed(context) -> turningOff = true
                else -> change(settings.copy(sendPlaces = false))
            }
        }
    }
    PageNote(stringResource(if (refused) R.string.storage_places_refused else R.string.storage_places_note))
    if (turningOff) AlertDialog(
        onDismissRequest = { turningOff = false },
        title = { Text(stringResource(R.string.storage_places_off_title)) },
        text = { Text(stringResource(if (inCall) R.string.storage_places_off_call else R.string.storage_places_off_body)) },
        confirmButton = {
            if (!inCall) TextButton(onClick = {
                turningOff = false
                change(settings.copy(sendPlaces = false))
                activity?.let(PhotoPlaces::giveBack)
            }) { Text(stringResource(R.string.storage_places_off)) }
        },
        dismissButton = { TextButton(onClick = { turningOff = false }) { Text(stringResource(R.string.devices_cancel)) } },
    )
}

private fun gb(bytes: Long): String = com.chencohen.ptt.util.ByteSizes.gib(bytes)
