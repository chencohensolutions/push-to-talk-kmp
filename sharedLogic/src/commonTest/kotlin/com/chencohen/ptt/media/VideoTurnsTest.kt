package com.chencohen.ptt.media

import com.chencohen.ptt.media.VideoTurns.Is
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VideoTurnsTest {
    @Test
    fun aVideoPlaysAsItIsScrolledInAndStopsAsItIsScrolledOut() {
        val turns = VideoTurns()
        turns.seen("a", 0.3f, 900f)
        assertNull(turns.current, "too little of it yet")
        turns.seen("a", 0.7f, 600f)
        assertEquals("a", turns.current)
        turns.seen("a", 0.5f, -300f)
        assertNull(turns.current)
    }

    @Test
    fun oneAtATimeAndItKeepsItsTurnUntilItLeavesOrEnds() {
        val turns = VideoTurns()
        turns.seen("low", 1f, 800f)
        turns.seen("high", 1f, 100f)
        assertEquals("low", turns.current, "not taken from the one that plays")
        turns.says("low", Is.DONE)
        assertEquals("high", turns.current, "the next one there")
        turns.says("high", Is.DONE)
        assertNull(turns.current, "each once")
        turns.seen("low", 0f, 1500f)
        turns.seen("low", 0.9f, 700f)
        assertEquals("low", turns.current, "scrolled back to: again")
    }

    @Test
    fun ofTwoThatCameTogetherTheUpperOneIsFirst() {
        val turns = VideoTurns()
        turns.active = false
        turns.seen("low", 1f, 800f)
        turns.seen("high", 1f, 100f)
        turns.active = true
        assertEquals("high", turns.current)
    }

    @Test
    fun nothingPlaysByItselfBesideOneWithItsSound() {
        val turns = VideoTurns()
        turns.seen("a", 1f, 0f)
        turns.seen("b", 0.8f, 500f)
        turns.says("b", Is.ASKED)
        assertNull(turns.current)
        turns.says("b", Is.FREE)
        assertEquals("b", turns.current, "its sound turned off: it goes on in silence")
    }

    @Test
    fun pausedByHandNothingStartsUntilItIsScrolledAway() {
        val turns = VideoTurns()
        turns.seen("a", 1f, 0f)
        turns.seen("b", 1f, 500f)
        turns.says("a", Is.HELD)
        assertNull(turns.current, "it stays paused, and the other doesn't start")
        turns.seen("a", 0.1f, -400f)
        assertEquals("b", turns.current)
        turns.gone("b")
        turns.seen("a", 1f, 0f)
        assertEquals("a", turns.current)
    }

    @Test
    fun underAFullScreenNothingPlays() {
        val turns = VideoTurns()
        turns.seen("a", 1f, 0f)
        turns.active = false
        assertNull(turns.current)
        turns.active = true
        assertEquals("a", turns.current)
    }

    @Test
    fun aVideoTallerThanTheChatCountsByWhatFits() {
        assertEquals(1f, VideoTurns.share(-100f, 1100f, 0f, 800f))
        assertEquals(0.5f, VideoTurns.share(400f, 1600f, 0f, 800f))
        assertEquals(0f, VideoTurns.share(900f, 1000f, 0f, 800f))
    }
}
