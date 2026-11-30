package com.chencohen.ptt.ui.settings

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.chencohen.ptt.R
import com.chencohen.ptt.media.ServerFiles
import com.chencohen.ptt.media.ServerItem
import com.chencohen.ptt.ui.style.InfoRow
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.SettingsScaffold
import kotlinx.coroutines.launch

/**
 * Settings › Storage › On the server (2026-11-30, hen: "media uploaded to the server encrypted forever, with ability to
 * manage it from client"; docs/screens/settings.md): what the server keeps of mine, by chat, the biggest first, and
 * deleting an item from it. The message and its previews already received stay; an only copy is said so before it goes.
 */
@Composable
internal fun ServerFilesScreen(
    load: suspend () -> ServerFiles,
    delete: suspend (ServerItem) -> Unit,
    chatName: (String) -> String,
    back: () -> Unit,
) {
    SettingsScaffold(stringResource(R.string.server_files_title), back) {
        var files by remember { mutableStateOf<ServerFiles?>(null) }
        var failed by remember { mutableStateOf(false) }
        var asking by remember { mutableStateOf<ServerItem?>(null) }
        var open by remember { mutableStateOf(setOf<String>()) }
        val scope = rememberCoroutineScope()
        suspend fun reload() {
            files = runCatching { load() }.onFailure { failed = true }.getOrNull() ?: files
        }
        LaunchedEffect(Unit) { reload() }
        val now = files
        if (now == null) {
            PageNote(stringResource(if (failed) R.string.server_files_failed else R.string.server_files_loading))
            return@SettingsScaffold
        }
        SettingsCard {
            val count = now.chats.sumOf { it.items.size }
            InfoRow(
                bytes(now.bytes),
                if (count == 0) stringResource(R.string.server_files_empty) else stringResource(R.string.server_files_summary, count, now.chats.size),
                onClick = null,
            )
        }
        PageNote(stringResource(R.string.server_files_note))
        for (chat in now.chats) {
            val name = if (chat.chat.isEmpty()) stringResource(R.string.server_files_unknown_chat) else chatName(chat.chat)
            SectionTitle(stringResource(R.string.server_files_chat, name, bytes(chat.bytes)))
            SettingsCard {
                val all = chat.chat in open
                val shown = if (all) chat.items else chat.items.take(SHOWN)
                shown.forEachIndexed { i, item ->
                    if (i > 0) RowDivider()
                    InfoRow(
                        stringResource(R.string.server_files_item, kindName(item), bytes(item.bytes)),
                        listOfNotNull(
                            date(item.createdAt),
                            stringResource(R.string.server_files_only).takeIf { item.only },
                        ).joinToString(" · "),
                        onClick = { asking = item },
                    )
                }
                if (!all && chat.items.size > SHOWN) {
                    RowDivider()
                    InfoRow(stringResource(R.string.server_files_all, chat.items.size), null, onClick = { open = open + chat.chat })
                }
            }
        }
        asking?.let { item ->
            AlertDialog(
                onDismissRequest = { asking = null },
                title = { Text(stringResource(R.string.server_files_delete_title)) },
                text = { Text(stringResource(if (item.only) R.string.server_files_delete_only else R.string.server_files_delete_body)) },
                confirmButton = {
                    TextButton(onClick = {
                        asking = null
                        scope.launch {
                            runCatching { delete(item) }
                            reload()
                        }
                    }) { Text(stringResource(R.string.server_files_delete), color = LibraryColors.Error) }
                },
                dismissButton = { TextButton(onClick = { asking = null }) { Text(stringResource(R.string.server_files_cancel)) } },
            )
        }
    }
}

/** Items shown in a chat before All. */
private const val SHOWN = 20

@Composable
private fun kindName(item: ServerItem): String = when (item.kind) {
    ServerItem.PICTURE -> stringResource(R.string.server_files_picture)
    ServerItem.VIDEO -> stringResource(R.string.server_files_video)
    ServerItem.FILE -> item.name.ifEmpty { stringResource(R.string.server_files_file) }
    else -> stringResource(R.string.server_files_other)
}

private fun date(at: String): String = runCatching {
    java.time.OffsetDateTime.parse(at).atZoneSameInstant(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM))
}.getOrDefault("")

private fun bytes(n: Long): String = com.chencohen.ptt.util.ByteSizes.short(n)
