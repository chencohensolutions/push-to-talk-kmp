package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FaceGiftTest {
    private val dana = Contact("dana", "key", paired = true)

    @Test
    fun aContactsPageOffersAFaceOnlyWhileTheyHaveNone() {
        assertEquals(FaceGift.Offer.MAKE, FaceGift.offer(dana, "hen", hasFace = false))
        assertEquals(FaceGift.Offer.NONE, FaceGift.offer(dana, "hen", hasFace = true), "her own face")
        assertEquals(FaceGift.Offer.NONE, FaceGift.offer(dana.copy(theirFaceMadeBy = "noa"), "hen", hasFace = true), "another contact's")
        assertEquals(FaceGift.Offer.MADE, FaceGift.offer(dana.copy(theirFaceMadeBy = "hen"), "hen", hasFace = true))
        assertEquals(FaceGift.Offer.WAITING, FaceGift.offer(dana.copy(faceGiftAt = 5), "hen", hasFace = false))
        assertEquals(FaceGift.Offer.REMOVED, FaceGift.offer(dana.copy(theirFaceRemovedFrom = "hen"), "hen", hasFace = false))
        assertEquals(FaceGift.Offer.MAKE, FaceGift.offer(dana.copy(theirFaceRemovedFrom = "noa"), "hen", hasFace = false))
        assertEquals(FaceGift.Offer.OFF, FaceGift.offer(dana.copy(theirFaceGiftsOff = true, theirFaceRemovedFrom = "hen"), "hen", hasFace = false))
        assertEquals(FaceGift.Offer.NONE, FaceGift.offer(dana.copy(paired = false), "hen", hasFace = false))
        assertEquals(FaceGift.Offer.NONE, FaceGift.offer(dana.copy(blocked = true), "hen", hasFace = false))
    }

    @Test
    fun aFaceIsTakenOnlyWhereTheUserHasNoneOfTheirOwn() {
        assertTrue(FaceGift.takes("hen", hasFace = false, madeBy = "", giftsOff = false))
        assertTrue(FaceGift.takes("hen", hasFace = true, madeBy = "hen", giftsOff = false), "its maker may swap it")
        assertFalse(FaceGift.takes("hen", hasFace = true, madeBy = "", giftsOff = false), "her own")
        assertFalse(FaceGift.takes("hen", hasFace = true, madeBy = "noa", giftsOff = false), "the first one wins")
        assertFalse(FaceGift.takes("hen", hasFace = false, madeBy = "", giftsOff = true), "the switch is off")
    }
}
