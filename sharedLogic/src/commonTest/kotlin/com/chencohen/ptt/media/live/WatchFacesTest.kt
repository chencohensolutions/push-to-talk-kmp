package com.chencohen.ptt.media.live

import kotlin.test.Test
import kotlin.test.assertEquals

class WatchFacesTest {
    private fun who(user: String, behind: Long = 1_800, paused: Boolean = false) = LiveViewer(user, user, behind, paused)

    @Test
    fun theDelayIsToldByHowFarBehindTheyAre() {
        assertEquals(WatchPace.LIVE, who("a", 1_800).pace)
        assertEquals(WatchPace.SLOW, who("a", 12_000).pace)
        assertEquals(WatchPace.BACK, who("a", 290_000).pace)
        assertEquals(WatchPace.PAUSED, who("a", 290_000, paused = true).pace)
    }

    @Test
    fun whoComesAndLeavesIsNewsForAWhile() {
        val f = WatchFaces()
        val a = who("a")
        assertEquals(listOf(WatchFaces.Face(a, WatchFaces.News.CAME)), f.of(listOf(a), 4, 1_000).faces)
        assertEquals(WatchFaces.News.NONE, f.of(listOf(a), 4, 4_000).faces.single().news)
        assertEquals(WatchFaces.News.LEFT, f.of(emptyList(), 4, 5_000).faces.single().news)
        assertEquals(0, f.of(emptyList(), 4, 5_000).more)
        assertEquals(emptyList(), f.of(emptyList(), 4, 8_000).faces)
        assertEquals(WatchFaces.News.CAME, f.of(listOf(a), 4, 9_000).faces.single().news)
    }

    @Test
    fun theyKeepTheirPlacesAndTheRestAreCounted() {
        val f = WatchFaces()
        val all = listOf("a", "b", "c", "d", "e").map { who(it) }
        f.of(all, 3, 0)
        val quiet = f.of(all, 3, 10_000)
        assertEquals(listOf("a", "b", "c"), quiet.faces.map { it.viewer.user })
        assertEquals(2, quiet.more)
        // One more, for whom there is no room, is told in the last place for a while.
        val more = f.of(all + who("f"), 3, 20_000)
        assertEquals(listOf("a", "b", "f"), more.faces.map { it.viewer.user })
        assertEquals(3, more.more)
        assertEquals(listOf("a", "b", "c"), f.of(all + who("f"), 3, 24_000).faces.map { it.viewer.user })
    }
}
