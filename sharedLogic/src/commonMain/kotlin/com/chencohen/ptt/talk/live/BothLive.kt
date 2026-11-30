package com.chencohen.ptt.talk.live

import com.chencohen.ptt.calls.CallPhase
import com.chencohen.ptt.calls.CallUi

/**
 * Both live in a chat, and what becomes of it (2026-11-25, hen: "how to make it a video call?"; refactor step 7: the
 * rules the chat screen and home held themselves after step 6).
 */
object BothLive {
    /** "Both live becomes a call" (the chat's setting): the room turns into the call after this long both live. */
    const val AUTO_CALL_MS = 10_000L

    /**
     * I'm live in [live]'s chat (pushing, or hands-free) and so is someone else: one to one ([group] false) they talk
     * to me there (the one on screen, a muted chat's too), or, in any chat, someone waits live for me ([liveWaiting],
     * their "I'm live, waiting for you"). The chat offers Make it a call then, and the setting makes it one.
     */
    fun of(live: ChatLive, group: Boolean, liveWaiting: Set<String>): Boolean =
        (live.meHandsFree || live.mine != null) && ((!group && live.onScreen != null) || liveWaiting.isNotEmpty())

    /**
     * A video call ringing from a chat where I'm hands-free is the other side making our live talk a call (their Make
     * it a call, or the setting): taken at once, on the call screen (2026-11-26, hen: a push turned into a call opens
     * the call screen). Before, home took it only while the chat's screen had said it was hands-free there.
     */
    fun takesAtOnce(call: CallUi?, view: LiveView): Boolean =
        call != null && call.incoming && call.video && call.phase == CallPhase.RINGING && view.chat(call.chat).meHandsFree
}
