package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.ChatOption
import com.chencohen.ptt.messaging.ChatOptions
import com.chencohen.ptt.messaging.ChatTones
import com.chencohen.ptt.messaging.ClipContent
import com.chencohen.ptt.messaging.Content
import com.chencohen.ptt.messaging.ContentCodec
import com.chencohen.ptt.messaging.HeardLine
import com.chencohen.ptt.messaging.MessageStatus
import com.chencohen.ptt.messaging.OptionChipKind
import com.chencohen.ptt.messaging.TalkHeardContent
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messaging.Tone
import com.chencohen.ptt.messaging.ToneLength
import com.chencohen.ptt.messaging.Whisper
import com.chencohen.ptt.messaging.heardLine
import com.chencohen.ptt.messaging.Clip
import com.chencohen.ptt.messaging.ClipKind
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Whisper (2026-12-16, hen; mock send-volume/, "A"): my voice softly on their phone, chosen in the chat's options.
class WhisperTest {
    private val hour = ChatTones.HOUR_MS
    private val day = 24 * hour

    /** Israel in winter: two hours ahead of UTC. */
    private val israel: (Long) -> Long = { 2 * hour }

    /** A UTC time that is [h]:[m] on day [d] of a clock [offset] ahead of UTC. */
    private fun at(d: Int, h: Int, m: Int = 0, offset: Long = 2 * hour) = d * day + h * hour + m * 60_000L - offset

    @Test
    fun whisperQuietAndUrgentAreOneChoiceAndTheChosenOneTappedAgainIsNormal() {
        val now = at(100, 23, 40)
        var talk = ChatOptions.set(TalkSettings(), "sharon", ChatOption.WHISPER, true, now, israel)
        assertEquals(Tone.WHISPER, ChatTones.mode(talk.tones, "sharon", now))
        assertEquals(ToneLength.UNTIL_OFF, talk.tones.getValue("sharon").length, "until I turn it off, first")
        talk = ChatOptions.set(talk, "sharon", ChatOption.QUIET, true, now, israel)
        assertEquals(Tone.QUIET, ChatTones.mode(talk.tones, "sharon", now), "Quiet turns Whisper off")
        talk = ChatOptions.set(talk, "sharon", ChatOption.WHISPER, true, now, israel)
        talk = ChatOptions.set(talk, "sharon", ChatOption.URGENT, true, now, israel)
        assertEquals(Tone.URGENT, ChatTones.mode(talk.tones, "sharon", now), "Urgent turns it off too")
        talk = ChatOptions.set(talk, "sharon", ChatOption.WHISPER, true, now, israel)
        talk = ChatOptions.set(talk, "sharon", ChatOption.WHISPER, false, now, israel)
        assertEquals(Tone.NORMAL, ChatTones.mode(talk.tones, "sharon", now), "tapped again: Normal")
    }

    @Test
    fun whisperOffersUntilOffNextMessageAnHourAndUntilSeven() {
        assertEquals(listOf(ToneLength.UNTIL_OFF, ToneLength.NEXT, ToneLength.HOUR, ToneLength.UNTIL_SEVEN), ChatTones.lengths(Tone.WHISPER))
        assertEquals(ToneLength.UNTIL_OFF, ChatTones.defaultLength(Tone.WHISPER))
        // Until 7:00 is Whisper's: Quiet and Urgent refuse it.
        assertTrue(ToneLength.UNTIL_SEVEN !in ChatTones.lengths(Tone.QUIET))
        val now = at(100, 12)
        val quiet = ChatTones.set(emptyMap(), "a", Tone.QUIET, now)
        assertEquals(quiet, ChatTones.setLength(quiet, "a", ToneLength.UNTIL_SEVEN, now, israel))
    }

    @Test
    fun untilSevenEndsAtTheNextSevenOClockAcrossMidnight() {
        // 23:40: tomorrow's 7:00, 7 h 20 min away.
        val late = at(100, 23, 40)
        assertEquals(at(101, 7), ChatTones.nextSeven(late, israel))
        assertEquals(7 * hour + 20 * 60_000L, ChatTones.nextSeven(late, israel) - late)
        // Past midnight, 0:30: the same night's 7:00.
        assertEquals(at(101, 7), ChatTones.nextSeven(at(101, 0, 30), israel))
        // 6:00: an hour away; at 7:00 exactly, tomorrow's.
        assertEquals(at(101, 7), ChatTones.nextSeven(at(101, 6), israel))
        assertEquals(at(102, 7), ChatTones.nextSeven(at(101, 7), israel))
        // Behind UTC (New York, five hours behind): 23:40 there is the next day in UTC, still 7:00 by its clock.
        val ny: (Long) -> Long = { -5 * hour }
        assertEquals(at(101, 7, offset = -5 * hour), ChatTones.nextSeven(at(100, 23, 40, offset = -5 * hour), ny))
        // The clock goes forward an hour at 2:00 in the night: 7:00 by the new clock, an hour sooner.
        val change = at(101, 2, offset = 2 * hour)
        val dst: (Long) -> Long = { t -> if (t >= change) 3 * hour else 2 * hour }
        assertEquals(at(101, 7, offset = 3 * hour), ChatTones.nextSeven(at(100, 23, 40), dst))

        // Through the drawer: it ends by itself then, and the drawer says when.
        var talk = ChatOptions.set(TalkSettings(), "sharon", ChatOption.WHISPER, true, late, israel)
        talk = ChatOptions.setLength(talk, "sharon", ToneLength.UNTIL_SEVEN, late, israel)
        assertEquals(at(101, 7), ChatTones.endsAt(talk.tones, "sharon", late))
        assertEquals(Tone.WHISPER, ChatTones.mode(talk.tones, "sharon", at(101, 6, 59)))
        assertEquals(Tone.NORMAL, ChatTones.mode(talk.tones, "sharon", at(101, 7)), "over at 7:00")
        val view = ChatOptions.view(talk, "sharon", late, 0)
        assertEquals(OptionChipKind.WHISPER, view.chips.single().kind)
        assertEquals(ToneLength.UNTIL_SEVEN, view.length)
        assertEquals(at(101, 7), view.endsAt)
    }

    @Test
    fun theNextMessageIsUsedUpByAPushNotByAText() {
        val now = 1_000_000L
        val tones = ChatTones.setLength(ChatTones.set(emptyMap(), "a", Tone.WHISPER, now), "a", ToneLength.NEXT, now)
        // Texts, faces and pictures go out as Normal, with no stamp.
        assertEquals(Tone.NORMAL, ChatTones.forText(ChatTones.mode(tones, "a", now)))
        assertEquals(Tone.QUIET, ChatTones.forText(Tone.QUIET))
        assertEquals(Tone.NORMAL, ChatTones.mode(ChatTones.sent(tones, "a", now), "a", now), "a push uses it up")
        // Whisper never travels as a message's tone: an incoming 3 is Normal.
        assertEquals(Tone.NORMAL, ChatTones.known(Tone.WHISPER))
    }

    @Test
    fun theLevelIsRememberedPerChatAndGoesOnlyWhileWhisperIsOn() {
        val now = 1_000_000L
        var talk = TalkSettings()
        assertEquals(Whisper.DEFAULT_LEVEL, Whisper.levelOf(talk.whisperLevels, "a"))
        talk = ChatOptions.setWhisperLevel(talk, "a", 10)
        assertEquals(10, ChatOptions.view(talk, "a", now, 0).whisperLevel, "kept while Whisper is off")
        assertEquals(0, Whisper.levelNow(talk, "a", now), "nothing goes while it is off")
        talk = ChatOptions.set(talk, "a", ChatOption.WHISPER, true, now)
        assertEquals(10, Whisper.levelNow(talk, "a", now))
        assertEquals(Whisper.DEFAULT_LEVEL, Whisper.levelNow(ChatOptions.set(talk, "b", ChatOption.WHISPER, true, now), "b", now))
        assertEquals(talk, ChatOptions.setWhisperLevel(talk, "a", 55), "a level the drawer doesn't offer")
        assertTrue("a" !in ChatOptions.setWhisperLevel(talk, "a", 20).whisperLevels, "the default is no entry")
        // An incoming level: 1 to 99 only.
        assertEquals(20, Whisper.known(20))
        assertEquals(0, Whisper.known(0))
        assertEquals(0, Whisper.known(100))
        assertEquals(0, Whisper.known(-3))
    }

    @Test
    fun theGainMakesItTheLevelOfFullLoudnessAndNeverLouderThanThePhone() {
        // Her phone at 40%, my level 20%: half of what plays, so 20% of full.
        assertEquals(0.5, Whisper.gain(20, 0.4), 1e-9)
        assertEquals(20, Whisper.heardPercent(20, 0.4))
        // Her phone lower than my level (10%): as it is, never louder.
        assertEquals(1.0, Whisper.gain(20, 0.1), 1e-9)
        assertEquals(10, Whisper.heardPercent(20, 0.1))
        // At full: the level itself.
        assertEquals(0.3, Whisper.gain(30, 1.0), 1e-9)
        // Not known: taken as full, so it is never louder than the level; no percent told.
        assertEquals(0.2, Whisper.gain(20, null), 1e-9)
        assertEquals(0, Whisper.heardPercent(20, null))
        // The header and the drawer: the lower of hers and mine, mine alone when hers isn't known.
        assertEquals(20, Whisper.heardAt(20, 40))
        assertEquals(10, Whisper.heardAt(20, 10))
        assertEquals(20, Whisper.heardAt(20, null))
        assertEquals(Whisper.Line.KNOWN, Whisper.line(40))
        assertEquals(Whisper.Line.UP_TO, Whisper.line(null))
    }

    @Test
    fun theLabelSaysAsAWhisperOnlyWhereTheirAppSaidSo() {
        assertEquals(HeardLine.WHISPER_AT, heardLine(HeardStatus.HEARING, urgent = false, at = 20, whisper = true))
        assertEquals(HeardLine.WHISPER, heardLine(HeardStatus.HEARING, urgent = false, at = null, whisper = true))
        // An older app: played normally, "✓ Heard at 40%".
        assertEquals(HeardLine.AT, heardLine(HeardStatus.HEARING, urgent = false, at = 40, whisper = false))
        assertEquals(HeardLine.URGENT_AT, heardLine(HeardStatus.HEARING, urgent = true, at = 100, whisper = false))
        assertEquals(HeardLine.STATUS, heardLine(HeardStatus.SAVED_SILENT, urgent = false, at = null, whisper = false))
        assertEquals(HeardLine.STATUS, heardLine(HeardStatus.SAVED_DND, urgent = false, at = null, whisper = true), "saved: as today")
    }

    @Test
    fun theVoiceBubbleShowsTheSmallSpeakerOnBothSides() {
        val m = TextMessage("c1", "sharon", outgoing = true, body = "", at = 0, status = MessageStatus.SENT, clip = Clip("c1", "k", ClipKind.BURST, whisper = 20))
        assertEquals("🔉 23:41", ChatTones.stampOf(m, "23:41"))
        assertEquals("23:41", ChatTones.stampOf(m.copy(clip = m.clip!!.copy(whisper = 0)), "23:41"))
        assertEquals("🌙 23:41", ChatTones.stampOf(m.copy(clip = null, tone = Tone.QUIET), "23:41"))
    }

    @Test
    fun theLevelTravelsInTheClipStartAndTheReportSaysItWasAWhisper() {
        val clip = ClipContent("c".repeat(16), ByteArray(32), ClipContent.BURST, 5, whisper = 20)
        val back = ContentCodec.decode(ContentCodec.encode(Content(clip = clip)))!!
        assertEquals(20, back.clip?.whisper)
        assertEquals(0, ContentCodec.decode(ContentCodec.encode(Content(clip = clip.copy(whisper = 0))))!!.clip?.whisper, "none: as before")
        val heard = ContentCodec.decode(ContentCodec.encode(Content(talkHeard = TalkHeardContent("b", HeardStatus.HEARING, 20, whisper = true))))!!.talkHeard!!
        assertEquals(20, heard.volume)
        assertTrue(heard.whisper)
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

    /** A volume talk plays on at [share] of its most. */
    private class PlayingAt(val share: Double) : TalkVolume {
        val sets = mutableListOf<Int>()
        override fun level() = (share * 15).toInt()
        override fun max() = 15
        override fun set(level: Int) {
            sets += level
        }
        override fun changeable() = true
        override fun playingShare() = share
    }

    @Test
    fun aWhisperPushPlaysSofterThereAndIsToldBackAsAWhisper() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        val volume = PlayingAt(0.4)
        bot.talk.volume = volume
        hen.messaging.setTone("testbot", Tone.WHISPER)
        hen.messaging.setWhisperLevel("testbot", 20)
        val id = push(hen)
        assertEquals(1, bot.speaker.played.size, "it plays")
        assertEquals(0.5, bot.speaker.gains.last()!!, 1e-9, "20% of full on a phone at 40%")
        assertTrue(volume.sets.isEmpty(), "the Talk volume raises nothing for a whisper")
        val mine = hen.chat("testbot").single { it.id == id }.clip!!
        assertEquals(20, mine.whisper, "my bubble's small speaker")
        assertEquals(20, bot.chat("hen").single { it.id == id }.clip?.whisper, "theirs too")
        assertEquals(20, mine.heardAt["testbot"])
        assertTrue("testbot" in mine.heardWhisper, "✓ Heard as a whisper at 20%")
        assertEquals(Tone.WHISPER, hen.messaging.toneOf("testbot"), "until I turn it off")

        // A text meanwhile goes as Normal, with no stamp.
        hen.work.launch { hen.messaging.sendText("testbot", "good night") }
        advanceUntilIdle()
        assertEquals(Tone.NORMAL, bot.chat("hen").last().tone)
        assertNull(bot.chat("hen").last().clip)

        // Turned off: the next push plays as always, and the talk volume is as before.
        hen.messaging.setTone("testbot", Tone.NORMAL)
        val next = push(hen)
        assertEquals(2, bot.speaker.played.size)
        assertFalse("testbot" in hen.chat("testbot").single { it.id == next }.clip!!.heardWhisper)
        assertEquals(0, hen.chat("testbot").single { it.id == next }.clip!!.whisper)
        hen.stop()
        bot.stop()
    }

    @Test
    fun aPhoneThatCantTurnItDownPlaysItAsAlwaysAndSaysNothingOfAWhisper() = runTest {
        // An iPhone until its Swift side does, like an older app: the label stays "✓ Heard at 40%".
        val (_, hen, bot) = pairedPhones("testbot")
        bot.talk.playsWhispers = false
        bot.talk.volume = PlayingAt(0.4)
        hen.messaging.setTone("testbot", Tone.WHISPER)
        val id = push(hen)
        assertEquals(1, bot.speaker.played.size)
        assertTrue(bot.speaker.gains.all { it == null }, "never turned down")
        val mine = hen.chat("testbot").single { it.id == id }.clip!!
        assertEquals(40, mine.heardAt["testbot"])
        assertFalse("testbot" in mine.heardWhisper)
        assertEquals(20, bot.chat("hen").single { it.id == id }.clip?.whisper, "its bubble still shows the small speaker")
        hen.stop()
        bot.stop()
    }

    @Test
    fun nextMessageIsUsedUpByAVoiceMessageAndItPlaysSoftlyFromTheHistory() = runTest {
        val (_, hen, bot) = pairedPhones("testbot")
        hen.messaging.setTone("testbot", Tone.WHISPER)
        hen.messaging.setToneLength("testbot", ToneLength.NEXT)
        hen.work.launch { hen.messaging.sendText("testbot", "hi") }
        advanceUntilIdle()
        assertEquals(Tone.WHISPER, hen.messaging.toneOf("testbot"), "a text doesn't use it up")

        hen.work.launch { hen.talk.startVoice("testbot") }
        advanceUntilIdle()
        hen.mic.say(0, 50)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        val voice = bot.chat("hen").last { it.clip != null }
        assertEquals(Whisper.DEFAULT_LEVEL, voice.clip?.whisper)
        assertEquals(Tone.NORMAL, voice.tone, "its notification as usual")
        assertEquals(Tone.NORMAL, hen.messaging.toneOf("testbot"), "used up by the voice message")

        bot.talk.play(voice.id)
        advanceUntilIdle()
        assertEquals(0.2, bot.speaker.gains.last()!!, 1e-9, "the volume not known here: 20% of whatever it is")
        hen.stop()
        bot.stop()
    }
}
