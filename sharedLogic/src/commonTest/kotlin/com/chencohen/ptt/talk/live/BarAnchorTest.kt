package com.chencohen.ptt.talk.live

import kotlin.test.Test
import kotlin.test.assertEquals

class BarAnchorTest {
    // Chat, Silence and Push (60 dp each with their ends), then Hang up growing out on Push's other side.
    private val pushAt = 158f

    @Test
    fun pushStaysPutAsHangUpComesAndGoes() {
        for (length in listOf(196f, 226f, 256f)) {
            val start = BarAnchor.start(200f, pushAt, length, 8f, 460f)
            assertEquals(200f, start + pushAt)
        }
    }

    @Test
    fun theBarStaysOnTheScreen() {
        // Faces on Chat's side: no room left of Push, so the bar starts at the screen's own margin.
        assertEquals(8f, BarAnchor.start(200f, 266f, 364f, 8f, 392f))
        // No room right of Push: the bar ends at the other margin.
        assertEquals(92f, BarAnchor.start(380f, pushAt, 300f, 8f, 392f))
        // Longer than the screen: centred.
        assertEquals(-10f, BarAnchor.start(200f, pushAt, 420f, 8f, 392f))
    }
}
