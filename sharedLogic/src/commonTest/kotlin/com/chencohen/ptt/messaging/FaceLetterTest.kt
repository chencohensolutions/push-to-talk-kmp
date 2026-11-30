package com.chencohen.ptt.messaging

import com.chencohen.ptt.util.Graphemes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FaceLetterTest {
    @Test
    fun theFirstCharacterUpperCaseNoneWhenBlank() {
        assertEquals("D", FaceLetter.of("dana"))
        assertEquals("ש", FaceLetter.of("שרון"))
        assertEquals("D", FaceLetter.of("  dana"), "leading spaces trimmed")
        assertEquals("ß", FaceLetter.of("ßen"), "one character, not upper-cased into two")
        assertEquals("1", FaceLetter.of("1st"))
        assertNull(FaceLetter.of(""))
        assertNull(FaceLetter.of("   "))
    }

    @Test
    fun anEmojiStaysWhole() {
        assertEquals("😀", FaceLetter.of("😀 Dana"))
        assertEquals("👍🏽", FaceLetter.of("👍🏽yes"), "with its skin tone")
        assertEquals("👨‍👩‍👧‍👦", FaceLetter.of("👨‍👩‍👧‍👦 family"), "a family's ZWJ sequence")
        assertEquals("👩🏽‍💻", FaceLetter.of("👩🏽‍💻dev"), "skin tone and ZWJ")
        assertEquals("🇮🇱", FaceLetter.of("🇮🇱🇺🇸"), "one flag, not two")
        assertEquals(4, FaceLetter.of("🇮🇱x")!!.length, "both regional indicators")
        assertEquals("❤️", FaceLetter.of("❤️love"), "with its variation selector")
        assertEquals("1️⃣", FaceLetter.of("1️⃣ one"), "a keycap")
        assertEquals("🏴󠁧󠁢󠁳󠁣󠁴󠁿", FaceLetter.of("🏴󠁧󠁢󠁳󠁣󠁴󠁿 Scot"), "a subdivision flag's tags")
        assertEquals("😀", FaceLetter.of("  😀"), "after leading spaces")
    }

    @Test
    fun aMarkStaysWithItsLetter() {
        assertEquals("E\u0301", FaceLetter.of("e\u0301mile"), "a combining accent, upper-cased with its letter")
        assertEquals("שָׁ", FaceLetter.of("שָׁלוֹם"), "Hebrew points")
    }

    @Test
    fun graphemes() {
        assertEquals("", Graphemes.first(""))
        assertEquals("a", Graphemes.first("ab"))
        assertEquals("🇮", Graphemes.first("🇮"), "a lone regional indicator")
        assertEquals("a‍", Graphemes.first("a‍"), "a joiner at the end")
    }
}
