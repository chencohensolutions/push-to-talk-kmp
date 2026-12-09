package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.HandsFreeClock

/**
 * What a Talk tab row shows of its chat's live side (2026-11-30, hen's mock "row-pill": the pill is inside the chosen
 * contact's row, not in a live row at the tab's bottom).
 */
enum class RowLive {
    /** Nothing of mine here: the row as it is (someone talking: their face's ring glows, as before). */
    NONE,

    /**
     * Option A: my voice push here, held or hands-free, and not the two of us both hands-free: their face stays the
     * row's face, with its one ring; mine sits at the row's other end, filled while hands-free. No timer.
     */
    MINE_AT_END,

    /**
     * Option C: both of us hands-free on voice in a one-to-one chat: my face joins theirs where the
     * row's face is, one pill, their face then mine, both filled; the call clock ([clockSince]) in place of the last
     * message's line under the name.
     */
    JOINED,
}

/**
 * A Talk tab row's live side ([of]): its [layout]; [them], whose face is the row's (the contact; null for a group, whose
 * picture stays as it is) with its one ring ([theirRing], [ChatLive.ringOf]) and whether they talk now ([theirTalking]:
 * it glows); my face's state ([meFilled]: hands-free; [myConnecting]: still connecting, its ring in grey dashes); and
 * the call clock's start for [RowLive.JOINED] ([clockSince]; 0 otherwise).
 */
data class TalkRowLive(
    val layout: RowLive,
    val them: String?,
    val theirRing: FaceRing,
    val theirTalking: Boolean,
    val meFilled: Boolean,
    val myConnecting: Boolean,
    val clockSince: Long,
) {
    companion object {
        /** [live]'s row, a group's when [group]. */
        fun of(live: ChatLive, group: Boolean): TalkRowLive {
            val mine = live.mine
            // My voice: my video push has its box at the row's end instead (a video push still connecting is my face).
            val myVoice = mine != null && !(mine.video && !mine.connecting)
            // Both of us hands-free on voice (2026-11-29, hen: one pill).
            val joined = live.talkers.any { it.handsFree && !it.video } &&
                live.myHandsFreeSince != null && mine != null && !mine.connecting && !mine.video
            val layout = when {
                !myVoice -> RowLive.NONE
                joined && !group -> RowLive.JOINED
                else -> RowLive.MINE_AT_END
            }
            val them = if (group) null else live.chat
            val theirs = live.talkers.filter { !group && it.handsFree && !it.video }
            val clock = if (layout != RowLive.JOINED) 0L
            else live.callSince ?: HandsFreeClock.joined(
                theirs.map { it.handsFreeSince to it.since } + listOf(mine!!.handsFreeSince to mine.since),
            )
            return TalkRowLive(
                layout = layout,
                them = them,
                theirRing = them?.let { live.ringOf(it) } ?: FaceRing.OWN_COLOUR,
                theirTalking = live.them != null,
                meFilled = mine != null && mine.handsFree && !mine.connecting,
                myConnecting = mine?.connecting == true,
                clockSince = clock,
            )
        }
    }
}
