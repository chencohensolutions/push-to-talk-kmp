package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.CropContent
import com.chencohen.ptt.messaging.LiveContent
import com.chencohen.ptt.messaging.MediaKind
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatShapeTest {
    private fun item(w: Int, h: Int, crop: CropContent? = null, kind: Int = MediaKind.IMAGE) =
        AttachmentContent(id = "a", kind = kind, width = w, height = h, crop = crop)

    /** Its shape with this phone's switch on, and off. */
    private fun both(item: AttachmentContent) = ChatShape.of(item, squares = true) to ChatShape.of(item, squares = false)
    private fun AttachmentContent.square() = copy(shape = AttachmentContent.SQUARE, shapeAt = 1)
    private fun AttachmentContent.whole() = copy(shape = AttachmentContent.WHOLE, shapeAt = 1)

    private val tall = item(3000, 4000)
    private val wide = item(3000, 2000)
    private val even = item(2000, 2000)
    private val video = item(1080, 1920, kind = MediaKind.VIDEO)
    private val film = video.copy(live = LiveContent())

    @Test
    fun nothingChosenThisPhonesSwitchDecides() {
        assertEquals(1f to 0.75f, both(tall))
        assertEquals(1f to 1.5f, both(wide))
        assertEquals(1f to 1f, both(even))
        assertEquals(1f to 0.5625f, both(video))
        assertEquals(1f to 0.4f, both(item(500, 5000)), "a long screenshot")
        assertEquals(1f to 3f, both(item(9000, 1000)), "a panorama")
        // A choice of a later app that this one doesn't know.
        assertEquals(1f to 0.75f, both(tall.copy(shape = 7, shapeAt = 1)))
    }

    @Test
    fun theSendersChoiceWinsOverTheSwitch() {
        for (i in listOf(tall, wide, even, video)) assertEquals(1f to 1f, both(i.square()))
        assertEquals(0.75f to 0.75f, both(tall.whole()))
        assertEquals(1.5f to 1.5f, both(wide.whole()))
        assertEquals(1f to 1f, both(even.whole()))
        assertEquals(0.5625f to 0.5625f, both(video.whole()))
        assertEquals(0.4f to 0.4f, both(item(500, 5000).whole()))
    }

    @Test
    fun aCropByHandWinsOverAll() {
        val off = CropContent(top = 2_500, bottom = 2_500)
        fun all(item: AttachmentContent, shape: Float) = listOf(item, item.square(), item.whole()).forEach {
            assertEquals(shape, both(it).first, 0.001f)
            assertEquals(shape, both(it).second, 0.001f)
        }
        // 3000 x 4000, its sides trimmed to 2000.
        all(item(3000, 4000, CropContent(left = 2_000, right = 1_333)), 0.5f)
        // A little off the top of an upright one: still upright.
        all(item(3000, 5000, CropContent(top = 2_500)), 0.8f)
        all(item(4000, 2000, CropContent(left = 6_250)), 0.75f)
        all(even.copy(crop = off), 2f)
        // A square made by hand.
        all(tall.copy(crop = CropContent(top = 1_250, bottom = 1_250)), 1f)
    }

    @Test
    fun aLiveFilmKeepsItsOwnShape() {
        for (i in listOf(film, film.square(), film.whole())) assertEquals(0.5625f to 0.5625f, both(i))
    }

    @Test
    fun aPointOfInterestAloneIsNoCrop() {
        val pointed = tall.copy(crop = CropContent(focusX = 5_000, focusY = 1_000, hasFocus = true))
        assertEquals(1f to 0.75f, both(pointed))
        assertEquals(0.75f, ChatShape.of(pointed.whole(), squares = true))
        assertTrue(ChatShape.canChoose(pointed))
        // The square slides toward it.
        assertEquals(ChatShape.Square(0f, 10f, 300f), ChatShape.squareIn(pointed, 300f, 400f).let { it.copy(top = it.top.roundToInt().toFloat()) })
        assertEquals(ChatShape.Square(0f, 50f, 300f), ChatShape.squareIn(tall, 300f, 400f))
        assertEquals(ChatShape.Square(50f, 0f, 200f), ChatShape.squareIn(wide, 300f, 200f))
    }

    @Test
    fun oneOfNoKnownSizeIsASquare() {
        for (i in listOf(item(0, 0), item(100, 0))) {
            assertEquals(1f to 1f, both(i))
            assertFalse(ChatShape.canChoose(i))
        }
    }

    @Test
    fun theSenderChoosesOnlyWhereItChangesSomething() {
        for (i in listOf(tall, wide, video, tall.square(), wide.whole())) assertTrue(ChatShape.canChoose(i))
        for (i in listOf(even, item(2000, 2010), film, item(3000, 4000, kind = MediaKind.FILE), tall.copy(crop = CropContent(top = 100)))) assertFalse(ChatShape.canChoose(i))
        assertEquals(listOf(film), ChatShape.choose(listOf(film), "a", square = true, at = 5))
    }

    @Test
    fun aChoiceIsMarkedWithItsTimeAndTheLastOneIsTheLatest() {
        val other = wide.copy(id = "b")
        val whole = ChatShape.choose(listOf(tall, other), "a", square = false, at = 5)
        assertEquals(listOf(tall.copy(shape = AttachmentContent.WHOLE, shapeAt = 5), other), whole)
        assertEquals(whole, ChatShape.choose(whole, "a", square = false, at = 9), "chosen so already")
        // The clock went back.
        assertEquals(6, ChatShape.choose(whole, "a", square = true, at = 2).first().shapeAt)
        // As the draft keeps it until Send, with what was chosen of the groups.
        val kept = PictureGroups.choices(whole)
        assertEquals(PictureChoice(shape = AttachmentContent.WHOLE, shapeAt = 5), kept["a"])
        assertEquals(whole, PictureGroups.chosen(listOf(tall, other), kept))
    }

    @Test
    fun aWideOneGrowsIntoItsSquareWithItsSidesCut() {
        // 300 wide and 200 high, to a square of 300: two thirds of its width are left.
        assertEquals(1f, ChatShape.acrossAt(200f, 200f))
        assertEquals(0.8f, ChatShape.acrossAt(250f, 200f), 0.001f)
        assertEquals(2f / 3, ChatShape.acrossAt(300f, 200f), 0.001f)
        assertEquals(1f, ChatShape.acrossAt(100f, 200f), "a tall one loses its top and bottom")
    }

    @Test
    fun aSentPictureIsCutOnItsWayAsTheChatCutsIt() {
        // All of it on the screen: by its point of interest.
        assertEquals(0.5f, ChatShape.cutFromTop(tall = 400f, high = 300f, focus = 0.5f, scrolled = 0f, room = 400f))
        assertEquals(1f, ChatShape.cutFromTop(400f, 300f, 1f, 0f, 400f))
        // 600 tall in a room of 400: the chat shows 150 to 450 of it. Scrolled by 100, that is 50 to 350 of the room.
        assertEquals(0.5f, ChatShape.cutFromTop(600f, 300f, 0.5f, 100f, 400f))
        assertEquals(0f, ChatShape.cutFromTop(600f, 300f, 0.5f, 200f, 400f), "what is above the room can't come back")
        assertNull(ChatShape.cutFromTop(200f, 200f, 0.5f, 0f, 200f), "nothing goes")
        assertNull(ChatShape.cutFromTop(400f, 300f, 0.5f, 0f, 250f), "a small room shows less than the chat will")
    }
}
