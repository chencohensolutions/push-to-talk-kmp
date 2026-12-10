package com.chencohen.ptt.talk.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FaceBarTest {
    @Test
    fun theFaceIsOnlyPushAndATapStopsMyHandsFree() {
        val rest = FaceBar.look(handsFree = false, call = false, cantHear = false, silenced = false, menu = false, grow = FaceBar.Grow.DOWN, hangUp = false)
        assertEquals(FaceBar.Ring.REST, rest.ring)
        assertEquals(FaceBar.Badge.MIC, rest.badge)
        assertEquals(FaceBar.FaceTap.NOTHING, rest.tap)
        val free = FaceBar.look(handsFree = true, call = true, cantHear = false, silenced = false, menu = true, grow = FaceBar.Grow.DOWN, hangUp = true)
        assertEquals(FaceBar.Ring.CALL, free.ring)
        assertEquals(FaceBar.Badge.MIC_LIVE, free.badge)
        assertEquals(FaceBar.FaceTap.STOP_HANDS_FREE, free.tap)
        assertEquals(FaceBar.Ring.QUIET, FaceBar.look(false, false, true, false, false, FaceBar.Grow.DOWN, false).ring)
    }

    @Test
    fun silencedDimsTheFaceWithTheAmberBell() {
        val l = FaceBar.look(handsFree = false, call = false, cantHear = false, silenced = true, menu = false, grow = FaceBar.Grow.DOWN, hangUp = false)
        assertTrue(l.dim)
        assertEquals(FaceBar.Badge.SILENCED, l.badge)
    }

    @Test
    fun theMenuOpensOnMoreAndFoldsOnATapElsewhere() {
        val m = FaceBar.Menu()
        assertFalse(m.shown(0, call = false))
        m.tapMore(shownNow = false)
        assertTrue(m.shown(10_000, call = false))
        m.tapElsewhere()
        assertFalse(m.shown(10_000, call = false))
        m.tapMore(false)
        m.tapMore(true)
        assertFalse(m.shown(10_000, call = false))
    }

    @Test
    fun anIncomingVoiceOpensItUntilThreeSecondsAfter() {
        val m = FaceBar.Menu()
        m.voice(true, 1_000)
        assertTrue(m.shown(1_000, false))
        m.voice(false, 5_000)
        assertTrue(m.shown(5_000 + FaceBar.AFTER_VOICE_MS - 1, false))
        assertEquals(1L, m.nextLook(5_000 + FaceBar.AFTER_VOICE_MS - 1))
        assertFalse(m.shown(5_000 + FaceBar.AFTER_VOICE_MS, false))
        assertNull(m.nextLook(5_000 + FaceBar.AFTER_VOICE_MS))
    }

    @Test
    fun foldedByHandDuringAVoiceItStaysFoldedUntilTheNextOne() {
        val m = FaceBar.Menu()
        m.voice(true, 0)
        m.tapElsewhere()
        assertFalse(m.shown(100, false))
        m.voice(false, 200)
        assertFalse(m.shown(300, false))
        m.voice(true, 400)
        assertTrue(m.shown(400, false))
    }

    @Test
    fun aCallKeepsItOut() {
        val m = FaceBar.Menu()
        assertTrue(m.shown(0, call = true))
        m.tapMore(shownNow = true)
        assertTrue(m.shown(0, call = true))
        assertFalse(m.shown(0, call = false))
    }

    @Test
    fun itGrowsAwayFromTheFaceAndTheFaceStaysPut() {
        assertEquals(FaceBar.Grow.ROW, FaceBar.grow(DockEdge.TOP, 40f, 800f))
        assertEquals(FaceBar.Grow.UP, FaceBar.grow(DockEdge.BOTTOM, 760f, 800f))
        assertEquals(FaceBar.Grow.DOWN, FaceBar.grow(DockEdge.RIGHT, 300f, 800f))
        assertEquals(FaceBar.Grow.UP, FaceBar.grow(DockEdge.RIGHT, 700f, 800f))
        // Down or in a row the face keeps its place; up, the window grows over it by the menu's length, so the face
        // is that much lower in the window and in the same place on the screen.
        assertEquals(FaceBar.faceAt(FaceBar.Grow.DOWN, 0f), FaceBar.faceAt(FaceBar.Grow.DOWN, 1f))
        val (_, y0) = FaceBar.faceAt(FaceBar.Grow.UP, 0f)
        val (_, y1) = FaceBar.faceAt(FaceBar.Grow.UP, 1f)
        assertEquals(FaceBar.MENU_DP, y1 - y0)
    }
}
