package com.chencohen.ptt.film

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HandScaleTest {
    private val light = HandScale(-2f, 2f, rest = 0f)
    private val focus = HandScale(0f, 1f, rest = null)

    @Test
    fun aTapSetsTheValueUnderTheFinger() {
        assertEquals(-2f, light.tapped(0f))
        assertEquals(1f, light.tapped(0.75f), 0.001f)
        assertEquals(2f, light.tapped(1.3f), "past the end is the end")
        assertEquals(0.37f, focus.tapped(0.37f), 0.001f)
    }

    @Test
    fun aDragMovesTheValueItHasWhereverItStarts() {
        assertEquals(1.4f, light.dragged(1f, 0.1f), 0.001f)
        assertEquals(0.6f, light.dragged(1f, -0.1f), 0.001f)
        assertEquals(1f, light.dragged(1f, 0f), 0.001f)
        assertEquals(2f, light.dragged(1.9f, 0.9f), "it stops at the end")
    }

    @Test
    fun aFingerCatchesInTheMiddle() {
        assertEquals(0f, light.tapped(0.51f))
        assertEquals(0f, light.dragged(0.4f, -0.105f))
        assertEquals(0.01f, focus.tapped(0.01f), 0.001f)
    }

    @Test
    fun thereAreNoSteps() {
        val places = (0..1000).map { focus.dragged(0f, it / 1000f) }
        assertEquals(1001, places.distinct().size)
    }

    @Test
    fun itIsFeltAtTheEndsAndTheMiddle() {
        assertTrue(light.ticks(light.tapped(0f)))
        assertTrue(light.ticks(light.tapped(0.5f)))
        assertTrue(focus.ticks(focus.tapped(1f)))
        assertFalse(light.ticks(light.tapped(0.75f)))
    }

    @Test
    fun aValuesPlaceIsWhereATapSetsIt() {
        listOf(0f, 0.1f, 0.6f, 1f).forEach { assertEquals(it, light.place(light.tapped(it)), 0.013f) }
    }
}
