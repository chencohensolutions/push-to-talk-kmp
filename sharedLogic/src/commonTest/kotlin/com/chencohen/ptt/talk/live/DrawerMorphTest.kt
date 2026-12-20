package com.chencohen.ptt.talk.live

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DrawerMorphTest {
    private fun near(a: Float, b: Float, e: Float = 0.01f) = assertTrue(abs(a - b) < e, "$a != $b")
    private fun inside(r: LiveRect, s: LiveRect) =
        r.x >= s.x - 0.01f && r.y >= s.y - 0.01f && r.x + r.w <= s.x + s.w + 0.01f && r.y + r.h <= s.y + s.h + 0.01f

    // The call's pill resting at the top, and the drawer under the status bar (dp).
    private val pill = LiveRect(140f, 30f, 110f, 44f, 0f)
    private val drawer = LiveRect(0f, 0f, 390f, 300f, 0f)

    @Test
    fun aTapIsSolidAtOnceAnArrivalKeepsItsSeeThrough() {
        assertTrue(DrawerMorph.solid(asked = true))
        assertFalse(DrawerMorph.solid(asked = false))
        assertTrue(DrawerMorph.morphs(asked = true, pillOnScreen = true))
        assertFalse(DrawerMorph.morphs(asked = true, pillOnScreen = false), "no pill: today's entrance from the top")
        assertFalse(DrawerMorph.morphs(asked = false, pillOnScreen = true), "an arriving message: from the top")
        assertTrue(DrawerMorph.morphsBack(drawsCall = true, pillComesBack = true, restKnown = true))
        assertFalse(DrawerMorph.morphsBack(drawsCall = true, pillComesBack = false, restKnown = true), "the call ended: no pill to go back to")
    }

    @Test
    fun theSurfaceGrowsFromThePillToTheDrawer() {
        assertEquals(pill, DrawerMorph.surface(0f, pill, drawer))
        assertEquals(drawer, DrawerMorph.surface(1f, pill, drawer))
        near(DrawerMorph.corner(0f, pill.h / 2), pill.h / 2)
        near(DrawerMorph.corner(1f, pill.h / 2), DrawerMorph.DRAWER_CORNER)
        assertEquals(0f, DrawerMorph.content(0.4f), "the contents wait for the second half")
        near(DrawerMorph.content(0.75f), 0.5f)
        assertEquals(1f, DrawerMorph.content(1f))
    }

    @Test
    fun aTravellingItemIsNeverOutsideTheSurface() {
        // The faces and the time: from inside the pill to the header's far end, inside the drawer.
        val a = LiveRect(145f, 35f, 34f, 34f, 0f)
        val b = LiveRect(340f, 20f, 34f, 34f, 0f)
        for (i in 0..20) {
            val t = DrawerMorph.ease(i / 20f)
            assertTrue(inside(DrawerMorph.item(t, a, b), DrawerMorph.surface(t, pill, drawer)), "t=$t")
        }
    }

    @Test
    fun theEaseIsTheAppsFastOutSlowIn() {
        assertEquals(0f, DrawerMorph.ease(0f))
        assertEquals(1f, DrawerMorph.ease(1f))
        near(DrawerMorph.ease(0.5f), 0.7836f, 0.01f)
        var last = 0f
        for (i in 1..50) { val e = DrawerMorph.ease(i / 50f); assertTrue(e >= last); last = e }
    }

    @Test
    fun theSurfaceStartsRoundThePillsItems() {
        val b = DrawerMorph.bounds(listOf(LiveRect(10f, 5f, 20f, 20f, 0f), LiveRect(40f, 0f, 30f, 40f, 0f)))!!
        assertEquals(LiveRect(10f, 0f, 60f, 40f, 0f), b)
    }
}
