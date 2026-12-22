package com.chencohen.ptt.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.media.WaitFor
import com.chencohen.ptt.media.WaitingUpload
import com.chencohen.ptt.messaging.MediaKind
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.SettingsScaffold
import kotlinx.coroutines.flow.StateFlow

/**
 * Settings › Storage › Waiting to upload (2026-12-06, hen; docs/screens/settings.md): my originals that aren't on the
 * server yet, newest first, each with how much of it is up, why it waits, and Upload now (at once, on any network).
 */
@Composable
internal fun WaitingUploadsScreen(
    load: suspend () -> List<WaitingUpload>,
    done: StateFlow<Map<String, Long>>,
    uploadNow: (messageId: String, itemId: String) -> Unit,
    chatName: (String) -> String,
    back: () -> Unit,
) {
    SettingsScaffold(stringResource(R.string.waiting_title), back) {
        val going by done.collectAsState()
        var list by remember { mutableStateOf<List<WaitingUpload>?>(null) }
        // Read again as uploads move, start or end.
        LaunchedEffect(going.keys) { list = runCatching { load() }.getOrNull() ?: list }
        val now = list
        if (now == null) {
            PageNote(stringResource(R.string.server_files_loading))
            return@SettingsScaffold
        }
        if (now.isEmpty()) {
            PageNote(stringResource(R.string.waiting_none))
            return@SettingsScaffold
        }
        SettingsCard {
            now.forEachIndexed { i, w ->
                if (i > 0) RowDivider()
                val key = "${w.messageId}/${w.itemId}"
                val up = going[key] ?: w.done
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag("waiting-$key")) {
                    val kind = stringResource(if (w.kind == MediaKind.VIDEO) R.string.server_files_video else R.string.server_files_picture)
                    Text(
                        stringResource(R.string.waiting_item, kind, com.chencohen.ptt.util.ByteSizes.mb(w.bytes), chatName(w.chat)),
                        color = LibraryColors.OnBackground, style = LibraryType.RowTitle,
                    )
                    Text(
                        listOfNotNull(
                            stringResource(R.string.waiting_up, com.chencohen.ptt.util.ByteSizes.mb(up), com.chencohen.ptt.util.ByteSizes.mb(w.sealedBytes)).takeIf { up > 0 },
                            waitWords(w),
                        ).joinToString(" · "),
                        color = LibraryColors.Muted, style = LibraryType.Caption,
                    )
                    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp).background(LibraryColors.Muted.copy(alpha = 0.25f), RoundedCornerShape(2.dp))) {
                        val part = if (w.sealedBytes > 0) (up.toFloat() / w.sealedBytes).coerceIn(0f, 1f) else 0f
                        Box(Modifier.fillMaxWidth(part).height(3.dp).background(LibraryColors.Accent, RoundedCornerShape(2.dp)))
                    }
                    if (!w.uploading) {
                        Text(
                            stringResource(R.string.waiting_upload_now), color = LibraryColors.Accent, style = LibraryType.RowTitle,
                            modifier = Modifier.padding(top = 6.dp).clickable { uploadNow(w.messageId, w.itemId) }.padding(vertical = 4.dp),
                        )
                    }
                }
            }
        }
        PageNote(stringResource(R.string.waiting_note))
    }
}

/** Why [w] waits, in words: going up now, Wi-Fi, charging, my answer. */
@Composable
private fun waitWords(w: WaitingUpload): String = when {
    w.uploading -> stringResource(R.string.waiting_going)
    WaitFor.has(w.waitFor, WaitFor.ANSWER) -> stringResource(R.string.waiting_answer)
    WaitFor.has(w.waitFor, WaitFor.WIFI) && WaitFor.has(w.waitFor, WaitFor.EITHER) -> stringResource(R.string.waiting_either)
    WaitFor.has(w.waitFor, WaitFor.WIFI) && WaitFor.has(w.waitFor, WaitFor.CHARGING) -> stringResource(R.string.waiting_wifi_charging)
    WaitFor.has(w.waitFor, WaitFor.WIFI) -> stringResource(R.string.waiting_wifi)
    WaitFor.has(w.waitFor, WaitFor.CHARGING) -> stringResource(R.string.waiting_charging)
    else -> stringResource(R.string.waiting_soon)
}
