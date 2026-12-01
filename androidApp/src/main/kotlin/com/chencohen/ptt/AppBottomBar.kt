package com.chencohen.ptt

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * Where the app's own Talk / Chats / Calls tab bar is on the screen while the app is in front (2026-12-01, hen: the
 * floating row must never cover it): its top edge in screen pixels, -1 when it isn't there (another page, or the app in the
 * back). The floating window keeps the videos above it (FloatScreen.appBarTop; FloatDock.videosAt).
 */
internal object AppBottomBar {
    @kotlin.concurrent.Volatile var top: Float = -1f
}

/** Reports the bar this modifier is on to [AppBottomBar] while it is on screen and the app in front. */
@Composable
internal fun Modifier.reportsAppBottomBar(): Modifier {
    val last = remember { floatArrayOf(-1f) }
    DisposableEffect(Unit) { onDispose { AppBottomBar.top = -1f } }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { AppBottomBar.top = -1f }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { AppBottomBar.top = last[0] }
    return this.onGloballyPositioned { c ->
        last[0] = c.localToScreen(androidx.compose.ui.geometry.Offset.Zero).y
        AppBottomBar.top = last[0]
    }
}
