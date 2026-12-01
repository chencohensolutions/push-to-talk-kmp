package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.Clip
import com.chencohen.ptt.messaging.ClipKind
import com.chencohen.ptt.messaging.MessagingStore
import com.chencohen.ptt.messaging.PushText
import com.chencohen.ptt.messaging.PushTextContent
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.store.MemoryStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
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
        assertEquals("אני בדרך", store.message(id)?.clip?.text)
        assertEquals(listOf(0, 300), store.message(id)?.clip?.textStarts)
    }

    /** hen pushes to dana for [packets] packets (20 ms each) and lets go: dana, who dismissed hen, misses it. */
    private suspend fun TestScope.missedPush(hen: TalkPhone, packets: Int): String {
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, packets)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        return id
    }

    @Test
    fun aMissedPushIsWrittenOutWhereItWasMissedAndTheTalkerGetsItsWords() = runTest {
        val (_, hen, dana) = pairedPhones()
        val henSpeech = FakeSpeech(Spoken("לא אמור לקרות", listOf(0)))
        val danaSpeech = FakeSpeech(Spoken("אני בדרך הביתה", listOf(0, 350, 700)))
        hen.talk.texts.speech = henSpeech
        dana.talk.texts.speech = danaSpeech
        dana.talk.dismiss("hen")
        advanceUntilIdle()
        missedPush(hen, 60)
        assertTrue(henSpeech.heard.isEmpty(), "the talker's phone doesn't write out")
        assertEquals(1, danaSpeech.heard.size, "once, on the phone that missed it")
        val theirs = dana.chat("hen").single().clip
        assertEquals("אני בדרך הביתה", theirs?.text)
        // Back to the talker: both screens have the same bubble with its words.
        val mine = hen.chat("dana").single().clip
        assertEquals("אני בדרך הביתה", mine?.text)
        assertEquals(listOf(0, 350, 700), mine?.textStarts)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aPushHeardLiveTurnedOffOrTooShortIsNotWrittenOut() = runTest {
        val (_, hen, dana) = pairedPhones()
        val speech = FakeSpeech(Spoken("שלום", listOf(0)))
        dana.talk.texts.speech = speech
        // Heard live (not dismissed): nothing.
        missedPush(hen, 60)
        // Dismissed but too short: nothing.
        dana.talk.dismiss("hen")
        advanceUntilIdle()
        missedPush(hen, 20)
        // Dismissed, long enough, but turned off: nothing.
        dana.settings.writeOutPushes = false
        missedPush(hen, 60)
        assertTrue(speech.heard.isEmpty())
        assertTrue(hen.chat("dana").all { it.clip?.text == null })
        hen.stop()
        dana.stop()
    }

    @Test
    fun wordsFromOneMemberAreKeptAndTheFirstWin() {
        val store = MessagingStore(MemoryStore())
        val id = "c".repeat(32)
        val texts = PushTexts(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), store, { null }, { _, _, _ -> }, {})
        store.putMessage(TextMessage(id, "dana", outgoing = true, body = "", at = 1, clip = Clip(id, "k", ClipKind.BURST)))
        texts.take("dana", "dana", PushTextContent(id, "ראשון", listOf(0)))
        texts.take("dana", "dana", PushTextContent(id, "שני", listOf(0)))
        assertEquals("ראשון", store.message(id)?.clip?.text)
        // Another chat's words for this clip: not put on it.
        val other = "d".repeat(32)
        store.putMessage(TextMessage(other, "dana", outgoing = true, body = "", at = 2, clip = Clip(other, "k", ClipKind.BURST)))
        texts.take("sam", "sam", PushTextContent(other, "לא שלו", emptyList()))
        assertNull(store.message(other)?.clip?.text)
    }
}
