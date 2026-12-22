package com.chencohen.ptt.talk.live

/**
 * Push in their pill after they stopped, over other apps (2026-12-22, hen chose B of docs/screens/mocks/pill-push, "The
 * app's Push inside the pill"): the chat's own Push with its camera and lock halves ([PushHalves]), smaller, in Silence's
 * place. Where it is, and where my hands-free call goes around it once it was started here ([PillRun]): the capsule stays
 * under the thumb, the call's pill beside it, the videos' card under it.
 *
 * The frames are the call's own ([CallCard]): in Hebrew they are drawn mirrored, so "after" is the left there.
 */
object PillPush {
    /** Push's circle (dp): the chat's is 60. */
    const val PUSH_DP: Float = 48f

    /** The gap after their pill, and between the capsule and my call. */
    const val GAP_DP: Float = 10f

    /** The whole capsule's width: Push and its two halves. */
    const val WIDTH_DP: Float = PUSH_DP + 2 * PushHalves.HALF_DP

    /** The capsule after [pill], level with it. */
    fun beside(pill: LiveRect): LiveRect =
        LiveRect(pill.x + pill.w + GAP_DP, pill.y + (pill.h - PUSH_DP) / 2, WIDTH_DP, PUSH_DP, 0f)

    /** The same place once their pill is gone (my hands-free goes on from it): after where one pill alone stands. */
    fun standing(screen: CallCard.Screen): LiveRect =
        beside(CallCard.pushers(listOf(""), null, screen).getValue(""))

    /**
     * How far my call moves (dp, right and down) to stand clear of the [capsule]: its pill ([shell]) just before it, in
     * the same row, when it fits there and nobody's push pill hangs at its end ([pushers]); else all of it under it.
     */
    fun shift(shell: LiveRect?, pushers: Boolean, capsule: LiveRect): Pair<Float, Float> {
        val x = shell?.let { capsule.x - GAP_DP - it.w }
        return if (shell != null && !pushers && shell.h <= CallCard.PILL_H + 1f && x!! >= CallCard.MARGIN) (x - shell.x) to 0f
        else 0f to capsule.bottom + GAP_DP - (shell?.y ?: capsule.y)
    }
}

/**
 * My hands-free started from their pill's Push ([PillPush]): while it lasts the capsule stays, the teal microphone in its
 * middle (a tap stops). Not for hands-free started elsewhere, which only has the call's pill. One surface's main thread.
 */
class PillRun {
    /** The chat it goes to; null: none. */
    var chat: String? = null
        private set
    private var lockedAt = 0L
    private var seen = false

    /** Let go on a half, and the hands-free run isn't in the state yet. */
    val pending: Boolean get() = chat != null && !seen

    /** Let go on a half in [chat] at [now]. */
    fun locked(chat: String, now: Long) {
        this.chat = chat
        lockedAt = now
        seen = false
    }

    /** Stopped here. */
    fun stopped() {
        chat = null
        seen = false
    }

    /** The chat it goes to at [now]; [handsFree]: I am hands-free there. Over once that ended, or never came in [WAIT_MS]. */
    fun update(now: Long, handsFree: (String) -> Boolean): String? {
        val c = chat ?: return null
        if (handsFree(c)) seen = true
        else if (seen || now - lockedAt >= WAIT_MS) stopped()
        return chat
    }

    companion object {
        /** How long the run may take to begin. */
        const val WAIT_MS = 4_000L
    }
}
