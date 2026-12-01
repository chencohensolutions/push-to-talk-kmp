package com.chencohen.ptt.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import com.chencohen.ptt.ui.style.LibraryTheme

/**
 * The app's colors: Journal's library palette, light or dark with the system (no wallpaper colors), so enrollment,
 * Chats and Settings look alike (docs/screens/style.md).
 *
 * Every window's root goes through here, so this is also where Compose test tags are made visible to uiautomator as
 * resource ids (docs/emulator-driving.md): a dump then shows `chat-push`, `live-pill-joined`, ... without a screenshot.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun TalkTheme(content: @Composable () -> Unit) = LibraryTheme {
    Box(Modifier.semantics { testTagsAsResourceId = true }) { content() }
}
