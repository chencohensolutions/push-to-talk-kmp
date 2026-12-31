package com.chencohen.ptt.talk.live

/**
 * Listening at the ear in a hands-free call (2026-12-31, hen: "when both hands free, i want to be able to talk without
 * speaker while listening closely like a phone call"; hen chose C of docs/screens/mocks/ear-listen, "Raise it, and a tap
 * keeps it"). The rule alone: the phone tells what is so now ([Now]), this says where the call sounds and what else
 * follows from it ([Out]). Only in a call ([EarCall]): a push alone plays aloud as always (TalkSound).
 *
 * - **Raised**: the proximity sensor gets covered while the phone was in use, its screen lit and the sensor uncovered
 *   within the last [MOMENT_MS]. A phone already dark and covered is in a pocket or a bag, and stays on the speaker.
 *   Uncovered, it is lowered.
 * - **Kept**: a tap on the call's switch keeps the sound at the ear after the phone is lowered, until the next tap or
 *   the call's end. Never into another call.
 * - Headphones, Bluetooth or a car: the voice is only mine already, so there is no switch and raising does nothing. What
 *   was kept waits for them to go, so pulling them out doesn't turn a private call loud.
 * - Raising pauses my camera, and lowering brings it back only if raising paused it (hen: "i want on video call to be
 *   able to switch to audio while i listening closely to the earpiece"). Keeping alone leaves the camera.
 *
 * Not thread safe: one thread calls it.
 */
class EarListen {
    /** What is so now. */
    data class Now(
        /** The chat of the hands-free call I am in ([EarCall]); null: none. */
        val call: String?,
        /** The call can be put in the earpiece: there is one, and nothing else (a phone call) has the audio. */
        val earpiece: Boolean,
        /** Wired or USB headphones, a headset, Bluetooth or a car: the sound is there. */
        val headset: Boolean,
        /** The proximity sensor is covered; null: it hasn't said yet. */
        val near: Boolean?,
        /** The phone is in use, its screen on (still so while only the proximity sensor holds the screen dark). */
        val lit: Boolean,
        /** My camera goes out in the call. */
        val camera: Boolean,
    )

    /** What to do with my camera, said once. */
    enum class Camera { PAUSE, RESUME }

    data class Out(
        /** The call sounds in the earpiece, with the handset's microphone; else on the loudspeaker as always. */
        val atEar: Boolean = false,
        /** The screen is dark: against the cheek. */
        val screenOff: Boolean = false,
        val camera: Camera? = null,
        /** The chat whose call has the switch; null: no switch. */
        val switchIn: String? = null,
        /** The switch is on: kept at the ear. */
        val kept: Boolean = false,
    )

    private var call: String? = null
    private var kept = false
    private var raised = false
    private var pausedCamera = false
    private var near = false

    /** Whether the phone was open (lit and uncovered) when last looked at, and until when it is known to have been. */
    private var open = false
    private var openUntil: Long? = null

    /** What follows from [now] at [at] (ms). Called at every change, the sensor's and the screen's among them. */
    fun next(now: Now, at: Long): Out {
        if (now.call != call) {
            // Another call, or none: nothing is carried over, a paused camera neither (its run is over).
            call = now.call
            kept = false
            raised = false
            pausedCamera = false
        }
        val can = now.call != null && now.earpiece && !now.headset
        if (open) openUntil = at
        val covered = now.near == true
        if (!covered || !can) raised = false
        else if (!near) raised = openUntil?.let { at - it <= MOMENT_MS } == true
        near = covered
        open = now.near == false && now.lit
        val camera = when {
            raised && now.camera && !pausedCamera -> Camera.PAUSE
            !raised && pausedCamera -> Camera.RESUME
            else -> null
        }
        if (camera != null) pausedCamera = camera == Camera.PAUSE
        val atEar = can && (raised || kept)
        return Out(atEar, screenOff = atEar && covered, camera, switchIn = now.call.takeIf { can }, kept = can && kept)
    }

    /** A tap on the switch of [chat]'s call: kept at the ear, or no more. [next] says what follows. */
    fun tap(chat: String) {
        if (chat == call) kept = !kept
    }

    companion object {
        /** How long ago at most the phone was lit and uncovered for a covered sensor to be a raise. */
        const val MOMENT_MS = 1_000L
    }
}

/**
 * The hands-free call I am in, for [EarListen]: the chat where I am hands-free and someone else is, as the call at the
 * top counts them (CallOfLive), their renewals' gaps held ([CallHold]). My run waiting for a push of mine elsewhere is
 * still in its call. Not thread safe: one thread calls it.
 */
class EarCall {
    private val holds = mutableMapOf<String, CallHold>()

    fun at(view: LiveView, now: Long): String? {
        val mine = view.chats.values.filter { it.meHandsFree }
        holds.keys.retainAll(mine.map { it.chat }.toSet())
        // Every hold is told, not only the first call's: each one follows its own people.
        val calls = mine.filter { live ->
            holds.getOrPut(live.chat) { CallHold() }.people(CallOfLive.people(live), now) { CallChatKeep.leftAt(live, it) }
                .any { !it.mine && it.handsFree }
        }
        return (calls.firstOrNull { !it.paused } ?: calls.firstOrNull())?.chat
    }
}
