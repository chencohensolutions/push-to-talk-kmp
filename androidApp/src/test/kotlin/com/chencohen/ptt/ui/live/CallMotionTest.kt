package com.chencohen.ptt.ui.live

import com.chencohen.ptt.talk.live.CallCard
import com.chencohen.ptt.talk.live.CallOfLive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A push-only pill that goes hands-free is one item that reshapes (2026-12-09, hen: "going from push to hands-free voice
 * the animation seems to flicker"): the person keeps their key from the push pill to the call's pill, and the call's
 * shell grows out of that pill (and shrinks back into it), never from a point over it.
 */
class CallMotionTest {
    private val screen = CallCard.Screen(411f, 923f, 24f, 88f)

    private fun looks(vararg people: CallCard.Person) =
        CallMotion.targets(CallCard.place(CallCard.plan(people.toList()), screen, allowAlone = true), null, CallOfLive.ME)

    private val held = CallCard.Person(CallOfLive.ME, CallCard.Way.PUSH, 1_000, mine = true)
    private val locked = held.copy(way = CallCard.Way.VOICE)
    private val theirsHeld = CallCard.Person("dana", CallCard.Way.PUSH, 1_000)
    private val theirsLocked = theirsHeld.copy(way = CallCard.Way.VOICE)

    @Test
    fun myHoldThenLockKeepsMyItemAndTheShellGrowsOutOfMyPill() {
        val before = looks(held)
        val after = looks(locked)
        val me = CallMotion.person(CallOfLive.ME)
        assertEquals(setOf(me), before.keys.filter { it.startsWith("p:") }.toSet())
        assertTrue(me in after)
        assertNull(before[CallMotion.SHELL])
        assertNotNull(after[CallMotion.SHELL])
        val from = CallMotion.becomes(CallMotion.SHELL, before, after)!!
        val pill = before.getValue(me)
        assertEquals(listOf(pill.x, pill.y, pill.w, pill.h, pill.corner, 1f), listOf(from.x, from.y, from.w, from.h, from.corner, from.alpha))
        // And back: my hands-free stops while I still hold Push, the shell shrinks into my pill.
        assertNotNull(CallMotion.becomes(CallMotion.SHELL, before, after))
    }

    @Test
    fun theirHoldThenLockToo() {
        val before = looks(theirsHeld)
        val after = looks(theirsLocked)
        assertTrue(CallMotion.person("dana") in before && CallMotion.person("dana") in after)
        assertNotNull(CallMotion.becomes(CallMotion.SHELL, before, after))
    }

    @Test
    fun aShellComingWithNoPillBecomingItGrowsFromItsCentreAsBefore() {
        assertNull(CallMotion.becomes(CallMotion.SHELL, emptyMap(), looks(locked)))
        assertNull(CallMotion.becomes(CallMotion.CLOCK, looks(held), looks(locked)))
    }
}
