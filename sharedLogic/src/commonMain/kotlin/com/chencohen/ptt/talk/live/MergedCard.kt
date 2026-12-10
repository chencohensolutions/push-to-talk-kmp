package com.chencohen.ptt.talk.live

// The merged floating bar (hen 2026-12-02/03, picked over six rounds of mocks; the build plan's step 2): docked at the
// top, one card that holds a row of Silence, her face (Push) and Hang up, the videos above it, one timer and the chat
// under it. The whole layout is worked out here, a port of the mock's layout(), and the screen only draws it. Nothing
// draws it yet. Units are the screen's dp (the app scales). x is counted from the screen's middle line, to the right,
// and is never mirrored: there is no language here at all. y is counted from the card's top, down.

/** One side's state: quiet, holds Push, hands-free voice, hands-free video. */
enum class SideState { QUIET, HOLD, HANDS_FREE, VIDEO }

/** Whose time the card's one timer shows: nobody's, hers, mine, or the call's when both are hands-free. */
enum class MergedTimer { NONE, HERS, MINE, JOINT }

/** A rectangle of the merged card, with how much it shows ([alpha]) and its corner [radius]. */
data class MRect(val x: Float, val y: Float, val w: Float, val h: Float, val alpha: Float = 1f, val radius: Float = 0f) {
    val centreX: Float get() = x + w / 2
    val centreY: Float get() = y + h / 2
    val right: Float get() = x + w
    val bottom: Float get() = y + h

    companion object {
        /** [f] of the way from [a] to [b], every number in a straight line. */
        fun between(a: MRect, b: MRect, f: Float): MRect {
            fun at(from: Float, to: Float) = if (f >= 1f) to else from + (to - from) * f
            return MRect(at(a.x, b.x), at(a.y, b.y), at(a.w, b.w), at(a.h, b.h), at(a.alpha, b.alpha), at(a.radius, b.radius))
        }

        /** A circle of diameter [d] centred on ([cx], [cy]). */
        fun circle(cx: Float, cy: Float, d: Float, alpha: Float = 1f): MRect = MRect(cx - d / 2, cy - d / 2, d, d, alpha, d / 2)
    }
}

/**
 * What the layout is worked out from: each side's state ([her], [me]), whether the chat is open and, only then, how tall
 * its messages want to be ([chatWant]), and the screen's size.
 */
data class MergedInput(
    val her: SideState,
    val me: SideState,
    val chatOpen: Boolean,
    val chatWant: Float,
    val screenW: Float,
    val screenH: Float,
    /**
     * The face bar at the top (FaceBar, 2026-12-10, hen: "implement just the bar and how the merged bar with calls at
     * the top"): her face alone on the row with "···" beside it, and Silence · Chat · Hang up a row under it while the
     * menu is out (true) or put away (false). Null: the row of Silence · her face · Hang up, as before.
     */
    val faceMenu: Boolean? = null,
    /**
     * The face bar only: the call's other faces in the row after hers (mine while I'm hands-free and not on video, and
     * each other one hands-free in a group), so the call and the bar are one capsule (2026-12-10, hen: "isn't it
     * supposed to be merged?").
     */
    val callFaces: Int = 0,
    /** The face bar only: the call's time in the row (false: nobody hands-free, a held push, or drawn elsewhere). */
    val clock: Boolean = true,
)

/** Every part's place in one state; a move between two states takes each part in a straight line from one to the other. */
data class MergedLayout(
    val card: MRect,
    val silence: MRect,
    val face: MRect,
    val hang: MRect,
    val handle: MRect,
    val timer: MRect,
    val timerKind: MergedTimer,
    /** Alpha 0 and the face's 48 dp circle while not showing: a video grows from her face's place and back. */
    val videoHers: MRect,
    val videoMine: MRect,
    /** The hold's video target; zero size at the face's bottom while not held. */
    val lock: MRect,
    /** The hold's hands-free target: Silence's place while held, else nothing at Silence's centre. */
    val sideTarget: MRect,
    /** The chat's area; no height and alpha 0 while closed. */
    val chat: MRect,
    /** The row's centre y. */
    val rowY: Float,
    /** The face bar's "···" (alpha 0 and no size without it). */
    val more: MRect = MRect(0f, 0f, 0f, 0f, 0f),
    /** The face bar's Chat, in the menu row (alpha 0 and no size without it). */
    val chatButton: MRect = MRect(0f, 0f, 0f, 0f, 0f),
    /** How far the menu row is out (0..1): Silence, Chat and Hang up drawn that much. 1 without the face bar. */
    val menu: Float = 1f,
    /** The face bar's call faces after hers ([MergedInput.callFaces]). */
    val callFaces: List<MRect> = emptyList(),
) {
    companion object {
        /**
         * The layout [f] of the way from [a] to [b]: one move of every part on one progress value, each in a straight
         * line (hen's motion rules). The timer's kind is where it is going.
         */
        fun between(a: MergedLayout, b: MergedLayout, f: Float): MergedLayout {
            fun at(from: MRect, to: MRect) = MRect.between(from, to, f)
            return MergedLayout(
                at(a.card, b.card), at(a.silence, b.silence), at(a.face, b.face), at(a.hang, b.hang), at(a.handle, b.handle),
                at(a.timer, b.timer), b.timerKind, at(a.videoHers, b.videoHers), at(a.videoMine, b.videoMine), at(a.lock, b.lock),
                at(a.sideTarget, b.sideTarget), at(a.chat, b.chat), if (f >= 1f) b.rowY else a.rowY + (b.rowY - a.rowY) * f,
                at(a.more, b.more), at(a.chatButton, b.chatButton), if (f >= 1f) b.menu else a.menu + (b.menu - a.menu) * f,
                // A face that comes grows from its place (and one that goes shrinks into it).
                (0 until maxOf(a.callFaces.size, b.callFaces.size)).map { k ->
                    val from = a.callFaces.getOrNull(k) ?: b.callFaces[k].let { MRect.circle(it.centreX, it.centreY, it.w * 0.6f, 0f) }
                    val to = b.callFaces.getOrNull(k) ?: a.callFaces[k].let { MRect.circle(it.centreX, it.centreY, it.w * 0.6f, 0f) }
                    at(from, to)
                },
            )
        }
    }
}

object MergedCard {
    const val WIDTH = 160f
    const val ROW = 56f
    const val FACE = 48f
    const val FACE_HELD = 54f
    const val BUTTON = 40f
    const val BUTTON_X = 50f
    const val VIDEO_W = 138f
    const val VIDEO_H = 184f
    const val VIDEO_GAP = 8f
    const val VIDEO_TOP = 8f
    const val UNDER_VIDEO = 6f
    const val TIMER_W = 64f
    const val TIMER_H = 22f
    const val TIMER_LINE = 26f
    const val HANG_FAINT = 0.22f
    const val LOCK = 34f
    const val LOCK_BELOW = 52f
    const val HANDLE_W = 28f
    const val HANDLE_H = 3f
    const val SIDE_MARGIN = 8f
    /** The face bar's call faces overlap, when they must, down to this far apart (dp). */
    const val CALL_STEP_MIN = 20f
    const val CHAT_MAX_SHARE = 0.55f
    const val RADIUS = 26f

    /** The face bar's menu row's gap under the face. */
    const val MENU_GAP = 8f
    /**
     * The face bar's padding round what it holds and its row's top margin: the half moon's gap (FaceBar.Moon), so her
     * face sits in the capsule's round end; and the call's faces in its row.
     */
    const val BAR_PAD = FaceBar.Moon.G_DP
    const val BAR_TOP = FaceBar.Moon.G_DP
    const val CALL_FACE = 34f
    const val CALL_GAP = 6f

    private const val VIDEO_RADIUS = 16f
    private const val TIMER_TOP = 7f
    private const val TIMER_OVER_VIDEO = 28f
    private const val ROW_TOP = 4f

    /** The timer shows while either side is hands-free; both: the call's one time. A held push has none. */
    fun timer(her: SideState, me: SideState): MergedTimer {
        val herHf = handsFree(her)
        val meHf = handsFree(me)
        return when {
            herHf && meHf -> MergedTimer.JOINT
            herHf -> MergedTimer.HERS
            meHf -> MergedTimer.MINE
            else -> MergedTimer.NONE
        }
    }

    private fun handsFree(s: SideState): Boolean = s == SideState.HANDS_FREE || s == SideState.VIDEO

    fun layout(i: MergedInput): MergedLayout {
        val herVideo = i.her == SideState.VIDEO
        val meVideo = i.me == SideState.VIDEO
        val herHf = handsFree(i.her)
        val held = i.me == SideState.HOLD
        val videos = (if (herVideo) 1 else 0) + (if (meVideo) 1 else 0)
        val videosWidth = videos * VIDEO_W + (if (videos == 2) VIDEO_GAP else 0f)
        val videosX = -videosWidth / 2
        val bar = i.faceMenu != null
        // Above the row: the videos, else the timer's own line (the face bar has it in the row), else a small margin.
        val above = when {
            videos > 0 -> VIDEO_TOP + VIDEO_H + UNDER_VIDEO
            !bar && (herHf || handsFree(i.me)) -> ROW_TOP + TIMER_LINE
            bar -> BAR_TOP
            else -> ROW_TOP
        }
        val rowY = above + FACE / 2

        val face = MRect.circle(0f, rowY, if (held) FACE_HELD else FACE)
        // The face bar: the menu row under the face, out unless a push is held or the chat is open in the card.
        val out = i.faceMenu == true && !held && !i.chatOpen
        val menuY = rowY + FACE / 2 + MENU_GAP + BUTTON / 2
        val menuD = if (out) BUTTON else BUTTON * 0.6f
        val silence = if (bar) MRect.circle(-BUTTON_X, menuY, menuD, if (out) 1f else 0f) else MRect.circle(-BUTTON_X, rowY, BUTTON)
        val hang = if (bar) MRect.circle(BUTTON_X, menuY, menuD, if (herHf) 1f else HANG_FAINT) else MRect.circle(BUTTON_X, rowY, BUTTON, if (herHf) 1f else HANG_FAINT)
        val chatButton = if (bar) MRect.circle(0f, menuY, menuD, if (out) 1f else 0f) else MRect(0f, 0f, 0f, 0f, 0f)

        // Hers on the left, mine on the right, in both languages.
        val noVideo = MRect.circle(0f, rowY, FACE, 0f)
        val videoHers = if (herVideo) MRect(videosX, VIDEO_TOP, VIDEO_W, VIDEO_H, 1f, VIDEO_RADIUS) else noVideo
        val videoMine = if (meVideo) {
            MRect(videosX + (if (herVideo) VIDEO_W + VIDEO_GAP else 0f), VIDEO_TOP, VIDEO_W, VIDEO_H, 1f, VIDEO_RADIUS)
        } else {
            noVideo
        }

        val timerKind = timer(i.her, i.me)
        val clockOn = timerKind != MergedTimer.NONE && (!bar || i.clock)
        // The face bar's row after her face: the call's faces, its time (over the videos when there are some), "···".
        var end = FACE / 2
        // The call's faces fit between her face and the screen's edge, beside the time and "⋮": too many for a row
        // 6 dp apart and they overlap (down to CALL_STEP_MIN apart), more than that and the last are left out.
        val room = i.screenW / 2 - SIDE_MARGIN - BAR_PAD - FACE / 2 - CALL_GAP -
            (if (clockOn && videos == 0) CALL_GAP + TIMER_W else 0f) - FaceBar.Moon.D_DP
        val fitting = if (room < CALL_FACE) 0 else minOf(i.callFaces, 1 + ((room - CALL_FACE) / CALL_STEP_MIN).toInt())
        val step = if (fitting < 2) CALL_FACE + CALL_GAP else minOf(CALL_FACE + CALL_GAP, (room - CALL_FACE) / (fitting - 1))
        val callFaces = if (!bar) emptyList() else (0 until fitting).map { k ->
            MRect.circle(FACE / 2 + CALL_GAP + k * step + CALL_FACE / 2, rowY, CALL_FACE).also { end = it.right }
        }
        val timer = if (bar && videos == 0) {
            val at = end + CALL_GAP
            if (clockOn) end = at + TIMER_W
            MRect(at, rowY - TIMER_H / 2, TIMER_W, TIMER_H, if (clockOn) 1f else 0f, TIMER_H / 2)
        } else {
            MRect(
                -TIMER_W / 2,
                if (videos > 0) VIDEO_TOP + VIDEO_H - TIMER_OVER_VIDEO else TIMER_TOP,
                TIMER_W,
                TIMER_H,
                if (clockOn) 1f else 0f,
                TIMER_H / 2,
            )
        }
        val more = if (bar) {
            // Seen only while the menu is folded (2026-12-10, hen: "remove the menu button when expanded"); its room
            // stays, so the capsule and the face never move as the menu opens.
            // The half moon (FaceBar.Moon) in the capsule's far end: a square the capsule's height round the far end's
            // centre, D from the last thing's end less her face's radius (so with her face alone its inner edge is
            // concentric with her face; what follows her face, the time or a call face, stays inside that circle).
            val far = end + FaceBar.Moon.D_DP - FACE / 2
            val half = FACE / 2 + BAR_PAD
            MRect(far - half, rowY - half, 2 * half, 2 * half, if (held || out) 0f else 1f, half).also { if (!held) end = far + FACE / 2 }
        } else {
            MRect(0f, 0f, 0f, 0f, 0f)
        }

        val lock = if (held) MRect.circle(0f, rowY + LOCK_BELOW, LOCK) else MRect.circle(0f, rowY + FACE / 2, 0f, 0f)
        // Held, the hands-free target is where Silence was on the row (PushOffer.MERGED_TOP), the face bar's too.
        val sideTarget = if (held) MRect.circle(-BUTTON_X, rowY, BUTTON) else MRect.circle(-BUTTON_X, rowY, 0f, 0f)

        // The card's bottom with the chat closed; a held push makes room for the video target, the menu for its row.
        var below = rowY + FACE / 2 + (if (bar) BAR_PAD else 4f + 8f) + (if (held) 40f else 0f) + (if (out) MENU_GAP + BUTTON else 0f)
        val width = maxOf(WIDTH, videosWidth + 2 * SIDE_MARGIN)
        var cardX = -width / 2
        var cardW = width
        if (bar) {
            // The face bar hugs what it holds, around a face that never moves: her face, what follows it, the menu
            // row or the held push's side target, the videos.
            var left = -FACE / 2 - BAR_PAD
            var right = end + BAR_PAD
            if (out || held) left = minOf(left, -BUTTON_X - BUTTON / 2 - BAR_PAD)
            if (out) right = maxOf(right, BUTTON_X + BUTTON / 2 + BAR_PAD)
            if (videos > 0) {
                left = minOf(left, videosX - SIDE_MARGIN)
                right = maxOf(right, videosX + videosWidth + SIDE_MARGIN)
            }
            cardX = left
            cardW = right - left
        }
        // No handle on the face bar (2026-12-10, hen: "remove the gripper").
        val handle = MRect(-HANDLE_W / 2, below - 7f, HANDLE_W, HANDLE_H, if (i.chatOpen || bar) 0f else 0.5f, 2f)

        val wideX = -i.screenW / 2 + SIDE_MARGIN
        val wideW = i.screenW - 2 * SIDE_MARGIN
        val chat = if (i.chatOpen) {
            cardX = wideX
            cardW = wideW
            // With videos showing, the messages get what is left of the screen's share.
            val messages = minOf(i.chatWant, i.screenH * CHAT_MAX_SHARE - (below - 8f)).coerceAtLeast(0f)
            val area = MRect(wideX, below - 8f, wideW, messages + 62f)
            below += messages + 54f
            area
        } else {
            MRect(wideX, below, wideW, 0f, 0f)
        }
        val card = MRect(cardX, 0f, cardW, below, 1f, if (below <= 70f) below / 2 else RADIUS)

        return MergedLayout(
            card, silence, face, hang, handle, timer, timerKind, videoHers, videoMine, lock, sideTarget, chat, rowY,
            more, chatButton, if (!bar || out) 1f else 0f, callFaces,
        )
    }
}
