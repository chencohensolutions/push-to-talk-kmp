package com.chencohen.ptt.film

import com.chencohen.ptt.film.HandSlide.Pull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HandSlideTest {
    @Test
    fun aSmallMoveIsStillATap() {
        val s = HandSlide(0.5f, listOf(Pull.Auto))
        s.moved(7f, -5f)
        assertFalse(s.sliding)
        assertEquals(0.5f, s.at)
    }

    @Test
    fun theValueMovesFromWhereItWas() {
        val s = HandSlide(0.5f)
        s.moved(8f, 0f)
        assertTrue(s.sliding)
        assertEquals(0.5f, s.at, "no jump")
        s.moved(48f, 0f)
        assertEquals(0.75f, s.at, 0.001f)
        s.moved(-32f, 0f)
        assertEquals(0.25f, s.at, 0.001f)
    }

    @Test
    fun turningBackAtAnEndAnswersAtOnce() {
        val s = HandSlide(0.9f)
        s.moved(8f, 0f)
        s.moved(108f, 0f)
        assertEquals(1f, s.at)
        s.moved(92f, 0f)
        assertEquals(0.9f, s.at, 0.001f)
    }

    @Test
    fun atTheScreensEdgeTheValueGoesOn() {
        val s = HandSlide(0.5f)
        s.rested(1, 1f)
        assertEquals(0.5f, s.at, "not before it is a slide")
        s.moved(-8f, 0f)
        s.rested(-1, 1f)
        assertEquals(0.25f, s.at, 0.001f)
        s.rested(-1, 9f)
        assertEquals(0f, s.at)
    }

    @Test
    fun aPullGivesItBackAndComingBackDoesNot() {
        val s = HandSlide(0.5f, listOf(Pull.Auto, Pull.Lock))
        s.moved(40f, 0f)
        s.moved(56f, 0f)
        val slid = s.at
        s.moved(80f, 57f)
        assertEquals(Pull.Auto, s.pull)
        s.moved(80f, 104f)
        assertEquals(Pull.Lock, s.pull)
        s.moved(80f, 90f)
        assertEquals(Pull.Lock, s.pull)
        s.moved(80f, 85f)
        assertEquals(Pull.Auto, s.pull)
        s.moved(100f, 41f)
        assertEquals(Pull.Auto, s.pull)
        s.moved(100f, 39f)
        assertNull(s.pull)
        assertEquals(slid, s.at, "nothing moved while it was pulled")
    }

    @Test
    fun aStraightPullIsNoTap() {
        val s = HandSlide(0.5f, listOf(Pull.Auto))
        s.moved(2f, 60f)
        assertTrue(s.sliding)
        assertEquals(Pull.Auto, s.pull)
        val zoom = HandSlide(0.5f)
        zoom.moved(2f, 60f)
        assertFalse(zoom.sliding)
    }

    @Test
    fun theScalesOfLight() {
        val iso = LightScale(25.0, 3200.0)
        assertEquals(0f, iso.place(25.0))
        assertEquals(5 / 7f, iso.place(800.0), 0.001f)
        assertEquals(800.0, iso.tapped(5 / 7f), 0.5)
        assertEquals(1f, iso.place(3322.0), "the camera's own may be past the end")
        val shutter = LightScale.shutter(49_854L..149_993_768L, 30)
        assertEquals("1/30", LightScale.words(shutter.max.toLong()))
        assertEquals("1/60", LightScale.words(LightScale.shutter(49_854L..149_993_768L, 60).max.toLong()))
        assertEquals(listOf("1/20k", "1/125"), listOf(49_854L, 8_000_000L).map(LightScale::short))
    }
}
