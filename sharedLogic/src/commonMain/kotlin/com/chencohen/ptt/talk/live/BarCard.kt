package com.chencohen.ptt.talk.live

import kotlin.math.max
import kotlin.math.min

// The floating bar as one card with levels (2026-12-01, hen: "while I hold Push, nothing moves"; "the bar grows downward
// only, as a 2x2"; at the bottom, one card that grows upward). Plain numbers, all in the same unit (dp in the tests, pixels
// in the app: [BarSizes.at] scales the dp constants), x counted from the bar's centre (to the right, so the language
// doesn't matter: nothing here is mirrored), y from the card's top, down. docs/screens/notifications.md, "Docked at the
// top, one card".

/** Which edge the bar is one card at (the voice pills rest at the same edge), or none: the bar alone, its own way. */
enum class CardSide { NONE, TOP, BOTTOM }

/** The levels the card has besides the buttons now. */
enum class CardLevels {
    /** The buttons alone. */
    NONE,

    /** The pills' level on the buttons' far side (at the top: above them); buttons moved down by it. */
    PILLS_ABOVE,

    /** Docked at the top, held: one level under the buttons, my face under the side target and the lock under Push. */
    PILLS_BELOW,
}

/**
 * The bar's numbers: [depth] (its height), [length] (its buttons' length), where the centres of the side target's place (right left of Push: Silence's, else Chat's) and of Push are ([chatCentre],
 * [pushCentre], from the bar's centre), and the room the lock takes ([lockW] wide, [lockRoom] tall, [lockGap] from the
 * buttons), the card's [pad], [side] (a pill's room at the card's sides), [edge] (the least room of a pill at the card's
 * side), [gap] (between my face and the lock) and [grip] (the room under the lock for the bar's grip).
 */
data class BarSizes(
    val depth: Float, val length: Float, val chatCentre: Float, val pushCentre: Float,
    val lockW: Float, val lockGap: Float, val lockRoom: Float, val pad: Float, val side: Float, val edge: Float,
    val gap: Float, val grip: Float,
) {
    companion object {
        /** The constants at [scale] pixels a dp. */
        fun at(scale: Float, length: Float, chatCentre: Float, pushCentre: Float): BarSizes = BarSizes(
            BarCard.BAR_DP * scale, length, chatCentre, pushCentre, BarCard.LOCK_W_DP * scale, BarCard.LOCK_GAP_DP * scale,
            BarCard.LOCK_ROOM_DP * scale, BarCard.PAD_DP * scale, BarCard.SIDE_DP * scale, BarCard.EDGE_DP * scale,
            BarCard.GAP_DP * scale, BarCard.GRIP_DP * scale,
        )
    }
}

/**
 * What the card is now: its [levels]; [level] (its height beside the buttons); how far down the buttons are
 * ([buttonsDown]); the card's [width]; and the pills' place, [pillsLeft] (from the bar's centre) and [pillsTop] (from the
 * card's top). [holdLevel] and [holdTop]: at the bottom, the hold level's own height and where my face is in it.
 */
data class CardPlan(
    val levels: CardLevels, val level: Float, val buttonsDown: Float, val width: Float, val pillsLeft: Float, val pillsTop: Float,
    val holdLevel: Float = 0f, val holdTop: Float = 0f,
) {
    /** The card's whole height with the buttons of [depth]. */
    fun height(depth: Float): Float = depth + level

    /** The lock's centre below Push's (docked at the top, held): in the lower level, or just under the buttons. */
    fun lockBelowPush(s: BarSizes): Float = buttonsDown + s.depth + s.lockGap + s.lockRoom / 2 - (buttonsDown + s.depth / 2)
}

object BarCard {
    const val BAR_DP = 76f
    const val LOCK_GAP_DP = 8f
    const val LOCK_ROOM_DP = 58f
    const val LOCK_W_DP = 42f
    const val PAD_DP = 6f
    const val SIDE_DP = 16f
    const val EDGE_DP = 4f
    const val GAP_DP = 6f
    const val GRIP_DP = 12f

    /** At the bottom, the hold level: my face over the side target and the lock over Push (the lock's centre 72 dp above Push's). */
    const val HOLD_DP = 68f

    /**
     * The levels now: [side] the card is at; [pills] some pill is in the row (theirs, or mine hands-free, or mine held);
     * [held] my finger is down on Push; [atDown] what the levels were at the press (while held they stay what they were,
     * a press that began on the buttons alone grows the lower level at once). At the bottom the stack is always above
     * the buttons: [CardLevels.NONE] or [CardLevels.PILLS_ABOVE] (the hold level and the pills are told by [stack]).
     */
    fun levels(side: CardSide, pills: Boolean, held: Boolean, atDown: CardLevels): CardLevels = when (side) {
        CardSide.NONE -> CardLevels.NONE
        CardSide.BOTTOM -> if (pills || held) CardLevels.PILLS_ABOVE else CardLevels.NONE
        CardSide.TOP -> when {
            held -> if (atDown == CardLevels.NONE) CardLevels.PILLS_BELOW else atDown
            pills -> CardLevels.PILLS_ABOVE
            else -> CardLevels.NONE
        }
    }

    /**
     * The card docked at the top for [levels], the pills [pillsW] wide and [pillsH] tall ([clockRoom]: the clock's line
     * under them). Above: the pills' level over the buttons, which are [CardPlan.level] down, or where they were at the
     * press ([downAtDown]) while held. Below: the buttons stay at the top, the lower level holds the pills (my face centred
     * on Chat's place, never touching the lock) and the lock under Push. While held the level is not smaller than it was at
     * the press, so nothing moves under the finger.
     */
    fun plan(levels: CardLevels, pillsW: Float, pillsH: Float, clockRoom: Float, bar: BarSizes, held: Boolean, downAtDown: Float): CardPlan {
        return when (levels) {
            CardLevels.NONE -> CardPlan(levels, 0f, 0f, bar.length, 0f, 0f)
            CardLevels.PILLS_ABOVE -> {
                val level = pillsH + clockRoom + 2 * bar.pad
                val down = if (held) downAtDown else level
                CardPlan(levels, if (held) max(level, downAtDown) else level, down, max(bar.length, pillsW + 2 * bar.side), -pillsW / 2, bar.pad)
            }
            CardLevels.PILLS_BELOW -> {
                val top = bar.depth + max(bar.pad, bar.lockGap + (bar.lockRoom - pillsH) / 2)
                val level = max(top - bar.depth + pillsH + bar.pad, bar.lockGap + bar.lockRoom + bar.grip)
                val left = min(bar.chatCentre - pillsW / 2, bar.pushCentre - bar.lockW / 2 - bar.gap - pillsW)
                CardPlan(levels, level, 0f, max(bar.length, 2 * (bar.edge - left)), left, top)
            }
        }
    }

    /**
     * The card docked at the bottom: from the top, the pills' level ([pillsW] wide, [pillsH] tall, [clockRoom]; none when
     * [pillsW] is 0), the hold level while [held] ([HOLD_DP] tall: my face, [faceH] tall, over the side target, the lock over
     * Push), then the buttons, always the lowest level, so Push never moves ([CardPlan.buttonsDown] is the whole
     * stack above them).
     */
    fun stack(pillsW: Float, pillsH: Float, clockRoom: Float, faceW: Float, faceH: Float, bar: BarSizes, held: Boolean): CardPlan {
        val pills = if (pillsW > 0f) pillsH + clockRoom + 2 * bar.pad else 0f
        val hold = if (held) HOLD_DP * (bar.depth / BAR_DP) else 0f
        val level = pills + hold
        val left = if (pillsW > 0f) -pillsW / 2 else 0f
        var width = max(bar.length, if (pillsW > 0f) pillsW + 2 * bar.side else 0f)
        if (held) width = max(width, 2 * (bar.edge - (bar.chatCentre - faceW / 2)))
        val levels = if (level > 0f) CardLevels.PILLS_ABOVE else CardLevels.NONE
        return CardPlan(levels, level, level, width, left, bar.pad, hold, pills + (hold - faceH) / 2)
    }
}
