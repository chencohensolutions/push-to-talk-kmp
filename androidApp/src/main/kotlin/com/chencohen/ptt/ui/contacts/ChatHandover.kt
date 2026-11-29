package com.chencohen.ptt.ui.contacts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp

/**
 * The floating chat growing into the app's chat, and back (2026-11-26, hen: "the navigation from floating to chat
 * screen should feel seamless, an expanding transformation"). The floating window grows over the whole screen showing
 * the chat as the app does; the app opens under it, unseen, and says here when its chat is drawn; only then the window
 * goes. What the two must agree on, so nothing moves at that moment, goes through here.
 */
internal object ChatHandover {
    /** [chat] is handed to the app with [draft] written in the window, at [at] (which tells one handing from the next). */
    data class Landing(val chat: String, val draft: String, val at: Long, val write: Boolean = false)

    /**
     * The chat the floating window hands to the app now: the app's chat comes up as the window shows it (at its end,
     * the keyboard away, the same words in the draft). The app's chat takes it once (and only while it is fresh: a
     * handing that never arrived isn't taken by a chat opened later).
     */
    val landing = mutableStateOf<Landing?>(null)

    /** The app's chat is on the screen, drawn (MainActivity): the floating window may go. */
    var onLanded: ((String) -> Unit)? = null

    /** The app left the screen (MainActivity.onStop): the window covering it may shrink back to floating. */
    var onLeft: (() -> Unit)? = null
}

/**
 * A chat opening over the page under it, and leaving (2026-11-29, hen: "the transition exit and enter the chat should
 * feel seamless"): one clock for everything that moves. The chat is one layer (header, messages and bottom together)
 * that fades in while it comes up a little, the page under it stays drawn and draws back a little, and Back (the
 * button, the header's arrow, the swipe) runs the same clock down before the chat is taken off the stack. HomeApp
 * runs it; the chat reads it (LocalChatMove) for the Talk tab's row rising into its header.
 */
internal class ChatMove {
    /** 0: only the page under the chat; 1: only the chat. Read where things are drawn, not where they are built. */
    var shown by mutableFloatStateOf(1f)

    /** Back was asked: the clock runs down, then the chat goes. */
    var closing by mutableStateOf(false)

    /** Coming, leaving or swiped: the page under the chat is on screen too. It is built one frame before the clock starts. */
    var moving by mutableStateOf(false)

    /** A Back swipe in progress moves the clock itself. */
    var dragging by mutableStateOf(false)

    /** Opened from the Talk tab's row (TalkTabMove): no rise or drawing back of whole layers: its parts move from the tab's. */
    var fromRow by mutableStateOf(false)

    // What the last frame built (HomeApp): the chat's page, the page shown, and whether anything was built yet.
    var chat: String? = null
    var page: String? = null
    var first = true

    /** The next chat is there at once (opened from outside the app). */
    var snapNext = false

    companion object {
        /** About 300 ms with an ease, as every move (docs/screens/style.md, "Motion"). */
        const val MS = 300
        /** How far the chat comes up as it fades in. */
        val RISE = 28.dp
        /** How much the page under it draws back (of its size). */
        const val RECEDE = 0.04f
        /** The part of the move by which the chat is whole (not seen through); the rest it only comes up. */
        const val WHOLE = 0.6f
        /** How far a full Back swipe draws the move back, before it is let go. */
        const val SWIPE = 0.5f
    }
}

/** The move of the chat being built, in the app's chat page only (not the Talk tab's stage or the floating window). */
internal val LocalChatMove = androidx.compose.runtime.staticCompositionLocalOf<ChatMove?> { null }

/**
 * The Talk tab opening a chat (2026-11-26, hen picked option A of docs/screens/mocks/talk-live-list-review.png): where
 * each Quick talk row is on the screen, and the one about to open, so the chat comes up from it: the row rises into
 * the header, the messages come in, the bottom comes down from the tab's bottom to its own, and Back goes the same way. All of it on the chat's one
 * move (ChatMove; 2026-11-29), over the tab, which stays drawn under it.
 */
internal object TalkTabMove {
    /** Each row's top, in window pixels, as last laid out. */
    val rowTops = mutableMapOf<String, Float>()
    /** The bottom edge of the tab's own writing bubble and buttons, in window pixels: the chat's bottom starts there. */
    var bottomEdge = 0f
    private var pending: Pair<String, Float>? = null

    fun go(chat: String) {
        pending = rowTops[chat]?.let { chat to it }
    }

    /** [chat] is about to open from its row (asked before it is taken). */
    fun waits(chat: String): Boolean = pending?.first == chat

    /** The row's top for [chat] when it is the chat about to open (once). */
    fun take(chat: String): Float? = pending?.takeIf { it.first == chat }?.second.also { pending = null }
}
