package com.chencohen.ptt.ui.settings

import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import com.chencohen.ptt.R
import com.chencohen.ptt.backup.BackupError
import com.chencohen.ptt.backup.BackupProblem
import com.chencohen.ptt.backup.BackupState
import com.chencohen.ptt.backup.JournalLink
import com.chencohen.ptt.ui.scanQrCode
import com.chencohen.ptt.ui.style.InfoRow
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.SettingsScaffold
import com.chencohen.ptt.ui.talk.SwitchRow
import kotlinx.coroutines.delay

/** Settings' Backup row, in one line. */
@Composable
internal fun backupLine(state: BackupState): String {
    val status = state.status
    val journal = status?.journal
    return when {
        journal == null -> stringResource(R.string.backup_row_off)
        status.paused -> stringResource(R.string.backup_paused)
        status.problem != null -> stringResource(problemWords(status.problem!!))
        state.waiting > 0 -> pluralStringResource(R.plurals.backup_waiting, state.waiting, state.waiting)
        else -> stringResource(R.string.backup_connected, journal.owner)
    }
}

/**
 * Settings › Backup (docs/screens/backup.md; hen, 2026-12-25): the pictures, videos and voice messages of the chats kept
 * in the user's own Journal. [link] is one the Journal app made, asked about here before it connects: any app or web
 * page can open a link.
 */
@Composable
internal fun BackupScreen(
    state: BackupState,
    link: JournalLink?,
    linkTaken: () -> Unit,
    back: () -> Unit,
    refresh: () -> Unit,
    /** Only the numbers, every few seconds while files wait. */
    glance: () -> Unit,
    connect: (JournalLink) -> Unit,
    disconnect: () -> Unit,
    pause: (Boolean) -> Unit,
    clearError: () -> Unit,
) {
    val context = LocalContext.current
    // As long as the page is open and files wait, its numbers move.
    val waits = state.connected && state.waiting > 0 && state.status?.paused != true
    LaunchedEffect(Unit) { refresh() }
    LaunchedEffect(waits) {
        while (waits) {
            delay(5_000)
            glance()
        }
    }
    var scanned by remember { mutableStateOf<JournalLink?>(null) }
    var notHere by remember { mutableStateOf<Int?>(null) }
    var disconnecting by remember { mutableStateOf(false) }

    SettingsScaffold(stringResource(R.string.backup_title), back) {
        val status = state.status
        val journal = status?.journal
        val error = notHere ?: state.error?.let(::errorWords)
        when {
            state.unsupported -> SettingsCard { InfoRow(stringResource(R.string.backup_unsupported), stringResource(R.string.backup_unsupported_body)) }
            status == null -> SettingsCard { InfoRow(stringResource(R.string.library_loading), error?.let { stringResource(it) }) }
            journal == null -> {
                SettingsCard {
                    Box(Modifier.testTag("backup-connect")) {
                        InfoRow(
                            stringResource(if (state.busy) R.string.backup_connecting else R.string.backup_connect),
                            stringResource(R.string.backup_connect_body),
                            onClick = if (state.busy) null else ({
                                clearError()
                                notHere = if (openJournal(context)) null else R.string.backup_no_journal_app
                            }),
                        )
                    }
                    RowDivider()
                    Box(Modifier.testTag("backup-scan")) {
                        InfoRow(
                            stringResource(R.string.backup_scan),
                            stringResource(R.string.backup_scan_body),
                            onClick = if (state.busy) null else ({
                                clearError()
                                notHere = null
                                scanQrCode(
                                    context,
                                    { text -> JournalLink.parse(text)?.let { scanned = it } ?: run { notHere = R.string.backup_error_link } },
                                ) { notHere = R.string.add_scan_failed }
                            }),
                        )
                    }
                }
                if (error != null) PageNote(stringResource(error), Modifier.testTag("backup-error"), top = 10)
                PageNote(stringResource(R.string.backup_note), top = 10)
            }
            else -> {
                SettingsCard {
                    InfoRow(
                        stringResource(R.string.backup_connected, journal.owner),
                        when {
                            status.problem != null -> stringResource(problemWords(status.problem!!))
                            status.paused -> stringResource(R.string.backup_paused)
                            state.waiting > 0 -> pluralStringResource(R.plurals.backup_waiting, state.waiting, state.waiting)
                            else -> stringResource(R.string.backup_all_saved)
                        },
                    )
                    RowDivider()
                    Box(Modifier.testTag("backup-on")) {
                        SwitchRow(stringResource(R.string.backup_on), stringResource(R.string.backup_on_body), !status.paused) { on -> if (!state.busy) pause(!on) }
                    }
                }
                if (error != null) PageNote(stringResource(error), Modifier.testTag("backup-error"), top = 10)
                SectionTitle(stringResource(R.string.backup_section_saved))
                SettingsCard {
                    InfoRow(
                        pluralStringResource(R.plurals.backup_saved, status.saved, status.saved),
                        status.lastSavedAt?.let {
                            stringResource(R.string.backup_last, DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString())
                        },
                    )
                    val lost = status.gone + status.failed
                    if (lost > 0) {
                        RowDivider()
                        InfoRow(pluralStringResource(R.plurals.backup_lost, lost, lost), stringResource(R.string.backup_lost_body))
                    }
                }
                PageNote(stringResource(R.string.backup_what_note), top = 10, bottom = 10)
                SettingsCard {
                    // Disconnected in Journal: connecting again takes its place.
                    if (status.problem == BackupProblem.DISCONNECTED) {
                        InfoRow(stringResource(R.string.backup_connect), stringResource(R.string.backup_connect_body), onClick = {
                            notHere = if (openJournal(context)) null else R.string.backup_no_journal_app
                        })
                        RowDivider()
                    }
                    Box(Modifier.testTag("backup-disconnect")) {
                        InfoRow(stringResource(R.string.backup_disconnect), stringResource(R.string.backup_disconnect_body), destructive = true, onClick = { if (!state.busy) disconnecting = true })
                    }
                }
            }
        }
    }

    val asked = scanned ?: link
    if (asked != null && state.status != null && !state.unsupported) {
        val done = {
            scanned = null
            linkTaken()
        }
        AlertDialog(
            onDismissRequest = done,
            title = { Text(if (asked.user.isBlank()) stringResource(R.string.backup_ask_title_any) else stringResource(R.string.backup_ask_title, asked.user)) },
            text = { Text(stringResource(R.string.backup_ask_body)) },
            confirmButton = {
                TextButton(onClick = {
                    done()
                    connect(asked)
                }, modifier = Modifier.testTag("backup-ask-connect")) { Text(stringResource(R.string.backup_ask_connect)) }
            },
            dismissButton = { TextButton(onClick = done) { Text(stringResource(R.string.contact_rename_cancel)) } },
        )
    }
    if (disconnecting) {
        AlertDialog(
            onDismissRequest = { disconnecting = false },
            title = { Text(stringResource(R.string.backup_disconnect_title)) },
            text = { Text(stringResource(R.string.backup_disconnect_text)) },
            confirmButton = {
                TextButton(onClick = {
                    disconnecting = false
                    disconnect()
                }) { Text(stringResource(R.string.backup_disconnect), color = LibraryColors.Error) }
            },
            dismissButton = { TextButton(onClick = { disconnecting = false }) { Text(stringResource(R.string.contact_rename_cancel)) } },
        )
    }
}

/** Journal's page that lets Talk in; it answers with a `ptt://journal` link. False: Journal isn't on this phone. */
private fun openJournal(context: Context): Boolean = runCatching {
    context.startActivity(Intent(Intent.ACTION_VIEW, "journal://talk".toUri()).setPackage("com.chencohensolution.journal").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}.isSuccess

private fun problemWords(problem: BackupProblem): Int = when (problem) {
    BackupProblem.UNREACHABLE -> R.string.backup_problem_unreachable
    BackupProblem.DISCONNECTED -> R.string.backup_problem_disconnected
    BackupProblem.NO_SPACE -> R.string.backup_problem_space
    BackupProblem.JOURNAL_ERROR -> R.string.backup_problem_error
}

private fun errorWords(error: BackupError): Int = when (error) {
    BackupError.NOT_A_LINK -> R.string.backup_error_link
    BackupError.OLD_LINK -> R.string.backup_error_old
    BackupError.TOO_MANY -> R.string.backup_error_many
    BackupError.JOURNAL_UNREACHABLE -> R.string.backup_error_unreachable
    BackupError.OFFLINE -> R.string.backup_error_offline
    BackupError.SERVER -> R.string.backup_error_server
}
