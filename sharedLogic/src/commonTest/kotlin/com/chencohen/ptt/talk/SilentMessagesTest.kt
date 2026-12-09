package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.ChatTone
import com.chencohen.ptt.messaging.ChatTones
import com.chencohen.ptt.messaging.Tone
import com.chencohen.ptt.messaging.ToneLength
import com.chencohen.ptt.relay.PushKind
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Send quietly and Send urgent (2026-12-01, hen: the options button in the chat's writing line).
class SilentMessagesTest {
    private val now = 1_000_000L

    @Test
    fun quietAndUrgentAreOneChoiceWithTheirOwnDefaultDurations() {
        var tones = emptyMap<String, ChatTone>()
        assertEquals(Tone.NORMAL, ChatTones.mode(tones, "a", now))

        tones = ChatTones.set(tones, "a", Tone.QUIET, now)
        assertEquals(Tone.QUIET, ChatTones.mode(tones, "a", now))
        assertEquals(ToneLength.UNTIL_OFF, tones.getValue("a").length, "quiet starts until turned off")
        assertNull(ChatTones.endsAt(tones, "a", now))

        // Urgent turns quiet off, and starts at the next message.
        tones = ChatTones.set(tones, "a", Tone.URGENT, now)
        assertEquals(Tone.URGENT, ChatTones.mode(tones, "a", now))
        assertEquals(ToneLength.NEXT, tones.getValue("a").length)
        assertNull(ChatTones.endsAt(tones, "a", now))

        // Quiet again: the other goes off, and a second chat is its own.
        tones = ChatTones.set(tones, "a", Tone.QUIET, now)
        tones = ChatTones.set(tones, "b", Tone.URGENT, now)
        assertEquals(Tone.QUIET, ChatTones.mode(tones, "a", now))
        assertEquals(Tone.URGENT, ChatTones.mode(tones, "b", now))

        tones = ChatTones.set(tones, "a", Tone.NORMAL, now)
        assertEquals(Tone.NORMAL, ChatTones.mode(tones, "a", now))
    }

    @Test
    fun theDurationLineHasFourChoicesAndAnHourEndsByItself() {
        var tones = ChatTones.set(emptyMap(), "a", Tone.QUIET, now)
        tones = ChatTones.setLength(tones, "a", ToneLength.UNTIL_OFF, now)
        assertEquals(Tone.QUIET, ChatTones.mode(tones, "a", now + 10 * ChatTones.HOUR_MS), "until turned off does not end")
        tones = ChatTones.setLength(tones, "a", ToneLength.HOUR, now)
        assertEquals(Tone.QUIET, ChatTones.mode(tones, "a", now + ChatTones.HOUR_MS - 1))
        assertEquals(Tone.NORMAL, ChatTones.mode(tones, "a", now + ChatTones.HOUR_MS), "the hour is over")
        assertEquals(emptyMap(), ChatTones.sent(tones, "a", now + ChatTones.HOUR_MS), "an ended one is dropped")
        // Eight hours: timed too, ends by itself and shows its end.
        tones = ChatTones.set(emptyMap(), "a", Tone.QUIET, now)
        tones = ChatTones.setLength(tones, "a", ToneLength.EIGHT_HOURS, now)
        assertEquals(ToneLength.EIGHT_HOURS, tones.getValue("a").length)
        assertEquals(now + 8 * ChatTones.HOUR_MS, ChatTones.endsAt(tones, "a", now))
        assertEquals(Tone.QUIET, ChatTones.mode(tones, "a", now + 8 * ChatTones.HOUR_MS - 1))
        assertEquals(tones, ChatTones.sent(tones, "a", now), "a send doesn't use it up")
        assertEquals(Tone.NORMAL, ChatTones.mode(tones, "a", now + 8 * ChatTones.HOUR_MS), "the eight hours are over")
        assertEquals(emptyMap(), ChatTones.sent(tones, "a", now + 8 * ChatTones.HOUR_MS), "an ended one is dropped")
        // With nothing on, a length changes nothing.
        assertEquals(emptyMap(), ChatTones.setLength(emptyMap(), "z", ToneLength.NEXT, now))
    }

    @Test
    fun justTheNextMessageIsUsedUpByASendButAnHourStays() {
        val next = ChatTones.set(emptyMap(), "a", Tone.URGENT, now)
        assertEquals(emptyMap(), ChatTones.sent(next, "a", now))
        val hour = ChatTones.setLength(ChatTones.set(emptyMap(), "a", Tone.QUIET, now), "a", ToneLength.HOUR, now)
        assertEquals(hour, ChatTones.sent(hour, "a", now))
        val untilOff = ChatTones.set(emptyMap(), "a", Tone.QUIET, now)
        assertEquals(untilOff, ChatTones.sent(untilOff, "a", now))
    }

    @Test
    fun anUnknownToneIsOrdinaryAndTheStampIsTheMoonOrTheBell() {
        assertEquals(Tone.NORMAL, ChatTones.known(9), "a newer app's tone is an ordinary message")
        assertEquals("🌙 10:00", ChatTones.stamp(Tone.QUIET, "10:00"))
        assertEquals("🔔 10:00", ChatTones.stamp(Tone.URGENT, "10:00"))
        assertEquals("10:00", ChatTones.stamp(Tone.NORMAL, "10:00"))
    }

    @Test
    fun aQuietTextCarriesItsToneBothWaysAndIsUsedOnlyOnce() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        hen.messaging.setTone("testbot", Tone.URGENT)
        assertEquals(Tone.URGENT, hen.messaging.toneOf("testbot"))
        hen.work.launch { hen.messaging.sendText("testbot", "now") }
        advanceUntilIdle()
        assertEquals(Tone.URGENT, hen.chat("testbot").last().tone, "my bubble shows it")
        assertEquals(Tone.URGENT, bot.chat("hen").last().tone, "so does theirs")
        assertEquals(Tone.NORMAL, hen.messaging.toneOf("testbot"), "the next message only")

        hen.messaging.setTone("testbot", Tone.QUIET)
        hen.work.launch { hen.messaging.sendText("testbot", "shh") }
        hen.work.launch { hen.messaging.sendText("testbot", "still shh") }
        advanceUntilIdle()
        assertEquals(listOf(Tone.QUIET, Tone.QUIET), bot.chat("hen").takeLast(2).map { it.tone })
        assertEquals(Tone.QUIET, hen.messaging.toneOf("testbot"), "an hour stays")
        // This phone's own choice never travels: testbot sends as always.
        assertEquals(Tone.NORMAL, bot.messaging.toneOf("hen"))
        hen.stop()
        bot.stop()
    }

    /** hen pushes to testbot, ten packets, and lets go. */
    private suspend fun TestScope.push(hen: TalkPhone): String {
        hen.work.launch { hen.talk.press("testbot") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, 10)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        return id
    }

    @Test
    fun aQuietPushIsNotPlayedOutLoudButSavedAndTheTalkerIsTold() = runTest {
        val (server, hen, bot) = pairedPhones("testbot")
        hen.messaging.setTone("testbot", Tone.QUIET)
        val saved = push(hen)
        assertTrue(PushKind.TALK !in server.pushKinds.takeLast(3), "no talk wake-up")
        assertTrue(bot.speaker.played.isEmpty(), "not out loud")
        assertEquals(listOf(HeardStatus.SAVED_QUIET), bot.host.notifiedWhy, "kept, with a silent notice")
        assertEquals(HeardStatus.SAVED_QUIET, hen.state.talk.heard[saved]?.get("testbot"))
        assertEquals(Tone.QUIET, hen.messaging.toneOf("testbot"), "an hour stays after a push")

        // Switched off: the next push is heard as always.
        hen.messaging.setTone("testbot", Tone.NORMAL)
        push(hen)
        assertEquals(1, bot.speaker.played.size)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aQuietPushIsSavedEvenWhereItsChatIsOpen() = runTest {
        // 2026-12-08, hen: "it will be streamed but not playing at the other end, the other end will transcribe it and
        // be able to play it later" (it played live where the chat was open before).
        val (_, hen, bot) = pairedPhones("testbot")
        bot.messaging.openChat = "hen"
        advanceTimeBy(1_000)
        hen.messaging.setTone("testbot", Tone.QUIET)
        hen.work.launch { hen.talk.press("testbot") }
        advanceTimeBy(3_000)
        hen.mic.say(0, 10)
        hen.work.launch { hen.talk.release() }
        advanceTimeBy(3_000)
        assertTrue(bot.speaker.played.isEmpty(), "on screen too, not out loud")
        assertEquals(listOf(HeardStatus.SAVED_QUIET), bot.host.notifiedWhy, "kept, with a silent notice")
        assertEquals(true, bot.chat("hen").single().clip?.missed, "a saved push, to play later")
        hen.stop()
        bot.stop()
    }

    @Test
    fun anUrgentToneMakesPushesUrgentForJustTheNextOne() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        hen.messaging.setTone("testbot", Tone.URGENT)
        hen.work.launch { hen.talk.press("testbot") }
        advanceUntilIdle()
        assertTrue(hen.state.talk.own!!.urgent, "the push is the red bell")
        hen.mic.say(0, 5)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        assertEquals(Tone.NORMAL, hen.messaging.toneOf("testbot"), "used up")
        hen.stop()
        bot.stop()
    }

    @Test
    fun showIveReadOffKeepsMyReadReceiptsToMyself() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        bot.messaging.setTalkSettings(bot.messaging.talkSettings().let { it.copy(hideRead = it.hideRead + "hen") })
        hen.work.launch { hen.messaging.sendText("testbot", "hi") }
        advanceUntilIdle()
        bot.work.launch { bot.messaging.markRead("hen") }
        advanceUntilIdle()
        assertTrue(bot.chat("hen").last().read, "read on testbot's phone")
        assertTrue(hen.chat("testbot").last().status.name != "READ", "hen isn't told")
        hen.stop()
        bot.stop()
    }

    @Test
    fun aFaceAndAVoiceMessageGoQuietlyOrUrgentToo() = runTest {
        // hen: faces sent while Quiet was on went loud; quiet and urgent apply to everything sent from the chat.
        val (_, hen, bot) = pairedPhones("testbot")
        hen.messaging.setTone("testbot", Tone.QUIET)
        hen.work.launch { hen.messaging.sendFace("testbot", 3, "\uD83D\uDE0A") }
        advanceUntilIdle()
        assertEquals(Tone.QUIET, hen.chat("testbot").last().tone, "my face's stamp")
        assertEquals(Tone.QUIET, bot.chat("hen").last().tone, "so is theirs, and its notification quiet")
        assertTrue(bot.chat("hen").last().face != 0)

        // A voice message from the composer.
        hen.work.launch { hen.talk.startVoice("testbot") }
        advanceUntilIdle()
        hen.mic.say(0, 50)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        val voice = bot.chat("hen").last { it.clip != null }
        assertEquals(Tone.QUIET, voice.tone)
        assertEquals(Tone.QUIET, hen.chat("testbot").last { it.clip != null }.tone)
        assertEquals(Tone.QUIET, hen.messaging.toneOf("testbot"), "an hour stays")

        // Urgent for the next message only: a face goes urgent and uses it up; the next is ordinary.
        hen.messaging.setTone("testbot", Tone.URGENT)
        hen.work.launch { hen.messaging.sendFace("testbot", 1, "x") }
        advanceUntilIdle()
        assertEquals(Tone.URGENT, bot.chat("hen").last().tone)
        assertEquals(Tone.NORMAL, hen.messaging.toneOf("testbot"))
        hen.stop()
        bot.stop()
    }
}
