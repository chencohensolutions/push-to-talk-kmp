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
    fun aMessageWithinAMinuteOfTheLastIsSilent() {
        assertFalse(ChatBeeps.beeps(listOf(theirs("a", 10 * min), theirs("b", 10 * min + 40_000L))))
    }

    @Test
    fun everyMessageStartsTheMinuteAgain() {
        assertFalse(ChatBeeps.beeps(listOf(theirs("a", 0L), theirs("b", 50_000L), theirs("c", 100_000L), theirs("d", 150_000L))))
    }

    @Test
    fun aQuietMinuteBeepsAgain() {
        assertTrue(ChatBeeps.beeps(listOf(theirs("a", 10 * min, read = true), theirs("b", 11 * min))))
    }

    @Test
    fun myReplyEndsTheQuiet() {
        assertTrue(ChatBeeps.beeps(listOf(theirs("a", 0L, read = true), mine("m", 20_000L), theirs("b", 30_000L))))
    }

    @Test
    fun laterMessagesDontCount() {
        assertTrue(ChatBeeps.beeps(listOf(theirs("a", 10 * min), theirs("b", 10 * min + 30_000L, read = true))))
    }

    @Test
    fun nothingUnreadNothingToBeep() {
        assertFalse(ChatBeeps.beeps(listOf(mine("m", 0L))))
        assertFalse(ChatBeeps.beeps(emptyList()))
    }

    @Test
    fun aOneToOneChatToo() {
        fun from(id: String, arrived: Long, read: Boolean = false) =
            TextMessage(id = id, user = "sharon", outgoing = false, body = id, at = arrived - 1_000L, read = read, arrivedAt = arrived)
        assertTrue(ChatBeeps.beeps(listOf(from("a", 10 * min))))
        assertFalse(ChatBeeps.beeps(listOf(from("a", 10 * min), from("b", 10 * min + 30_000L))))
    }

    @Test
    fun soundForTheNextMessageBeepsInABusyChat() {
        val loud = theirs("b", 10 * min + 30_000L).copy(sound = true)
        assertTrue(ChatBeeps.beeps(listOf(theirs("a", 10 * min), loud)))
    }

    @Test
    fun theWriterSeesUntilWhenItArrivesWithoutSound() {
        val group = listOf(theirs("a", 10 * min, read = true), mine("m", 12 * min))
        kotlin.test.assertEquals(13 * min, ChatBeeps.quietUntil(group, 12 * min + 10_000L))
        kotlin.test.assertNull(ChatBeeps.quietUntil(group, 13 * min), "a quiet minute: the next one beeps")
        kotlin.test.assertEquals(11 * min, ChatBeeps.quietUntil(listOf(theirs("a", 10 * min)), 10 * min), "a group member's is another's for the rest")
        val sharon = TextMessage(id = "s", user = "sharon", outgoing = false, body = "s", at = 10 * min, read = true, arrivedAt = 10 * min)
        kotlin.test.assertNull(ChatBeeps.quietUntil(listOf(sharon), 10 * min), "she wrote last: my answer beeps there")
        kotlin.test.assertNull(ChatBeeps.quietUntil(emptyList(), 0L))
    }

    @Test
    fun theDrawerShowsItAtNormalOnly() {
        val talk = TalkSettings()
        val view = ChatOptions.view(talk, "sharon", 13 * min, 0L, 14 * min, true)
        kotlin.test.assertEquals(14 * min, view.quietUntil)
        assertTrue(view.soundNext)
        val quiet = ChatOptions.set(talk, "sharon", ChatOption.QUIET, true, 13 * min)
        kotlin.test.assertNull(ChatOptions.view(quiet, "sharon", 13 * min, 0L, 14 * min, true).quietUntil, "Quiet has its own sign")
        assertFalse(ChatOptions.view(talk, "sharon", 15 * min, 0L, 14 * min, true).soundNext, "over")
    }

    @Test
    fun pushesDontMakeTheChatBusy() {
        val push = theirs("p", 10 * min).copy(body = "", clip = Clip("p", "k", ClipKind.BURST))
        val words = theirs("w", 10 * min + 10_000L).copy(voice = VoiceRef("p", 3_000L))
        assertTrue(ChatBeeps.beeps(listOf(push.copy(read = true), words.copy(read = true), theirs("a", 10 * min + 20_000L))))
        kotlin.test.assertNull(ChatBeeps.quietUntil(listOf(push, words), 10 * min + 20_000L))
        val voiceMessage = theirs("v", 10 * min, read = true).copy(clip = Clip("v", "k", ClipKind.VOICE))
        assertFalse(ChatBeeps.beeps(listOf(voiceMessage, theirs("a", 10 * min + 20_000L))), "a recorded voice message still counts")
    }
}
