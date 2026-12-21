package com.chencohen.ptt.talk.live

import kotlin.math.hypot
import kotlin.math.sqrt

// The Mute button's gesture while I send hands-free (2026-12-01, hen; docs/design.md, "Mute's slide"): beside
// PushGesture, and fed the same way (down, move in dp from where the finger went down, up, cancel, lost). A plain tap
// stops my sending as before; a slide switches the camera on or off, and my sending goes on.

/**
 * One press on Mute (Stop sending), as a state machine over the finger. Not thread-safe: one surface's main thread
 * feeds it. [axes]: where the targets lie, Push's own: the camera on where Push's video lock is (up on a screen's
 * Mute; toward the screen's inside on the floating bar) and the camera off where Push's side target is (left on the
 * screen in either language; up on a bar standing upright).
 *
 * - **A tap** (never past [SLOP_DP]): [Step.Stop], stop sending.
 * - **The target** is the one the run offers ([Target], [offerFor]): voice offers the camera on, video the camera off.
 *   Past [TARGET_DP] toward it, more along than across, it lights ([Step.Light], one buzz); sliding off it puts it
 *   out ([Step.Leave]). Only letting go on it switches ([Step.Camera]); letting go anywhere else after a slide changes
 *   nothing.
 * - **Toward the camera on**: past [WARM_DP] the camera warms ([Step.Warm]). Without the camera allowed, reaching the
 *   target says [Step.AskCamera] once per press and it never lights.
 * - **Cancel** (the system took the touch) and **lost** (the screen went off): nothing changes.
 */
class MuteGesture(private val axes: PushAxes, private val targetDp: Float = TARGET_DP, private val leaveDp: Float = 0f) {
    /** What a slide on Mute can do now. */
    enum class Target { CAMERA_ON, CAMERA_OFF }

    /** What the surface does now, in order. */
    sealed interface Step {
        /** A plain tap: stop sending. */
        data object Stop : Step

        /** The target was reached (one buzz); it is taken only if the finger lets go on it. */
        data object Light : Step

        /** The finger left the target without letting go. */
        data object Leave : Step

        /** Let go on the target: the camera [on] or off, my sending goes on (PushEvent.Lock VIDEO or VOICE). */
        data class Camera(val on: Boolean) : Step {
            val kind: LockKind get() = if (on) LockKind.VIDEO else LockKind.VOICE
        }

        /** The camera warms ([on]) as the slide to the camera starts, or may cool. */
        data class Warm(val on: Boolean) : Step

        /** The camera on was reached without the camera allowed: ask for it (once per press). */
        data object AskCamera : Step
    }

    /** A finger is on Mute. */
    var held: Boolean = false
        private set

    /** What this press's slide offers; null: only the tap. */
    var target: Target? = null
        private set

    /** The finger is on the target now (letting go here takes it). */
    var onTarget: Boolean = false
        private set

    /** The camera is warming for the slide. */
    var warm: Boolean = false
        private set

    private var along = 0f
    private var slid = false
    private var canCamera = false
    private var asked = false

    /** How near the target the finger is, 0 to 1; 1 while on it (the target fills with it). */
    val toTarget: Float get() = if (onTarget) 1f else (along / targetDp).coerceIn(0f, NEAR)

    /** The finger went down on Mute: [offer], what a slide can do; [canCamera]: the camera is allowed. */
    fun down(offer: Target?, canCamera: Boolean): List<Step> {
        reset()
        held = true
        target = offer
        this.canCamera = canCamera
        return emptyList()
    }

    /** The camera became allowed (or not) while held. */
    fun camera(allowed: Boolean) {
        canCamera = allowed
    }

    /**
     * What my run offers changed while held (it ended, it was paused, another surface switched the camera): this
     * press's slide is over, and its release does nothing.
     */
    fun offers(offer: Target?): List<Step> {
        if (!held || target == null || offer == target) return emptyList()
        val steps = ArrayList<Step>(2)
        if (onTarget) steps += Step.Leave
        if (warm) steps += Step.Warm(false)
        onTarget = false
        warm = false
        target = null
        along = 0f
        slid = true
        return steps
    }

    /** The finger is [dx], [dy] dp from where it went down (the screen's x right, y down). */
    fun move(dx: Float, dy: Float): List<Step> {
        if (!held) return emptyList()
        val far = hypot(dx, dy)
        if (far > SLOP_DP) slid = true
        val toward = target ?: return emptyList()
        val raw = if (toward == Target.CAMERA_ON) axes.lock(dx, dy) else axes.side(dx, dy)
        val across = sqrt((far * far - raw * raw).coerceAtLeast(0f))
        val heading = raw >= across
        along = if (heading) raw.coerceAtLeast(0f) else 0f
        val steps = ArrayList<Step>(2)
        if (toward == Target.CAMERA_ON) {
            val warming = along > WARM_DP
            if (warming != warm) {
                warm = warming
                steps += Step.Warm(warming)
            }
        }
        // Once on it, it is left only [leaveDp] nearer (PushHalves' hysteresis).
        var over = along >= targetDp - (if (onTarget) leaveDp else 0f)
        if (over && toward == Target.CAMERA_ON && !canCamera) {
            over = false
            if (!asked) {
                asked = true
                steps += Step.AskCamera
            }
        }
        if (over != onTarget) {
            onTarget = over
            steps += if (over) Step.Light else Step.Leave
        }
        return steps
    }

    /** The finger lifted. */
    fun up(): List<Step> {
        if (!held) return emptyList()
        val steps = ArrayList<Step>(2)
        val toward = target
        if (onTarget && toward != null) steps += Step.Camera(toward == Target.CAMERA_ON)
        else if (!slid) steps += Step.Stop
        if (warm) steps += Step.Warm(false)
        reset()
        return steps
    }

    /** The system took the touch away: nothing changes. */
    fun cancel(): List<Step> {
        val steps = if (warm) listOf<Step>(Step.Warm(false)) else emptyList()
        reset()
        return steps
    }

    /** The screen turned off while held: as [cancel]. */
    fun lost(): List<Step> = cancel()

    /** The surface let go of the press itself (it asked for the camera): back to rest, nothing said. */
    fun reset() {
        held = false
        target = null
        onTarget = false
        warm = false
        along = 0f
        slid = false
        asked = false
    }

    companion object {
        /** Toward the target this far (dp): it is reached (Push's own 72). */
        const val TARGET_DP: Float = PushGesture.LOCK_DP

        /** Toward the camera on past this (dp): the camera warms (Push's). */
        const val WARM_DP: Float = PushGesture.WARM_DP

        /** A finger that stays within this (dp) of where it went down is a tap. */
        const val SLOP_DP: Float = 16f

        /** How full a target gets while not on it. */
        private const val NEAR = 0.99f

        /**
         * What a slide on Mute offers for my run: [handsFree] with the microphone ([state] not paused or refused),
         * [video] as it goes now; [call]: a call carries the media, so no push switches. Null: only the tap.
         */
        fun offerFor(handsFree: Boolean, state: PushState?, video: Boolean, call: Boolean): Target? = when {
            !handsFree || call || state == null || state == PushState.PAUSED || state == PushState.REFUSED -> null
            video -> Target.CAMERA_OFF
            else -> Target.CAMERA_ON
        }
    }
}
