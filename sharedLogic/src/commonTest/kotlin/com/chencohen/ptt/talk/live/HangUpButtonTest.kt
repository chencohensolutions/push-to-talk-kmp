package com.chencohen.ptt.talk.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HangUpButtonTest {
    @Test
    fun withNobodyATapDoesNothing() {
        assertEquals(HangUpButton.Tap.Nothing, HangUpButton.tap(emptyList(), false))
        assertEquals(HangUpButton.Tap.Nothing, HangUpButton.tap(emptyList(), true))
    }

    @Test
    fun withOneChatATapEndsItAtOnce() {
        assertEquals(HangUpButton.Tap.End("hen"), HangUpButton.tap(listOf("hen"), false))
        assertNull(HangUpButton.badge(1))
        assertNull(HangUpButton.badge(0))
    }

    @Test
    fun withSeveralATapOpensTheMenuAndAnotherClosesIt() {
        assertEquals(HangUpButton.Tap.Menu(true), HangUpButton.tap(listOf("hen", "testbot"), false))
        assertEquals(HangUpButton.Tap.Menu(false), HangUpButton.tap(listOf("hen", "testbot"), true))
        assertEquals(2, HangUpButton.badge(2))
        assertEquals(3, HangUpButton.badge(3))
    }

    @Test
    fun theOpenMenuStaysWithOneRowAndClosesWithNone() {
        assertTrue(HangUpButton.menuStays(true, 2))
        assertTrue(HangUpButton.menuStays(true, 1))
        assertFalse(HangUpButton.menuStays(true, 0))
        assertFalse(HangUpButton.menuStays(false, 2))
        // Open with one row left, a tap on the button closes it; it ends nothing.
        assertEquals(HangUpButton.Tap.Menu(false), HangUpButton.tap(listOf("hen"), true))
    }
}
