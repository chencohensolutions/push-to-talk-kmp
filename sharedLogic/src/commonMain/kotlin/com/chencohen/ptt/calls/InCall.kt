package com.chencohen.ptt.calls

import com.chencohen.ptt.talk.live.RoomCall

/**
 * Where this phone stands with calls now: the one "in a call" (refactor step 6, D15; there were eight, in the chat's
 * slice, the main screen, the floating bar, the call session, Talk, LiveTalk and the OS's audio mode). A call is
 * [Calls]' call on this phone ([CallUi]) or a chat's talk room turned into one ([RoomCall], always [ON]).
 */
enum class CallStage {
    /** No call. */
    NONE,

    /** A call rings here, not answered yet. */
    RINGING,

    /** Placed here and ringing there, or answered here and joining its room. */
    PLACING,

    /** Someone else is in it with this phone (a room call is always on). */
    ON,

    /** Over: its "Call ended" shows a moment. */
    ENDED;

    /** The call carries this phone's media: no push touches the microphone or the camera (Talk.inCall). */
    val carriesMedia: Boolean get() = this == PLACING || this == ON

    /** A call is going on, ringing included: the call has the camera, push-to-video waits (the chat's warm camera). */
    val going: Boolean get() = this == RINGING || carriesMedia

    /** The call screen shows (ringing, on, or its "Call ended"): the app wakes the screen and shows over the lock. */
    val screen: Boolean get() = this != NONE

    companion object {
        /** [call] (Calls') and [roomCall] (the talk room's) as one stage; a room call counts as on. */
        fun of(call: CallUi?, roomCall: RoomCall?): CallStage = when {
            roomCall != null -> ON
            call == null -> NONE
            else -> when (call.phase) {
                CallPhase.RINGING -> RINGING
                CallPhase.CALLING, CallPhase.CONNECTING -> PLACING
                CallPhase.ACTIVE -> ON
                CallPhase.ENDED -> ENDED
            }
        }
    }
}

/** This phone's call stage now ([CallStage.of] of Calls' call and the talk room's). */
val com.chencohen.ptt.messaging.MessagingState.callStage: CallStage get() = CallStage.of(call, talk.roomCall)
