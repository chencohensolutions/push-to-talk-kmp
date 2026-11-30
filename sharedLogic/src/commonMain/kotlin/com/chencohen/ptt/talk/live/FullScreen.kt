package com.chencohen.ptt.talk.live

import com.chencohen.ptt.calls.CallPhase
import com.chencohen.ptt.calls.CallUi

/**
 * The live talk full screen open on [chat] (2026-11-27, hen: "Full screen is enough"; refactor step 6: it was the
 * app's own `LiveFull`): opened from the floating window ([fromFloating]) or from the chat, at [openedAt] (this
 * phone's clock). Kept in the store (MessagingState.fullScreen), which says Showing(FULL_SCREEN) for it.
 */
data class FullScreenOpen(val chat: String, val fromFloating: Boolean, val openedAt: Long)

/**
 * Full screen as a view of a hands-free run (refactor step 6): the call screen draws my run in the chat as a call
 * (no call is dialled, nothing rings, the other phone is told nothing), and what each of its buttons does is decided
 * here, not in the screen. My microphone on there is my hands-free run in the chat (PushRuns renews it); off, my
 * sending there stops; paused for a push elsewhere, it shows muted.
 */
object FullScreen {
    /**
     * Full screen opens with [run] in its chat: a press of mine still held goes on there hands-free, as it was (voice,
     * or video with the camera: 2026-11-27, hen: "when transmitting my camera or only voice and entering full screen my
     * camera or microphone should stay on"). Null: nothing to lock (none, already hands-free, paused or refused).
     */
    fun lockAtOpen(run: MyRun?): LockKind? {
        if (run == null || run.handsFree || run.state == PushState.PAUSED || run.state == PushState.REFUSED) return null
        return if (run.video) LockKind.VIDEO else LockKind.VOICE
    }

    /** My microphone is on there: my hands-free run in its chat goes on (not paused for a push elsewhere). */
    fun microphone(live: ChatLive): Boolean = live.mine?.handsFree == true

    /** My camera is on there: that run is on video. */
    fun camera(live: ChatLive): Boolean = microphone(live) && live.mine?.mode == PushMode.HANDS_FREE_VIDEO

    /**
     * The microphone ([microphone]) and camera ([camera]) asked for there, as events for my push: on, my run there
     * goes hands-free (a running one switched between voice and video, the same run); off, my sending there stops.
     */
    fun media(chat: String, run: MyRun?, microphone: Boolean, camera: Boolean): List<PushEvent> = when {
        !microphone -> listOf(PushEvent.Stop(chat))
        run?.handsFree == true && run.state != PushState.PAUSED -> listOf(PushEvent.Lock(if (camera) LockKind.VIDEO else LockKind.VOICE))
        else -> listOf(PushEvent.PushDown(chat, camera), PushEvent.Lock(if (camera) LockKind.VIDEO else LockKind.VOICE))
    }

    /**
     * Leaving it (Back, the chevron, or the app going to the back): back to the floating window with the run as it is
     * when it came from there and the floating window can show (2026-11-29, hen: "the floating window should appear
     * with the call staying on"); otherwise back to the chat, my sending there ending first.
     */
    fun keepsRun(open: FullScreenOpen, floatingAllowed: Boolean): Boolean = open.fromFloating && floatingAllowed

    /** Where Hang up goes afterwards: back to where full screen came from. */
    enum class After {
        /** The app to the back: the floating window shows the chat again ("Dana hung up", Push and End call as left). */
        TO_BACK,

        /** The chat it came from (or the chat, the floating window being off). */
        CHAT,
    }

    /**
     * Hang up there is the floating bar's End call (D16, hen's decision 7, and 2026-11-30, hen: "end call, no mute"):
     * Talk.endCall in its chat (mine ends, the room is left, they are told; nobody muted), then full screen closes
     * back to where it came from, as the bar leaves me where I was. Before, it opened the chat whatever it came from.
     */
    fun afterHangUp(open: FullScreenOpen, floatingAllowed: Boolean): After =
        if (open.fromFloating && floatingAllowed) After.TO_BACK else After.CHAT

    /**
     * What the call screen draws ([CallUi], as for a call): the chat, me as the caller, on, video; its time the chat's
     * call time (TalkUiState.callSince) while a hands-free call is on, else from when it opened; the others those whose
     * pictures arrive ([theirs], by user), else the chat; my microphone and camera as [microphone] and [camera] say.
     */
    fun view(open: FullScreenOpen, live: ChatLive, me: String, theirs: List<String>, ownAspect: Float): CallUi {
        val since = live.callSince ?: open.openedAt
        return CallUi(
            id = "live:${open.chat}", chat = open.chat, caller = me, incoming = false, video = true, phase = CallPhase.ACTIVE,
            startedAt = since, connectedAt = since,
            others = theirs.distinct().ifEmpty { listOf(open.chat) },
            microphone = microphone(live), camera = camera(live),
            ownAspect = ownAspect,
        )
    }
}
