package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.live.CallCard.Kind
import com.chencohen.ptt.talk.live.CallCard.Person
import com.chencohen.ptt.talk.live.CallCard.Way
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The call at the top (2026-12-08, hen; mocks handsfree-call 4 and 5): who is in it, its pill or card, its row. */
class CallCardTest {
    private val screen = CallCard.Screen(width = 360f, height = 780f, top = 24f, headerBottom = 80f)
    private val landscape = CallCard.Screen(width = 780f, height = 360f, top = 24f, headerBottom = 80f)
    private fun p(user: String, way: Way, since: Long = 0, mine: Boolean = false) = Person(user, way, since, mine)
    private val me = "me"

    private fun near(a: Float, b: Float) = assertTrue(abs(a - b) < 0.01f, "$a != $b")

    // The floating chat's header is the pill (2026-12-20, hen chose C, then A of docs/screens/mocks/floating-header-call).
    private val line = CallCard.HeaderLine(centreY = 40f, start = 14f, end = 346f, rowTop = 62f, contact = "dana")

    @Test
    fun inTheHeaderMyRunAloneIsTheTimeAndMyRingedFaceAtTheEnd() {
        val plan = CallCard.plan(listOf(p("dana", Way.OFF), p(me, Way.VOICE, mine = true)))
        val placed = CallCard.placeInHeader(plan, screen, line)
        val mine = placed.tiles.getValue(me)
        // The expand button last (2026-12-20, hen chose A of floating-full-screen), my face just before it.
        val expand = placed.expand!!
        near(expand.x + expand.w, line.end)
        near(expand.y + expand.h / 2, line.centreY)
        near(mine.x + mine.w + CallCard.EXPAND_GAP, expand.x)
        near(mine.y + mine.h / 2, line.centreY)
        assertTrue(placed.clock!!.x + placed.clock!!.w <= mine.x, "the time before my face")
        assertTrue("dana" !in placed.tiles, "not hands-free: her face at the start stays plain")
        assertNull(placed.card)
        assertEquals(0f, CallCard.headerRow(placed))
        assertTrue(!CallCard.headerStatus(plan), "no status word in a call")
        assertTrue(CallCard.headerStatus(CallCard.plan(listOf(p("dana", Way.OFF)))), "no call: as before")
        assertTrue(CallCard.headerEnd(placed, line) > 0f)
        // Hebrew: the same frames, the drawing turns them over.
        assertEquals(placed, CallCard.placeInHeader(plan, screen.copy(rtl = true), line))
    }

    // The ear switch (2026-12-31, hen; EarListen): at the end of the call's pill, after a thin line.
    private val voiceCall = CallCard.plan(listOf(p("dana", Way.VOICE, 1), p(me, Way.VOICE, 2, mine = true)))

    @Test
    fun theEarSwitchIsThePillsRoundEndAfterAThinLine() {
        val without = CallCard.place(voiceCall, screen)
        assertNull(without.ear)
        val placed = CallCard.place(voiceCall, screen, ear = true)
        val shell = placed.shell!!
        val ear = placed.ear!!
        near(ear.x + ear.w + CallCard.PILL_PAD, shell.x + shell.w)
        near(ear.y - shell.y, shell.bottom - ear.bottom)
        val line = placed.earLine!!
        assertTrue(placed.clock!!.x + placed.clock!!.w <= line.x && line.x + line.w <= ear.x, "the time, the line, the switch")
        near(shell.w, without.shell!!.w + CallCard.EAR_ROOM)
        near(shell.centreX, screen.width / 2)
        // Hebrew: all of it turned over together.
        val rtl = CallCard.place(voiceCall, screen.copy(rtl = true), ear = true)
        near(rtl.ear!!.x, screen.width - ear.x - ear.w)
        near(rtl.earLine!!.x, screen.width - line.x - line.w)
    }

    @Test
    fun noEarSwitchWithoutACallNorInFullScreensOwnFrames() {
        val alone = CallCard.plan(listOf(p(me, Way.VOICE, 1, mine = true)))
        assertEquals(CallCard.place(alone, screen), CallCard.place(alone, screen, ear = true))
        // Full screen's is one of the bar's buttons.
        assertNull(CallCard.place(voiceCall, screen, full = true, ear = true).ear)
        assertNull(CallCard.placeInHeader(alone, screen, line, ear = true).ear)
    }

    @Test
    fun theEarSwitchIsBesideTheTimeOnTheCard() {
        val plan = CallCard.plan(listOf(p("dana", Way.VIDEO, 1), p(me, Way.VIDEO, 2, mine = true)))
        val placed = CallCard.place(plan, screen, ear = true)
        val ear = placed.ear!!
        val clock = placed.clock!!
        near(ear.x, clock.x + clock.w + CallCard.GAP)
        near(ear.y + ear.h / 2, clock.y + clock.h / 2)
        near((clock.x + ear.x + ear.w) / 2, screen.width / 2)
        assertNull(placed.earLine)
        assertTrue(ear.x + ear.w <= placed.shell!!.x + placed.shell!!.w)
    }

    @Test
    fun aFullPillGivesFacesForTheEarSwitch() {
        val many = CallCard.plan((1..9).map { p("u$it", Way.VOICE, it.toLong()) } + p(me, Way.VOICE, 99, mine = true))
        val placed = CallCard.place(many, screen, ear = true)
        assertTrue(placed.all.all { it.x >= CallCard.MARGIN - 0.01f && it.x + it.w <= screen.width - CallCard.MARGIN + 0.01f })
        assertTrue(placed.moreCount > CallCard.place(many, screen).moreCount)
    }

    @Test
    fun inTheHeaderTheEarSwitchIsBetweenTheFacesAndTheExpandButton() {
        val placed = CallCard.placeInHeader(voiceCall, screen, line, ear = true)
        val ear = placed.ear!!
        near(ear.x + ear.w + CallCard.EXPAND_GAP, placed.expand!!.x)
        near(ear.y + ear.h / 2, line.centreY)
        assertTrue(placed.tiles.getValue(me).let { it.x + it.w } <= placed.earLine!!.x && placed.earLine!!.x < ear.x)
        near(placed.expand!!.x + placed.expand!!.w, line.end)
    }

    @Test
    fun inTheHeaderTheContactIsNeverDrawnTwice() {
        val plan = CallCard.plan(listOf(p("dana", Way.VOICE, 1), p(me, Way.VOICE, 2, mine = true)))
        val placed = CallCard.placeInHeader(plan, screen, line)
        near(placed.tiles.getValue("dana").x, line.start)
        assertEquals(listOf(me), CallCard.headerFaces(plan, "dana").map { it.user })
        assertTrue(placed.tiles.getValue(me).x > line.end / 2, "mine at the far end")
        // A group: every hands-free member at the far end, the group's face plain.
        val group = CallCard.placeInHeader(plan, screen, line.copy(contact = null))
        assertTrue(group.tiles.values.all { it.x > line.end / 2 })
    }

    @Test
    fun inTheHeaderVideosGrowThePillIntoACard() {
        // Their video, I'm on voice: their tile under the line (no ring at the start), my face and the time at the end.
        val theirs = CallCard.plan(listOf(p("dana", Way.VIDEO, 1), p(me, Way.VOICE, 2, mine = true)))
        val placed = CallCard.placeInHeader(theirs, screen, line)
        val card = placed.card!!
        assertTrue(placed.tiles.getValue("dana").let { it.video == 1f && it.y >= card.y && it.bottom <= card.bottom })
        assertTrue(placed.tiles.getValue(me).let { it.video == 0f && it.y < line.rowTop })
        assertNull(CallCard.headerContact(theirs, "dana"), "on camera: no ring at the start")
        near(card.y, line.rowTop)
        near(card.x + card.w / 2, (line.start + line.end) / 2)
        near(CallCard.headerRow(placed), card.h + CallCard.HEADER_ROW_PAD)
        // Both on camera: the line is face, name, time.
        val both = CallCard.placeInHeader(CallCard.plan(listOf(p("dana", Way.VIDEO, 1), p(me, Way.VIDEO, 2, mine = true))), screen, line)
        assertTrue(both.tiles.values.all { it.video == 1f })
        assertNotNull(both.clock)
        near(CallCard.headerEnd(both, line), CallCard.PILL_CLOCK_W + CallCard.EXPAND_GAP + CallCard.EXPAND + CallCard.PILL_PAD)
        // Only the line's one expand button, none on the tiles (hen: "don't show the full screen button twice").
        assertNotNull(both.expand)
        assertTrue(both.tiles.values.none { it.x < both.expand!!.x + both.expand!!.w && both.expand!!.x < it.x + it.w && it.y < both.expand!!.bottom && both.expand!!.y < it.bottom })
    }

    @Test
    fun inTheHeaderTheExpandButtonIsThereOnlyWithACall() {
        assertNull(CallCard.placeInHeader(CallCard.plan(listOf(p("dana", Way.OFF), p(me, Way.OFF, mine = true))), screen, line).expand)
        assertNull(CallCard.placeInHeader(CallCard.plan(listOf(p("dana", Way.PUSH, 1), p(me, Way.OFF, mine = true))), screen, line).expand, "a push alone: no call")
        // Many faces: the button stays, the faces give way to "+N".
        val many = CallCard.plan((1..8).map { p("u$it", Way.VOICE, it.toLong()) } + p(me, Way.VOICE, 99, mine = true))
        val placed = CallCard.placeInHeader(many, screen, line.copy(contact = null), room = 200f)
        val e = placed.expand!!
        near(e.x + e.w, line.end)
        assertTrue(placed.tiles.values.all { it.x + it.w <= e.x + 0.01f })
    }

    @Test
    fun inTheHeaderManyFacesEndInPlusN() {
        val plan = CallCard.plan((1..8).map { p("u$it", Way.VOICE, it.toLong()) } + p(me, Way.VOICE, 99, mine = true))
        val placed = CallCard.placeInHeader(plan, screen, line.copy(contact = null), room = 200f)
        assertTrue(placed.moreCount > 0)
        assertTrue(me in placed.tiles, "mine kept, last")
        assertTrue(CallCard.headerEnd(placed, line) <= 200f + CallCard.PILL_PAD + 0.01f)
    }

    @Test
    fun oneHandsFreeAloneIsNotACall() {
        val plan = CallCard.plan(listOf(p("dana", Way.VOICE), p(me, Way.OFF, mine = true)))
        assertEquals(Kind.SOLO, plan.kind)
        val placed = CallCard.place(plan, screen)
        assertNotNull(placed.clock, "the time runs from the first hands-free")
        assertEquals(CallCard.Clock.PILL, placed.clockAt)
        val call = CallCard.place(CallCard.plan(listOf(p("dana", Way.VOICE), p(me, Way.VOICE, mine = true))), screen)
        near(call.clock!!.w - placed.clock!!.w, CallCard.HANDSET_W)
    }

    @Test
    fun theTimeStartsWithTheFirstHandsFreeAndTheOthersJoinIt() {
        assertNull(CallCard.started(null, listOf(p("dana", Way.PUSH, 5))))
        val first = CallCard.started(null, listOf(p("dana", Way.VOICE, 100)))
        assertEquals(100L, first)
        assertEquals(100L, CallCard.started(first, listOf(p("dana", Way.VOICE, 100), p(me, Way.VIDEO, 900, mine = true))))
        assertEquals(100L, CallCard.started(first, listOf(p("dana", Way.OFF, 1000), p(me, Way.VIDEO, 900, mine = true))), "goes on after the first leaves")
        assertNull(CallCard.started(first, listOf(p("dana", Way.OFF, 1000), p(me, Way.OFF, 1100, mine = true))))
    }

    @Test
    fun twoHandsFreeOnVoiceAreThePill() {
        val plan = CallCard.plan(listOf(p(me, Way.VOICE, 1, mine = true), p("dana", Way.VOICE, 5)))
        assertEquals(Kind.PILL, plan.kind)
        assertEquals(listOf("dana", me), plan.tiles.map { it.user }, "theirs first, mine last")
        val placed = CallCard.place(plan, screen)
        val pill = assertNotNull(placed.shell)
        near(pill.centreX, screen.width / 2)
        near(pill.y, screen.headerBottom + CallCard.HANG)
        assertEquals(CallCard.Clock.PILL, placed.clockAt)
    }

    @Test
    fun aCameraMakesTheCardUnderTheHeader() {
        val plan = CallCard.plan(listOf(p("dana", Way.VIDEO, 1), p(me, Way.VOICE, 2, mine = true)))
        assertEquals(Kind.CARD, plan.kind)
        val placed = CallCard.place(plan, screen)
        val card = assertNotNull(placed.shell)
        near(card.centreX, screen.width / 2)
        near(card.y, screen.headerBottom + CallCard.HANG)
        near(placed.tiles.getValue("dana").w, CallCard.VIDEO_W)
        near(placed.tiles.getValue(me).w, CallCard.FACE_W)
        assertEquals(1f, placed.tiles.getValue("dana").video)
        assertEquals(0f, placed.tiles.getValue(me).video)
        val chip = assertNotNull(placed.clock)
        near(chip.centreX, card.centreX)
        near(chip.y + chip.h / 2, card.bottom)
    }

    @Test
    fun othersInTheOrderTheyJoinedMineLast() {
        val plan = CallCard.plan(
            listOf(p(me, Way.VIDEO, 0, mine = true), p("noa", Way.VOICE, 30), p("dana", Way.VIDEO, 10), p("avi", Way.PUSH, 5)),
        )
        assertEquals(listOf("dana", "noa", me), plan.tiles.map { it.user })
        assertEquals(listOf("avi"), plan.pushers, "holding Push is not in the call")
    }

    @Test
    fun fourVideosShrinkIntoOneRow() {
        val tiles = listOf("a", "b", "c", me).map { CallCard.Tile(it, true, it == me) }
        val row = CallCard.row(tiles, screen.width - 2 * CallCard.MARGIN)
        assertEquals(4, row.shown.size)
        assertEquals(0, row.more)
        assertTrue(row.scale < 1f && row.scale >= CallCard.MIN_SCALE, "scale ${row.scale}")
        val placed = CallCard.place(CallCard.Plan(Kind.CARD, tiles, emptyList()), screen)
        placed.all.forEach { assertTrue(it.x >= CallCard.MARGIN - 0.01f && it.x + it.w <= screen.width - CallCard.MARGIN + 0.01f, "$it") }
    }

    @Test
    fun threeVideosStayFullSize() {
        val tiles = listOf("a", "b", me).map { CallCard.Tile(it, true, it == me) }
        assertEquals(1f, CallCard.row(tiles, 336f).scale)
    }

    @Test
    fun sixPeopleAreThreeTilesAndMore() {
        val people = listOf("dana", "noa", "avi", "eli", "maya").mapIndexed { i, u -> p(u, if (i % 2 == 0) Way.VIDEO else Way.VOICE, i.toLong()) } +
            p(me, Way.VIDEO, 9, mine = true)
        val plan = CallCard.plan(people)
        val row = CallCard.row(plan.tiles, screen.width - 2 * CallCard.MARGIN)
        assertEquals(listOf("dana", "noa", me), row.shown.map { it.user })
        assertEquals(3, row.more)
        val placed = CallCard.place(plan, screen)
        assertEquals(3, placed.moreCount)
        val more = assertNotNull(placed.more)
        assertTrue(more.x > placed.tiles.getValue(me).x, "+N after mine")
        placed.all.forEach { assertTrue(it.x >= 0f && it.x + it.w <= screen.width, "$it") }
    }

    @Test
    fun aPusherSitsBesideAndNeverMovesTheCard() {
        val call = listOf(p("dana", Way.VIDEO, 1), p(me, Way.VIDEO, 2, mine = true))
        val without = CallCard.place(CallCard.plan(call), screen)
        val with = CallCard.place(CallCard.plan(call + p("avi", Way.PUSH, 3)), screen)
        assertEquals(without.shell, with.shell)
        assertEquals(without.tiles, with.tiles)
        val avi = with.pushers.getValue("avi")
        assertTrue(avi.x >= with.shell!!.x + with.shell.w, "beside, at its end")
    }

    @Test
    fun aPusherGoesUnderWhenThereIsNoRoomBeside() {
        val tiles = listOf("a", "b", "c", me).map { p(it, Way.VIDEO, 0, it == me) }
        val placed = CallCard.place(CallCard.plan(tiles + p("avi", Way.PUSH, 3)), screen)
        val avi = placed.pushers.getValue("avi")
        assertTrue(avi.y > placed.shell!!.bottom, "under the card")
        near(avi.centreX, screen.width / 2)
    }

    @Test
    fun aPusherAloneIsWhereThePillWouldBe() {
        val placed = CallCard.place(CallCard.plan(listOf(p("avi", Way.PUSH), p(me, Way.OFF, mine = true))), screen)
        assertNull(placed.shell)
        val avi = placed.pushers.getValue("avi")
        near(avi.centreX, screen.width / 2)
        near(avi.y + avi.h / 2, screen.headerBottom + CallCard.HANG + CallCard.PILL_H / 2)
    }

    @Test
    fun fullScreenBarIsAtTheBottomInPortraitAndOnTheRightInLandscape() {
        val plan = CallCard.plan(listOf(p("dana", Way.VIDEO, 1), p(me, Way.VIDEO, 2, mine = true)))
        val portrait = CallCard.place(plan, screen.copy(bottom = 20f), full = true)
        val bar = assertNotNull(portrait.bar)
        near(bar.bottom, screen.height)
        near(bar.h, CallCard.BAR + 20f)
        near(bar.w, screen.width)
        val land = CallCard.place(plan, landscape, full = true)
        val side = assertNotNull(land.bar)
        near(side.x + side.w, landscape.width)
        near(side.w, CallCard.BAR)
        // Also in Hebrew: the physical right.
        near(CallCard.place(plan, landscape.copy(rtl = true), full = true).bar!!.let { it.x + it.w }, landscape.width)
    }

    @Test
    fun fullScreenOneToOneIsTheirsEverywhereButTheBarAndMineSmall() {
        val plan = CallCard.plan(listOf(p("dana", Way.VIDEO, 1), p(me, Way.VIDEO, 2, mine = true)))
        val placed = CallCard.place(plan, screen, full = true)
        val dana = placed.tiles.getValue("dana")
        near(dana.x, 0f); near(dana.y, 0f); near(dana.w, screen.width)
        near(dana.bottom, placed.bar!!.y)
        val mine = placed.tiles.getValue(me)
        near(mine.w, CallCard.VIDEO_W)
        assertTrue(mine.y < screen.height / 2 && mine.x > screen.width / 2, "top end, away from the bar")
        val hidden = CallCard.place(plan, screen, full = true, ui = false)
        near(hidden.tiles.getValue("dana").h, screen.height)
        near(hidden.bar!!.y, screen.height)
    }

    @Test
    fun twoVideosAreStackedInPortraitAndSideBySideInLandscape() {
        val plan = CallCard.plan(listOf(p("a", Way.VIDEO, 1), p("b", Way.VIDEO, 2), p(me, Way.OFF, 3, mine = true)))
        val portrait = CallCard.place(plan, screen, full = true)
        near(portrait.tiles.getValue("a").x, portrait.tiles.getValue("b").x)
        near(portrait.tiles.getValue("b").y - portrait.tiles.getValue("a").bottom, CallCard.SEAM)
        val land = CallCard.place(plan, landscape, full = true)
        near(land.tiles.getValue("a").y, land.tiles.getValue("b").y)
        assertTrue(land.tiles.getValue("b").x > land.tiles.getValue("a").x)
    }

    @Test
    fun voiceFacesAreABandBesideTheBarNeverOverAVideo() {
        val plan = CallCard.plan(
            listOf("a", "b", "c").mapIndexed { i, u -> p(u, Way.VIDEO, i.toLong()) } + p("noa", Way.VOICE, 5) +
                p(me, Way.VOICE, 9, mine = true) + p("avi", Way.PUSH, 7),
        )
        val placed = CallCard.place(plan, screen, full = true)
        assertEquals(setOf("noa", me), placed.strip)
        assertTrue(placed.names)
        val noa = placed.tiles.getValue("noa")
        near(noa.w, CallCard.BAND_FACE)
        assertTrue(noa.bottom + CallCard.STRIP_NAME <= placed.bar!!.y + 0.01f, "above the bar")
        val videos = listOf("a", "b", "c").map { placed.tiles.getValue(it) }
        videos.forEach { assertTrue(it.bottom <= noa.y, "$it ends above the band") }
        assertTrue(placed.tiles.getValue(me).x > noa.x, "me last")
        val avi = placed.pushers.getValue("avi")
        near(avi.y, noa.y)
        near(avi.x - placed.tiles.getValue(me).let { it.x + it.w }, CallCard.STRIP_PUSH_GAP)
        // UI hidden: smaller faces at the very bottom, no names; the videos grow into the bar's room.
        val hidden = CallCard.place(plan, screen, full = true, ui = false)
        assertTrue(!hidden.names)
        val noaHidden = hidden.tiles.getValue("noa")
        near(noaHidden.w, CallCard.BAND_FACE_HIDDEN)
        near(noaHidden.bottom, screen.height - CallCard.BAND_PAD)
        assertTrue(hidden.tiles.getValue("a").let { it.w * it.h } > placed.tiles.getValue("a").let { it.w * it.h })
        // Landscape: a column left of the bar.
        val land = CallCard.place(plan, landscape, full = true)
        val col = land.tiles.getValue("noa")
        near(col.x + col.w + CallCard.BAND_PAD, land.bar!!.x)
        listOf("a", "b", "c").forEach { assertTrue(land.tiles.getValue(it).let { r -> r.x + r.w } <= col.x, "videos left of the band") }
    }

    @Test
    fun myCameraIsAlwaysTheSmallWindowTheCardTilesSize() {
        val plan = CallCard.plan(listOf("a", "b", "c").mapIndexed { i, u -> p(u, Way.VIDEO, i.toLong()) } + p(me, Way.VIDEO, 9, mine = true))
        val placed = CallCard.place(plan, screen, full = true)
        val mine = placed.tiles.getValue(me)
        near(mine.w, CallCard.VIDEO_W); near(mine.h, CallCard.VIDEO_H)
        assertTrue(placed.strip.isEmpty())
        // The only camera: the small window over the big faces.
        val alone = CallCard.place(CallCard.plan(listOf(p("dana", Way.VOICE, 1), p(me, Way.VIDEO, 2, mine = true))), screen, full = true)
        near(alone.tiles.getValue(me).w, CallCard.VIDEO_W)
        near(alone.tiles.getValue("dana").w, CallCard.BIG_FACE_TWO)
        assertTrue(alone.strip.isEmpty())
    }

    @Test
    fun theSmallWindowStaysWhereLeftAsAFractionInsideTheArea() {
        val area = LiveRect(0f, 0f, 360f, 600f, 0f)
        val left = CallCard.smallWindow(area, null, landscape = false)
        near(left.x + left.w, 360f - CallCard.SMALL_INSET)
        near(left.y, CallCard.SMALL_INSET)
        // Dragged past the edge: clamped inside.
        val f = CallCard.smallFraction(area, -50f, 300f)
        near(f.first, 0f)
        val at = CallCard.smallWindow(area, f, false)
        near(at.x, CallCard.SMALL_INSET)
        near(at.y, 300f)
        // The area shrinks (the bar shows): the same fraction, still inside.
        val smaller = CallCard.smallWindow(LiveRect(0f, 0f, 360f, 400f, 0f), f, false)
        assertTrue(smaller.bottom <= 400f - CallCard.SMALL_INSET + 0.01f)
        near((smaller.y - CallCard.SMALL_INSET) / (400f - 2 * CallCard.SMALL_INSET - CallCard.SMALL_H), f.second)
    }

    @Test
    fun fullScreenVoiceCallIsBigFacesAndNoBand() {
        val plan = CallCard.plan(listOf(p("dana", Way.VOICE, 1), p(me, Way.VOICE, 2, mine = true)))
        val placed = CallCard.place(plan, screen, full = true)
        assertTrue(placed.strip.isEmpty())
        near(placed.tiles.getValue("dana").w, CallCard.BIG_FACE_TWO)
        near(placed.tiles.getValue("dana").y, placed.tiles.getValue(me).y)
        near((placed.tiles.getValue("dana").x + placed.tiles.getValue(me).let { it.x + it.w }) / 2, screen.width / 2)
    }

    @Test
    fun aLongBandShrinksThenMore() {
        val voices = (1..5).map { CallCard.Tile("v$it", false, false) } + CallCard.Tile(me, false, true)
        val fits = CallCard.strip(voices, emptyList(), 0f, 360f, 0f)!!
        near(fits.size, CallCard.BAND_FACE)
        assertEquals(0, fits.moreCount)
        val many = (1..9).map { CallCard.Tile("v$it", false, false) } + CallCard.Tile(me, false, true)
        val small = CallCard.strip(many, listOf("avi"), 0f, 360f, 0f)!!
        near(small.size, CallCard.STRIP_FACE_MIN)
        assertTrue(small.moreCount > 0)
        assertTrue(me in small.faces, "mine kept")
        (small.faces.values + small.pushers.values + listOfNotNull(small.more)).forEach { assertTrue(it.x >= 0f && it.x + it.w <= 360f, "$it") }
    }

    @Test
    fun soloIsNeverFullScreen() {
        val plan = CallCard.plan(listOf(p("dana", Way.VOICE)))
        assertTrue(!CallCard.place(plan, screen, full = true).full)
        // Already open (the app's full screen on my run alone): it stays.
        assertTrue(CallCard.place(plan, screen, full = true, allowAlone = true).full)
    }

    @Test
    fun hangingUpNarrowsToMyFaceAndTheOthersGoSideways() {
        val plan = CallCard.plan(listOf(p("dana", Way.VOICE, 1), p(me, Way.VOICE, 2, mine = true)))
        val placed = CallCard.place(plan, screen)
        val ended = assertNotNull(CallCard.ended(placed, me, screen))
        near(ended.shell.centreX, placed.shell!!.centreX)
        assertTrue(ended.gone.getValue("dana").x < placed.tiles.getValue("dana").x, "theirs (left of mine) leaves left")
        assertTrue(ended.away().shell.bottom < 0f, "then up past the top")
        assertNull(CallCard.ended(placed, "nobody", screen))
    }

    @Test
    fun rightToLeftMirrorsTheFramesNotTheOrder() {
        val plan = CallCard.plan(listOf(p("dana", Way.VIDEO, 1), p(me, Way.VIDEO, 2, mine = true)))
        val ltr = CallCard.place(plan, screen)
        val rtl = CallCard.place(plan, screen.copy(rtl = true))
        assertTrue(rtl.tiles.getValue("dana").x > rtl.tiles.getValue(me).x)
        near(ltr.shell!!.centreX, rtl.shell!!.centreX)
    }

    @Test
    fun whoCantHearMeIsARowUnderMyFace() {
        val alone = CallCard.place(CallCard.plan(listOf(p(me, Way.PUSH, 1, mine = true))), screen)
        val pill = alone.pushers.getValue(me)
        val two = CallCard.unheardRow(alone, pill, 2, screen)
        near(two.centreX, pill.centreX)
        near(two.y, pill.bottom + CallCard.UNHEARD_GAP)
        near(two.w, 2 * CallCard.UNHEARD_FACE + CallCard.UNHEARD_GAP)
        near(CallCard.unheardRow(alone, pill, 9, screen).w, 4 * CallCard.UNHEARD_FACE + 4 * CallCard.UNHEARD_GAP + CallCard.UNHEARD_MORE_W)
        // The card's time hangs over its edge: the row is clear of it.
        val card = CallCard.place(CallCard.plan(listOf(p("dana", Way.VIDEO, 1), p(me, Way.VIDEO, 2, mine = true))), screen)
        assertTrue(CallCard.unheardRow(card, card.tiles.getValue(me), 2, screen).y > card.clock!!.bottom)
        val edge = CallCard.unheardRow(alone, LiveRect(screen.width - 50f, 90f, 44f, 44f, 0f), 4, screen)
        assertTrue(edge.x + edge.w <= screen.width - CallCard.MARGIN + 0.01f)
    }

    @Test
    fun aFaceGrowsInsideItsTile() {
        near(CallCard.faceSize(LiveRect(0f, 0f, 30f, 30f, 0f, 0f)), 30f)
        near(CallCard.faceSize(LiveRect(0f, 0f, 56f, 112f, 0f, 1f)), 44f)
        near(CallCard.faceSize(LiveRect(0f, 0f, 360f, 700f, 0f, 1f)), CallCard.FULL_FACE)
    }
}
