package com.chencohen.ptt

import android.content.Context

/**
 * Silence beside Push (2026-12-01, hen), on every surface: [chat]'s 5-minute mute on, as any dismiss (TalkDismiss: its
 * talker is told when this chat tells them, urgent still comes through, what they push is saved), or off, as the
 * countdown's Undo. It only stops me hearing that chat: it ends no call and leaves my own sending alone.
 */
internal fun silence(context: Context, chat: String, on: Boolean) {
    val app = context.applicationContext as? TalkApp ?: return
    if (on) TalkDismiss.dismiss(app, chat, "silence") else TalkDismiss.undo(app, chat)
}
