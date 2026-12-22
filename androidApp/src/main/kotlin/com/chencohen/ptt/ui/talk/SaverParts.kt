package com.chencohen.ptt.ui.talk

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.Gendered
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.BatterySaver
import com.chencohen.ptt.messaging.ChatSaving
import com.chencohen.ptt.messaging.SaverRules
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.ui.style.PrimaryButton
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.TextAction

// Saving battery (2026-12-22, hen chose "A: note above the text box", project files battery-saver/; the rules are
// sharedLogic's BatterySaver.kt): what a chat shows of who saves theirs, and this phone's own card and settings.

/** The open chat's savers, how each is named, and Connect anyway; null where it isn't shown (the floating chat). */
internal class ChatSavingUi(val saving: ChatSaving, val group: Boolean, val nameOf: (String) -> String, val connect: () -> Unit)

internal val LocalChatSaving = compositionLocalOf<ChatSavingUi?> { null }

/** The header's line in place of their battery: "Saving battery" in amber, or teal once I connected them; null: neither. */
@Composable
internal fun SavingLine(user: String, ui: ChatSavingUi) {
    val waits = ui.saving.waiting.isNotEmpty()
    if (!waits) {
        Text(stringResource(R.string.saver_connected), color = com.chencohen.ptt.ui.style.IconLive, style = LibraryType.Caption, maxLines = 1, modifier = Modifier.testTag("header-saver-connected"))
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("header-saving")) {
        BatteryGlyph(SaverRules.START, LibraryColors.Warning, 16.dp)
        Spacer(Modifier.width(5.dp))
        Text(com.chencohen.ptt.genderedString(R.string.saver_line, user), color = LibraryColors.Warning, style = LibraryType.Caption, maxLines = 1)
    }
}

/**
 * The note over the writing box while someone here saves battery: what becomes of my talk, and Connect anyway, which
 * asks once. Gone while they are connected.
 */
@Composable
internal fun SaverNote(shown: Boolean) {
    val ui = LocalChatSaving.current
    val waiting = ui?.saving?.waiting.orEmpty()
    var asking by remember { mutableStateOf(false) }
    // The words it had, kept while it goes.
    val last = remember { arrayOf(ui) }
    if (ui != null && waiting.isNotEmpty()) last[0] = ui
    AnimatedVisibility(
        shown && waiting.isNotEmpty(),
        enter = fadeIn(tween(220)) + expandVertically(tween(220)),
        exit = fadeOut(tween(180)) + shrinkVertically(tween(180)),
    ) {
        val now = last[0] ?: return@AnimatedVisibility
        val context = LocalContext.current
        val who = now.saving.waiting
        // Those who disconnected again are said so, once nobody else is left to connect.
        val stayed = !now.saving.canConnect && now.saving.stayed.isNotEmpty()
        val names = androidx.core.text.BidiFormatter.getInstance().let { bidi -> joinNames(who.map { bidi.unicodeWrap(now.nameOf(it)) }) }
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp).testTag("saver-note")
                .background(LibraryColors.Raised, LibraryShapes.Card)
                .border(1.dp, LibraryColors.Warning.copy(alpha = 0.3f), LibraryShapes.Card)
                .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = if (now.saving.canConnect) 2.dp else 12.dp),
        ) {
            BatteryGlyph(SaverRules.START, LibraryColors.Warning, 22.dp, Modifier.padding(top = 5.dp))
            Column(Modifier.padding(start = 12.dp)) {
                Text(
                    Gendered.stringFor(context, if (stayed) R.string.saver_stayed else R.string.saver_title, who, names),
                    color = LibraryColors.OnBackground, style = LibraryType.RowTitle,
                )
                Text(Gendered.stringFor(context, R.string.saver_body, who), color = LibraryColors.Muted, style = LibraryType.Small)
                if (now.saving.canConnect) TextAction(
                    Gendered.stringFor(context, R.string.saver_connect, now.saving.savers), { asking = true },
                    // Its words in line with the ones above: the button's own padding is taken back.
                    Modifier.testTag("saver-connect").offset(x = (-12).dp),
                )
            }
        }
    }
    if (asking && ui != null && ui.saving.canConnect) ConnectSheet(ui) { asking = false }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ConnectSheet(ui: ChatSavingUi, close: () -> Unit) {
    val context = LocalContext.current
    val who = ui.saving.savers.filter { it !in ui.saving.stayed }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = close, containerColor = LibraryColors.Raised) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 20.dp).testTag("saver-sheet")) {
            Text(
                if (who.size == 1) stringResource(R.string.saver_ask_title, ui.nameOf(who.first())) else stringResource(R.string.saver_ask_title_several),
                color = LibraryColors.OnBackground, style = LibraryType.PageTitle,
            )
            Text(Gendered.stringFor(context, R.string.saver_ask_body, who), color = LibraryColors.OnBackground, style = LibraryType.Body, modifier = Modifier.padding(top = 8.dp))
            PrimaryButton(stringResource(R.string.saver_ask_yes), { close(); ui.connect() }, Modifier.fillMaxWidth().padding(top = 20.dp).testTag("saver-ask-connect"))
            TextAction(stringResource(R.string.saver_ask_no), close, Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp))
        }
    }
}

/** "Dana", "Dana and Yossi", "Dana, Yossi and Noa". */
@Composable
private fun joinNames(names: List<String>): String =
    if (names.size < 2) names.firstOrNull().orEmpty()
    else stringResource(R.string.saver_and, names.dropLast(1).joinToString(", "), names.last())

/** Home's card while this phone saves its battery: what that means, and Don't save this time. */
@Composable
internal fun OwnSaverCard(saver: BatterySaver, skip: () -> Unit) {
    // Not before the battery's first news.
    if (!saver.own || saver.percent < 0) return
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().testTag("home-saver")
            .background(LibraryColors.Raised, LibraryShapes.Card).padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BatteryGlyph(saver.percent, LibraryColors.Warning, 22.dp)
            Text(stringResource(R.string.saver_own_title), color = LibraryColors.OnBackground, style = LibraryType.RowTitle, modifier = Modifier.padding(start = 10.dp))
        }
        Text(stringResource(R.string.saver_own_body, saver.percent), color = LibraryColors.Muted, style = LibraryType.Body, modifier = Modifier.padding(top = 4.dp, end = 8.dp))
        TextAction(stringResource(R.string.saver_own_skip), skip, Modifier.testTag("home-saver-skip").offset(x = (-12).dp))
    }
}

/** Settings › Talk › Battery. */
@Composable
internal fun SaverSettings(settings: TalkSettings, change: (TalkSettings) -> Unit) {
    SectionTitle(stringResource(R.string.battery_title))
    SettingsCard {
        SwitchRow(stringResource(R.string.saver_setting), stringResource(R.string.saver_setting_body), settings.saveOwnBattery) {
            change(settings.copy(saveOwnBattery = it))
        }
        if (settings.saveOwnBattery) {
            RowDivider()
            SwitchRow(stringResource(R.string.saver_setting_connect), stringResource(R.string.saver_setting_connect_body), settings.connectAnyway) {
                change(settings.copy(connectAnyway = it))
            }
        }
    }
    PageNote(stringResource(R.string.saver_setting_note), top = 8)
}
