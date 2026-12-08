package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.HeardStatus

/**
 * Push before it is pressed (2026-11-30, hen): whether a press would be heard live at once, by someone in the room. Drawn the same on every
 * surface with Push (the chat, the Talk tab, the floating chat, the floating bar; iOS's Push).
 */
enum class PushRing {
    /**
     * Not both of us in this chat's talk room: I'm not in it yet, or the other isn't (in a group: nobody else is). A
     * grey dashed ring around Push (2026-12-08, hen: "i want to be able to know if the other is in the room or not
     * from the dashed grey circle around the push").
     */
    OUT_OF_ROOM,

    /** Both of us in the room (a group: I and someone else): the red Push has grown outward over the grey ring until it covers it. */
    IN_ROOM,

    /** Someone here can't hear a push now ([ChatLive.cantHear]): Push shows the grey bell. */
    CANT_HEAR;

    /** How far the red covers the grey ring, 0 to 1 (a screen moves there continuously; leaving shrinks it back). */
    val cover: Float get() = if (this == IN_ROOM) 1f else 0f

    companion object {
        /**
         * Push's one size (dp; points on iOS), on every surface it shows: the floating bar, the chat, the Talk tab and
         * the floating chat, iOS's Push. It is the Mute button's size, the grey crossed microphone that stands in
         * Push's place while I send hands-free (2026-11-30, hen on the S25: "the push button should be the size as the
         * mute button, across all app"), and both read this, so they can't drift apart. The dashed ring out of the
         * room is this size too, with the red inside it ([red]).
         */
        const val SIZE_DP = 60

        /** The dashed ring's width, and out of the room the gap between it and the red (dp). */
        const val RING_DP = 2f
        const val GAP_DP = 3f

        /**
         * The red Push's diameter at [cover] (dp): the dashed ring is [SIZE_DP] across, and the red sits inside it and
         * its gap ([cover] 0), growing over it until it is the whole [SIZE_DP] in the room (1). Never bigger. The
         * floating bar's, the chat's and iOS's.
         */
        fun red(cover: Float): Float = SIZE_DP - 2f * (RING_DP + GAP_DP) * (1f - cover.coerceIn(0f, 1f))

        /** [red] as a share of [SIZE_DP], for a surface that scales its whole Push: 1 in the room. */
        fun redShare(cover: Float): Float = red(cover) / SIZE_DP

        fun of(inRoom: Boolean, cantHear: Boolean): PushRing = when {
            cantHear -> CANT_HEAR
            inRoom -> IN_ROOM
            else -> OUT_OF_ROOM
        }
    }
}

/**
 * My own face in my live pill while I hold Push (2026-11-30, hen: listeners' faces beside mine looked "like two people
 * talking"; "show only my avatar with grey dashed circle until the other end hear me"): a grey dashed ring until the
 * other end plays my voice, then the dashes grow until they meet into my usual live ring. The other end is every one
 * here who can hear now (not [ChatLive.cantHear]), each having told HEARING (or an urgent heard) for this burst; their
 * phone sends it only when it really sounds.
 */
enum class HeardFace {
    WAITING,
    PLAYING;

    companion object {
        /**
         * From what [listeners] (those who can hear my push now) told of it ([HeardStatus]; 0 nothing yet) and who
         * is in the room with me ([present]; 2026-12-01, hen: "if i see her in room, she can hear me"): PLAYING when
         * each is there or has told it plays.
         */
        fun of(listeners: Collection<String>, told: Map<String, Int>, present: Set<String> = emptySet()): HeardFace =
            if (listeners.isNotEmpty() && listeners.all { it in present || HeardStatus.heard(told[it] ?: 0) }) PLAYING else WAITING

        /**
         * One short buzz under the finger, once per burst: when [clip]'s other end plays it ([face] PLAYING), and only
         * if [buzzedFor] (the burst last buzzed for) isn't it already.
         */
        fun buzz(clip: String?, face: HeardFace?, buzzedFor: String?): Boolean =
            clip != null && clip != buzzedFor && face == PLAYING
    }
}
