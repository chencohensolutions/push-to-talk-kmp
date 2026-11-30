package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FaceLetterTest {
    @Test
    fun theFirstCharacterUpperCaseNoneWhenBlank() {
        assertEquals("D", FaceLetter.of("dana"))
        assertEquals("ש", FaceLetter.of("שרון"))
        assertEquals(" ", FaceLetter.of(" dana"), "not trimmed: the Chats list's rule")
        assertEquals("ß", FaceLetter.of("ßen"), "one character, not upper-cased into two")
        assertNull(FaceLetter.of(""))
        assertNull(FaceLetter.of("   "))
    }
}
