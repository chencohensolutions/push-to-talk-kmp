package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals

/** The switch between the new way of writing (my draft as a bubble, one bar) and the old one (the box). */
class WritingWayTest {
    @Test
    fun theSwitchChoosesTheBubbleOnlyWhereTheSurfaceCanHaveIt() {
        assertEquals(WritingWay.BUBBLE, WritingWay.of(bubble = true, surfaceLifts = true))
        assertEquals(WritingWay.BOX, WritingWay.of(bubble = false, surfaceLifts = true))
        // The Talk tab, the merged card, a chat I can't write in: the box, whatever the switch.
        assertEquals(WritingWay.BOX, WritingWay.of(bubble = true, surfaceLifts = false))
        assertEquals(WritingWay.BOX, WritingWay.of(bubble = false, surfaceLifts = false))
    }
}
