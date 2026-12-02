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
    fun pinnedComeFirstInTheOrderPinnedThenEveryoneLatestFirst() {
        val latest = listOf("ron", "noa", "dana", "#fam", "avi")
        // A pin of a chat that is gone (no longer in the list) is left out.
        assertEquals(listOf("dana", "#fam", "ron", "noa", "avi"), TalkList.order(listOf("dana", "#old", "#fam"), latest))
        assertEquals(latest, TalkList.order(emptyList(), latest))
    }

    @Test
    fun theChosenOneIsOnTheStageNotInTheList() {
        val latest = listOf("ron", "noa", "dana", "#fam", "avi")
        val s = TalkList.sections(listOf("dana", "#fam"), latest, chosen = "dana", query = "") { names.getValue(it) }
        assertEquals(listOf("#fam"), s.pinned)
        assertEquals(listOf("ron", "noa", "avi"), s.everyone)
        val t = TalkList.sections(listOf("dana", "#fam"), latest, chosen = "noa", query = "") { names.getValue(it) }
        assertEquals(listOf("dana", "#fam"), t.pinned)
        assertEquals(listOf("ron", "avi"), t.everyone)
    }

    @Test
    fun searchKeepsTheNamesWithTheWordsInThem() {
        val latest = listOf("ron", "noa", "dana", "#fam", "avi")
        val s = TalkList.sections(listOf("dana", "#fam"), latest, chosen = null, query = " A ") { names.getValue(it) }
        assertEquals(listOf("dana", "#fam"), s.pinned)
        assertEquals(listOf("noa", "avi"), s.everyone)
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
}
