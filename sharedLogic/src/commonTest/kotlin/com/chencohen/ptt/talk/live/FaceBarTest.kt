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
        m.tapMore(shownNow = false, now = 9_000)
        assertTrue(m.shown(10_000, call = false))
        m.tapElsewhere()
        assertFalse(m.shown(10_000, call = false))
    }

    @Test
    fun aMenuOpenedByHandFoldsAfterFiveSecondsUntouchedWhenQuiet() {
        val m = FaceBar.Menu()
        m.tapMore(false, 1_000)
        assertTrue(m.shown(1_000 + FaceBar.HAND_MS - 1, false))
        assertEquals(1L, m.nextLook(1_000 + FaceBar.HAND_MS - 1))
        assertFalse(m.shown(1_000 + FaceBar.HAND_MS, false))
        // A touch on the bar waits again.
        val t = FaceBar.Menu()
        t.tapMore(false, 0)
        t.touched(4_000)
        assertTrue(t.shown(8_000, false))
        assertFalse(t.shown(4_000 + FaceBar.HAND_MS, false))
        // While a voice comes in it stays; quiet again, five seconds from then.
        val v = FaceBar.Menu()
        v.tapMore(false, 0)
        v.voice(true, 1_000)
        assertTrue(v.shown(20_000, false))
        assertNull(v.nextLook(20_000))
        v.voice(false, 20_000)
        assertTrue(v.shown(20_000 + FaceBar.HAND_MS - 1, false))
        assertFalse(v.shown(20_000 + FaceBar.HAND_MS, false))
        // Folded by itself, a finger on "···" (down, then its tap) opens it again.
        val late = FaceBar.Menu()
        late.tapMore(false, 0)
        late.touched(FaceBar.HAND_MS + 10)
        assertFalse(late.shown(FaceBar.HAND_MS + 10, false))
        late.tapMore(late.shown(FaceBar.HAND_MS + 20, false), FaceBar.HAND_MS + 20)
        assertTrue(late.shown(FaceBar.HAND_MS + 30, false))
    }

    @Test
    fun theOpenMenuTakesTheMoreButtonsPlace() {
        // "···" gives way to the menu as it opens (2026-12-10, hen: "remove the menu button when expanded").
        val folded = FaceBar.along(0f, false, 0f, 60f, 48f)
        val out = FaceBar.along(1f, false, 0f, 60f, 48f)
        assertEquals(folded.faceStart + 60f + FaceBar.GAP_DP, out.items[0])
        assertEquals(FaceBar.Moon.G_DP + 60f + 4 * (48f + FaceBar.GAP_DP) + FaceBar.CLOSE_GAP_DP + FaceBar.Moon.G_DP, out.length)
    }

    @Test
    fun theFoldedCapsuleHoldsTheFaceAndTheMoonInItsRoundEnds() {
        // hen's half moon (2026-12-10): the capsule 2 (r + g) across, the face concentric with one end, the far end's
        // centre D from the face's centre, the moon 14 dp thick on the axis.
        val r = 30f
        val folded = FaceBar.along(0f, false, 0f, 2 * r, 48f)
        val g = FaceBar.Moon.G_DP
        assertEquals(68f, FaceBar.Moon.width(r))
        assertEquals(g, folded.faceStart)
        val farCentre = folded.length - (r + g)
        assertEquals(FaceBar.Moon.D_DP, farCentre - folded.faceCentre)
        // The moon's inner edge (r + g round the face) to its outer one (r round the far end), on the axis.
        assertEquals(FaceBar.Moon.THICK_DP, (farCentre + r) - (folded.faceCentre + r + g))
        assertEquals(14f, FaceBar.Moon.THICK_DP)
        assertEquals(folded.faceCentre + r + g + 7f, folded.faceCentre + FaceBar.Moon.dotsFromFace(r))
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
        m.tapMore(shownNow = true, now = 0)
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

    // ---- Along the bar: the face never moves (2026-12-10, hen: "the bar is still jumping when tapping") ----------

    private fun along(menu: Float = 0f, back: Boolean = false, held: Float = 0f) =
        FaceBar.along(menu, back, held, push = 60f, item = 48f)

    @Test
    fun aHoldGrowsTheBarOnlyBeforeTheFace() {
        val rest = along()
        for (h in listOf(0.25f, 0.5f, 1f)) {
            val held = along(held = h)
            // The end edge stays where it was from the face: nothing after the face changes.
            assertEquals(rest.afterFace, held.afterFace)
            assertEquals(held.faceStart - rest.faceStart, held.length - rest.length)
        }
        val held = along(held = 1f)
        // The slide target sits in Chat's old place: its slot ends 12 dp before the face.
        assertEquals(held.faceStart - FaceBar.HOLD_GAP_DP - 48f, held.slot)
        assertEquals(FaceBar.PAD_DP, held.slot)
    }

    @Test
    fun theWindowPlacedByTheFaceKeepsTheFaceOnTheSamePlace() {
        // The window's start is the face's place on the screen less the face's centre in the bar, so whatever the bar
        // holds (a tap's hold, the menu out or back, "···"), the face is where it was.
        val anchor = 500f
        val states = listOf(
            along(), along(held = 1f), along(held = 0.4f), along(menu = 1f), along(menu = 0.5f),
            along(menu = 1f, back = true), along(menu = 0.3f, back = true, held = 0.7f),
        )
        for (a in states) {
            val start = anchor - a.faceCentre
            assertEquals(anchor, start + a.faceStart + 30f)
            assertEquals(a.faceCentre - a.length / 2, a.faceFromCentre)
            assertTrue(a.slot + 48f <= a.faceStart)
        }
        // Nothing drawn over the face once the menu is out, either way.
        for (a in listOf(along(menu = 1f), along(menu = 1f, back = true))) {
            assertTrue(a.items.all { it + 48f <= a.faceStart + 0.01f || it >= a.faceStart + 60f - 0.01f })
        }
    }

    @Test
    fun theMenuGrowsAwayFromTheFace() {
        val out = along(menu = 1f)
        assertEquals(along().faceStart, out.faceStart)
        assertEquals(out.faceStart + 60f + FaceBar.GAP_DP, out.items[0])
        val back = along(menu = 1f, back = true)
        assertEquals(FaceBar.Moon.G_DP + 4 * (48f + FaceBar.GAP_DP) + FaceBar.CLOSE_GAP_DP, back.faceStart)
        assertEquals(back.faceStart - FaceBar.GAP_DP - 48f, back.items[0])
    }

    @Test
    fun closeIsTheFarthestItemPastAHairline() {
        // 2026-12-12, hen: "it is difficult to exit the floating bar" (Fable's mock A): Close ends the menu, further from
        // Hang up than the others are from each other, and the farthest from Push either way.
        val close = FaceBar.Item.CLOSE.ordinal
        val hang = FaceBar.Item.HANG_UP.ordinal
        assertEquals(FaceBar.Item.entries.size - 1, close)
        val out = along(menu = 1f)
        assertEquals(48f + FaceBar.GAP_DP + FaceBar.CLOSE_GAP_DP, out.items[close] - out.items[hang])
        assertEquals(48f + FaceBar.GAP_DP, out.items[hang] - out.items[hang - 1])
        // It ends where the capsule's end padding starts.
        assertEquals(out.length - FaceBar.Moon.G_DP, out.items[close] + 48f)
        val back = along(menu = 1f, back = true)
        assertEquals(FaceBar.Moon.G_DP, back.items[close])
        assertEquals(48f + FaceBar.GAP_DP + FaceBar.CLOSE_GAP_DP, back.items[hang] - back.items[close])
        assertFalse(FaceBar.Item.CLOSE in FaceBar.TOP_ITEMS)
    }

    @Test
    fun theWindowHoldsTheHeldBarBeforeTheFaceSoAHoldNeverMovesItsStart() {
        val before = FaceBar.heldBefore(false, 60f, 48f)
        for (held in listOf(0f, 0.3f, 1f)) for (menu in listOf(0f, 1f)) {
            assertTrue(along(menu = menu, held = held).faceCentre <= before, "held $held menu $menu")
        }
        assertEquals(FaceBar.PAD_DP + 48f + FaceBar.HOLD_GAP_DP + 30f, before)
    }
}
