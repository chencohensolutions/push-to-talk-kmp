package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GroupBeepsTest {
    private val chat = "group:g1"
    private val min = 60_000L

    private fun theirs(id: String, arrived: Long, read: Boolean = false) =
        TextMessage(id = id, user = chat, outgoing = false, body = id, at = arrived - 1_000L, read = read, author = "dana", arrivedAt = arrived)

    private fun mine(id: String, at: Long) = TextMessage(id = id, user = chat, outgoing = true, body = id, at = at, read = true)

    @Test
    fun theFirstMessageBeeps() {
        assertTrue(GroupBeeps.beeps(listOf(theirs("a", 10 * min))))
    }

    @Test
    fun aMessageWithinFiveMinutesOfTheLastIsSilent() {
        assertFalse(GroupBeeps.beeps(listOf(theirs("a", 10 * min), theirs("b", 14 * min))))
    }

    @Test
    fun everyMessageStartsTheFiveMinutesAgain() {
        // 0, 4, 8, 12 minutes apart: only the first beeps, though the last is 12 minutes after it.
        assertFalse(GroupBeeps.beeps(listOf(theirs("a", 0L, read = true), theirs("b", 4 * min, read = true), theirs("c", 8 * min), theirs("d", 12 * min))))
    }

    @Test
    fun fiveQuietMinutesBeepAgain() {
        assertTrue(GroupBeeps.beeps(listOf(theirs("a", 10 * min, read = true), theirs("b", 15 * min))))
        assertTrue(GroupBeeps.beeps(listOf(theirs("a", 10 * min), theirs("b", 30 * min))))
    }

    @Test
    fun myOwnMessagesKeepTheGroupBusy() {
        assertFalse(GroupBeeps.beeps(listOf(theirs("a", 0L, read = true), mine("m", 9 * min), theirs("b", 11 * min))))
    }

    @Test
    fun laterMessagesDontCount() {
        // Only what came before the newest unread counts (a message of mine stamped later, by a clock ahead).
        assertTrue(GroupBeeps.beeps(listOf(theirs("a", 10 * min), mine("m", 11 * min))))
    }

    @Test
    fun nothingUnreadNothingToBeep() {
        assertFalse(GroupBeeps.beeps(listOf(mine("m", 0L))))
        assertFalse(GroupBeeps.beeps(emptyList()))
    }
}
