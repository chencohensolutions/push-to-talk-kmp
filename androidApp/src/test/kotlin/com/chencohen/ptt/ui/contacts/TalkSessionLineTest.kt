package com.chencohen.ptt.ui.contacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A run of pushes' line keeps its time range start to end in a Hebrew line (2026-11-30, hen). */
class TalkSessionLineTest {
    @Test
    fun theRangeIsALeftToRightIsolateAndEachSideItsOwn() {
        val line = talkSessionLine("לחיצה לדיבור", listOf("אתה" to 54), "21:49", "22:12")
        assertEquals("לחיצה לדיבור · \u2068אתה ×54\u2069 · \u206621:49–22:12\u2069", line)
        // Start first, whatever the language around it.
        assertTrue(line.indexOf("21:49") < line.indexOf("22:12"))
        assertTrue(talkSessionLine("Push-to-talk", listOf("testbot" to 1, "you" to 2), "22:55", "22:55").endsWith("\u206622:55\u2069"))
    }
}
