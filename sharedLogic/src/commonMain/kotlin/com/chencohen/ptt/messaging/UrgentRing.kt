package com.chencohen.ptt.messaging

/**
 * Urgent texts that ring loudly (2026-12-05, hen: "when i send urgent messages she will hear the notification sound
 * loud"). The receiver turns it on per contact, under "Let urgent pushes through Do Not Disturb" on their page, and
 * picks how loud. An urgent text from that contact then rings on the alarm sound at that loudness (through silent, Do
 * Not Disturb and a watch's mute), once (2026-12-05, hen: "only once"). The sender's side is unchanged:
 * Urgent in the chat's options, as before.
 */
object UrgentRing {
    /** A backstop: the ring plays once (about a second), and is cut off after this at the latest. */
    const val RING_MS = 30_000L

    /** How long the contact page's Test plays. */
    const val TEST_MS = 3_000L

    /** The loudness it starts at, a share of the alarm volume's most: the most (2026-12-05, hen: 80% "wasn't loud"). */
    const val DEFAULT_LEVEL = 1.0

    /** The slider's least: never so low it can't be heard. */
    const val MIN_LEVEL = 0.3

    /**
     * Whether a text sent with [tone] in [chat] (written by [from]) rings loudly here: urgent, and this user lets [chat]
     * or [from] ring loudly. Ringing loudly needs the urgent switch too ([ChatSwitches] keeps them so), so an urgent
     * text that rings is always one [ChatSilences.noticeTone] keeps urgent.
     */
    fun ringsLoud(talk: TalkSettings, chat: String, from: String, tone: Int): Boolean =
        tone == Tone.URGENT && (chat in talk.urgentLoud || from in talk.urgentLoud) &&
            (chat in talk.urgentThroughDnd || from in talk.urgentThroughDnd)

    /** [share] kept between [MIN_LEVEL] and the most (an unreadable value: [DEFAULT_LEVEL]). */
    fun level(share: Double): Double = if (share.isNaN()) DEFAULT_LEVEL else share.coerceIn(MIN_LEVEL, 1.0)

    /** The alarm stream's index for [share] of its most, between [min] (at least 1) and [max]. */
    fun alarmIndex(share: Double, min: Int, max: Int): Int {
        val least = maxOf(min, 1).coerceAtMost(max)
        return kotlin.math.round(level(share) * max).toInt().coerceIn(least, max)
    }
}
