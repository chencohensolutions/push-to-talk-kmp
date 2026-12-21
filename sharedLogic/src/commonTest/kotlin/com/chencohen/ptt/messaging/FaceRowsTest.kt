package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FaceRowsTest {
    @Test
    fun aRowHasRoomOnlyWithAFaceOrTheChip() {
        assertFalse(FaceRows.reserved(faces = 0, chip = false))
        assertTrue(FaceRows.reserved(faces = 1, chip = false))
        assertTrue(FaceRows.reserved(faces = 0, chip = true))
    }
}
