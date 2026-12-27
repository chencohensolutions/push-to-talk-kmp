package com.chencohen.ptt.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.connection.ServerHealth
import com.chencohen.ptt.settings.EnrolledDevice
import com.chencohen.ptt.settings.SettingsState
import com.chencohen.ptt.ui.TalkTheme
import com.chencohen.ptt.ui.style.InfoRow
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.SettingsScaffold
import androidx.compose.foundation.layout.size
import kotlinx.coroutines.launch

/**
 * Settings (docs/screens/settings.md), a short list of doors since 2026-12-06 (hen: the settings reorganization, as
 * Signal's Settings): you at the top (picture, email, how Talk refers to you), then what is changed most, then this
 * phone and its server, each row saying what is behind it or what state it is in, and the two red rows last.
 */
@Composable
internal fun SettingsScreen(
    state: SettingsState,
    back: () -> Unit,
    refresh: () -> Unit,
    registerAgain: () -> Unit,
    /** Your devices. */
    linkPhone: () -> Unit = {},
    /** Your picture, email and how Talk refers to you. */
    openProfile: () -> Unit = {},
    openPrivacy: () -> Unit = {},
    openNotifications: () -> Unit = {},
    /** Settings › Talk. */
    openTalk: () -> Unit = {},
    openCalls: () -> Unit = {},
    /** Chat colours for every chat (2026-11-27, hen). */
    openChatColors: () -> Unit = {},
    /** Settings › Storage (2026-11-28, hen). */
    openStorage: () -> Unit = {},
    /** Settings › Backup (2026-12-25, hen), and its row's line. */
    openBackup: () -> Unit = {},
    backup: com.chencohen.ptt.backup.BackupState = com.chencohen.ptt.backup.BackupState(),
    openUpdates: () -> Unit = {},
    openServer: () -> Unit = {},
    openAdvanced: () -> Unit = {},
    /** Settings › App updates (docs/design.md, "App updates"), for its row's line. */
    updates: com.chencohen.ptt.update.UpdateState = com.chencohen.ptt.update.UpdateState.Latest(0),
    /** The Play build's App updates, for its row's line. */
    playUpdate: com.chencohen.ptt.update.PlayProgress = com.chencohen.ptt.update.PlayProgress.NONE,
    /** This user's email, shared with their contacts (null: none). */
    myEmail: String? = null,
) {
    LaunchedEffect(Unit) { refresh() }
    SettingsScaffold(stringResource(R.string.settings_title), back) {
        androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 8.dp))
        SettingsCard {
            // You: the face as contacts see it, the name and email, and a door to change them.
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().testTag("settings-profile").clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = openProfile)
                    .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                com.chencohen.ptt.ui.contacts.Avatar("", 56.dp, name = state.device?.user ?: "?")
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(state.device?.user ?: stringResource(R.string.settings_device_unknown), color = LibraryColors.OnBackground, style = LibraryType.RowTitle, fontWeight = FontWeight.SemiBold)
                    if (myEmail != null) Text(myEmail, color = LibraryColors.Muted, style = LibraryType.Caption)
                    Text(stringResource(R.string.settings_profile_body), color = LibraryColors.Muted, style = LibraryType.Caption)
                }
                androidx.compose.material3.Icon(com.chencohen.ptt.ui.style.LibraryIcons.ChevronRight, null, tint = LibraryColors.Muted, modifier = Modifier.size(20.dp))
            }
        }
        SectionTitle(stringResource(R.string.settings_section_talk_chats))
        SettingsCard {
            InfoRow(stringResource(R.string.settings_privacy_title), stringResource(R.string.settings_privacy_body), onClick = openPrivacy)
            RowDivider()
            InfoRow(stringResource(R.string.notifications_title), stringResource(R.string.notifications_row_body), onClick = openNotifications)
            RowDivider()
            InfoRow(stringResource(R.string.settings_talk_title), stringResource(R.string.settings_talk_body), onClick = openTalk)
            RowDivider()
            InfoRow(stringResource(R.string.settings_calls_title), stringResource(R.string.settings_calls_body), onClick = openCalls)
            RowDivider()
            InfoRow(stringResource(R.string.chat_colors), stringResource(R.string.settings_chat_colors_body), onClick = openChatColors)
            RowDivider()
            InfoRow(stringResource(R.string.settings_storage_title), stringResource(R.string.settings_storage_body), onClick = openStorage)
            RowDivider()
            androidx.compose.foundation.layout.Box(Modifier.testTag("settings-backup")) {
                InfoRow(stringResource(R.string.backup_title), backupLine(backup), onClick = openBackup)
            }
        }
        SectionTitle(stringResource(R.string.settings_section_phone))
        SettingsCard {
            InfoRow(
                stringResource(R.string.settings_linked_title),
                listOfNotNull(state.device?.deviceName, stringResource(R.string.settings_linked_short)).joinToString(" · "),
                onClick = linkPhone,
            )
            RowDivider()
            BatteryRow()
            RowDivider()
            val selfUpdate = androidx.compose.ui.res.booleanResource(R.bool.self_update)
            InfoRow(stringResource(R.string.update_title), if (selfUpdate) updatesLine(updates) else playUpdateLine(playUpdate), onClick = openUpdates)
            RowDivider()
            InfoRow(stringResource(R.string.settings_server_title), serverLine(state), onClick = openServer)
            RowDivider()
            InfoRow(stringResource(R.string.advanced_title), stringResource(R.string.advanced_row_body), onClick = openAdvanced)
        }
        androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 10.dp))
        SettingsCard {
            InfoRow(
                title = stringResource(R.string.settings_register_again),
                body = stringResource(R.string.settings_register_again_body),
                onClick = registerAgain,
                destructive = true,
            )
            RowDivider()
            DeleteAccountRow()
        }
        AppVersionLine()
    }
}

/**
 * Run in background (2026-12-10, hen): whether Android lets Talk run unrestricted, read again each time Settings comes
 * back; a tap asks Android for it, or once allowed opens Talk's App info, where Battery is (GetReady.openBattery).
 */
@Composable
private fun BatteryRow() {
    val context = LocalContext.current
    var resumed by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        resumed++
        onPauseOrDispose {}
    }
    val on = remember(resumed) { com.chencohen.ptt.ui.onboarding.GetReady.batteryOn(context) }
    androidx.compose.foundation.layout.Box(Modifier.testTag("settings-battery")) {
        InfoRow(
            stringResource(R.string.settings_battery_title),
            stringResource(if (on) R.string.settings_battery_on else R.string.settings_battery_off),
            onClick = { com.chencohen.ptt.ui.onboarding.GetReady.openBattery(context) },
        )
    }
}

/** App updates' row: what the App updates page says first, in one line. */
@Composable
private fun updatesLine(updates: com.chencohen.ptt.update.UpdateState): String = when (updates) {
    is com.chencohen.ptt.update.UpdateState.Latest -> stringResource(R.string.update_latest)
    com.chencohen.ptt.update.UpdateState.Checking -> stringResource(R.string.update_checking)
    is com.chencohen.ptt.update.UpdateState.Available -> stringResource(R.string.update_available, updates.release.version)
    is com.chencohen.ptt.update.UpdateState.Downloading -> stringResource(R.string.update_downloading, updates.release.version, updates.percent)
    is com.chencohen.ptt.update.UpdateState.Installing -> stringResource(R.string.update_installing, updates.release.version)
    is com.chencohen.ptt.update.UpdateState.NeedsPermission -> stringResource(R.string.update_permission)
    is com.chencohen.ptt.update.UpdateState.Failed -> stringResource(R.string.update_failed, updates.message)
    com.chencohen.ptt.update.UpdateState.DebugBuild -> stringResource(R.string.update_debug)
}

/** The Play build's App updates row, in one line. */
@Composable
private fun playUpdateLine(update: com.chencohen.ptt.update.PlayProgress): String {
    val version = update.release?.version
    val percent = update.percent
    return when {
        update.downloaded -> if (version != null) stringResource(R.string.update_play_ready, version) else stringResource(R.string.update_play_ready_any)
        percent != null -> stringResource(R.string.update_play_downloading, percent)
        version != null -> stringResource(R.string.update_available, version)
        else -> stringResource(R.string.update_latest)
    }
}

/** Your server's row: whether it answers, and where it is reached now. */
@Composable
private fun serverLine(state: SettingsState): String {
    val health = stringResource(
        when {
            state.connected -> R.string.settings_server_connected
            state.health == ServerHealth.REJECTED -> R.string.settings_server_rejected
            state.health == ServerHealth.OFFLINE -> R.string.settings_server_offline
            else -> R.string.library_loading
        },
    )
    val host = state.serverAddress.substringBeforeLast(':').ifEmpty { null }
    return listOfNotNull(health, host).joinToString(" · ")
}

/** Settings › App updates: the page behind its row (its own page since 2026-12-06). */
@Composable
internal fun AppUpdatesScreen(
    back: () -> Unit,
    updates: com.chencohen.ptt.update.UpdateState,
    checkUpdates: () -> Unit,
    update: (com.chencohen.ptt.update.AppRelease) -> Unit,
    automaticUpdates: Boolean,
    setAutomaticUpdates: (Boolean) -> Unit,
    playUpdate: com.chencohen.ptt.update.PlayProgress,
    checkPlayUpdate: () -> Unit,
    playUpdateAction: () -> Unit,
) {
    SettingsScaffold(stringResource(R.string.update_title), back) {
        // The Play build's App updates go through Play (PlayUpdates): no switch, Update opens Play.
        if (androidx.compose.ui.res.booleanResource(R.bool.self_update)) {
            UpdatesSection(updates, checkUpdates, update, automaticUpdates, setAutomaticUpdates)
        } else {
            PlayUpdatesSection(playUpdate, checkPlayUpdate, playUpdateAction)
        }
        AppVersionLine()
    }
}

/** Settings › Your server: the page behind its row (its own page since 2026-12-06). */
@Composable
internal fun ServerScreen(state: SettingsState, back: () -> Unit, refresh: () -> Unit) {
    LaunchedEffect(Unit) { refresh() }
    SettingsScaffold(stringResource(R.string.settings_server_title), back) {
        ServerSection(state)
    }
}

/**
 * Delete my account (2026-11-30, hen; Google Play asks for it in the app): a confirmation, then the server deletes the
 * account and everything it keeps, and the phone wipes itself (AccountDeletion). A failure leaves everything as it was.
 */
@Composable
private fun DeleteAccountRow() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var asking by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var deleting by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var failed by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val unknown = stringResource(R.string.settings_delete_account_unknown)
    InfoRow(
        title = stringResource(R.string.settings_delete_account),
        body = when {
            deleting -> stringResource(R.string.settings_delete_account_deleting)
            failed != null -> stringResource(R.string.settings_delete_account_failed, failed!!)
            else -> stringResource(R.string.settings_delete_account_body)
        },
        onClick = { if (!deleting) asking = true },
        destructive = true,
    )
    if (asking) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.settings_delete_account_confirm_title)) },
            text = { Text(stringResource(R.string.settings_delete_account_confirm_body)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    asking = false
                    deleting = true
                    failed = null
                    scope.launch {
                        try {
                            com.chencohen.ptt.AccountDeletion.delete(context.applicationContext)
                        } catch (e: Exception) {
                            android.util.Log.w("AccountDeletion", "deleting the account", e)
                            failed = e.message ?: unknown
                            deleting = false
                        }
                    }
                }) { Text(stringResource(R.string.settings_delete_account_confirm), color = LibraryColors.Error) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { asking = false }) { Text(stringResource(R.string.contact_rename_cancel)) }
            },
        )
    }
}

/**
 * The Play build's App updates (2026-12-04, hen): "Talk 1.5.0 is available", tap to update (Play's dialog, which
 * downloads in the background, or Talk's page in the Play Store while Play doesn't show the build yet); "Downloading
 * the update… 40%", then it installs by itself; "Talk 1.5.0 is ready to install", tap to restart, while something is
 * going on; or "Talk is up to date"; and Check now.
 */
@Composable
private fun PlayUpdatesSection(
    update: com.chencohen.ptt.update.PlayProgress,
    check: () -> Unit,
    action: () -> Unit,
) {
    val version = update.release?.version
    val percent = update.percent
    androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 8.dp))
    SettingsCard {
        when {
            update.downloaded -> InfoRow(
                if (version != null) stringResource(R.string.update_play_ready, version) else stringResource(R.string.update_play_ready_any),
                stringResource(R.string.update_play_restart_tap),
                onClick = action,
            )
            percent != null -> InfoRow(stringResource(R.string.update_play_downloading, percent), null)
            version != null -> InfoRow(stringResource(R.string.update_available, version), stringResource(R.string.update_play_tap), onClick = action)
            else -> InfoRow(stringResource(R.string.update_latest), stringResource(R.string.update_play_body))
        }
        RowDivider()
        InfoRow(stringResource(R.string.update_check_now), null, onClick = check)
    }
}

/** App updates: the latest release or what is happening, Update, and Check now. */
@Composable
private fun UpdatesSection(
    updates: com.chencohen.ptt.update.UpdateState,
    check: () -> Unit,
    update: (com.chencohen.ptt.update.AppRelease) -> Unit,
    automatic: Boolean,
    setAutomatic: (Boolean) -> Unit,
) {
    androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 8.dp))
    SettingsCard {
        when (updates) {
            is com.chencohen.ptt.update.UpdateState.Latest -> InfoRow(
                stringResource(R.string.update_latest),
                if (updates.checkedAt > 0) {
                    stringResource(R.string.update_checked, java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(updates.checkedAt)))
                } else {
                    null
                },
            )
            com.chencohen.ptt.update.UpdateState.Checking -> InfoRow(stringResource(R.string.update_checking), null)
            is com.chencohen.ptt.update.UpdateState.Available -> InfoRow(
                stringResource(R.string.update_available, updates.release.version),
                stringResource(R.string.update_tap),
                onClick = { update(updates.release) },
            )
            is com.chencohen.ptt.update.UpdateState.Downloading -> InfoRow(stringResource(R.string.update_downloading, updates.release.version, updates.percent), null)
            is com.chencohen.ptt.update.UpdateState.Installing -> InfoRow(stringResource(R.string.update_installing, updates.release.version), null)
            is com.chencohen.ptt.update.UpdateState.NeedsPermission -> InfoRow(
                stringResource(R.string.update_permission),
                stringResource(R.string.update_permission_body),
                onClick = { update(updates.release) },
            )
            is com.chencohen.ptt.update.UpdateState.Failed -> InfoRow(
                stringResource(R.string.update_failed, updates.message),
                if (updates.release != null) stringResource(R.string.update_tap_again) else null,
                onClick = updates.release?.let { r -> { update(r) } },
            )
            com.chencohen.ptt.update.UpdateState.DebugBuild -> InfoRow(stringResource(R.string.update_debug), stringResource(R.string.update_debug_body))
        }
        if (updates !is com.chencohen.ptt.update.UpdateState.DebugBuild) {
            RowDivider()
            com.chencohen.ptt.ui.talk.SwitchRow(stringResource(R.string.update_automatic), stringResource(R.string.update_automatic_body), automatic, setAutomatic)
            RowDivider()
            InfoRow(stringResource(R.string.update_check_now), null, onClick = check)
        }
    }
}

/** Your server: where the app reaches it now, its id, its version, whether it answers. All can be selected to copy. */
@Composable
private fun ServerSection(state: SettingsState) {
    androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 8.dp))
    SettingsCard {
        SelectionContainer {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text(
                    state.serverAddress.ifEmpty { stringResource(R.string.settings_server_none) },
                    color = LibraryColors.OnBackground,
                    style = LibraryType.RowTitle,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(
                        when {
                            state.connected -> R.string.settings_server_connected
                            state.health == ServerHealth.REJECTED -> R.string.settings_server_rejected
                            state.health == ServerHealth.OFFLINE -> R.string.settings_server_offline
                            else -> R.string.library_loading
                        },
                    ),
                    color = if (state.health == ServerHealth.OK) LibraryColors.Muted else LibraryColors.Warning,
                    style = LibraryType.Caption,
                )
                Text(
                    state.serverId?.let { stringResource(R.string.settings_server_id, it) } ?: stringResource(R.string.settings_server_no_id),
                    color = LibraryColors.Muted,
                    style = LibraryType.Caption,
                    fontFamily = if (state.serverId != null) FontFamily.Monospace else null,
                )
                if (state.serverVersion != null) {
                    Text(stringResource(R.string.settings_server_version, state.serverVersion!!), color = LibraryColors.Muted, style = LibraryType.Caption)
                }
                if (state.knownAddresses > 0) {
                    Text(stringResource(R.string.settings_server_addresses, state.knownAddresses), color = LibraryColors.Muted, style = LibraryType.Caption)
                }
            }
        }
    }
}

@Composable
private fun AppVersionLine() {
    val context = LocalContext.current
    val version = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    if (version.isNotEmpty()) PageNote(stringResource(R.string.settings_app_version, version), top = 10)
}

@Preview
@Composable
private fun SettingsPreview() {
    TalkTheme {
        SettingsScreen(
            SettingsState(
                serverAddress = "203.0.113.7:56400",
                serverId = "T6DNBAM-IJR6WLU-GRP5KQM-KWWQCWV-R36TY3F-MFYELGR-RLVWBLM-HQBIEAE",
                serverVersion = "2026.11.21",
                device = EnrolledDevice("hen", 2, "Pixel 9 Pro"),
                knownAddresses = 4,
                health = ServerHealth.OK,
                connected = true,
            ),
            back = {}, refresh = {}, registerAgain = {},
        )
    }
}
