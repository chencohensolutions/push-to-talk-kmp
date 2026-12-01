package com.chencohen.ptt.messaging

/**
 * The floating chat's messages as bubbles of their own (2026-12-01, hen picked A of
 * mockups/floating-chat-v2/floating-bubbles.png: no card behind them): which messages show, on which side, where each
 * one rests under the name pill, and the one move that takes the stack from how it is to how it should be. The phone
 * draws each in a small window of its own (Android: QuickReplyBubbles).
 */
object FloatingBubbles {
    /** At most this many bubbles show. */
    const val MOST = 4

    /** A message this old doesn't show; one that turns this old while showing drops out. */
    const val FRESH_MS = 15 * 60_000L

    /**
     * The messages that show, oldest first: of [messages] (as the chat has them, oldest first), the last [MOST] that
     * are younger than [FRESH_MS] at [now], mine and theirs. Not deleted ones nor calls' lines; a talk burst only where
     * the chat keeps it as a bubble ([keepVoice], [keepVideo], or missed), and never one still being said ([live], clip
     * ids: the row at the top of the screen has it). Nothing else ever takes one away: no timer but its age.
     */
    fun shown(messages: List<TextMessage>, now: Long, keepVoice: Boolean, keepVideo: Boolean, live: Set<String>): List<TextMessage> {
        val out = ArrayList<TextMessage>(MOST)
        for (i in messages.indices.reversed()) {
            val m = messages[i]
            if (!fresh(m, now) || m.deleted || m.call != null) continue
            val clip = m.clip
            if (clip != null) {
                if (clip.id in live) continue
                val kept = clip.kind == ClipKind.VOICE || clip.missed || (if (clip.video) keepVideo else keepVoice)
                if (!kept) continue
            }
            out.add(m)
            if (out.size == MOST) break
        }
        out.reverse()
        return out
    }

    fun fresh(message: TextMessage, now: Long): Boolean = now - message.at < FRESH_MS

    /** When the first of [shown] turns too old (ms since 1970), to look again then; null with none. */
    fun nextExpiry(shown: List<TextMessage>): Long? = shown.minOfOrNull { it.at }?.plus(FRESH_MS)

    /**
     * Whether a bubble sits against the screen's right edge, in a chat laid out right to left ([rtl]) or not: as in
     * the chat, mine at the end side and theirs at the start one. The geometry itself is never mirrored.
     */
    fun onRight(mine: Boolean, rtl: Boolean): Boolean = mine != rtl

    /** One piece of the stack (the name pill, or a bubble) and how tall it is, in pixels. */
    data class Piece(val key: String, val height: Int)

    /** Where a piece is: its top on the screen, and how solid it is. */
    data class Pose(val y: Float, val alpha: Float)

    /** A piece's part of a move; [leaves]: it goes once the move is done. */
    data class Move(val key: String, val from: Pose, val to: Pose, val leaves: Boolean) {
        fun at(t: Float) = Pose(from.y + (to.y - from.y) * t, from.alpha + (to.alpha - from.alpha) * t)
    }

    /**
     * Which of [pieces] (the pill first, then bubbles oldest first) rest on the screen, and each one's top: from [top]
     * down, [gap] apart. The pill always; then the newest bubbles that end above [bottom] (the writing line, over any
     * keyboard): the oldest give way first.
     */
    fun rest(pieces: List<Piece>, top: Int, gap: Int, bottom: Int): List<Pair<Piece, Int>> {
        val pill = pieces.firstOrNull() ?: return emptyList()
        var used = top + pill.height
        var first = pieces.size
        while (first > 1) {
            val next = pieces[first - 1].height + gap
            if (used + next > bottom) break
            used += next
            first--
        }
        var y = top
        return (listOf(pill) + pieces.subList(first, pieces.size)).map { piece ->
            (piece to y).also { y += piece.height + gap }
        }
    }

    /**
     * One move for everything at once, from where each piece is [now] to its [rest] place. One staying glides (older
     * ones up as the oldest leaves); a new one fades in, gliding down into its place from [enter] above it; one no
     * longer there (a fifth came, it got too old, no room) only fades out where it is: alpha and nothing else.
     */
    fun move(now: Map<String, Pose>, rest: List<Pair<Piece, Int>>, enter: Float): List<Move> {
        val staying = rest.map { (piece, y) ->
            val to = Pose(y.toFloat(), 1f)
            Move(piece.key, now[piece.key] ?: Pose(y - enter, 0f), to, leaves = false)
        }
        val kept = rest.mapTo(HashSet()) { it.first.key }
        val going = now.filterKeys { it !in kept }.map { (key, pose) -> Move(key, pose, Pose(pose.y, 0f), leaves = true) }
        return going + staying
    }
}
