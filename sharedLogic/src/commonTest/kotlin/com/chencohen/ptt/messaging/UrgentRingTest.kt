package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Urgent texts that ring loudly (2026-12-05, hen). */
class UrgentRingTest {
    @Test
    fun ringsLoudOnlyForUrgentFromAContactAllowedToIt() {
        val loud = ChatSwitches.with(TalkSettings(), ChatSwitch.URGENT_LOUD, "hen", true)
        assertTrue(UrgentRing.ringsLoud(loud, "hen", "hen", Tone.URGENT))
        assertFalse(UrgentRing.ringsLoud(loud, "hen", "hen", Tone.NORMAL))
        assertFalse(UrgentRing.ringsLoud(loud, "hen", "hen", Tone.QUIET))
        assertFalse(UrgentRing.ringsLoud(loud, "dana", "dana", Tone.URGENT))
        // Through Do Not Disturb alone: urgent, but the usual sound.
        val through = ChatSwitches.with(TalkSettings(), ChatSwitch.URGENT_THROUGH_DND, "hen", true)
        assertFalse(UrgentRing.ringsLoud(through, "hen", "hen", Tone.URGENT))
        assertEquals(Tone.URGENT, ChatSilences.noticeTone(through, "hen", "hen", Tone.URGENT, 0L, 0L))
    }

    @Test
    fun inAGroupTheWriterDecides() {
        val loud = ChatSwitches.with(TalkSettings(), ChatSwitch.URGENT_LOUD, "hen", true)
        assertTrue(UrgentRing.ringsLoud(loud, "group:abc", "hen", Tone.URGENT))
        assertFalse(UrgentRing.ringsLoud(loud, "group:abc", "dana", Tone.URGENT))
    }

    @Test
    fun theTwoSwitchesGoTogether() {
        // Ring loudly on turns the urgent switch on; the urgent switch off takes Ring loudly with it.
        var s = ChatSwitches.with(TalkSettings(), ChatSwitch.URGENT_LOUD, "hen", true)
        assertTrue(ChatSwitches.isOn(s, ChatSwitch.URGENT_THROUGH_DND, "hen"))
        assertEquals(Tone.URGENT, ChatSilences.noticeTone(s, "hen", "hen", Tone.URGENT, 0L, 0L))
        s = ChatSwitches.with(s, ChatSwitch.URGENT_LOUD, "hen", false)
        assertTrue(ChatSwitches.isOn(s, ChatSwitch.URGENT_THROUGH_DND, "hen"))
        s = ChatSwitches.with(s, ChatSwitch.URGENT_LOUD, "hen", true)
        s = ChatSwitches.with(s, ChatSwitch.URGENT_THROUGH_DND, "hen", false)
        assertFalse(ChatSwitches.isOn(s, ChatSwitch.URGENT_LOUD, "hen"))
        assertFalse(UrgentRing.ringsLoud(s, "hen", "hen", Tone.URGENT))
    }

    @Test
    fun theLoudnessIsKeptAudible() {
        assertEquals(1.0, UrgentRing.level(Double.NaN))
        assertEquals(UrgentRing.MIN_LEVEL, UrgentRing.level(0.0))
        assertEquals(1.0, UrgentRing.level(2.0))
        assertEquals(6, UrgentRing.alarmIndex(0.8, min = 1, max = 7))
        assertEquals(7, UrgentRing.alarmIndex(1.0, min = 1, max = 7))
        assertEquals(2, UrgentRing.alarmIndex(0.0, min = 1, max = 7))
        assertEquals(1, UrgentRing.alarmIndex(0.3, min = 0, max = 2))
        assertEquals(15, UrgentRing.alarmIndex(1.0, min = 1, max = 15))
    }
}
