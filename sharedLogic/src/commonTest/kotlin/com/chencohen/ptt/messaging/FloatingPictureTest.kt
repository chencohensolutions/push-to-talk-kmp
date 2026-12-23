package com.chencohen.ptt.messaging

import com.chencohen.ptt.messaging.FloatingPicture.Stage
import com.chencohen.ptt.messaging.FloatingPicture.Turn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class FloatingPictureTest {
    private fun picture(w: Int = 1080, h: Int = 810, kind: Int = MediaKind.IMAGE, live: Boolean = false) = AttachmentContent(
        id = "i$w", kind = kind, width = w * 3, height = h * 3,
        previews = listOf(PartContent("b", 1, w, h, "image/jxl"), PartContent("s", 1, w / 2, h / 2, "image/jxl")),
        live = if (live) LiveContent() else null,
    )

    private fun message(vararg items: AttachmentContent, mine: Boolean = false, caption: String = "", id: String = "m") =
        TextMessage(id = id, user = "testbot", outgoing = mine, body = caption, at = 1, media = MediaContent(caption = caption, items = items.toList()))

    private fun near(a: Float, b: Float) = assertTrue(kotlin.math.abs(a - b) < 0.01f, "$a is not $b")

    @Test
    fun aPictureOrAVideoIsDrawnAFileOrALiveFilmIsNot() {
        assertEquals("i1080", FloatingPicture.item(message(picture()))?.id)
        assertEquals("i1080", FloatingPicture.item(message(picture(kind = MediaKind.VIDEO)))?.id)
        assertNull(FloatingPicture.item(message(picture(kind = MediaKind.FILE))))
        assertNull(FloatingPicture.item(message(picture(live = true))))
        assertNull(FloatingPicture.item(TextMessage("t", "testbot", false, "hi", 1)))
        // The first item decides: a file first is a file's bubble, as before.
        assertNull(FloatingPicture.item(message(picture(kind = MediaKind.FILE), picture())))
    }

    @Test
    fun aPrivatePictureIsNeverDrawnCoveredOrOpen() {
        val open = message(picture()).copy(secret = true)
        val covered = PrivateMessages.cover(open)
        assertTrue(covered.covered)
        for (m in listOf(open, covered)) {
            assertNull(FloatingPicture.item(m))
            assertEquals(false, FloatingPicture.centres(m, busy = false))
        }
    }

    @Test
    fun severalPicturesShowTheFirstWithHowManyMore() {
        assertEquals(0, FloatingPicture.more(message(picture())))
        assertEquals(2, FloatingPicture.more(message(picture(), picture(500, 500), picture(400, 300))))
    }

    @Test
    fun theCaptionIsItsOwnBubble() {
        assertEquals("The view", FloatingPicture.caption(message(picture(), caption = "The view")))
        assertNull(FloatingPicture.caption(message(picture(), caption = "  ")))
    }

    @Test
    fun itsPixelsAreItsBiggestPreviewsTheComposition() {
        assertEquals(1080 to 810, FloatingPicture.pixels(picture()))
        val noPreview = AttachmentContent(id = "x", kind = MediaKind.IMAGE, width = 4000, height = 3000, crop = CropContent(top = 2500, bottom = 2500))
        assertEquals(4000 to 1500, FloatingPicture.pixels(noPreview))
    }

    @Test
    fun theCentreFitsItWholeInItsBox() {
        // Wide: as wide as the box allows.
        val wide = FloatingPicture.fit(3000, 1000, 240f, 280f, density = 2.625f)
        near(wide.w, 240f); near(wide.h, 80f)
        // A tall screenshot: as tall as the box allows, never cropped.
        val tall = FloatingPicture.fit(1080, 2400, 240f, 280f, density = 2.625f)
        near(tall.h, 280f); near(tall.w, 126f)
        // Portrait 3:4.
        val portrait = FloatingPicture.fit(1080, 1440, 240f, 280f, density = 2.625f)
        near(portrait.w, 210f); near(portrait.h, 280f)
    }

    @Test
    fun neverEnlargedPastItsOwnPixels() {
        // 200 x 100 pixels at 2.625 px a dp is 76 x 38 dp: it stays so.
        val small = FloatingPicture.fit(200, 100, 240f, 280f, density = 2.625f)
        near(small.w, 200 / 2.625f); near(small.h, 100 / 2.625f)
    }

    @Test
    fun theBubbleIsInsideOneHundredSeventySixByOneHundredFour() {
        val landscape = FloatingPicture.bubble(1080, 810, 2.625f)
        near(landscape.h, 104f); near(landscape.w, 104f * 4 / 3)
        val wide = FloatingPicture.bubble(3000, 1000, 2.625f)
        near(wide.w, 176f); near(wide.h, 176f / 3)
        val tall = FloatingPicture.bubble(1080, 2400, 2.625f)
        near(tall.h, 104f); near(tall.w, 104f * 1080 / 2400)
    }

    @Test
    fun theCentreIsInTheMiddleOfTheRoomUnderTheDrawer() {
        // A 411 dp wide screen, the drawer down to 300, the navigation bar from 870.
        val p = FloatingPicture.centre(411f, 300f, 870f, 1080, 810, 2.625f)!!
        near(p.w, 240f); near(p.h, 180f)
        near(p.x, (411f - 240f) / 2)
        near(p.y + p.h / 2, (300f + 870f) / 2)
    }

    @Test
    fun aSmallerRoomMakesItSmallerAndUnderOneHundredTwentyThereIsNone() {
        // 200 dp between them: 168 of room after the margins.
        val p = FloatingPicture.centre(411f, 600f, 800f, 1080, 1440, 2.625f)!!
        near(p.h, 168f)
        assertTrue(p.y >= 616f - 0.01f && p.bottom <= 784f + 0.01f)
        assertNull(FloatingPicture.centre(411f, 600f, 600f + 32f + 119f, 1080, 1440, 2.625f))
        assertTrue(FloatingPicture.centre(411f, 600f, 600f + 32f + 120f, 1080, 1440, 2.625f) != null)
    }

    @Test
    fun onlyTheirsJustNowAndNothingOfMineGoingOn() {
        assertTrue(FloatingPicture.centres(message(picture()), busy = false))
        assertFalse(FloatingPicture.centres(message(picture(), mine = true), busy = false))
        assertFalse(FloatingPicture.centres(message(picture()).copy(deleted = true), busy = false))
        assertFalse(FloatingPicture.centres(message(picture()), busy = true))
        assertFalse(FloatingPicture.centres(message(picture(kind = MediaKind.FILE)), busy = false))
    }

    @Test
    fun busyIsWordsTheKeyboardPushHandsFreeOrACall() {
        assertFalse(FloatingPicture.busy("", keyboard = false, pushHeld = false, handsFree = false, callLive = false))
        assertTrue(FloatingPicture.busy("Almost there", keyboard = false, pushHeld = false, handsFree = false, callLive = false))
        assertTrue(FloatingPicture.busy("", keyboard = true, pushHeld = false, handsFree = false, callLive = false))
        assertTrue(FloatingPicture.busy("", keyboard = false, pushHeld = true, handsFree = false, callLive = false))
        assertTrue(FloatingPicture.busy("", keyboard = false, pushHeld = false, handsFree = true, callLive = false))
        assertTrue(FloatingPicture.busy("", keyboard = false, pushHeld = false, handsFree = false, callLive = true))
    }

    @Test
    fun itArrivesRestsASecondAndGoesHome() {
        val at = 10_000L
        // Sharp from the start: 400 in, 1 s rest, 300 home.
        assertEquals(Stage.ARRIVING, FloatingPicture.stage(at + 399, at, sharpAt = at))
        assertEquals(Stage.RESTING, FloatingPicture.stage(at + 400, at, sharpAt = at))
        assertEquals(Stage.RESTING, FloatingPicture.stage(at + 1_399, at, sharpAt = at))
        assertEquals(Stage.HOMING, FloatingPicture.stage(at + 1_400, at, sharpAt = at))
        assertEquals(Stage.HOME, FloatingPicture.stage(at + 1_700, at, sharpAt = at))
    }

    @Test
    fun theSecondCountsFromTheLaterOfLandedAndSharpThreeSecondsAtMost() {
        val at = 10_000L
        // Sharp at 1.2 s: it rests until 2.2 s.
        assertEquals(at + 2_200, FloatingPicture.homeAt(at, sharpAt = at + 1_200))
        // Never sharp: home 3 s after landing, blurry.
        assertEquals(at + 400 + 3_000, FloatingPicture.homeAt(at, sharpAt = null))
        // Sharp late: still 3 s after landing at most.
        assertEquals(at + 3_400, FloatingPicture.homeAt(at, sharpAt = at + 3_000))
    }

    @Test
    fun itComesInFromNinetyFourPercent() {
        near(FloatingPicture.scaleIn(0f), 0.94f)
        near(FloatingPicture.scaleIn(1f), 1f)
        near(FloatingPicture.arrived(10_200, 10_000), 0.5f)
    }

    @Test
    fun theMoveHomeChangesPlaceSizeCornersAndShadowTogether() {
        val from = FloatingPicture.Place(85f, 500f, 240f, 180f)
        val to = FloatingPicture.Place(12f, 200f, 139f, 104f)
        val start = FloatingPicture.flight(from, to, 0f)
        assertEquals(from, start.place); near(start.corner, 18f); near(start.shadow, 16f)
        val end = FloatingPicture.flight(from, to, 1f)
        assertEquals(to, end.place); near(end.corner, 14f); near(end.shadow, 0f)
        val mid = FloatingPicture.flight(from, to, 0.5f)
        near(mid.place.x, 48.5f); near(mid.place.w, 189.5f); near(mid.corner, 16f); near(mid.shadow, 8f)
        // On the app's ease: slow at both ends.
        assertTrue(FloatingPicture.homing(10_150, 10_000) in 0.5f..0.95f)
        near(FloatingPicture.homing(10_300, 10_000), 1f)
        near(FloatingPicture.homing(10_000, 10_000), 0f)
    }

    @Test
    fun anotherWaitsForTheFirstToLandAndMoreThanThreeAreBubbles() {
        val q = FloatingPicture.Queue()
        assertEquals(Turn.SHOW, q.offer("a"))
        assertEquals(Turn.WAIT, q.offer("b"))
        assertEquals(Turn.WAIT, q.offer("c"))
        assertEquals(Turn.WAIT, q.offer("d"))
        assertEquals(Turn.BUBBLE, q.offer("e"))
        // Offered again (a recomposition): the same answer, no second place.
        assertEquals(Turn.WAIT, q.offer("b"))
        assertEquals(listOf("b", "c", "d"), q.queue)
        assertEquals("b", q.landed("a"))
        assertEquals("b", q.showing)
        assertEquals(listOf("c", "d"), q.queue)
        assertEquals(listOf("b", "c", "d"), q.clear())
        assertNull(q.showing)
        assertEquals(Turn.SHOW, q.offer("f"))
    }

    @Test
    fun intoAnOpenDrawerItComesInThreeHundred() {
        val at = 10_000L
        assertEquals(Stage.RESTING, FloatingPicture.stage(at + 300, at, sharpAt = at, arriveMs = FloatingPicture.OPEN_ARRIVE_MS))
        assertEquals(at + 1_300, FloatingPicture.homeAt(at, sharpAt = at, arriveMs = FloatingPicture.OPEN_ARRIVE_MS))
    }

    @Test
    fun somethingOfMineMakesTheWaitingOnesBubbles() {
        val q = FloatingPicture.Queue()
        q.offer("a"); q.offer("b"); q.offer("c")
        assertEquals(listOf("b", "c"), q.dropWaiting())
        assertNull(q.landed("a"))
        assertNull(q.showing)
    }

    @Test
    fun aWaitingOneThatWentIsNoLongerWaited() {
        val q = FloatingPicture.Queue()
        q.offer("a"); q.offer("b"); q.offer("c")
        assertNull(q.landed("b"))
        assertEquals("c", q.landed("a"))
    }

    @Test
    fun whatCameJustNowIsWhatTheDrawerDidntListBefore() {
        val a = message(picture(), id = "a")
        val b = TextMessage("b", "testbot", true, "mine", 2)
        val c = message(picture(), id = "c")
        // A drawer that came for a message: its newest, theirs.
        assertEquals(listOf("c"), FloatingPicture.arrivals(null, listOf(a, b, c), asked = false).map { it.id })
        assertEquals(emptyList(), FloatingPicture.arrivals(null, listOf(a, c, b), asked = false).map { it.id })
        // Opened by a tap: bubbles only.
        assertEquals(emptyList(), FloatingPicture.arrivals(null, listOf(a, b, c), asked = true).map { it.id })
        // Open already: the new ones, theirs.
        assertEquals(listOf("c"), FloatingPicture.arrivals(setOf("a"), listOf(a, b, c), asked = true).map { it.id })
    }
}
