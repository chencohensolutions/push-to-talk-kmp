package com.chencohen.ptt.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.ui.style.InfoRow
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.SettingsScaffold

/**
 * Settings › You (2026-12-06, hen: the settings reorganization merged them into one door): your picture (2026-11-24),
 * your email, shared with your contacts (2026-11-22), and how Talk refers to you (2026-11-23).
 */
@Composable
internal fun ProfileScreen(
    user: String?,
    back: () -> Unit,
    openPicture: () -> Unit,
    myEmail: String?,
    setMyEmail: (String) -> Unit,
    myGender: Int,
    setMyGender: (Int) -> Unit,
) {
    var editingEmail by remember { mutableStateOf(false) }
    var shownEmail by remember(myEmail) { mutableStateOf(myEmail) }
    SettingsScaffold(stringResource(R.string.settings_profile_title), back) {
        Spacer(Modifier.padding(top = 8.dp))
        SettingsCard {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = openPicture).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                com.chencohen.ptt.ui.contacts.Avatar("", 56.dp, name = user ?: "?")
                Column(Modifier.padding(start = 14.dp)) {
                    Text(stringResource(R.string.settings_picture_title), color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
                    Text(stringResource(R.string.settings_picture_body), color = LibraryColors.Muted, style = LibraryType.Caption)
                }
            }
            RowDivider()
            InfoRow(stringResource(R.string.settings_my_email), shownEmail ?: stringResource(R.string.settings_my_email_none), onClick = { editingEmail = true })
            RowDivider()
            var gender by remember(myGender) { mutableIntStateOf(myGender) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(stringResource(R.string.profile_gender_title), color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
                Text(stringResource(R.string.profile_gender_body), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(bottom = 8.dp))
                GenderChoice(gender, { g ->
                    gender = g
                    setMyGender(g)
                })
            }
        }
    }
    if (editingEmail) {
        var text by remember { mutableStateOf(shownEmail.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editingEmail = false },
            title = { Text(stringResource(R.string.settings_my_email)) },
            text = {
                Column {
                    Text(stringResource(R.string.settings_my_email_body), style = LibraryType.Caption, color = LibraryColors.Muted)
                    OutlinedTextField(
                        value = text, onValueChange = { text = it.take(254) }, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Email),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    setMyEmail(text)
                    shownEmail = text.trim().ifBlank { null }
                    editingEmail = false
                }) { Text(stringResource(R.string.contact_rename_save)) }
            },
            dismissButton = {
                TextButton(onClick = { editingEmail = false }) { Text(stringResource(R.string.contact_rename_cancel)) }
            },
        )
    }
}
