package com.chencohen.ptt.messaging

import com.chencohen.ptt.settings.KeyValueStore
import com.chencohen.ptt.settings.PttSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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

    @Test
    fun theBubbleIsOffUntilTurnedOn() {
        val kept = mutableMapOf<String, String>()
        val settings = PttSettings(object : KeyValueStore {
            override fun getString(key: String) = kept[key]
            override fun putString(key: String, value: String?) {
                if (value == null) kept.remove(key) else kept[key] = value
            }
        })
        assertFalse(settings.draftBubble)
        settings.draftBubble = true
        assertTrue(settings.draftBubble)
    }
}
