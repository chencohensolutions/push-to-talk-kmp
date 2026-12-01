package com.chencohen.ptt.ios

import com.chencohen.ptt.messaging.MessagingController
import com.chencohen.ptt.talk.live.PushGesture
import com.chencohen.ptt.talk.live.PushOffer

/**
 * The iPhone's Push in [chat]: the shared gesture (PushGesture; docs/design.md, "One Push gesture") with its steps
 * turned into the controller's events, so Swift feeds the finger and draws, nothing more. Voice only for now: hold to
 * talk, slide left onto the side target for hands-free voice (the urgent bell while someone can't hear), no slide up
 * to video (iOS has no video push yet). Each feeding call answers whether to buzz (the side target was reached).
 */
class IosPush(private val controller: MessagingController, private val chat: String) {
    private val gesture = PushGesture(PushOffer.VOICE_ONLY)

    /** The finger holds Push (the side target shows). */
    val held: Boolean get() = gesture.showsTargets

    /** How near the side target the finger is, 0 to 1; 1 once reached. */
    val toSide: Float get() = gesture.toSide

    /** The side target is the red bell (someone can't hear, or the press is urgent). */
    val bell: Boolean get() = gesture.bell

    /** This press is urgent now. */
    val urgent: Boolean get() = gesture.urgent

    /** The finger went down at [at] (ms), the microphone allowed; [cantHear]: someone in the chat can't hear now. */
    fun down(at: Long, cantHear: Boolean): Boolean = follow(gesture.down(at, cantHear, false))

    /** The finger is [dx], [dy] points from where it went down (x to the right, y down). */
    fun move(dx: Float, dy: Float, at: Long): Boolean = follow(gesture.move(dx, dy, at))

    /** Someone stopped hearing (or hears again) while it is held. */
    fun hearing(cantHear: Boolean): Boolean = follow(gesture.hearing(cantHear))

    fun up(at: Long): Boolean = follow(gesture.up(at))

    /** The system took the touch: as a lift. */
    fun cancel(at: Long): Boolean = follow(gesture.cancel(at))

    /** The app went to the background while held: let go, never hands-free. */
    fun lost(): Boolean = follow(gesture.lost())

    private fun follow(steps: List<PushGesture.Step>): Boolean {
        var buzz = false
        for (step in steps) when (step) {
            PushGesture.Step.Down -> controller.pressTalk(chat)
            is PushGesture.Step.Up -> controller.releaseTalk(true)
            is PushGesture.Step.Lock -> controller.lockTalk(step.kind)
            PushGesture.Step.Target -> buzz = true
            PushGesture.Step.LockTarget, PushGesture.Step.Leave -> Unit
            // No video, no edge on iOS.
            is PushGesture.Step.Warm, PushGesture.Step.AskCamera, is PushGesture.Step.Swipe, is PushGesture.Step.SwipeEnd -> Unit
        }
        return buzz
    }
}
