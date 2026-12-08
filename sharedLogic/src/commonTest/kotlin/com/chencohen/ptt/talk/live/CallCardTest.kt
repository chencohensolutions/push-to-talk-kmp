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
    private fun p(user: String, way: Way, since: Long = 0, mine: Boolean = false) = Person(user, way, since, mine)
    private val me = "me"

    private fun near(a: Float, b: Float) = assertTrue(abs(a - b) < 0.01f, "$a != $b")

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
        near(pill.y + pill.h / 2, screen.headerBottom)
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
        near(avi.y + avi.h / 2, screen.headerBottom)
    }

    @Test
    fun fullScreenOneToOneIsTheirsBigAndMineSmall() {
        val plan = CallCard.plan(listOf(p("dana", Way.VIDEO, 1), p(me, Way.VIDEO, 2, mine = true)))
        val placed = CallCard.place(plan, screen, full = true)
        assertTrue(placed.full)
        assertEquals(LiveRect(0f, 0f, screen.width, screen.height, 1f, 1f), placed.tiles.getValue("dana"))
        val mine = placed.tiles.getValue(me)
        near(mine.w, CallCard.SMALL_W)
        assertTrue(mine.x + mine.w <= screen.width && mine.bottom <= screen.height - CallCard.FULL_BUTTONS)
    }

    @Test
    fun fullScreenGridIsForCamerasOnlyTheRestInTheStrip() {
        val plan = CallCard.plan(
            listOf("a", "b", "c").mapIndexed { i, u -> p(u, Way.VIDEO, i.toLong()) } + p("noa", Way.VOICE, 5) +
                p(me, Way.VOICE, 9, mine = true) + p("avi", Way.PUSH, 7),
        )
        val placed = CallCard.place(plan, screen, full = true)
        assertEquals(setOf("noa", me), placed.strip)
        val noa = placed.tiles.getValue("noa")
        near(noa.w, CallCard.STRIP_FACE)
        assertTrue(noa.bottom <= screen.height - CallCard.FULL_BUTTONS, "above the buttons")
        assertTrue(placed.tiles.getValue(me).x > noa.x, "me last")
        val avi = placed.pushers.getValue("avi")
        near(avi.y, noa.y)
        near(avi.x - placed.tiles.getValue(me).let { it.x + it.w }, CallCard.STRIP_PUSH_GAP)
        // Three videos: two over one, all above the strip.
        val tops = listOf("a", "b", "c").map { placed.tiles.getValue(it) }
        assertEquals(2, tops.map { it.y }.distinct().size)
        tops.forEach { assertTrue(it.bottom <= noa.y, "$it over the strip") }
    }

    @Test
    fun fullScreenFourCamerasAreTwoOverTwoMineIncluded() {
        val plan = CallCard.plan(listOf("a", "b", "c").mapIndexed { i, u -> p(u, Way.VIDEO, i.toLong()) } + p(me, Way.VIDEO, 9, mine = true))
        val placed = CallCard.place(plan, screen, full = true)
        assertEquals(2, placed.tiles.values.map { it.y }.distinct().size)
        assertEquals(placed.tiles.getValue("c").y, placed.tiles.getValue(me).y, "mine last, beside the third")
        assertTrue(placed.strip.isEmpty())
    }

    @Test
    fun fullScreenTwoVideosWithoutMineAreTwoHalves() {
        val plan = CallCard.plan(listOf(p("a", Way.VIDEO, 1), p("b", Way.VIDEO, 2), p(me, Way.VOICE, 3, mine = true)))
        val placed = CallCard.place(plan, screen, full = true)
        assertEquals(setOf(me), placed.strip)
        val strip = placed.tiles.getValue(me)
        val a = placed.tiles.getValue("a")
        val b = placed.tiles.getValue("b")
        near(a.h, b.h)
        near(b.y, a.bottom)
        assertTrue(b.bottom <= strip.y, "the videos end above the strip: no face covers a video")
    }

    @Test
    fun fullScreenOneVideoWithVoicesEndsAboveTheStrip() {
        val plan = CallCard.plan(listOf(p("dana", Way.VIDEO, 1), p("noa", Way.VOICE, 2), p(me, Way.VOICE, 3, mine = true)))
        val placed = CallCard.place(plan, screen, full = true)
        assertTrue(placed.tiles.getValue("dana").bottom <= placed.tiles.getValue("noa").y)
    }

    @Test
    fun fullScreenVoiceCallIsBigFacesAndNoStrip() {
        val plan = CallCard.plan(listOf(p("dana", Way.VOICE, 1), p(me, Way.VOICE, 2, mine = true)))
        val placed = CallCard.place(plan, screen, full = true)
        assertTrue(placed.strip.isEmpty())
        near(placed.tiles.getValue("dana").w, CallCard.BIG_FACE_TWO)
        near(placed.tiles.getValue("dana").y, placed.tiles.getValue(me).y)
        near((placed.tiles.getValue("dana").x + placed.tiles.getValue(me).let { it.x + it.w }) / 2, screen.width / 2)
    }

    @Test
    fun aLongStripShrinksThenMore() {
        val voices = (1..5).map { CallCard.Tile("v$it", false, false) } + CallCard.Tile(me, false, true)
        val fits = CallCard.strip(voices, emptyList(), 360f, 0f)!!
        near(fits.size, CallCard.STRIP_FACE)
        assertEquals(0, fits.moreCount)
        val many = (1..9).map { CallCard.Tile("v$it", false, false) } + CallCard.Tile(me, false, true)
        val small = CallCard.strip(many, listOf("avi"), 360f, 0f)!!
        near(small.size, CallCard.STRIP_FACE_MIN)
        assertTrue(small.moreCount > 0)
        assertTrue(me in small.faces, "mine kept")
        (small.faces.values + small.pushers.values + listOfNotNull(small.more)).forEach { assertTrue(it.x >= 0f && it.x + it.w <= 360f, "$it") }
    }

    @Test
    fun soloIsNeverFullScreen() {
        val plan = CallCard.plan(listOf(p("dana", Way.VOICE)))
        assertTrue(!CallCard.place(plan, screen, full = true).full)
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
    fun aFaceGrowsInsideItsTile() {
        near(CallCard.faceSize(LiveRect(0f, 0f, 30f, 30f, 0f, 0f)), 30f)
        near(CallCard.faceSize(LiveRect(0f, 0f, 56f, 112f, 0f, 1f)), 44f)
        near(CallCard.faceSize(LiveRect(0f, 0f, 360f, 700f, 0f, 1f)), CallCard.FULL_FACE)
    }
}
