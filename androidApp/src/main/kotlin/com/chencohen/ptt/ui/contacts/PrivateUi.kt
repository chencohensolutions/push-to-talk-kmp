package com.chencohen.ptt.ui.contacts

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType

// Private messages on the screen (2026-12-22, hen: "a private message is hidden in chat and will be visible only after
// fingerprint or pin"; docs/screens/conversation.md, "Private messages"). What is covered, and until when, is
// PrivateMessages' and Messaging's; here are its look and the phone's own unlock.

/**
 * Asks for the phone's own unlock (fingerprint, face, or its PIN, pattern or password), then [opened]. A phone with no
 * screen lock has nothing to ask for: [noLock], and nothing opens. Turned down, nothing happens.
 */
internal fun askToOpenPrivate(context: Context, opened: () -> Unit, noLock: () -> Unit) {
    if (context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure != true) return noLock()
    val prompt = BiometricPrompt.Builder(context)
        .setTitle(context.getString(R.string.chat_private_open))
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        // A face that is recognised is enough, with no button to press after it.
        .setConfirmationRequired(false)
        .build()
    prompt.authenticate(
        CancellationSignal(), context.mainExecutor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = opened()
        },
    )
}

/** While private messages are open ([on]) the app's window can't be captured, and the recent apps show it blank. */
@Composable
internal fun NoCaptures(on: Boolean) {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window, on) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (on) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

/** Faint diagonal stripes of [ink]: something is covered here. Drawn over what is under it, cut by the clip around it. */
internal fun Modifier.privateStripes(ink: Color): Modifier = drawBehind {
    val step = 7.dp.toPx()
    val stripe = ink.copy(alpha = 0.09f)
    drawRect(
        Brush.linearGradient(
            0f to stripe, 0.5f to stripe, 0.5f to Color.Transparent, 1f to Color.Transparent,
            start = Offset.Zero, end = Offset(step, step), tileMode = TileMode.Repeated,
        ),
    )
}

/** What a covered message says: the crossed eye and "Private message", the same size whatever is under it. */
@Composable
internal fun CoveredLine(ink: Color) {
    Row(
        Modifier.heightIn(min = 24.dp).testTag("chat-private-covered"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(LibraryIcons.EyeOff, null, tint = ink, modifier = Modifier.size(18.dp))
        Text(stringResource(R.string.chat_private_message), color = ink, style = LibraryType.Message, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The small crossed eye by the time of a private message that is open now. */
@Composable
internal fun PrivateMark(ink: Color, modifier: Modifier = Modifier) =
    Icon(LibraryIcons.EyeOff, stringResource(R.string.chat_private_message), tint = ink, modifier = modifier.size(12.dp))

/** [touched] at a touch anywhere inside, at most once every few seconds; the touch itself goes on as if nobody looked. */
internal fun Modifier.onTouched(key: Any?, touched: () -> Unit): Modifier = pointerInput(key) {
    awaitPointerEventScope {
        var last = 0L
        while (true) {
            val at = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull()?.uptimeMillis ?: continue
            if (last == 0L || at - last > 3_000) {
                last = at
                touched()
            }
        }
    }
}
