package com.chencohen.ptt.talk.live

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

/**
 * The live overlay's places and moves (2026-11-25, hen: "every combined animation in one move"; his phone is in
 * Hebrew): where pills and boxes rest, and that every change is one move for all of them, in either direction.
 */
class LiveLayoutTest {
    private val width = 1080f
    private val gap = 16f
    private val off = 150f
    private val theirPill = LiveItem(LiveLayout.THEIRS, 368f, 166f, video = false)
    private val myPill = LiveItem(LiveLayout.MINE, 390f, 166f, video = false)
    private val theirBox = LiveItem(LiveLayout.THEIRS, 339f, 452f, video = true)
    private val myBox = LiveItem(LiveLayout.MINE, 339f, 452f, video = true)

    private fun place(vararg items: LiveItem, rtl: Boolean = true) = LiveLayout.place(items.toList(), width, gap, rtl)

    /** A motion resting at [items]. */
    private fun resting(vararg items: LiveItem, rtl: Boolean = true) = LiveMotion().also {
        it.target(place(*items, rtl = rtl), off)
        it.frame(0)
        it.frame(1_000)
        assertFalse(it.running)
    }

    /** Every frame of the move [motion] is in, 16 ms apart, from its start to its end. */
    private fun frames(motion: LiveMotion, from: Long = 2_000): List<Map<String, LiveRect>> {
        val out = ArrayList<Map<String, LiveRect>>()
        var t = from
        while (motion.running) {
            motion.frame(t)
            out += motion.rects
            t += 16
        }
        return out
    }

    @Test
    fun oneItemIsCentred() {
        for (rtl in listOf(true, false)) {
            val r = place(theirPill, rtl = rtl).getValue(LiveLayout.THEIRS)
            assertEquals(540f, r.centreX, 0.01f)
            assertEquals(0f, r.y, 0f)
            assertEquals(368f, r.w, 0f)
        }
    }

    @Test
    fun twoItemsAreCentredTogetherTheirsAtTheLanguagesStartSide() {
        val hebrew = place(theirPill, myPill, rtl = true)
        val english = place(theirPill, myPill, rtl = false)
        for (rects in listOf(hebrew, english)) {
            val left = rects.values.minOf { it.x }
            val right = rects.values.maxOf { it.x + it.w }
            // The pair is centred, side by side, the gap between them.
            assertEquals(540f, (left + right) / 2, 0.01f)
            assertEquals(368f + 390f + gap, right - left, 0.01f)
            assertTrue(rects.values.all { it.y == 0f })
        }
        // Hebrew: theirs at the right, mine at the left. English: the other way.
        assertTrue(hebrew.getValue(LiveLayout.THEIRS).x > hebrew.getValue(LiveLayout.MINE).x)
        assertTrue(english.getValue(LiveLayout.THEIRS).x < english.getValue(LiveLayout.MINE).x)
        // Only the order is mirrored: the same two places, counted from the left edge.
        assertEquals(hebrew.getValue(LiveLayout.MINE).x, 540f - (368f + 390f + gap) / 2, 0.01f)
        assertEquals(english.getValue(LiveLayout.THEIRS).x, 540f - (368f + 390f + gap) / 2, 0.01f)
    }

    @Test
    fun mineJoinsWhileTheirsGlidesAsideInOneMove() {
        for (rtl in listOf(true, false)) {
            val motion = resting(theirPill, rtl = rtl)
            val before = motion.rects.getValue(LiveLayout.THEIRS)
            val goal = place(theirPill, myPill, rtl = rtl)
            assertTrue(motion.target(goal, off))
            val all = frames(motion)
            assertTrue(all.size > 10)
            // Mine: in its own place sideways from the first frame, at its own size, coming down from above the
            // screen's top edge; never at the centre, never sliding sideways.
            val mine = all.map { it.getValue(LiveLayout.MINE) }
            assertTrue(mine.all { it.x == goal.getValue(LiveLayout.MINE).x && it.w == 390f && it.h == 166f })
            assertEquals(-(166f + off), mine.first().y, 0.01f)
            assertEquals(0f, mine.last().y, 0f)
            assertTrue(mine.zipWithNext().all { (a, b) -> b.y >= a.y })
            // Theirs: straight from the centre to its side (the right in Hebrew), over the same frames.
            val theirs = all.map { it.getValue(LiveLayout.THEIRS) }
            assertEquals(before.x, theirs.first().x, 0.01f)
            assertEquals(goal.getValue(LiveLayout.THEIRS).x, theirs.last().x, 0f)
            val towards = if (rtl) 1 else -1
            assertTrue(theirs.zipWithNext().all { (a, b) -> (b.x - a.x) * towards >= 0f })
            assertTrue(theirs.all { it.y == 0f })
            // Together: halfway through, both are on their way (not one after the other).
            val mid = all[all.size / 2]
            assertTrue(mid.getValue(LiveLayout.MINE).y in -(166f + off) + 1..-1f)
            assertTrue(kotlin.math.abs(mid.getValue(LiveLayout.THEIRS).x - before.x) > 1f)
            assertTrue(kotlin.math.abs(mid.getValue(LiveLayout.THEIRS).x - goal.getValue(LiveLayout.THEIRS).x) > 1f)
        }
    }

    @Test
    fun oneLeavesUpWhileTheOtherGlidesToTheCentreInOneMove() {
        for (leaver in listOf(LiveLayout.MINE, LiveLayout.THEIRS)) {
            val motion = resting(theirPill, myPill)
            val before = motion.rects
            val stays = if (leaver == LiveLayout.MINE) theirPill else myPill
            assertTrue(motion.target(place(stays), off))
            val all = frames(motion)
            // The leaver: straight up from where it was, out through the top edge.
            val leaving = all.dropLast(1).map { it.getValue(leaver) }
            assertTrue(leaving.all { it.x == before.getValue(leaver).x })
            assertTrue(leaving.zipWithNext().all { (a, b) -> b.y <= a.y })
            assertTrue(leaving.last().y < -(166f + off) * 0.9f)
            // The other: to the centre over the same frames, and alone at the end.
            val staying = all.map { it.getValue(stays.key) }
            assertEquals(before.getValue(stays.key).x, staying.first().x, 0.01f)
            assertEquals(540f, staying.last().centreX, 0.01f)
            val mid = all[all.size / 2]
            assertTrue(mid.getValue(leaver).y < -1f)
            assertTrue(kotlin.math.abs(mid.getValue(stays.key).centreX - 540f) > 1f)
            assertNull(all.last()[leaver])
            assertEquals(1, motion.rects.size)
        }
    }

    @Test
    fun voiceIntoVideoGrowsAboutItsCentreWithItsTopFixed() {
        for (rtl in listOf(true, false)) {
            val motion = resting(myPill, rtl = rtl)
            assertTrue(motion.target(place(myBox, rtl = rtl), off))
            val all = frames(motion).map { it.getValue(LiveLayout.MINE) }
            // One element: its centre and its top never move, it only grows, and its inside turns from pill to box.
            assertTrue(all.all { kotlin.math.abs(it.centreX - 540f) < 0.01f })
            assertTrue(all.all { it.y == 0f })
            assertTrue(all.zipWithNext().all { (a, b) -> b.h >= a.h && b.video >= a.video })
            assertEquals(390f, all.first().w, 0.01f)
            assertEquals(339f, all.last().w, 0f)
            assertEquals(452f, all.last().h, 0f)
            assertEquals(1f, all.last().video, 0f)
            // And back.
            assertTrue(motion.target(place(myPill, rtl = rtl), off))
            val back = frames(motion, 5_000).map { it.getValue(LiveLayout.MINE) }
            assertTrue(back.all { kotlin.math.abs(it.centreX - 540f) < 0.01f && it.y == 0f })
            assertTrue(back.zipWithNext().all { (a, b) -> b.h <= a.h && b.video <= a.video })
            assertEquals(166f, back.last().h, 0f)
            assertEquals(0f, back.last().video, 0f)
        }
    }

    @Test
    fun voiceIntoVideoBesideTheOtherKeepsThePairCentred() {
        val motion = resting(theirPill, myPill)
        assertTrue(motion.target(place(theirPill, myBox), off))
        for (rects in frames(motion)) {
            val left = rects.values.minOf { it.x }
            val right = rects.values.maxOf { it.x + it.w }
            // Mine grows and theirs makes room in the same move: the pair stays centred, tops level, the gap kept.
            assertEquals(540f, (left + right) / 2, 0.01f)
            assertTrue(rects.values.all { it.y == 0f })
            assertEquals(gap, rects.getValue(LiveLayout.THEIRS).x - (rects.getValue(LiveLayout.MINE).x + rects.getValue(LiveLayout.MINE).w), 0.01f)
        }
    }

    @Test
    fun voiceIntoVideoBesideTheOtherStillGrowsAboutItsOwnCentre() {
        // Two are centred as a pair, so the one that grows keeps its own centre exactly (the pair's edge moves out
        // by half of what it gains) and only the other glides: mine at the left in Hebrew, at the right in English.
        for (rtl in listOf(true, false)) {
            val motion = resting(theirPill, myPill, rtl = rtl)
            val centre = motion.rects.getValue(LiveLayout.MINE).centreX
            val theirs = motion.rects.getValue(LiveLayout.THEIRS).centreX
            assertTrue(motion.target(place(theirPill, myBox, rtl = rtl), off))
            val all = frames(motion)
            assertTrue(all.all { kotlin.math.abs(it.getValue(LiveLayout.MINE).centreX - centre) < 0.01f && it.getValue(LiveLayout.MINE).y == 0f })
            assertTrue(all.zipWithNext().all { (a, b) -> b.getValue(LiveLayout.MINE).h >= a.getValue(LiveLayout.MINE).h })
            // Theirs keeps its size and moves towards mine by half of what mine lost in width, over the same frames.
            assertEquals(theirs + (if (rtl) -1 else 1) * (390f - 339f) / 2, all.last().getValue(LiveLayout.THEIRS).centreX, 0.01f)
            assertTrue(all.all { it.getValue(LiveLayout.THEIRS).w == 368f })
        }
    }

    @Test
    fun aBoxComesInAtItsFinalSize() {
        val motion = LiveMotion()
        motion.target(place(theirBox), off)
        val all = frames(motion).map { it.getValue(LiveLayout.THEIRS) }
        assertTrue(all.all { it.w == 339f && it.h == 452f && it.video == 1f && kotlin.math.abs(it.centreX - 540f) < 0.01f })
        assertEquals(-(452f + off), all.first().y, 0.01f)
        assertEquals(0f, all.last().y, 0f)
    }

    @Test
    fun aChangeMidMoveStartsFromWhereEverythingIs() {
        val motion = resting(theirPill)
        motion.target(place(theirPill, myPill), off)
        motion.frame(2_000)
        motion.frame(2_150)
        val mid = motion.rects
        // Mine goes again before it has arrived: it turns back up from where it is, theirs back to the centre.
        assertTrue(motion.target(place(theirPill), off))
        val all = frames(motion, 2_166)
        assertEquals(mid.getValue(LiveLayout.MINE).y, all.first().getValue(LiveLayout.MINE).y, 0.01f)
        assertEquals(mid.getValue(LiveLayout.THEIRS).x, all.first().getValue(LiveLayout.THEIRS).x, 0.01f)
        assertEquals(540f, all.last().getValue(LiveLayout.THEIRS).centreX, 0.01f)
        assertNull(all.last()[LiveLayout.MINE])
        // And one that comes back while it leaves comes down from where it is, not from the top again.
        motion.target(place(theirPill, myPill), off)
        motion.frame(4_000)
        motion.frame(4_150)
        motion.target(place(theirPill), off)
        motion.frame(4_166)
        motion.frame(4_300)
        val leaving = motion.rects.getValue(LiveLayout.MINE)
        assertTrue(motion.leaving(LiveLayout.MINE))
        motion.target(place(theirPill, myPill), off)
        assertFalse(motion.leaving(LiveLayout.MINE))
        assertEquals(leaving.y, frames(motion, 4_316).first().getValue(LiveLayout.MINE).y, 0.01f)
    }

    @Test
    fun aPillsTimeGettingWiderDoesNotStartAMove() {
        val motion = resting(theirPill, myPill)
        val wider = myPill.copy(w = 398f)
        assertFalse(motion.target(place(theirPill, wider), off, small = 40f))
        assertFalse(motion.running)
        assertEquals(place(theirPill, wider), motion.rects)
        // The same places asked again: nothing.
        assertFalse(motion.target(place(theirPill, wider), off, small = 40f))
    }

    @Test
    fun withAnimationsOffEverythingIsInPlaceAtOnce() {
        val motion = resting(theirPill)
        motion.target(place(theirPill, myBox), off)
        motion.frame(2_000, scale = 0f)
        assertFalse(motion.running)
        assertEquals(place(theirPill, myBox), motion.rects)
    }

    @Test
    fun twoVideoBoxesShrinkTogetherToFitTheChatsWidth() {
        // A 360 dp wide chat at 3 px a dp, 12 dp kept clear at each side: two 3:4 boxes 184 dp high would be 282 dp
        // wide with their gap, and fit; in a narrow window they shrink together, never past the edges.
        val shapes = listOf(0.75f, 0.75f)
        val full = 552f
        assertEquals(full, LiveLayout.boxHeight(full, shapes, emptyList(), 1080f - 72f, 18f), 0f)
        val narrow = 720f - 72f
        val h = LiveLayout.boxHeight(full, shapes, emptyList(), narrow, 18f)
        assertTrue(h < full)
        assertEquals(narrow, h * 0.75f * 2 + 18f, 0.01f)
        val rects = LiveLayout.place(listOf(LiveItem(LiveLayout.THEIRS, h * 0.75f, h, true), LiveItem(LiveLayout.MINE, h * 0.75f, h, true)), 720f, 18f, rtl = true)
        assertEquals(36f, rects.values.minOf { it.x }, 0.01f)
        assertEquals(720f - 36f, rects.values.maxOf { it.x + it.w }, 0.01f)
        assertTrue(rects.values.all { it.h == h })
        // A voice pill beside a video box takes its own width first; the box has the rest.
        val beside = LiveLayout.boxHeight(full, listOf(0.75f), listOf(390f), 720f - 72f, 18f)
        assertEquals((720f - 72f - 390f - 18f) / 0.75f, beside, 0.01f)
        // One box alone keeps its full height.
        assertEquals(full, LiveLayout.boxHeight(full, listOf(0.75f), emptyList(), narrow, 18f), 0f)
    }

    @Test
    fun theRowIsCentredOnTheScreenWhereverItsWindowIs() {
        // The floating window's own left edge 40 px left of the screen's: places are counted from the window's edge,
        // and still centred on the screen.
        val rects = LiveLayout.place(listOf(theirPill), width, gap, rtl = true, left = 40f)
        assertEquals(540f + 40f, rects.getValue(LiveLayout.THEIRS).centreX, 0.01f)
    }

    @Test
    fun theHandsFreeDiscFillsInOneMoveWithoutThePillChangingSize() {
        // 2026-11-29, hen picked "B": hands-free, the ring fills into a disc, no handset; the pill keeps its size and
        // place, and the fill comes in the row's own move (300 ms, the row's curve), frame by frame.
        val face = LiveItem(LiveLayout.MINE, 180f, 180f, video = false)
        val handsFree = face.copy(mark = true)
        val motion = resting(face)
        assertEquals(0f, motion.rects.getValue(LiveLayout.MINE).mark, 0f)
        assertTrue(motion.target(place(handsFree), off, small = 100f))
        val all = frames(motion).map { it.getValue(LiveLayout.MINE) }
        assertTrue(all.size > 10, "frames of the move: ${all.size}")
        assertTrue(all.all { it.w == 180f && it.centreX == 540f })
        assertTrue(all.zipWithNext().all { (a, b) -> b.mark >= a.mark })
        assertTrue(all.any { it.mark > 0.2f && it.mark < 0.8f })
        assertEquals(1f, all.last().mark, 0f)
        // And empties again the same way.
        assertTrue(motion.target(place(face), off, small = 100f))
        val back = frames(motion, from = 5_000).map { it.getValue(LiveLayout.MINE) }
        assertTrue(back.zipWithNext().all { (a, b) -> b.mark <= a.mark })
        assertEquals(0f, back.last().mark, 0f)
    }

    @Test
    fun aPillSentAwayGoesUpAsItLookedFilledAndAll() {
        // Stop: the pill leaves as it was, its disc filled, and never changes on the way.
        val handsFree = LiveItem(LiveLayout.MINE, 180f, 180f, video = false, mark = true)
        val motion = resting(handsFree)
        assertTrue(motion.target(emptyMap(), off))
        val all = frames(motion).dropLast(1).map { it.getValue(LiveLayout.MINE) }
        assertTrue(all.size > 10)
        assertTrue(all.all { it.mark == 1f && it.w == 180f && it.centreX == 540f })
        assertTrue(all.zipWithNext().all { (a, b) -> b.y <= a.y })
        assertTrue(motion.rects.isEmpty())
    }

    @Test
    fun aVideoBoxIsNeverFilled() {
        val rects = place(theirPill.copy(mark = true), myBox.copy(mark = true))
        assertEquals(1f, rects.getValue(LiveLayout.THEIRS).mark, 0f)
        assertEquals(0f, rects.getValue(LiveLayout.MINE).mark, 0f)
    }

    @Test
    fun theWindowsGlideIsTheItemsOwnMove() {
        // The floating row's window moves while the items move in it (2026-11-29, hen: "fix animations"; it had its
        // own 250 ms and curve). Begun together and given the same frames, what shows (the window's place plus the
        // item's place in it) goes straight from where it was to where it rests, on the one curve.
        val motion = resting(theirPill)
        val glide = LiveGlide()
        glide.jump(0f, 0f)
        assertFalse(glide.running)
        val from = motion.rects.getValue(LiveLayout.THEIRS)
        assertTrue(motion.target(place(theirPill, myPill), off))
        assertTrue(glide.to(-200f, 60f))
        val to = motion.goals.getValue(LiveLayout.THEIRS)
        var t = 2_000L
        var frames = 0
        while (motion.running || glide.running) {
            motion.frame(t)
            glide.frame(t)
            // Both end in the same frame.
            assertEquals(motion.running, glide.running)
            val e = LiveMotion.ease(((t - 2_000L) / 300f).coerceIn(0f, 1f))
            val r = motion.rects.getValue(LiveLayout.THEIRS)
            assertEquals(from.x + (to.x - 200f - from.x) * e, glide.x + r.x, 0.01f)
            assertEquals(60f * e, glide.y + r.y, 0.01f)
            t += 16
            frames++
        }
        assertTrue(frames > 10)
        assertEquals(-200f, glide.x, 0f)
        assertEquals(60f, glide.y, 0f)
        // The same goal asked again: nothing begins.
        assertFalse(glide.to(-200f, 60f))
    }

    @Test
    fun theWindowsGlideStartsOverFromWhereItIsAndStopsUnderAFinger() {
        val glide = LiveGlide()
        glide.to(100f, 0f)
        glide.frame(0)
        glide.frame(150)
        val mid = glide.x
        assertTrue(mid > 0f && mid < 100f)
        // A new goal mid-way: from where it is, no jump.
        assertTrue(glide.to(0f, 40f))
        glide.frame(160)
        assertEquals(mid, glide.x, 0.01f)
        glide.frame(310)
        assertTrue(glide.x < mid && glide.y > 0f)
        // A finger takes it: it stays where it is.
        glide.stop()
        assertFalse(glide.running)
        val x = glide.x
        glide.frame(1_000)
        assertEquals(x, glide.x, 0f)
        // Animations off: there at once.
        glide.to(7f, 9f)
        glide.frame(2_000, scale = 0f)
        assertFalse(glide.running)
        assertEquals(7f, glide.x, 0f)
        assertEquals(9f, glide.y, 0f)
    }

    @Test
    fun theEaseIsSlowAtBothEndsAndEndsExactly() {
        assertEquals(0f, LiveMotion.ease(0f), 0f)
        assertEquals(1f, LiveMotion.ease(1f), 0f)
        assertTrue(LiveMotion.ease(0.1f) < 0.1f)
        assertTrue(LiveMotion.ease(0.9f) > 0.9f)
        var last = 0f
        for (i in 1..100) {
            val e = LiveMotion.ease(i / 100f)
            assertTrue(e >= last)
            last = e
        }
    }

    // ---- The video pill (2026-12-01, hen) ------------------------------------------------------------------------

    private val pad = VideoPill.PAD
    private val row = VideoPill.CLOCK_ROW

    @Test
    fun aVideoPillIsItsPictureWithPaddingAndTheClockRow() {
        val (w, h) = VideoPill.size(339f, 452f, pad, row)
        assertEquals(339f + 2 * pad, w, 0f)
        assertEquals(pad + 452f + row, h, 0f)
    }

    @Test
    fun twoVideosFitWithTheirPaddingToo() {
        // Wider than the space: shrunk together, the paddings counted.
        val h = LiveLayout.boxHeight(452f, listOf(0.75f, 0.75f), emptyList(), 600f, 6f, pad)
        assertEquals(600f, 2 * (h * 0.75f + 2 * pad) + 6f, 0.01f)
    }

    private fun parts(rtl: Boolean = false) = listOf(VideoPill.Part(LiveLayout.THEIRS, 132f, true), VideoPill.Part(LiveLayout.MINE, 100f, true))

    @Test
    fun joinedCellsTileTheUnionWithTheGapAndPaddingBetweenPictures() {
        for (rtl in listOf(false, true)) {
            val j = VideoPill.joined(parts(), 180f, width, rtl, 0f, pad, row)
            val first = j.cells.values.minBy { it.x }
            val last = j.cells.values.maxBy { it.x }
            assertEquals(j.union.x, first.x, 0.001f)
            assertEquals(j.union.x + j.union.w, last.x + last.w, 0.001f)
            assertEquals(first.x + first.w, last.x, 0.001f, "the cells abut")
            assertEquals(132f + 100f + 3 * pad, j.union.w, 0.001f)
            assertEquals(pad + 180f + row, j.union.h, 0.001f)
            assertTrue(j.cells.values.all { it.h == j.union.h && it.y == 0f })
            val pics = j.pictures.values.sortedBy { it.x }
            assertEquals(pad, pics[0].x - j.union.x, 0.001f, "the pill's edge")
            assertEquals(pad, pics[1].x - (pics[0].x + pics[0].w), 0.001f, "the gap is the padding")
            assertEquals(pad, j.union.x + j.union.w - (pics[1].x + pics[1].w), 0.001f)
            assertEquals(pad, pics[0].y, 0f)
            assertEquals(width / 2, j.clockX, 0.001f, "the clock is at the union's centre")
            assertEquals(pics[0].x + pics[0].w / 2, if (rtl) j.nameX(LiveLayout.MINE) else j.nameX(LiveLayout.THEIRS))
        }
    }

    @Test
    fun theFirstReadsAtTheLanguagesStartSideInAJoinedPill() {
        val en = VideoPill.joined(parts(), 180f, width, false)
        val he = VideoPill.joined(parts(), 180f, width, true)
        assertTrue(en.cells.getValue(LiveLayout.THEIRS).x < en.cells.getValue(LiveLayout.MINE).x)
        assertTrue(he.cells.getValue(LiveLayout.THEIRS).x > he.cells.getValue(LiveLayout.MINE).x)
    }

    @Test
    fun aVoiceFaceTakesASlotAsHighAsThePicture() {
        val j = VideoPill.joined(listOf(VideoPill.Part(LiveLayout.THEIRS, 132f, true), VideoPill.Part(LiveLayout.MINE, 56f, false)), 180f, width, false)
        val face = j.pictures.getValue(LiveLayout.MINE)
        assertEquals(180f, face.h, 0f)
        assertEquals(0f, j.cells.getValue(LiveLayout.MINE).video, 0f)
        assertEquals(1f, j.cells.getValue(LiveLayout.THEIRS).video, 0f)
        assertEquals(width / 2, j.clockX, 0.001f)
    }

    @Test
    fun unionIsTheBoundingFrameOfTheKeysThatAreThere() {
        val u = VideoPill.union(mapOf("a" to LiveRect(10f, 0f, 20f, 30f, 1f), "b" to LiveRect(30f, 5f, 20f, 40f, 1f), "c" to LiveRect(900f, 0f, 1f, 1f, 0f)), listOf("a", "b", "x"))!!
        assertEquals(10f, u.x, 0f)
        assertEquals(40f, u.w, 0f)
        assertEquals(45f, u.bottom, 0f)
        assertNull(VideoPill.union(emptyMap(), listOf("a")))
    }

    @Test
    fun aGuestBesideAVideoLeavesWithoutMovingTheVideo() {
        val video = LiveItem(LiveLayout.MINE, 150f, 200f, video = true)
        val her = LiveItem(LiveLayout.THEIRS, 56f, 56f, video = false, guest = true)
        for (rtl in listOf(false, true)) {
            val alone = LiveLayout.place(listOf(video), width, gap, rtl).getValue(LiveLayout.MINE)
            val both = LiveLayout.place(listOf(her, video), width, gap, rtl)
            assertEquals(alone, both.getValue(LiveLayout.MINE), "the video's rect is the same with her pill beside it")
            val hers = both.getValue(LiveLayout.THEIRS)
            assertEquals(if (rtl) alone.x + alone.w + gap else alone.x - gap - hers.w, hers.x, 0.001f)
        }
    }

    @Test
    fun aGuestsMiddleIsLevelWithTheVideosPicture() {
        val video = LiveItem(LiveLayout.MINE, 150f, 230f, video = true)
        val her = LiveItem(LiveLayout.THEIRS, 56f, 56f, video = false, guest = true)
        val r = LiveLayout.place(listOf(her, video), width, gap, false, guestMiddle = pad + 100f).getValue(LiveLayout.THEIRS)
        assertEquals(pad + 100f, r.y + r.h / 2, 0.001f)
        assertEquals(0f, LiveLayout.place(listOf(her, video), width, gap, false).getValue(LiveLayout.MINE).y, 0f)
    }

    @Test
    fun aGuestWithNoRoomCentresEverythingTogetherAsBefore() {
        val video = LiveItem(LiveLayout.MINE, 1000f, 200f, video = true)
        val her = LiveItem(LiveLayout.THEIRS, 100f, 56f, video = false, guest = true)
        assertEquals(LiveLayout.place(listOf(her.copy(guest = false), video), width, gap, false), LiveLayout.place(listOf(her, video), width, gap, false))
    }

    @Test
    fun twoPillsMergeInOneMoveAndTheUnionIsCentred() {
        for (rtl in listOf(false, true)) {
            val a = LiveItem(LiveLayout.THEIRS, 132f + 2 * pad, pad + 180f + row, video = true)
            val b = LiveItem(LiveLayout.MINE, 100f + 2 * pad, pad + 180f + row, video = true)
            val motion = resting(a, b, rtl = rtl)
            val j = VideoPill.joined(parts(), 180f, width, rtl, 0f)
            assertTrue(motion.target(j.cells, off))
            val steps = frames(motion)
            // Both arrive in the same frame, and each frame moves both.
            val last = steps.last()
            assertEquals(j.cells.getValue(LiveLayout.THEIRS), last.getValue(LiveLayout.THEIRS))
            assertEquals(j.cells.getValue(LiveLayout.MINE), last.getValue(LiveLayout.MINE))
            val u = VideoPill.union(last, last.keys)!!
            assertEquals(width / 2, u.centreX, 0.01f)
            // Reading order is the same in the join as before it.
            assertEquals(a.let { place(a, b, rtl = rtl).getValue(LiveLayout.THEIRS).x < place(a, b, rtl = rtl).getValue(LiveLayout.MINE).x }, last.getValue(LiveLayout.THEIRS).x < last.getValue(LiveLayout.MINE).x)
            assertTrue(steps.dropLast(1).all { it.getValue(LiveLayout.THEIRS) != it.getValue(LiveLayout.MINE) })
        }
    }

    @Test
    fun whenOneLeavesTheSurvivorIsCentredInOneMove() {
        val a = LiveItem(LiveLayout.THEIRS, 132f + 2 * pad, pad + 180f + row, video = true)
        val b = LiveItem(LiveLayout.MINE, 100f + 2 * pad, pad + 180f + row, video = true)
        val motion = LiveMotion()
        motion.target(VideoPill.joined(parts(), 180f, width, false, 0f).cells, off)
        motion.frame(0)
        motion.frame(1_000)
        assertTrue(motion.target(LiveLayout.place(listOf(a), width, gap, false), off))
        val steps = frames(motion)
        assertEquals(width / 2, steps.last().getValue(LiveLayout.THEIRS).centreX, 0.01f)
        assertTrue(steps.any { LiveLayout.MINE in it }, "mine goes up as it looked")
        assertFalse(LiveLayout.MINE in steps.last())
        assertEquals(b.w, b.w)
    }

    @Test
    fun aDroppedItemIsGoneAtOnce() {
        val motion = LiveMotion()
        motion.target(mapOf("a" to LiveRect(0f, 0f, 10f, 10f, 0f), "b" to LiveRect(20f, 0f, 10f, 10f, 0f)), offTop = 5f, inPlace = true)
        motion.drop("a")
        assertEquals(setOf("b"), motion.rects.keys)
        assertEquals(setOf("b"), motion.goals.keys)
    }

    @Test
    fun aPictureOpensEvenlyOnBothSidesWhileItsPillGrows() {
        // 2026-12-01, hen's S25 recording: voice into video, the rim came on one side first and the picture slid.
        val (w, h) = VideoPill.size(150f, 200f)
        for (i in 0..10) {
            val p = i / 10f
            // The frame on its way from a 56 x 70 voice pill.
            val fw = 56f + (w - 56f) * p
            val fh = 70f + (h - 70f) * p
            val o = VideoPill.opening(fw, fh, p, VideoPill.PAD, VideoPill.PAD)
            assertEquals(o.x, fw - o.x - o.w, 0.001f, "the same rim left and right at $p")
            assertEquals(o.x, o.y, 0.001f, "and on top")
            val s = VideoPill.cover(o, 150f, 200f)
            assertTrue(150f * s >= o.w - 0.001f && 200f * s >= o.h - 0.001f, "no gap inside the opening at $p")
        }
        val end = VideoPill.opening(w, h, 1f, VideoPill.PAD, VideoPill.PAD)
        assertEquals(LiveRect(VideoPill.PAD, VideoPill.PAD, 150f, 200f, 1f), end)
        assertEquals(1f, VideoPill.cover(end, 150f, 200f), 0.001f)
    }

    @Test
    fun aJoinedVideoEndsInOneMoveTheirTileOutItsOwnSideAndTheGreyRoundMine() {
        for (rtl in listOf(false, true)) {
            val joint = VideoPill.joined(listOf(VideoPill.Part(LiveLayout.THEIRS, 150f, true), VideoPill.Part(LiveLayout.MINE, 150f, true)), 200f, 400f, rtl)
            val motion = LiveMotion()
            motion.target(joint.cells, offTop = 5f, inPlace = true)
            val theirs = joint.cells.getValue(LiveLayout.THEIRS)
            val mine = joint.cells.getValue(LiveLayout.MINE)
            val ended = LiveLayout.place(listOf(LiveItem(LiveLayout.MINE, 56f, 70f, false)), 400f, 6f, rtl).getValue(LiveLayout.MINE)
            motion.place(EndedVideo.SHELL, joint.union)
            motion.target(mapOf(LiveLayout.MINE to ended, EndedVideo.SHELL to ended), offTop = 5f, away = { EndedVideo.away(it, mine) })
            var last = 0f
            var t = 0L
            while (motion.running) {
                motion.frame(t)
                t += 30
                val gone = EndedVideo.gone(theirs, motion.rects[LiveLayout.THEIRS])
                assertTrue(gone >= last - 0.001f, "their tile only goes ($rtl)")
                last = gone
                val now = motion.rects[LiveLayout.THEIRS] ?: continue
                // Out its own side: left in English, right in Hebrew; level, never up or down.
                assertTrue(if (rtl) now.x >= theirs.x else now.x <= theirs.x)
                assertEquals(theirs.y, now.y, 0.001f)
            }
            assertEquals(1f, EndedVideo.gone(theirs, motion.rects[LiveLayout.THEIRS]), 0.001f)
            assertEquals(ended, motion.rects[EndedVideo.SHELL], "the grey ends round my pill")
            assertEquals(ended, motion.rects[LiveLayout.MINE])
        }
    }
}

