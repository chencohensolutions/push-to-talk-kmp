package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FaceRowsTest {
    @Test
    fun theRowUnderMyNewestMessageIsThereBeforeAnyFace() {
        assertTrue(FaceRows.reserved(faces = 0, mineNewest = true))
        assertTrue(FaceRows.reserved(faces = 2, mineNewest = false))
        assertFalse(FaceRows.reserved(faces = 0, mineNewest = false))
    }

    @Test
    fun anEmptiedRowWaitsForAPauseInWriting() {
        // Emptied at 10 s (a send: my newest is another now), nothing typed since: closes at 13 s.
        assertEquals(13_000, FaceRows.closesAt(10_000, 9_000))
        assertFalse(FaceRows.mayClose(12_999, 10_000, 9_000))
        assertTrue(FaceRows.mayClose(13_000, 10_000, 9_000))
        // Typing on until 14 s: it waits till 17 s.
        assertFalse(FaceRows.mayClose(16_000, 10_000, 14_000))
        assertTrue(FaceRows.mayClose(17_000, 10_000, 14_000))
    }

    @Test
    fun outOfViewItClosesAtOnce() {
        assertTrue(FaceRows.mayClose(10_001, 10_000, 10_000, inView = false))
    }
}
