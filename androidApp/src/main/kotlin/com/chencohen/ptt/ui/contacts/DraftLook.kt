package com.chencohen.ptt.ui.contacts

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * How I write in a chat, on this phone (2026-12-21, hen: "make it togglable. the old way we used the textbox, like in
 * main. and the new way."): [bubble] on, the new way: one bar (the Write pill, Push in the middle) and my draft as a
 * bubble at the chat's end while I write; off, the old way: the writing box under the chat, typed in where it is, and
 * the Push row under it. The chat's options, "This phone", "Bubble" (`chat-options-draft-bubble`). Off by default (hen, 2026-12-22).
 * Kept in PttSettings (`draftBubble`); which a surface shows: [com.chencohen.ptt.messaging.WritingWay].
 */
internal object DraftLook {
    var bubble by mutableStateOf(false)
        private set

    fun load(context: Context) {
        bubble = com.chencohen.ptt.draftBubble(context)
    }

    fun set(context: Context, on: Boolean) {
        bubble = on
        com.chencohen.ptt.setDraftBubble(context, on)
    }
}
