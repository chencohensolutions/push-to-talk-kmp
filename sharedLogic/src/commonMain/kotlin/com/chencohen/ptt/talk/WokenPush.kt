package com.chencohen.ptt.talk

/**
 * A push that comes off screen plays from its first word (docs/design.md, "Woken by talk", "From its first word";
 * 2026-11-30, hen: "a push is always heard loud and from the first word").
 *
 * Off screen, Android 17 mutes the room's own playback when the room was joined as call audio, for as long as the app
 * has no right to play media from the background ("AudioHardening background playback muted", even inside the talk
 * session); and a phone that wasn't in the room when a push began missed its start. So such a push plays whole
 * through the app's own player, from its first word: from the server's copy (the talk buffer, kept from its first
 * frame for whoever wasn't in the room), or, in the room, from the room's own decoded voice. At normal speed with its
 * pauses kept, a moment behind live until it ends; the room's live audio of it is silenced, so it is heard once.
 * Never switched to live halfway: that would need a jump or faster playing.
 */
object WokenPush {
    /** Where a push this phone plays comes from. */
    enum class Source {
        /** As always: live in the room as it sounds there, or its clip (on screen, media rights, no live server). */
        AS_ALWAYS,
        /** The server's copy (the talk buffer): this phone wasn't in the room when the push began here. */
        SERVER_COPY,
        /** The room's own decoded voice, through the app's player: in the room, but its playback can't sound here. */
        ROOM_VOICE,
    }

    /** How long a woken push waits for the server's word of its copy (BufferedTalk) before it is read as before. */
    const val BUFFER_WAIT_MS = 4_000L

    /**
     * Where [a push][Source] plays from. Off screen ([awake] false: no Stay connected either) only; on screen nothing
     * changes. Not in the push's room when this phone learnt of it ([inRoomAtStart] false), with a server that has
     * live talk ([liveServer]; it keeps a copy for whoever wasn't in the room): the server's copy. In the room, but the
     * room was joined as call audio ([roomAsCall]: no right to play media from the background, which Android mutes
     * there): the room's own voice through the player. One source per push, so it is never heard twice.
     */
    fun source(awake: Boolean, inRoomAtStart: Boolean, liveServer: Boolean, roomAsCall: Boolean): Source = when {
        awake -> Source.AS_ALWAYS
        !inRoomAtStart -> if (liveServer) Source.SERVER_COPY else Source.AS_ALWAYS
        roomAsCall -> Source.ROOM_VOICE
        else -> Source.AS_ALWAYS
    }

    /**
     * The catch-up a push plays with: none when it plays from the server's copy or the room's voice for a phone off
     * screen ([behind]: a moment behind live until it ends, at normal speed, its pauses kept), nor with video.
     */
    fun catchUp(behind: Boolean, video: Boolean, setting: CatchUpMode): CatchUpMode =
        if (behind || video) CatchUpMode.OFF else setting

    /**
     * No word of the server's copy came within [BUFFER_WAIT_MS] ([waitedMs]) of a push played from it ([buffered]
     * false): it is read the old way (its clip from the server, for a server that still has one).
     */
    fun giveUpOnBuffer(buffered: Boolean, waitedMs: Long): Boolean = !buffered && waitedMs >= BUFFER_WAIT_MS
}
