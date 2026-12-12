package com.chencohen.ptt.talk

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoomViewTest {
    private val key = ByteArray(32) { 5 }

    @Test
    fun aPartSealsAndOpensWithTheKeyAndTheSender() {
        val seen = RoomView.Seen(0.125f, 0f, 0.875f, 1f, 0.75f)
        assertEquals(seen, RoomView.open(key, "testbot.1", RoomView.seal(key, "testbot.1", seen, Random(1))))
    }

    @Test
    fun aWrongKeyOrSenderOpensNothing() {
        val sealed = RoomView.seal(key, "testbot.1", RoomView.Seen(0f, 0f, 1f, 1f, 0.75f), Random(1))
        assertNull(RoomView.open(ByteArray(32) { 9 }, "testbot.1", sealed))
        assertNull(RoomView.open(key, "testbot.2", sealed))
        assertNull(RoomView.open(key, "testbot.1", sealed.copyOf(10)))
    }

    @Test
    fun wholeAndDiffers() {
        val whole = RoomView.Seen(0f, 0f, 1f, 1f, 0.75f)
        assertTrue(whole.whole)
        assertFalse(RoomView.Seen(0.1f, 0f, 0.9f, 1f, 0.75f).whole)
        assertFalse(whole.differs(whole.copy(left = 0.004f)))
        assertTrue(whole.differs(whole.copy(left = 0.02f)))
        assertTrue(whole.differs(null))
    }

    @Test
    fun staleViewsDontCount() {
        RoomViews.heard("chat", "a.1", RoomView.Seen(0f, 0f, 1f, 1f, 0.75f), 1_000L)
        RoomViews.heard("other", "b.1", RoomView.Seen(0f, 0f, 1f, 1f, 0.75f), 1_000L)
        assertEquals(listOf("a.1"), RoomViews.inChat("chat", 2_000L).map { it.viewer })
        assertTrue(RoomViews.inChat("chat", 1_000L + RoomView.STALE_MS).isEmpty())
        RoomViews.forget("a.1")
        RoomViews.forget("b.1")
        assertTrue(RoomViews.ofMe.value.isEmpty())
    }
}
