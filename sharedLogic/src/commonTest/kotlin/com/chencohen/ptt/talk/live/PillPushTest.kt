package com.chencohen.ptt.talk.live

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Push with its halves in their pill after they stopped, and my hands-free started from it. */
class PillPushTest {
    private val screen = CallCard.Screen(360f, 780f, 30f, 30f, false, 0f)
    private val pill = CallCard.pushers(listOf("testbot"), null, screen).getValue("testbot")

    @Test
    fun theCapsuleIsAfterTheirPillAndOnTheScreen() {
        val c = PillPush.beside(pill)
        assertEquals(pill.x + pill.w + PillPush.GAP_DP, c.x)
        assertEquals(pill.y + pill.h / 2, c.y + c.h / 2)
        assertTrue(c.x + c.w <= screen.width - CallCard.MARGIN)
        assertEquals(c, PillPush.standing(screen), "it stays under the thumb once their pill is gone")
    }

    @Test
    fun myVoiceCallStandsBesideItAndVideosUnderIt() {
        val c = PillPush.standing(screen)
        val me = CallCard.Person("", CallCard.Way.VOICE, 1_000, mine = true)
        val voice = CallCard.place(CallCard.plan(listOf(me)), screen).shell!!
        val (dx, dy) = PillPush.shift(voice, pushers = false, c)
        assertEquals(0f, dy)
        assertEquals(c.x - PillPush.GAP_DP, voice.x + dx + voice.w, 0.01f)
        assertTrue(voice.x + dx >= CallCard.MARGIN)
        // Someone's push pill at its end would be under the capsule: all of it goes below.
        assertTrue(PillPush.shift(voice, pushers = true, c).second > 0f)
        val video = CallCard.place(CallCard.plan(listOf(me.copy(way = CallCard.Way.VIDEO))), screen).shell!!
        val under = PillPush.shift(video, pushers = false, c)
        assertEquals(0f, under.first)
        assertEquals(c.bottom + PillPush.GAP_DP, video.y + under.second, 0.01f)
    }

    @Test
    fun theRunLastsAsLongAsImHandsFree() {
        val run = PillRun()
        assertNull(run.update(0) { true })
        run.locked("testbot", 1_000)
        assertEquals("testbot", run.update(1_100) { false }, "the state follows a moment later")
        assertTrue(run.pending)
        assertEquals("testbot", run.update(1_200) { true })
        assertEquals("testbot", run.update(60_000) { true })
        assertNull(run.update(60_100) { false })
        assertNull(run.update(60_200) { true }, "a new one there wasn't started here")
    }

    @Test
    fun aRunThatNeverBeganOrWasStoppedIsOver() {
        val run = PillRun()
        run.locked("testbot", 1_000)
        assertNull(run.update(1_000 + PillRun.WAIT_MS) { false })
        run.locked("testbot", 9_000)
        run.stopped()
        assertNull(run.update(9_100) { true })
    }
}
