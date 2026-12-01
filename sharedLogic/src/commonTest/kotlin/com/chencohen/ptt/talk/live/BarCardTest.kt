package com.chencohen.ptt.talk.live

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The floating bar as one card (2026-12-01, hen: "while I hold Push, nothing moves"). Numbers in dp, x from the bar's centre. */
class BarCardTest {
    // The idle bar: 136 dp long, Chat's centre 32 dp and Push's 98 dp from its left end.
    private val bar = BarSizes.at(1f, 136f, chatCentre = 32f - 68f, pushCentre = 98f - 68f)
    private val face = 52f

    private fun held(atDown: CardLevels, pills: Boolean, w: Float, downAtDown: Float): CardPlan {
        val levels = BarCard.levels(CardSide.TOP, pills, true, atDown)
        return BarCard.plan(levels, w, face, 0f, bar, true, downAtDown)
    }

    @Test
    fun otherDocksGiveNoCardAndTheButtonsStayPut() {
        for (pills in listOf(false, true)) for (held in listOf(false, true)) {
            assertEquals(CardLevels.NONE, BarCard.levels(CardSide.NONE, pills, held, CardLevels.NONE))
        }
        val plan = BarCard.plan(CardLevels.NONE, 100f, face, 0f, bar, false, 0f)
        assertEquals(0f, plan.buttonsDown)
        assertEquals(0f, plan.level)
        assertEquals(136f, plan.width)
    }

    @Test
    fun holdingAloneAtTheTopGrowsOneLevelBelowAndTheButtonsDontMove() {
        val levels = BarCard.levels(CardSide.TOP, pills = true, held = true, atDown = CardLevels.NONE)
        assertEquals(CardLevels.PILLS_BELOW, levels)
        val plan = BarCard.plan(levels, face, face, 0f, bar, true, 0f)
        assertEquals(0f, plan.buttonsDown)
        assertEquals(78f, plan.level, 0.01f)
        assertEquals(136f, plan.width, 0.01f)
        // My face is centred on Chat's place and doesn't touch the lock.
        assertEquals(bar.chatCentre, plan.pillsLeft + face / 2, 0.01f)
        assertTrue(plan.pillsLeft + face + bar.gap <= bar.pushCentre - bar.lockW / 2 + 0.01f, "clear of the lock")
        // It rests on the lower level, under the buttons and the lock's room.
        assertTrue(plan.pillsTop >= bar.depth)
        assertTrue(plan.pillsTop + face <= bar.depth + plan.level)
    }

    @Test
    fun lockedAtTheTopTheCardIsAboveAndTheButtonsAreBelowIt() {
        val levels = BarCard.levels(CardSide.TOP, pills = true, held = false, atDown = CardLevels.PILLS_BELOW)
        assertEquals(CardLevels.PILLS_ABOVE, levels)
        val plan = BarCard.plan(levels, 120f, face, 0f, bar, false, 0f)
        assertEquals(plan.level, plan.buttonsDown)
        assertEquals(face + 2 * bar.pad, plan.level, 0.01f)
        assertEquals(-60f, plan.pillsLeft, 0.01f)
        // Nothing live and nothing held: the buttons alone.
        assertEquals(CardLevels.NONE, BarCard.levels(CardSide.TOP, pills = false, held = false, atDown = CardLevels.PILLS_BELOW))
    }

    @Test
    fun theLockSitsAboutALockDistanceFromPushAndTheTargetsOneSideDistanceApart() {
        val plan = BarCard.plan(CardLevels.PILLS_BELOW, face, face, 0f, bar, true, 0f)
        assertEquals(PushGesture.LOCK_DP, plan.lockBelowPush(bar), 4f)
        assertEquals(PushGesture.SIDE_DP, bar.pushCentre - bar.chatCentre, 8f)
        // In the card: the lock's room is inside the lower level.
        assertTrue(bar.depth + bar.lockGap + bar.lockRoom <= bar.depth + plan.level)
    }

    @Test
    fun aHoldNeverMovesTheButtonsWhetherAPillJoinsOrGoes() {
        // Pressed with the card empty: a pill joining (theirs went live) or going leaves the buttons where they were.
        for (pills in listOf(true, false)) for (w in listOf(52f, 150f, 230f)) {
            val plan = held(CardLevels.NONE, pills, w, 0f)
            assertEquals(0f, plan.buttonsDown, "empty at the press, pills $pills, ${w}")
            assertEquals(CardLevels.PILLS_BELOW, plan.levels)
        }
        // Pressed with their pill on the card (the buttons 64 down): they stay there whatever comes or goes.
        val down = face + 2 * bar.pad
        for (pills in listOf(true, false)) for (w in listOf(52f, 150f, 230f)) {
            val plan = held(CardLevels.PILLS_ABOVE, pills, w, down)
            assertEquals(down, plan.buttonsDown, "card at the press, pills $pills, $w")
            assertTrue(plan.level >= down, "the card doesn't fold under the finger")
        }
    }

    @Test
    fun wideLowerPillsWidenTheCardAndKeepTheFaceClearOfTheLock() {
        val plan = BarCard.plan(CardLevels.PILLS_BELOW, 150f, face, 0f, bar, true, 0f)
        assertTrue(plan.pillsLeft + 150f + bar.gap <= bar.pushCentre - bar.lockW / 2 + 0.01f)
        assertTrue(plan.width >= 2 * (bar.edge - plan.pillsLeft) - 0.01f)
        assertTrue(plan.width > bar.length)
    }

    @Test
    fun nothingIsMirrored() {
        // The hebrew bar and the english one have the same numbers: a lone item rests at the same place either way.
        val item = listOf(LiveItem("mine", 52f, 52f, false))
        assertEquals(LiveLayout.place(item, 360f, 6f, rtl = false), LiveLayout.place(item, 360f, 6f, rtl = true))
        // And the card's numbers have no direction at all: the same plan for the same sizes.
        assertEquals(
            BarCard.plan(CardLevels.PILLS_BELOW, face, face, 0f, bar, true, 0f),
            BarCard.plan(CardLevels.PILLS_BELOW, face, face, 0f, bar, true, 0f),
        )
    }

    @Test
    fun scalingKeepsTheShapeAtAnyDensity() {
        val big = BarSizes.at(2.5f, 136f * 2.5f, bar.chatCentre * 2.5f, bar.pushCentre * 2.5f)
        val small = BarCard.plan(CardLevels.PILLS_BELOW, face, face, 0f, bar, true, 0f)
        val scaled = BarCard.plan(CardLevels.PILLS_BELOW, face * 2.5f, face * 2.5f, 0f, big, true, 0f)
        assertTrue(abs(small.level * 2.5f - scaled.level) < 0.01f)
        assertTrue(abs(small.pillsLeft * 2.5f - scaled.pillsLeft) < 0.01f)
    }
}
