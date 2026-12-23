package com.chencohen.ptt.talk.live

import kotlin.math.abs

/**
 * Push with two halves, the chat's screen, the Talk screen (2026-12-23) and the floating chat alike: a capsule on both sides of Push, the camera
 * (hands-free video) in its left half and the lock (hands-free voice) in its right half, on the screen's left and
 * right in either language (the row is laid out left to right).
 *
 * 2026-12-21: first the floating chat's one half (hen chose A of docs/screens/mocks/floating-video-switch, "microphone
 * with a camera half"; "when window is small height while handsfree, swiping the mic up it is not clear where the
 * camera icon is, its behind the ui"; then a hands-free lock half at rest, slide only). Then hen, of the chat's screen:
 * "i also want in chat screen to use the same push button ux, i want better swiping animation gesture. i want left side
 * of the button will be video, right side of the button will be hands free voice".
 *
 * - **At rest**: the camera on the left, the lock on the right ([Right.BELL] while someone can't hear). Hold Push: a
 *   plain push. Slide right onto the lock and let go: hands-free voice (urgent on the bell). Slide left onto the camera
 *   and let go: hands-free video. A tap on a half alone sends nothing ([Tap.HINT]), so a stray tap can't open the
 *   microphone.
 * - **Hands-free voice**: the teal microphone in the middle (a tap stops). The left half is the camera: a tap or a slide
 *   onto it turns my video on. The right half is the lock lit ([Right.ON]); a tap there does nothing.
 * - **Hands-free video**: the whole capsule teal ([Look.teal]); the left half is the camera off.
 * - **Silenced, paused or refused**: both halves dimmed, doing nothing.
 *
 * The motion ([travel], [near]): Push's circle goes with the thumb along the capsule, the half it nears grows and
 * brightens, the other fades; on the half (one buzz) it docks there, and springs back to the middle when let go.
 * The lock view keeps [PushOffer.CHAT]'s targets and [MuteGesture]'s slide up.
 */
object PushHalves {
    /** The left half: the camera. */
    enum class Left { CAMERA, CAMERA_OFF, DIM }

    /** The right half: the lock, the red bell while someone can't hear, the lock lit while hands-free. */
    enum class Right { LOCK, BELL, ON, DIM }

    /** What a tap on a half alone does. */
    enum class Tap { HINT, CAMERA_ON, CAMERA_OFF, NOTHING }

    /** The two halves now; [handsFree]: I send hands-free (the teal microphone is in the middle). */
    data class Look(val left: Left, val right: Right, val handsFree: Boolean) {
        /** The whole capsule is teal: my camera is on. */
        val teal: Boolean get() = left == Left.CAMERA_OFF
    }

    // Compact (2026-12-21, hen of the mock: "the button sliding area should be smaller").

    /** How wide each half is beside Push (dp). */
    const val HALF_DP: Float = 36f

    /** Push's circle stands out of the capsule by this, above and below (dp): the capsule is Push less twice this. */
    const val INSET_DP: Float = 4f

    /** The halves' glyphs (dp). */
    const val GLYPH_DP: Float = 20f

    /** A half takes taps at least this tall (dp), beyond the capsule if it is lower. */
    const val TAP_MIN_DP: Float = 44f

    /** The gap ring around Push on the capsule, in the background's own colour (dp). */
    const val RING_DP: Float = 2f

    /** A slide this far toward a half (dp, from where the finger went down) reaches it. */
    const val REACH_DP: Float = 30f

    /**
     * Once on a half, the finger leaves it only this much nearer (dp): at the edge it doesn't light and go out every
     * frame (2026-12-21, hen on the S25: "it flicker when dragging").
     */
    const val LEAVE_DP: Float = 8f

    /** How long the hint after a tap on a half stays (ms). */
    const val HINT_MS: Long = 2_000L

    /** Past a half's middle the circle goes this much of the finger's way (a rubber band)... */
    const val RUBBER: Float = 0.25f

    /** ...and never further than this past it (dp). */
    const val RUBBER_MAX_DP: Float = 12f

    /** The half being neared grows to this. */
    const val GROW: Float = 0.15f

    /** The other half fades to this. */
    const val FADE: Float = 0.4f

    /** Push's targets: the lock (video) on the left, the side target (voice, or the bell) on the right. */
    val PUSH: PushOffer = PushOffer(PushAxes(-1f, 0f, 1f, 0f, false), sides = true, video = true, sideDp = REACH_DP, lockDp = REACH_DP, leaveDp = LEAVE_DP)

    /** Hands-free, the microphone's slide: the camera, on or off, is the left half. */
    fun mute(): MuteGesture = MuteGesture(PushAxes(-1f, 0f, -1f, 0f, false), REACH_DP, LEAVE_DP)

    /**
     * The halves now. [mine]: what a slide on my hands-free microphone offers ([MuteGesture.offerFor]; null while I
     * don't send hands-free, or it is paused, refused or a call carries it); [silenced]: the chat is silenced (Push is
     * grey); [cantHear]: someone in the chat can't hear a push now.
     */
    fun of(handsFree: Boolean, mine: MuteGesture.Target?, silenced: Boolean, cantHear: Boolean): Look = when {
        handsFree && mine == MuteGesture.Target.CAMERA_ON -> Look(Left.CAMERA, Right.ON, true)
        handsFree && mine == MuteGesture.Target.CAMERA_OFF -> Look(Left.CAMERA_OFF, Right.ON, true)
        handsFree -> Look(Left.DIM, Right.DIM, true)
        silenced -> Look(Left.DIM, Right.DIM, false)
        else -> Look(Left.CAMERA, if (cantHear) Right.BELL else Right.LOCK, false)
    }

    /** A tap on the left half alone. */
    fun tapLeft(look: Look): Tap = when (look.left) {
        Left.CAMERA -> if (look.handsFree) Tap.CAMERA_ON else Tap.HINT
        Left.CAMERA_OFF -> Tap.CAMERA_OFF
        Left.DIM -> Tap.NOTHING
    }

    /** A tap on the right half alone. */
    fun tapRight(look: Look): Tap = when (look.right) {
        Right.LOCK, Right.BELL -> Tap.HINT
        Right.ON, Right.DIM -> Tap.NOTHING
    }

    /** Where a half's middle is from Push's middle (dp), for Push [pushDp] wide. */
    fun centre(pushDp: Float): Float = pushDp / 2 + HALF_DP / 2

    /**
     * Where Push's circle is drawn (dp from the middle, right positive) with the finger [dx] dp along from where it went
     * down: with the finger up to the half's middle ([centre]), then a rubber band; only toward a half that takes a
     * slide ([left], [right]); on a half reached ([docked]) at its middle at least. Up and down are not followed.
     * [dx] is the finger's own way on the screen from where it went down (physical left and right, the same in either
     * language), never read from the moving circle: read there, each move took back part of the last and the circle
     * shook under the thumb (2026-12-21, hen: "it flicker when dragging").
     */
    fun travel(dx: Float, centre: Float, left: Boolean, right: Boolean, docked: Boolean): Float {
        if ((dx < 0f && !left) || (dx > 0f && !right) || dx == 0f) return 0f
        val far = abs(dx)
        val along = if (far <= centre) far else centre + minOf(RUBBER * (far - centre), RUBBER_MAX_DP)
        val drawn = if (docked) maxOf(along, centre) else along
        return if (dx < 0f) -drawn else drawn
    }

    /** How near a half the finger is, 0 to 1 (1 once reached), from how far toward it it went (dp). */
    fun near(toward: Float, reached: Boolean): Float = if (reached) 1f else (toward / REACH_DP).coerceIn(0f, 0.99f)

    /** A half's size as the finger nears it ([near], 0 to 1). */
    fun scale(near: Float): Float = 1f + GROW * near.coerceIn(0f, 1f)

    /** The other half's alpha while the finger nears one ([near], 0 to 1). */
    fun otherAlpha(near: Float): Float = 1f - (1f - FADE) * near.coerceIn(0f, 1f)
}
