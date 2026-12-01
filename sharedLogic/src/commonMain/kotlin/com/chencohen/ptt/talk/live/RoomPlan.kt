package com.chencohen.ptt.talk.live

/**
 * What a chat's talk room is to this phone (refactor step 4; docs/design.md, "Step 4, rooms by plan").
 */
internal enum class RoomRole {
    /** The one room this phone may publish in: my microphone and camera go there, my key is sent there. */
    MAIN,

    /** Joined only to listen: no microphone, no camera, nothing of mine is published in it. */
    LISTENING,

    /** Not joined (or left). */
    NONE,
}

/** How many rooms the platform holds at once: 2 or more on Android, 1 on iOS (a second chat goes by its clip). */
internal data class RoomCapabilities(val rooms: Int)

/** Everything a chat's room depends on, at one moment (LiveTalk keeps it; RoomPlan only reads it). */
internal data class RoomInputs(
    /** The chat whose room carries a call now (both live became one): its room stays Main whatever else happens. */
    val call: String?,
    /** My push's chat: the run that has the microphone (PushRuns.activeChat), or a press waiting for its room. */
    val mine: String?,
    /** My hands-free runs held back for a push elsewhere (PushRuns.pausedChats), oldest first: I keep hearing them. */
    val paused: List<String>,
    /** The chat on screen (a conversation, the Talk tab's chosen chat). */
    val onScreen: String?,
    /** The chat someone else has open (the silent warm-up), while it is warm. */
    val warm: String?,
    /** Chats with someone else's push live now, or within its linger after it ended, oldest start first. */
    val live: List<String>,
    /** The chat whose room is Main now (null: none). */
    val room: String?,
    /** That room is still within its linger (60 s after the last push, after its chat left the screen). */
    val roomLingers: Boolean,
    /** Chats muted here (dismissed for 5 minutes): never joined for their pushes, a warm-up or a linger. */
    val muted: Set<String>,
    /** Chats hung up here: nothing but a press of mine joins them, until their next push, a warm-up or the chat opened. */
    val hungUp: Set<String>,
    /**
     * A call of Calls' carries this phone's media now (CallStage.carriesMedia; refactor step 6, P9): no talk room is
     * joined, whatever else asks (a chat shown, a warm-up, someone's push), until it is over.
     */
    val phoneCall: Boolean = false,
    /**
     * Rooms may be joined for others' sake: a warm-up, their push, a linger (HeardRules.roomsForOthers: on screen, or
     * Talk may sound from the background). False (2026-11-30: Android 17 mutes what such a room plays): only a call, my
     * push and the chat on screen have a room, so the server keeps their pushes for this phone, to play by their clip.
     */
    val forOthers: Boolean = true,
    /**
     * The chat the floating bar's Push shows for, off the app's screens (Android; null: no bar, or the phone's screen is
     * off or locked): its room is held as the chat on screen's is, so a press on the bar goes out at once and Push's
     * ring isn't grey there (2026-11-30, hen on the S25, the bar's ring grey seconds after his hands-free there: "why
     * the grey circle, im in the room"). Not a muted or hung-up chat's, and not without the right to sound.
     */
    val pushShown: String? = null,
)

/**
 * The one rule for which talk rooms this phone is in (the report's 3.3; P6, P7): a pure function from [RoomInputs]
 * and [RoomCapabilities] to a role per chat. LiveTalk's reconciler joins, promotes, demotes and leaves to match it.
 *
 * - **Main**: a call's chat; else my push's; else the chat on screen; else the chat the floating bar's Push shows for;
 *   else a warm chat; else the room this phone is
 *   in while it lingers (with two rooms or more: a second chat's push is listened in beside it); else the newest chat
 *   with a live talker; else the lingering room (one room: the newest talker takes it, as before).
 * - **Listening** (two rooms or more, at most `rooms - 1`): my paused runs' chats (I keep hearing them while my push
 *   is elsewhere, hen 2026-11-30), every other chat with a live talker that isn't muted or hung up, the chat on screen
 *   and the floating bar's while my push is elsewhere, a warm chat.
 * - **None**: everything else: a muted chat (unless on screen or I talk in it), a hung-up one, anything after its
 *   linger; and, while rooms may not be joined for others' sake ([RoomInputs.forOthers]), a warm chat, their push's
 *   and a lingering room.
 *
 * A call's room is never Listening and never left by the plan. While a call of Calls' carries the media
 * ([RoomInputs.phoneCall]) every room is None (P9).
 */
internal object RoomPlan {
    fun of(inputs: RoomInputs, capabilities: RoomCapabilities): Map<String, RoomRole> {
        val i = inputs
        // A call has the audio (P9): every room is None, and none is joined again until it ends.
        if (i.phoneCall && i.call == null) {
            return (listOfNotNull(i.mine, i.onScreen, i.pushShown, i.warm, i.room) + i.paused + i.live + i.muted + i.hungUp).associateWith { RoomRole.NONE }
        }
        val two = capabilities.rooms >= 2
        fun ok(chat: String) = chat !in i.muted && chat !in i.hungUp && i.forOthers
        val lingering = i.room?.takeIf { i.roomLingers && ok(it) }
        val newestLive = i.live.lastOrNull { ok(it) }
        // The floating bar's Push holds its chat's room as a chat on screen does, where a room may be kept at all.
        val barPush = i.pushShown?.takeIf { ok(it) }
        val main = i.call
            ?: i.mine
            ?: i.onScreen?.takeIf { it !in i.hungUp }
            ?: barPush
            ?: i.warm?.takeIf { ok(it) }
            ?: (if (two) lingering else null)
            ?: newestLive
            ?: lingering
        val roles = LinkedHashMap<String, RoomRole>()
        // Every chat the inputs name, None unless a rule below says otherwise.
        (listOfNotNull(i.call, i.mine, i.onScreen, i.pushShown, i.warm, i.room) + i.paused + i.live + i.muted + i.hungUp).forEach { roles[it] = RoomRole.NONE }
        if (main != null) roles[main] = RoomRole.MAIN
        if (two) {
            val listen = LinkedHashSet<String>()
            i.paused.asReversed().forEach { listen += it }
            i.live.asReversed().filter { ok(it) }.forEach { listen += it }
            i.onScreen?.takeIf { it !in i.hungUp }?.let { listen += it }
            barPush?.let { listen += it }
            i.warm?.takeIf { ok(it) }?.let { listen += it }
            listen.asSequence()
                .filter { it != main && it != i.call }
                .take(capabilities.rooms - 1)
                .forEach { roles[it] = RoomRole.LISTENING }
        }
        return roles
    }
}
