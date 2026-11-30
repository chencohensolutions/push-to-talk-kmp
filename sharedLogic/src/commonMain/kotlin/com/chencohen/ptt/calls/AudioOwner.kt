package com.chencohen.ptt.calls

/**
 * Who may set the phone's audio mode now (refactor step 6, P9: calls and talk could both drive it, and a talk press or a
 * room joined during a call set the mode back to normal under the call). One side at a time:
 * - [CALL] while a call of Calls' rings, is placed or is on: its own audio handling (LiveKit's, Telecom's) has the
 *   mode; talk touches neither the mode nor the communication device, starts no talk session, joins no room.
 * - [TALK] otherwise while talk is in use (a talk room joined, my press, a push playing): the press's speakerphone
 *   tuning and the room's call audio may set them (a talk room's call, both live become one, is talk's too).
 * - [NONE]: nobody; whatever this app asked for is taken back.
 */
enum class AudioOwner {
    CALL,
    TALK,
    NONE;

    companion object {
        /** [calls]: the stage of Calls' call alone (not the room call); [talkInUse]: a room, a press or a push playing. */
        fun of(calls: CallStage, talkInUse: Boolean): AudioOwner = when {
            calls.going -> CALL
            talkInUse -> TALK
            else -> NONE
        }
    }
}
