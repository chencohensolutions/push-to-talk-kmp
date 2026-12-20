package com.chencohen.ptt.talk.live

import kotlin.math.abs

/**
 * The floating chat's two-part Push: a capsule beside Push that always holds the next step up.
 * 2026-12-21: hen chose A of docs/screens/mocks/floating-video-switch, "microphone with a camera half". hen's words:
 * "when window is small height while handsfree, swiping the mic up it is not clear where the camera icon is, its behind
 * the ui". hen then added a hands-free half at rest, slide only.
 *
 * - **At rest**: Push with a [Half.LOCK] half. Holding Push, sliding sideways onto it and letting go there locks the push
 *   hands-free. A tap on the half alone starts nothing and only shows a hint ([Tap.HINT]), so a stray tap can't open
 *   the microphone.
 * - **Hands-free voice**: the teal microphone with a [Half.CAMERA_ON] half. A tap or a slide onto it turns my video on.
 * - **Hands-free video**: [Half.CAMERA_OFF], the whole capsule teal. A tap or a slide turns the camera off and voice
 *   goes on.
 * - **Silenced**: [Half.DIM], dimmed and doing nothing. **Paused or refused** hands-free: the same.
 *
 * The half lies toward the row's inside, toward Hang up: on the screen's right in either language, since the row is
 * laid out left to right. Only the floating chat has it. The chat's screen, the Talk tab and the lock view keep
 * [MuteGesture]'s slide with its targets above and to the left.
 */
object FloatingHalf {
    /** What the half beside Push is now. */
    enum class Half { LOCK, CAMERA_ON, CAMERA_OFF, DIM }

    /** What a tap on the half alone does. */
    enum class Tap { HINT, CAMERA_ON, CAMERA_OFF, NOTHING }

    /** How much the capsule adds beside Push (dp). */
    const val WIDTH_DP: Float = 52f

    /** The gap ring around Push on the capsule, in the drawer's own colour (dp). */
    const val RING_DP: Float = 2f

    /** A slide this far toward the half (dp, from where the finger went down on Push) reaches it. */
    const val REACH_DP: Float = 44f

    /** How long the hint after a tap on the lock half stays (ms). */
    const val HINT_MS: Long = 2_000L

    /** Push's targets here: the side target is the half (sideways), and there is no slide up to video. */
    val PUSH: PushOffer = PushOffer(PushAxes(0f, -1f, 1f, 0f, false), sides = true, video = false, sideDp = REACH_DP)

    /** Hands-free, the microphone's slide: both camera targets lie on the half. */
    fun mute(): MuteGesture = MuteGesture(PushAxes(1f, 0f, 1f, 0f, false), REACH_DP)

    /**
     * The half now. [mine]: what a slide on my hands-free microphone offers ([MuteGesture.offerFor]; null while I don't
     * send hands-free, or it is paused, refused or a call carries it); [handsFree]: I send hands-free;
     * [silenced]: the chat is silenced (Push is grey).
     */
    fun of(handsFree: Boolean, mine: MuteGesture.Target?, silenced: Boolean): Half = when {
        handsFree && mine == MuteGesture.Target.CAMERA_ON -> Half.CAMERA_ON
        handsFree && mine == MuteGesture.Target.CAMERA_OFF -> Half.CAMERA_OFF
        handsFree -> Half.DIM
        silenced -> Half.DIM
        else -> Half.LOCK
    }

    /** A tap on the half alone. */
    fun tap(half: Half): Tap = when (half) {
        Half.LOCK -> Tap.HINT
        Half.CAMERA_ON -> Tap.CAMERA_ON
        Half.CAMERA_OFF -> Tap.CAMERA_OFF
        Half.DIM -> Tap.NOTHING
    }

    /** The whole capsule is teal: my camera is on. */
    fun teal(half: Half): Boolean = half == Half.CAMERA_OFF

    /** The finger, [dx] and [dy] dp from where it went down on Push, is over the half (to light it under the thumb). */
    fun over(dx: Float, dy: Float): Boolean = dx >= REACH_DP && dx >= abs(dy)
}
