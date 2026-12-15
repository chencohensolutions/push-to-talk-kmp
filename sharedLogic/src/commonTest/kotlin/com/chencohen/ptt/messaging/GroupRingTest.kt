package com.chencohen.ptt.messaging

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GroupRingTest {
    private fun near(a: Float, b: Float) = assertTrue(abs(a - b) < 1e-4f, "$a != $b")

    @Test
    fun theOwnerComesFirstAndIAmIncluded() {
        val group = Group(
            "g", owner = "dana",
            members = listOf(GroupMember("me", "k"), GroupMember("dana", "k"), GroupMember("noa", "k")),
        )
        assertEquals(listOf("dana", "me", "noa"), GroupRing.people(group))
    }

    @Test
    fun theOwnerIsAtTheBottomUprightAndTheOthersGoClockwise() {
        val layout = GroupRing.layout(listOf("a", "b", "c", "d"), 48f)
        val byUser = layout.places.associateBy { it.user }
        val a = byUser.getValue("a")
        near(a.x, 0f); assertTrue(a.y > 0f); near(a.rotation, 0f)
        // Clockwise on screen from the bottom is the left, then the top, then the right.
        val b = byUser.getValue("b")
        assertTrue(b.x < 0f); near(b.y, 0f); near(b.rotation, 90f)
        val c = byUser.getValue("c")
        assertTrue(c.y < 0f); near(c.rotation, 180f)
        assertTrue(byUser.getValue("d").x > 0f)
    }

    @Test
    fun eachPicturesBottomEdgeLiesJustPastTheCircle() {
        for (n in 2..8) {
            val layout = GroupRing.layout((1..n).map { "u$it" }, 80f)
            for (p in layout.places) near(hypot(p.x, p.y) + p.side / 2, GroupRing.EDGE)
        }
    }

    @Test
    fun theOwnerIsDrawnLastAndTheOneOppositeFirst() {
        val layout = GroupRing.layout(listOf("a", "b", "c", "d", "e", "f"), 48f)
        assertEquals("a", layout.places.last().user)
        assertEquals("d", layout.places.first().user)
    }

    @Test
    fun smallShowsSixWithoutANumberBigShowsEightAndMore() {
        val twelve = (1..12).map { "u$it" }
        val small = GroupRing.layout(twelve, 48f)
        assertEquals(6, small.places.size); assertEquals(6, small.more); assertFalse(small.showMore)
        val big = GroupRing.layout(twelve, 80f)
        assertEquals(8, big.places.size); assertEquals(4, big.more); assertTrue(big.showMore)
        assertFalse(GroupRing.layout(twelve.take(8), 80f).showMore)
    }
}
