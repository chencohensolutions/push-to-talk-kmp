package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GenderTest {
    @Test
    fun oneOrManyPicksTheVariant() {
        assertEquals("_m", Gender.suffix(Gender.MALE))
        assertEquals("_f", Gender.suffix(Gender.FEMALE))
        assertNull(Gender.suffix(Gender.NOT_SET), "not set: the neutral wording")
        assertNull(Gender.suffix(7), "an unknown value from a newer app: the neutral wording")
        assertEquals("_many", Gender.suffixFor(listOf(Gender.FEMALE, Gender.MALE)))
        assertEquals("_f", Gender.suffixFor(listOf(Gender.FEMALE)))
        assertNull(Gender.suffixFor(emptyList()))
    }

    @Test
    fun pickGivesTheNeutralWhenNotKnown() {
        assertEquals("כותב", Gender.pick(Gender.MALE, "כותב", "כותבת", "כתיבה"))
        assertEquals("כותבת", Gender.pick(Gender.FEMALE, "כותב", "כותבת", "כתיבה"))
        assertEquals("כתיבה", Gender.pick(Gender.NOT_SET, "כותב", "כותבת", "כתיבה"))
        assertEquals("כתיבה", Gender.pick(7, "כותב", "כותבת", "כתיבה"), "a value from a newer app")
    }

    @Test
    fun variantKeyFallsBackToTheNeutralKey() {
        val keys = setOf("chat_typing", "chat_typing_m", "chat_typing_f", "group_typing", "group_typing_many", "talk_panel_you")
        assertEquals("chat_typing_f", Gender.variantKey("chat_typing", Gender.FEMALE) { it in keys })
        assertEquals("chat_typing_m", Gender.variantKey("chat_typing", Gender.MALE) { it in keys })
        assertEquals("chat_typing", Gender.variantKey("chat_typing", Gender.NOT_SET) { it in keys })
        assertEquals("talk_panel_you", Gender.variantKey("talk_panel_you", Gender.FEMALE) { it in keys }, "no variant: the neutral")
        assertEquals("group_typing_many", Gender.variantKeyFor("group_typing", listOf(Gender.MALE, Gender.NOT_SET)) { it in keys })
        assertEquals("group_typing", Gender.variantKeyFor("group_typing", listOf(Gender.FEMALE)) { it in keys }, "no group_typing_f here")
        assertEquals("group_typing", Gender.variantKeyFor("group_typing", emptyList()) { it in keys })
    }
}
