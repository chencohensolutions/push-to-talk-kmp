package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.CropContent
import com.chencohen.ptt.messaging.LiveContent
import com.chencohen.ptt.messaging.MediaKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChatShapeTest {
    private fun item(w: Int, h: Int, crop: CropContent? = null, kind: Int = MediaKind.IMAGE) =
        AttachmentContent(id = "a", kind = kind, width = w, height = h, crop = crop)

    @Test
    fun whatIsTallerThanASquareIsOne() {
        assertEquals(1f, ChatShape.of(item(3000, 4000)))
        assertEquals(1f, ChatShape.of(item(1080, 1920, kind = MediaKind.VIDEO)))
        assertEquals(1f, ChatShape.of(item(500, 5000)), "a long screenshot")
    }

    @Test
    fun aSquareAndWhatIsWiderKeepTheirShape() {
        assertEquals(1f, ChatShape.of(item(2000, 2000)))
        assertEquals(1.5f, ChatShape.of(item(3000, 2000)))
        assertEquals(1.6f, ChatShape.of(item(1920, 1200, kind = MediaKind.VIDEO)))
        assertEquals(3f, ChatShape.of(item(9000, 1000)), "a panorama")
    }

    @Test
    fun oneTrimmedByHandKeepsTheShapeItWasGiven() {
        // 3000 x 4000, its sides trimmed to 2000.
        assertEquals(0.5f, ChatShape.of(item(3000, 4000, CropContent(left = 2_000, right = 1_333))), 0.001f)
        // A little off the top of an upright one: still upright.
        assertEquals(0.8f, ChatShape.of(item(3000, 5000, CropContent(top = 2_500))), 0.001f)
        // A wide one trimmed upright.
        assertEquals(0.75f, ChatShape.of(item(4000, 2000, CropContent(left = 6_250))), 0.001f)
        assertEquals(2f, ChatShape.of(item(3000, 3000, CropContent(top = 2_500, bottom = 2_500))), 0.001f)
    }

    @Test
    fun aPointOfInterestAloneIsNoTrim() {
        assertEquals(1f, ChatShape.of(item(3000, 4000, CropContent(focusX = 5_000, focusY = 1_000, hasFocus = true))))
    }

    @Test
    fun oneOfNoKnownSizeIsASquare() {
        assertEquals(1f, ChatShape.of(item(0, 0)))
        assertEquals(1f, ChatShape.of(item(100, 0)))
        assertEquals(1f, ChatShape.own(item(0, 0)))
    }

    @Test
    fun aLiveFilmAndTheDraftKeepTheirOwnShape() {
        assertEquals(0.5625f, ChatShape.of(item(1080, 1920, kind = MediaKind.VIDEO).copy(live = LiveContent())))
        assertEquals(0.75f, ChatShape.own(item(3000, 4000)))
        assertEquals(0.4f, ChatShape.own(item(500, 5000)))
    }

    @Test
    fun aSentPictureIsCutOnItsWayAsTheChatCutsIt() {
        // All of it on the screen: by its point of interest.
        assertEquals(0.5f, ChatShape.cutFromTop(tall = 400f, high = 300f, focus = 0.5f, scrolled = 0f, room = 400f))
        assertEquals(1f, ChatShape.cutFromTop(400f, 300f, 1f, 0f, 400f))
        // 600 tall in a room of 400: the chat shows 150 to 450 of it. Scrolled by 100, that is 50 to 350 of the room.
        assertEquals(0.5f, ChatShape.cutFromTop(600f, 300f, 0.5f, 100f, 400f))
        assertEquals(0f, ChatShape.cutFromTop(600f, 300f, 0.5f, 200f, 400f), "what is above the room can't come back")
        assertNull(ChatShape.cutFromTop(200f, 200f, 0.5f, 0f, 200f), "a wide one goes as it is")
        assertNull(ChatShape.cutFromTop(400f, 300f, 0.5f, 0f, 250f), "a small room shows less than the chat will")
    }
}
