package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DrawerResizeTest {
    @Test
    fun followsTheFingerOneToOne() {
        assertEquals(700, DrawerResize.height(600, 100f, least = 300, most = 1500))
        assertEquals(450, DrawerResize.height(600, -150f, least = 300, most = 1500))
    }

    @Test
    fun staysBetweenItsLeastAndMost() {
        assertEquals(300, DrawerResize.height(600, -500f, least = 300, most = 1500))
        assertEquals(1500, DrawerResize.height(600, 2000f, least = 300, most = 1500))
        // The keyboard leaving less than its least: the least.
        assertEquals(300, DrawerResize.height(600, 0f, least = 300, most = 200))
    }

    @Test
    fun theMostIsClearOfTheKeyboardOrTheNavigationBar() {
        assertEquals(2400 - 100 - 130 - 20, DrawerResize.most(2400, 100, keyboard = 0, navBar = 130, gap = 20))
        assertEquals(2400 - 100 - 900 - 20, DrawerResize.most(2400, 100, keyboard = 900, navBar = 130, gap = 20))
    }

    @Test
    fun pulledUpPastItsLeastItCloses() {
        assertEquals(0f, DrawerResize.beyond(600, -200f, least = 300))
        assertEquals(50f, DrawerResize.beyond(600, -350f, least = 300))
        assertFalse(DrawerResize.closes(beyondDp = 47f, velocity = 0f, atLeast = true))
        assertTrue(DrawerResize.closes(beyondDp = 48f, velocity = 0f, atLeast = true))
        assertTrue(DrawerResize.closes(beyondDp = 0f, velocity = -1_300f, atLeast = true))
        assertFalse(DrawerResize.closes(beyondDp = 0f, velocity = 1_300f, atLeast = true))
        // A quick pull that only makes it smaller keeps it.
        assertFalse(DrawerResize.closes(beyondDp = 0f, velocity = -1_300f, atLeast = false))
    }

    @Test
    fun itsHeightIsKeptAsAShareOfTheScreen() {
        assertEquals(0.25f, DrawerResize.share(600, 2400))
        assertEquals(500, DrawerResize.fromShare(0.25f, 2000))
        assertNull(DrawerResize.fromShare(null, 2000))
        assertNull(DrawerResize.share(0, 2400))
    }
}
