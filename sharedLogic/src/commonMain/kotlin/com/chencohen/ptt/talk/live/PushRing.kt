package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.HeardStatus

/**
 * Push before it is pressed (2026-11-30, hen): whether a press would be heard live at once. Drawn the same on every
 * surface with Push (the chat, the Talk tab, the floating chat, the floating bar; iOS's Push).
 */
enum class PushRing {
    /** Not in this chat's talk room yet: a grey dashed ring around Push. */
    OUT_OF_ROOM,

    /** In the room: the red Push has grown outward over the grey ring until it covers it. */
    IN_ROOM,

    /** Someone here can't hear a push now ([ChatLive.cantHear]): Push shows the grey bell. */
    CANT_HEAR;

    /** How far the red covers the grey ring, 0 to 1 (a screen moves there continuously; leaving shrinks it back). */
    val cover: Float get() = if (this == IN_ROOM) 1f else 0f

    companion object {
        fun of(inRoom: Boolean, cantHear: Boolean): PushRing = when {
            cantHear -> CANT_HEAR
            inRoom -> IN_ROOM
            else -> OUT_OF_ROOM
        }
    }
}

/**
 * A listener's face beside my push in my live pill (2026-11-30, hen): faded in a dotted ring while their phone wakes
 * or opens its sound; the dots close into a solid ring of their own bubble colour the moment it says it plays my voice
 * (their HEARING for this burst, sent only when it really sounds).
 */
enum class HeardFace {
    WAITING,
    PLAYING;

    companion object {
        /** From what they told of my push ([HeardStatus]; 0 nothing yet). */
        fun of(status: Int): HeardFace = if (HeardStatus.heard(status)) PLAYING else WAITING

        /**
         * One short buzz under the finger, once per burst: when [clip]'s first listener says it plays, and only if
         * [buzzedFor] (the burst last buzzed for) isn't it already.
         */
        fun buzz(clip: String?, told: Map<String, Int>, buzzedFor: String?): Boolean =
            clip != null && clip != buzzedFor && told.values.any { HeardStatus.heard(it) }
    }
}
