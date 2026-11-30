package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.Clip
import com.chencohen.ptt.messaging.ClipKind
import com.chencohen.ptt.messaging.MessagingStore
import com.chencohen.ptt.messaging.PushText
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.store.MemoryStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Missed pushes as text (2026-11-30, hen): written out on the talker's phone, sent end to end, shown on the listener's. */
class PushTextTest {
    /** Speech to text that hears what it was told to, and counts its pushes. */
    private class FakeSpeech(val said: Spoken?) : SpeechToText {
        val heard = mutableListOf<Int>()
        override suspend fun transcribe(opus: List<ByteArray>): Spoken? {
            heard += opus.size
            return said
        }
    }

    @Test
    fun wordsComeFromTheModelsPieces() {
        val spoken = SpokenWords.of(
            listOf(
                TimedToken("▁של", 0.12f), TimedToken("ום", 0.2f), TimedToken(" לך", 0.64f), TimedToken("▁", 0.7f),
                TimedToken("▁.", 0.8f), TimedToken("▁עכשיו", 1.04f),
            ),
        )
        assertEquals("שלום לך עכשיו", spoken.text)
        assertEquals(listOf(120, 640, 1040), spoken.starts)
    }

    @Test
    fun theWordBeingSaidFollowsThePlayback() {
        val starts = listOf(0, 400, 900)
        assertEquals(0, SpokenWords.at(starts, 0))
        assertEquals(0, SpokenWords.at(starts, 399))
        assertEquals(1, SpokenWords.at(starts, 400))
        assertEquals(2, SpokenWords.at(starts, 5_000))
        assertEquals(-1, SpokenWords.at(listOf(200), 100))
    }

    @Test
    fun downsamplingKeepsSpeechAndLosesWhatWouldFoldBack() {
        // A 1 kHz tone keeps its level; a 20 kHz one (above 8 kHz) is gone.
        fun tone(hz: Double) = ShortArray(48_000) { (kotlin.math.sin(2 * kotlin.math.PI * hz * it / 48_000) * 16_000).toInt().toShort() }
        fun peak(f: FloatArray) = f.drop(100).dropLast(100).maxOf { kotlin.math.abs(it) }
        val low = SpeechDownsample.from48k(tone(1_000.0))
        assertEquals(16_000, low.size)
        assertTrue(peak(low) in 0.45f..0.52f, "1 kHz: ${peak(low)}")
        assertTrue(peak(SpeechDownsample.from48k(tone(20_000.0))) < 0.02f)
    }

    @Test
    fun aClipsMessageMadeAfterItsWordsCameHasThem() {
        val store = MessagingStore(MemoryStore())
        val id = "a".repeat(32)
        store.putPushText(id, PushText("hen", "אני בדרך", listOf(0, 300)))
        store.putMessage(TextMessage(id, "dana", outgoing = false, body = "", at = 1, clip = Clip(id, "k", ClipKind.BURST)))
        // Not from the talker who sent the words: none.
        val other = "b".repeat(32)
        store.putPushText(other, PushText("hen", "לא שלו", emptyList()))
        store.putMessage(TextMessage(other, "dana", outgoing = false, body = "", at = 2, clip = Clip(other, "k", ClipKind.BURST)))
        store.putMessage(TextMessage(id, "hen", outgoing = false, body = "", at = 1, clip = Clip(id, "k", ClipKind.BURST)))
        assertEquals("אני בדרך", store.message(id)?.clip?.text)
        assertEquals(listOf(0, 300), store.message(id)?.clip?.textStarts)
        assertNull(store.message(other)?.clip?.text)
    }

    @Test
    fun myVoiceMessageIsWrittenOutAndTheyGetItsWords() = runTest {
        val (_, hen, dana) = pairedPhones()
        val speech = FakeSpeech(Spoken("אני בדרך הביתה", listOf(0, 350, 700)))
        hen.talk.texts.speech = speech
        hen.work.launch { hen.talk.startVoice("dana") }
        advanceUntilIdle()
        hen.mic.say(0, 60)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        assertEquals(1, speech.heard.size, "once, from its own copy")
        assertTrue(speech.heard.single() >= 60, "the whole push")
        assertEquals("אני בדרך הביתה", hen.chat("dana").single().clip?.text)
        val theirs = dana.chat("hen").single().clip
        assertEquals("אני בדרך הביתה", theirs?.text)
        assertEquals(listOf(0, 350, 700), theirs?.textStarts)
        hen.stop()
        dana.stop()
    }

    @Test
    fun turnedOffOrTooShortNothingIsWrittenOut() = runTest {
        val (_, hen, dana) = pairedPhones()
        val speech = FakeSpeech(Spoken("שלום", listOf(0)))
        hen.talk.texts.speech = speech
        hen.settings.writeOutPushes = false
        hen.work.launch { hen.talk.startVoice("dana") }
        advanceUntilIdle()
        hen.mic.say(0, 60)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        hen.settings.writeOutPushes = true
        hen.work.launch { hen.talk.startVoice("dana") }
        advanceUntilIdle()
        hen.mic.say(100, 20)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        assertTrue(speech.heard.isEmpty())
        assertTrue(dana.chat("hen").all { it.clip?.text == null })
        hen.stop()
        dana.stop()
    }
}
