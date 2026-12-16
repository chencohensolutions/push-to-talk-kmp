package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChatBeepsTest {
    private val chat = "group:g1"
    private val min = 60_000L

    private fun theirs(id: String, arrived: Long, read: Boolean = false) =
        TextMessage(id = id, user = chat, outgoing = false, body = id, at = arrived - 1_000L, read = read, author = "dana", arrivedAt = arrived)

    private fun mine(id: String, at: Long) = TextMessage(id = id, user = chat, outgoing = true, body = id, at = at, read = true)

    @Test
    fun theFirstMessageBeeps() {
        assertTrue(ChatBeeps.beeps(listOf(theirs("a", 10 * min))))
    }

    @Test
    fun aMessageWithinFiveMinutesOfTheLastIsSilent() {
        assertFalse(ChatBeeps.beeps(listOf(theirs("a", 10 * min), theirs("b", 14 * min))))
    }

    @Test
    fun everyMessageStartsTheFiveMinutesAgain() {
        // 0, 4, 8, 12 minutes apart: only the first beeps, though the last is 12 minutes after it.
        assertFalse(ChatBeeps.beeps(listOf(theirs("a", 0L, read = true), theirs("b", 4 * min, read = true), theirs("c", 8 * min), theirs("d", 12 * min))))
    }

    @Test
    fun fiveQuietMinutesBeepAgain() {
        assertTrue(ChatBeeps.beeps(listOf(theirs("a", 10 * min, read = true), theirs("b", 15 * min))))
        assertTrue(ChatBeeps.beeps(listOf(theirs("a", 10 * min), theirs("b", 30 * min))))
    }

    @Test
    fun myOwnMessagesKeepTheGroupBusy() {
        assertFalse(ChatBeeps.beeps(listOf(theirs("a", 0L, read = true), mine("m", 9 * min), theirs("b", 11 * min))))
    }

    @Test
    fun laterMessagesDontCount() {
        // Only what came before the newest unread counts (a message of mine stamped later, by a clock ahead).
        assertTrue(ChatBeeps.beeps(listOf(theirs("a", 10 * min), mine("m", 11 * min))))
    }

    @Test
    fun nothingUnreadNothingToBeep() {
        assertFalse(ChatBeeps.beeps(listOf(mine("m", 0L))))
        assertFalse(ChatBeeps.beeps(emptyList()))
    }

    @Test
    fun aOneToOneChatBeepsOnceToo() {
        fun from(id: String, arrived: Long, read: Boolean = false) =
            TextMessage(id = id, user = "sharon", outgoing = false, body = id, at = arrived - 1_000L, read = read, arrivedAt = arrived)
        assertTrue(ChatBeeps.beeps(listOf(from("a", 10 * min))))
        assertFalse(ChatBeeps.beeps(listOf(from("a", 10 * min), from("b", 12 * min))))
        assertTrue(ChatBeeps.beeps(listOf(from("a", 10 * min, read = true), from("b", 16 * min))))
    }

    @Test
    fun soundForTheNextMessageBeepsInABusyChat() {
        val loud = theirs("b", 12 * min).copy(sound = true)
        assertTrue(ChatBeeps.beeps(listOf(theirs("a", 10 * min), loud)))
    }

    @Test
    fun theWriterSeesUntilWhenItArrivesWithoutSound() {
        val chat = listOf(theirs("a", 10 * min, read = true), mine("m", 12 * min))
        kotlin.test.assertEquals(17 * min, ChatBeeps.quietUntil(chat, 13 * min))
        kotlin.test.assertNull(ChatBeeps.quietUntil(chat, 17 * min), "quiet five minutes: the next one beeps")
        kotlin.test.assertNull(ChatBeeps.quietUntil(emptyList(), 0L))
    }

    @Test
    fun theDrawerShowsItAtNormalOnly() {
        val talk = TalkSettings()
        val view = ChatOptions.view(talk, "sharon", 13 * min, 0L, 17 * min, true)
        kotlin.test.assertEquals(17 * min, view.quietUntil)
        assertTrue(view.soundNext)
        val quiet = ChatOptions.set(talk, "sharon", ChatOption.QUIET, true, 13 * min)
        kotlin.test.assertNull(ChatOptions.view(quiet, "sharon", 13 * min, 0L, 17 * min, true).quietUntil, "Quiet has its own sign")
        assertFalse(ChatOptions.view(talk, "sharon", 18 * min, 0L, 17 * min, true).soundNext, "over")
    }

    @Test
    fun pushesDontMakeTheChatBusy() {
        val push = theirs("p", 9 * min).copy(body = "", clip = Clip("p", "k", ClipKind.BURST))
        val words = theirs("w", 10 * min).copy(voice = VoiceRef("p", 3_000L))
        assertTrue(ChatBeeps.beeps(listOf(push.copy(read = true), words.copy(read = true), theirs("a", 11 * min))))
        kotlin.test.assertNull(ChatBeeps.quietUntil(listOf(push, words), 11 * min))
        val voiceMessage = theirs("v", 10 * min, read = true).copy(clip = Clip("v", "k", ClipKind.VOICE))
        assertFalse(ChatBeeps.beeps(listOf(voiceMessage, theirs("a", 11 * min))), "a recorded voice message still counts")
    }
}
