package com.chencohen.ptt.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.ui.style.InfoRow
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType

/**
 * A list of choices as one row (2026-12-06, hen: the settings reorganization): the setting's name with the chosen
 * value under it; a tap opens [PickDialog] with the choices, [choices] given a way to close it.
 */
@Composable
internal fun PickRow(title: String, value: String?, tag: String? = null, choices: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(if (tag != null) Modifier.testTag(tag) else Modifier) {
        InfoRow(title, value, onClick = { open = true })
    }
    if (open) PickDialog(title, { open = false }) { choices { open = false } }
}

/** The choices of a [PickRow], in a dialog with Done; it scrolls when they are many. */
@Composable
internal fun PickDialog(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.pick_done)) } },
        containerColor = LibraryColors.Raised,
    )
}

/** A setting Android hasn't allowed yet: in the warning color, a tap opens Android's page for it. */
@Composable
internal fun AllowRow(title: String, open: () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button) { open() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(title, color = LibraryColors.Warning, style = LibraryType.RowTitle)
        Text(stringResource(R.string.talk_allow_body), color = LibraryColors.Muted, style = LibraryType.Caption)
    }
}
