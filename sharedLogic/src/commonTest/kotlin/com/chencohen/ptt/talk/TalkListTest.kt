package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.CallEntry
import com.chencohen.ptt.messaging.CallOutcome
import com.chencohen.ptt.messaging.TextMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TalkListTest {
    private val names = mapOf("dana" to "Dana", "avi" to "Avi", "noa" to "Noa", "#fam" to "Family", "ron" to "Ron")

    @Test
    fun theChosenOneIsOnTheStageNotInTheListTheRestLatestFirst() {
        val latest = listOf("ron", "noa", "dana", "#fam", "avi")
        assertEquals(listOf("ron", "noa", "#fam", "avi"), TalkList.rows(latest, chosen = "dana", query = "") { names.getValue(it) })
        assertEquals(latest, TalkList.rows(latest, chosen = null, query = "") { names.getValue(it) })
    }

    @Test
    fun searchKeepsTheNamesWithTheWordsInThem() {
        val latest = listOf("ron", "noa", "dana", "#fam", "avi")
        assertEquals(listOf("noa", "dana", "#fam", "avi"), TalkList.rows(latest, chosen = null, query = " A ") { names.getValue(it) })
        assertTrue(TalkList.matches("דנה", ""))
        assertTrue(TalkList.matches("דנה כהן", "כהן"))
        assertFalse(TalkList.matches("Dana", "x"))
    }

    @Test
    fun aMissedCallIsTheirsAndUnanswered() {
        fun call(outgoing: Boolean, outcome: CallOutcome) = TextMessage("c", "dana", outgoing, "", 1L, call = CallEntry(false, outcome))
        assertTrue(TalkList.missedCall(call(false, CallOutcome.MISSED)))
        assertFalse(TalkList.missedCall(call(true, CallOutcome.MISSED)))
        assertFalse(TalkList.missedCall(call(false, CallOutcome.ANSWERED)))
        assertFalse(TalkList.missedCall(TextMessage("t", "dana", false, "hi", 1L)))
        assertFalse(TalkList.missedCall(null))
    }

    @Test
    fun aFaceSaysWhoItIsSoOnlyGroupsAndFacelessContactsKeepTheirName() {
        assertFalse(TalkList.nameShown(group = false, hasFace = true))
        assertTrue(TalkList.nameShown(group = false, hasFace = false))
        assertTrue(TalkList.nameShown(group = true, hasFace = false))
        assertTrue(TalkList.nameShown(group = true, hasFace = true))
    }

    @Test
    fun aRowsTimeIsTheClockTodayTheWeekdayThisWeekElseTheDate() {
        val day = 24 * 60 * 60 * 1000L
        val midnight = 100 * day
        assertEquals(RowStamp.CLOCK, TalkList.stamp(midnight, midnight))
        assertEquals(RowStamp.CLOCK, TalkList.stamp(midnight + 5000, midnight))
        assertEquals(RowStamp.WEEKDAY, TalkList.stamp(midnight - 1, midnight))
        assertEquals(RowStamp.WEEKDAY, TalkList.stamp(midnight - 6 * day, midnight))
        assertEquals(RowStamp.DATE, TalkList.stamp(midnight - 6 * day - 1, midnight))
    }
}
