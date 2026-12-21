package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.MessageStatus
import com.chencohen.ptt.relay.TalkKept
import com.chencohen.ptt.relay.TalkKeptFrame
import com.chencohen.ptt.talk.live.LockKind
import com.chencohen.ptt.talk.live.PushEvent
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Voice bubbles as text (2026-11-30, hen; 2026-12-01: each phone writes its own, nothing is sent). */
class PushTextTest {
    /** Speech to text that hears what it was told to, and counts its pushes. */
    private class FakeSpeech(val said: Spoken?) : SpeechToText {
        val heard = mutableListOf<Int>()
        val languages = mutableListOf<SpeechLanguage>()
        override suspend fun transcribe(opus: List<ByteArray>, language: SpeechLanguage): Spoken? {
            heard += opus.size
            languages += language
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
    fun englishComesOutLowercaseWithItsFirstLetterAndIInCapitals() {
        fun said(vararg words: String) = SpokenWords.of(
            words.mapIndexed { i, w -> TimedToken(if (i == 0 || !w.startsWith("#")) "▁$w" else w.drop(1), i * 0.4f) },
            SpeechLanguage.ENGLISH,
        )
        assertEquals("Today we will talk about it", said("TODAY", "WE", "WILL", "TALK", "ABOUT", "IT").text)
        assertEquals("So I think I'm late and I'll go", said("SO", "I", "THINK", "I'M", "LATE", "AND", "I'LL", "GO").text)
        assertEquals("I was there", said("I", "WAS", "THERE").text)
        // A word in pieces is one word: its start is the first piece's.
        val pieces = SpokenWords.of(
            listOf(TimedToken("▁THERMO", 0.1f), TimedToken("DYNAMICS", 0.5f), TimedToken("▁LAW", 1.0f)), SpeechLanguage.ENGLISH,
        )
        assertEquals("Thermodynamics law", pieces.text)
        assertEquals(listOf(100, 1000), pieces.starts)
        assertEquals("", SpokenWords.of(emptyList(), SpeechLanguage.ENGLISH).text)
    }

    @Test
    fun hebrewIsLeftAsTheModelWroteIt() {
        assertEquals("שלום", SpokenWords.of(listOf(TimedToken("▁שלום", 0f)), SpeechLanguage.HEBREW).text)
    }

    @Test
    fun theLanguageIsTheChatsOwnThenSettingsThenThePhones() {
        val l = SpeechLanguages
        assertEquals(SpeechLanguage.HEBREW, l.of(l.PHONE, null, "he"))
        assertEquals(SpeechLanguage.HEBREW, l.of(l.PHONE, null, "iw"), "Android still says iw")
        assertEquals(SpeechLanguage.ENGLISH, l.of(l.PHONE, null, "en"))
        assertEquals(SpeechLanguage.ENGLISH, l.of(l.PHONE, null, "de"), "no model for it: English")
        assertEquals(SpeechLanguage.ENGLISH, l.of("en", null, "he"), "Settings over the phone")
        assertEquals(SpeechLanguage.HEBREW, l.of("he", null, "en"))
        assertEquals(SpeechLanguage.HEBREW, l.of("en", "he", "en"), "the chat's own over Settings")
        assertEquals(SpeechLanguage.HEBREW, l.of("garbled", null, "he"), "an unknown choice follows the phone")
    }

    @Test
    fun aLanguageWithoutItsModelCantBeChosenUnlessItAlreadyIs() {
        val l = SpeechLanguages
        val onlyHebrew = setOf(SpeechLanguage.HEBREW)
        assertTrue(l.selectable(SpeechLanguage.HEBREW, null, onlyHebrew))
        assertTrue(!l.selectable(SpeechLanguage.ENGLISH, null, onlyHebrew), "greyed: no model")
        assertTrue(!l.selectable(SpeechLanguage.ENGLISH, l.PHONE, onlyHebrew), "Phone's language chosen is no language")
        assertTrue(l.selectable(SpeechLanguage.ENGLISH, "en", onlyHebrew), "already chosen: stays, its model went later")
        assertTrue(l.selectable(SpeechLanguage.ENGLISH, null, onlyHebrew + SpeechLanguage.ENGLISH), "downloaded")
    }

    @Test
    fun aChatsSpeechLanguageIsSetAndTakenOutAndTheModelsInUseFollow() {
        val base = com.chencohen.ptt.messaging.TalkSettings()
        assertEquals(setOf(SpeechLanguage.HEBREW), base.speechLanguagesInUse("he"))
        val own = com.chencohen.ptt.messaging.ChatSwitches.withSpeechLanguage(base, "dana", "en")
        assertEquals(SpeechLanguage.ENGLISH, own.speechLanguageIn("dana", "he"))
        assertEquals(SpeechLanguage.HEBREW, own.speechLanguageIn("yoni", "he"))
        assertEquals(setOf(SpeechLanguage.HEBREW, SpeechLanguage.ENGLISH), own.speechLanguagesInUse("he"))
        val back = com.chencohen.ptt.messaging.ChatSwitches.withSpeechLanguage(own, "dana", null)
        assertEquals(base.speechLanguageFor, back.speechLanguageFor)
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

    /** hen pushes to dana for [packets] packets (20 ms each) and lets go: dana, who dismissed hen, misses it. */
    private suspend fun TestScope.push(hen: TalkPhone, packets: Int): String {
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, packets)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        return id
    }

    @Test
    fun aMissedPushIsWrittenOutOnThePhoneThatMissedItAndNothingIsSent() = runTest {
        val (_, hen, dana) = pairedPhones()
        val henSpeech = FakeSpeech(Spoken("אני בדרך", listOf(0)))
        val danaSpeech = FakeSpeech(Spoken("אני בדרך הביתה", listOf(0, 350, 700)))
        hen.talk.texts.speech = henSpeech
        dana.talk.texts.speech = danaSpeech
        dana.talk.dismiss("hen")
        advanceUntilIdle()
        push(hen, 60)
        assertEquals(1, danaSpeech.heard.size, "once, on the phone that missed it")
        val theirs = dana.chat("hen").single().clip
        assertEquals("אני בדרך הביתה", theirs?.text)
        assertEquals(listOf(0, 350, 700), theirs?.textStarts)
        assertEquals("אני בדרך", hen.chat("dana").single().clip?.text, "held: written out where it was said too, by its own model")
        hen.stop()
        dana.stop()
    }

    @Test
    fun aVoiceMessageIsWrittenOutOnBothPhones() = runTest {
        val (_, hen, dana) = pairedPhones()
        val henSpeech = FakeSpeech(Spoken("שלום", listOf(0)))
        val danaSpeech = FakeSpeech(Spoken("שלום!", listOf(0)))
        hen.talk.texts.speech = henSpeech
        dana.talk.texts.speech = danaSpeech
        hen.work.launch { hen.talk.startVoice("dana") }
        advanceUntilIdle()
        hen.mic.say(0, 60)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        assertEquals("שלום", hen.chat("dana").single().clip?.text)
        assertEquals("שלום!", dana.chat("hen").single().clip?.text, "its own words, as its own model wrote them")
        hen.stop()
        dana.stop()
    }

    @Test
    fun aPushIsWrittenOutInItsChatsLanguage() = runTest {
        val (_, hen, dana) = pairedPhones()
        val speech = FakeSpeech(Spoken("on my way", listOf(0)))
        dana.talk.texts.speech = speech
        dana.messaging.phoneLanguage = { "he" }
        dana.talk.dismiss("hen")
        advanceUntilIdle()
        push(hen, 60)
        assertEquals(listOf(SpeechLanguage.HEBREW), speech.languages, "Settings follows the phone: Hebrew")
        dana.messaging.setTalkSettings(dana.messaging.talkSettings().copy(speechLanguage = "en"))
        push(hen, 60)
        assertEquals(SpeechLanguage.ENGLISH, speech.languages.last(), "Settings chose English")
        dana.messaging.setTalkSettings(com.chencohen.ptt.messaging.ChatSwitches.withSpeechLanguage(dana.messaging.talkSettings(), "hen", "he"))
        push(hen, 60)
        assertEquals(SpeechLanguage.HEBREW, speech.languages.last(), "the chat's own choice wins")
        assertEquals("he", dana.messaging.talkSettings().speechLanguageFor["hen"], "kept")
        hen.stop()
        dana.stop()
    }

    private fun keptFrame(id: String, blob: String) =
        TalkKeptFrame(TalkKept(blobId = blob, burstId = id, peer = "dana", media = "audio"))

    @Test
    fun myHandsFreePushTheServerKeptIsWrittenOutOnceAndOneNotKeptIsNot() = runTest {
        val (_, hen, dana) = pairedPhones()
        val speech = FakeSpeech(Spoken("אני בדרך", listOf(0, 350)))
        hen.talk.texts.speech = speech
        val notKept = handsFree(hen, 60)
        assertTrue(speech.heard.isEmpty(), "hands-free, heard live by everyone: no bubble, no words")
        val kept = handsFree(hen, 60)
        hen.work.launch {
            hen.talk.onFrame(keptFrame(kept, "a".repeat(32)))
            hen.talk.onFrame(keptFrame(kept, "a".repeat(32)))
            hen.talk.onFrame(keptFrame(kept, "b".repeat(32)))
        }
        advanceUntilIdle()
        assertEquals(1, speech.heard.size, "once, however many blobs and tellings")
        val mine = hen.chat("dana").associate { it.id to it.clip?.text }
        assertEquals("אני בדרך", mine[kept])
        assertNull(mine[notKept])
        hen.stop()
        dana.stop()
    }

    @Test
    fun myPushTheServerKeptBeforeItEndedIsWrittenOutAtItsEnd() = runTest {
        val (_, hen, dana) = pairedPhones()
        val speech = FakeSpeech(Spoken("שלום", listOf(0)))
        hen.talk.texts.speech = speech
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, 60)
        hen.work.launch { hen.talk.onFrame(keptFrame(id, "a".repeat(32))) }
        advanceUntilIdle()
        assertTrue(speech.heard.isEmpty(), "still talking")
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        assertEquals(1, speech.heard.size)
        assertEquals("שלום", hen.chat("dana").single().clip?.text)
        hen.stop()
        dana.stop()
    }

    @Test
    fun myPushTheServerKeptBeforeItsMessageExistedIsWrittenOutAtItsEnd() = runTest {
        val (server, hen, dana) = pairedPhones()
        val speech = FakeSpeech(Spoken("שלום", listOf(0)))
        hen.talk.texts.speech = speech
        server.holdStarts = true
        hen.work.launch { hen.talk.press("dana") }
        runCurrent()
        val id = hen.state.talk.own!!.clip
        assertTrue(hen.chat("dana").isEmpty(), "the floor not given yet: no message to put the blob on")
        hen.talk.onFrame(keptFrame(id, "a".repeat(32)))
        server.answerHeldStarts()
        advanceUntilIdle()
        hen.mic.say(0, 60)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        assertEquals(1, speech.heard.size)
        assertEquals(listOf("a".repeat(32)), hen.chat("dana").single().clip?.keptBlobs)
        assertEquals("שלום", hen.chat("dana").single().clip?.text)
        hen.stop()
        dana.stop()
    }

    /** hen goes hands-free to dana (the lock) for [packets] packets, then Stop. */
    private suspend fun TestScope.handsFree(hen: TalkPhone, packets: Int): String {
        hen.work.launch { hen.talk.send(PushEvent.PushDown("dana", false)) }
        advanceTimeBy(1_000)
        hen.work.launch { hen.talk.send(PushEvent.Lock(LockKind.VOICE)) }
        advanceTimeBy(500)
        val id = hen.state.talk.own!!.clip
        hen.mic.say(0, packets)
        advanceTimeBy(1_000)
        hen.work.launch { hen.talk.send(PushEvent.Stop("dana")) }
        advanceUntilIdle()
        return id
    }

    @Test
    fun aHeldPushWithoutWordsIsWrittenOutOnBothPhonesAndAHandsFreeOneNowhere() = runTest {
        // 2026-12-08, hen: "every voice that pushes without handsfree will also be get as voice to text".
        val (_, hen, dana) = pairedPhones()
        val henSpeech = FakeSpeech(Spoken("אני בדרך", listOf(0, 350)))
        val danaSpeech = FakeSpeech(Spoken("אני בדרך!", listOf(0, 350)))
        hen.talk.texts.speech = henSpeech
        dana.talk.texts.speech = danaSpeech
        val held = push(hen, 60)
        assertEquals(1, dana.speaker.played.size, "heard as always")
        assertEquals("אני בדרך", hen.chat("dana").single { it.id == held }.clip?.text)
        // hen's phone sent no words with it (My pushes as text off there): dana's writes it out, as a fallback
        // (2026-12-10, hen: "the local transcribing of incoming voice is as fallback and could be disabled").
        assertEquals(1, danaSpeech.heard.size, "no words came: written out where it was heard, as a fallback")
        assertEquals("אני בדרך!", dana.chat("hen").single { it.id == held }.clip?.text)
        val free = handsFree(hen, 60)
        assertEquals(1, henSpeech.heard.size, "hands-free: not written out where it was said")
        assertEquals(1, danaSpeech.heard.size, "nor where it was heard")
        assertNull(hen.chat("dana").single { it.id == free }.clip?.text)
        hen.stop()
        dana.stop()
    }

    @Test
    fun aPushTurnedOffOrTooShortIsNotWrittenOut() = runTest {
        val (_, hen, dana) = pairedPhones()
        val speech = FakeSpeech(Spoken("שלום", listOf(0)))
        dana.talk.texts.speech = speech
        // Dismissed but too short: nothing.
        dana.talk.dismiss("hen")
        advanceUntilIdle()
        push(hen, 20)
        // Dismissed, long enough, but turned off: nothing.
        dana.settings.writeOutPushes = false
        push(hen, 60)
        assertTrue(speech.heard.isEmpty())
        assertTrue(dana.chat("hen").all { it.clip?.text == null })
        hen.stop()
        dana.stop()
    }

    /** [phone] sends its held pushes as words (Send my pushes as text) and its drafts live (Live typing). */
    private suspend fun TestScope.wordsOn(phone: TalkPhone) {
        phone.messaging.setTalkSettings(phone.messaging.talkSettings().copy(pushWords = true, liveTyping = true, liveTypingFor = mapOf("dana" to true, "hen" to true)))
        advanceUntilIdle()
    }

    @Test
    fun aHeldPushGoesAsWordsWhileSaidAndLandsAsATextWithItsVoice() = runTest {
        // 2026-12-10, hen: "when I push voice i will send the text, it will look resemble to live typing but with
        // indication that this is voice", "and when i release the push button the message will commit"; B.
        val (_, hen, dana) = pairedPhones()
        val henSpeech = FakeSpeech(Spoken("אני בדרך", listOf(0, 350)))
        val danaSpeech = FakeSpeech(Spoken("אני בדרך!", listOf(0, 350)))
        hen.talk.texts.speech = henSpeech
        dana.talk.texts.speech = danaSpeech
        wordsOn(hen)
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        val id = hen.state.talk.own!!.clip
        assertEquals("", hen.state.talk.own?.words, "my writing box waits for my words")
        hen.mic.say(0, 60)
        // Not until idle: a live draft fades after its 20 s, and idle runs the clock past that.
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals("אני בדרך", hen.state.talk.own?.words, "my words in my writing box while I hold")
        val draft = dana.state.drafts["hen"]
        assertEquals("אני בדרך", draft?.text, "theirs as a live draft")
        assertEquals(1_200L, draft?.voiceMs, "marked as voice, with its length so far")
        // 2026-12-12, hen: "when pushing voice i see a bubble being visible, it shouldn't"; "also on the other end".
        assertTrue(id in hen.state.talk.wordsHidden, "no bubble of my push while my words fill my box")
        assertTrue(id in dana.state.talk.wordsHidden, "nor of theirs while their words come as a live draft")
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        assertTrue(id !in hen.state.talk.wordsHidden && hen.state.talk.wordsLanding == null, "landed: the box is empty again")
        val mine = hen.chat("dana").single { it.clip == null }
        assertEquals("אני בדרך", mine.body)
        assertEquals(id, mine.voice?.clip, "my text plays my push")
        val theirs = dana.chat("hen").single { it.clip == null }
        assertEquals("אני בדרך", theirs.body, "the talker's words land, as typed text does")
        assertEquals(id, theirs.voice?.clip)
        assertTrue(theirs.voice!!.durationMs > 0)
        assertTrue(danaSpeech.heard.isEmpty(), "its words came: not written out again where it was heard")
        assertNull(dana.chat("hen").firstOrNull { it.id == id }?.clip?.text)
        // 2026-12-12, hen: she heard it, so its words aren't waiting for her: read, no unread count.
        assertTrue(theirs.read, "heard here: its words come read")
        assertNull(dana.state.unread["hen"], "no unread count for a push she heard")
        // 2026-12-16, hen: "push message shouldn't mark as read": hearing it tells my phone it came, not that she read
        // it, so her ringed face stays on what she opened; opening the chat tells it read.
        assertTrue(theirs.readUntold)
        assertTrue(dana.chat("hen").single { it.id == id }.let { it.read && it.readUntold }, "the push heard: read here, not told")
        assertEquals(MessageStatus.DELIVERED, hen.chat("dana").single { it.id == id }.status, "the push heard: delivered, not read")
        assertEquals(MessageStatus.DELIVERED, hen.chat("dana").single { it.clip == null }.status, "heard: delivered, not read")
        dana.work.launch { dana.messaging.markAllRead("hen") }
        advanceUntilIdle()
        assertEquals(MessageStatus.READ, hen.chat("dana").single { it.clip == null }.status, "read once she opens the chat")
        assertTrue(!dana.chat("hen").single { it.clip == null }.readUntold)
        // 2026-12-21, hen ("i don't think a push should automatically concidered as heard"; read once they open the
        // chat): the push itself the same, so no dashed face is left on it under the text she read.
        assertEquals(MessageStatus.READ, hen.chat("dana").single { it.id == id }.status, "the push: read with the chat")
        assertTrue(!dana.chat("hen").single { it.id == id }.readUntold)
        hen.stop()
        dana.stop()
    }

    @Test
    fun theWordsOfAPushSilencedHereWaitUnread() = runTest {
        // 2026-12-12, hen: "if she silented me then it should count as unread".
        val (_, hen, dana) = pairedPhones()
        hen.talk.texts.speech = FakeSpeech(Spoken("אני בדרך", listOf(0, 350)))
        dana.talk.texts.speech = FakeSpeech(Spoken("אני בדרך", listOf(0, 350)))
        wordsOn(hen)
        dana.talk.dismiss("hen")
        advanceUntilIdle()
        val id = push(hen, 60)
        val theirs = dana.chat("hen").single { it.voice?.clip == id }
        assertTrue(!theirs.read, "silenced here: its words wait unread")
        assertEquals(1, dana.state.unread["hen"], "counted once (the saved push is read with its words)")
        hen.stop()
        dana.stop()
    }

    @Test
    fun aChatTurnedOffOrAHandsFreePushSendsNoWords() = runTest {
        val (_, hen, dana) = pairedPhones()
        hen.talk.texts.speech = FakeSpeech(Spoken("שלום", listOf(0)))
        wordsOn(hen)
        // hands-free: voice only (its words so far go), shown as a push again.
        val free = handsFree(hen, 60)
        assertTrue(free !in hen.state.talk.wordsHidden, "hands-free: its bubble shows")
        assertTrue(free !in dana.state.talk.wordsHidden)
        assertTrue(hen.chat("dana").none { it.voice != null }, "hands-free: no text")
        assertTrue(dana.chat("hen").none { it.voice != null })
        // This chat's own Off wins over Settings' On.
        hen.messaging.setTalkSettings(com.chencohen.ptt.messaging.ChatSwitches.withPushWords(hen.messaging.talkSettings(), "dana", false))
        advanceUntilIdle()
        hen.work.launch { hen.talk.press("dana") }
        advanceUntilIdle()
        assertNull(hen.state.talk.own?.words, "off here: voice only")
        hen.mic.say(0, 60)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        assertTrue(hen.chat("dana").none { it.voice != null })
        assertTrue(dana.chat("hen").none { it.voice != null })
        assertTrue(dana.state.drafts["hen"]?.text.isNullOrEmpty(), "no live words either")
        hen.stop()
        dana.stop()
    }

    @Test
    fun aChatsOwnPushWordsFollowSettingsUntilChosen() {
        val base = com.chencohen.ptt.messaging.TalkSettings()
        assertTrue(base.pushWordsTo("dana"), "on by default (2026-12-10, hen)")
        val off = com.chencohen.ptt.messaging.ChatSwitches.withPushWords(base, "dana", false)
        assertTrue(!off.pushWordsTo("dana"))
        assertTrue(off.pushWordsTo("yoni"))
        val viaDrawer = com.chencohen.ptt.messaging.ChatOptions.set(off, "dana", com.chencohen.ptt.messaging.ChatOption.PUSH_WORDS, true, 0)
        assertTrue(viaDrawer.pushWordsTo("dana"))
        assertTrue("dana" !in viaDrawer.pushWordsFor, "the same as Settings: follows Settings again")
    }

    @Test
    fun myVoiceMessagesWordsAreEditedOnEveryPhone() = runTest {
        // 2026-12-11, hen: "i want to be able to edit voice messages transcribes that i sent".
        val (_, hen, dana) = pairedPhones()
        hen.talk.texts.speech = FakeSpeech(Spoken("אני בדרח", listOf(0, 350)))
        dana.talk.texts.speech = FakeSpeech(Spoken("אני בדרך", listOf(0, 350)))
        hen.work.launch { hen.talk.startVoice("dana") }
        advanceUntilIdle()
        hen.mic.say(0, 60)
        hen.work.launch { hen.talk.release() }
        advanceUntilIdle()
        val id = hen.chat("dana").single().id
        var saved = false
        hen.work.launch { saved = hen.messaging.editText(id, " אני בדרך הביתה ") }
        advanceUntilIdle()
        assertTrue(saved)
        val mine = hen.chat("dana").single()
        assertEquals("אני בדרך הביתה", mine.clip?.text)
        assertTrue(mine.clip!!.textStarts.isEmpty(), "the old words' timing goes")
        assertTrue(mine.editedAt != null)
        val theirs = dana.chat("hen").single()
        assertEquals("אני בדרך הביתה", theirs.clip?.text, "my words replace what their phone wrote out")
        assertTrue(theirs.editedAt != null)
        // Not emptied; not someone else's.
        hen.work.launch { saved = hen.messaging.editText(id, "  ") }
        advanceUntilIdle()
        assertTrue(!saved)
        dana.work.launch { saved = dana.messaging.editText(id, "שלום") }
        advanceUntilIdle()
        assertTrue(!saved)
        assertEquals("אני בדרך הביתה", hen.chat("dana").single().clip?.text)
        hen.stop()
        dana.stop()
    }
}
