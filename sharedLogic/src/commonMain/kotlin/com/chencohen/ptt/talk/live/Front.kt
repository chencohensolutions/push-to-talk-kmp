package com.chencohen.ptt.talk.live

// What is on screen, in shared code (2026-11-30, refactor step 3, D8): every surface says which chat it shows
// (Showing) and the app says whether it is in front (AppFront); the store keeps one Front, and the floating window,
// the notification, the rooms and "is this chat in front" all read it. Before, nine places each worked it out
// (Messaging.foreground, openChat, hereFrom, chatInFront, LiveTalk.onScreen, MainActivity.onScreen, TalkPlaying's,
// TalkReadyService's, QuickReplyWindow.showing), and the floating window was told by hand a moment later (P3).

/** A surface that shows a chat. */
enum class Surface {
    /** A chat's own screen in the app. */
    CHAT,

    /** The Talk tab's chosen chat. */
    TALK_TAB,

    /** The floating chat (a window over other apps): it draws its live row in the floating window's top row. */
    FLOATING_CHAT,

    /** The live talk full screen. */
    FULL_SCREEN,
}

/** What the screens say about what is on screen (and nothing else: no screen asks another what it shows). */
sealed interface FrontEvent {
    /** The app's own screen is in front ([on]) or went to the back. */
    data class AppFront(val on: Boolean) : FrontEvent

    /** [surface] shows [chat] now (null: none, or it closed). */
    data class Showing(val surface: Surface, val chat: String?) : FrontEvent

    /** The lock view ([LockWake]) covers the app ([on]) or went. */
    data class LockView(val on: Boolean) : FrontEvent
}

/**
 * What is on screen: whether the app is in front ([appOn]), and the chat each surface shows ([shown]). While the lock
 * view covers the app ([lockView]) no chat counts as on screen, so the floating window draws the push.
 */
data class Front(val appOn: Boolean = false, val shown: Map<Surface, String> = emptyMap(), val lockView: Boolean = false) {
    fun with(event: FrontEvent): Front = when (event) {
        is FrontEvent.AppFront -> copy(appOn = event.on)
        is FrontEvent.Showing -> copy(shown = if (event.chat == null) shown - event.surface else shown + (event.surface to event.chat))
        is FrontEvent.LockView -> copy(lockView = event.on)
    }

    /** The chat the app's screen shows while it is in front: the chat open, else the Talk tab's (Messaging.chatInFront). */
    val chatInFront: String? get() = if (appOn && !lockView) shown[Surface.CHAT] ?: shown[Surface.TALK_TAB] else null

    /**
     * A screen of the app with its own live row and buttons is in front (full screen, a chat, or the Talk tab): the
     * floating window shows nothing over it; the chat's row shows the other chats' pills instead (2026-11-30, hen: the
     * floating bar sat over the open chat's Talk button and took its touches; the Talk tab, hen's "A": its chosen
     * chat's live row at its bottom, the other chats' pills in it, so no floating bar over it for any chat).
     */
    val chatScreen: String? get() = if (appOn && !lockView) shown[Surface.FULL_SCREEN] ?: shown[Surface.CHAT] ?: shown[Surface.TALK_TAB] else null

    /** The floating chat's chat, while it shows. */
    val floatingChat: String? get() = if (lockView) null else shown[Surface.FLOATING_CHAT]

    /** [chat] is on the app's screen now (its own buttons and row are there). */
    fun onScreen(chat: String): Boolean = chat == chatInFront || chat == chatScreen
}
