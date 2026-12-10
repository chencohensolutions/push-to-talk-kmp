package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.MessagingStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What was said in a push: its words, and when each starts, in milliseconds from the push's start. */
data class Spoken(val text: String, val starts: List<Int>)

/**
 * Speech to text on this phone (2026-11-30, hen: "make my voice speech to text so ignored voices I send turn into a text
 * message"). Android: ivrit.ai's Zipformer (ZipformerTranscriber), on the Snapdragon 8 Elite's NPU through QNN where
 * it runs, on the CPU through LiteRT elsewhere. Nothing leaves the phone: the text goes end to end like any message.
 */
interface SpeechToText {
    /**
     * The words in one push, in [language]: [opus] is its voice, Opus packets of 20 ms at 48 kHz, mono (TalkAudioFormat).
     * Null when it can't now (no model for that language yet, it failed); an empty [Spoken.text] when nothing was said.
     */
    suspend fun transcribe(opus: List<ByteArray>, language: SpeechLanguage): Spoken?
}

/** A token of a speech model's answer, and when it was said, in seconds. */
data class TimedToken(val text: String, val seconds: Float)

object SpokenWords {
    /**
     * Words from a transducer's tokens (sentencepiece pieces: a word starts with a space or "▁"): the text, one start
     * per word. Pieces without letters or digits (noise marks) are left out. English comes out of its model in capitals
     * with no punctuation (LibriSpeech's transcripts): lowercased, the first letter and the word I capitalised.
     */
    fun of(tokens: List<TimedToken>, language: SpeechLanguage = SpeechLanguage.HEBREW): Spoken {
        val words = mutableListOf<StringBuilder>()
        val starts = mutableListOf<Int>()
        for (token in tokens) {
            val starting = token.text.startsWith(" ") || token.text.startsWith("▁")
            val piece = token.text.trimStart(' ', '▁')
            if (piece.isEmpty()) continue
            if (starting || words.isEmpty()) {
                if (!piece.any(Char::isLetterOrDigit)) continue
                words += StringBuilder(piece)
                starts += (token.seconds * 1000).toInt().coerceAtLeast(0)
            } else {
                words.last().append(piece)
            }
        }
        val written = words.map { it.toString() }.let { if (language == SpeechLanguage.ENGLISH) english(it) else it }
        return Spoken(written.joinToString(" "), starts)
    }

    /** [words] (capitals, as the English model writes them) in lower case, the first one and every "I", "I'm", "I'll" capitalised. */
    internal fun english(words: List<String>): List<String> = words.mapIndexed { i, word ->
        val lower = word.lowercase()
        when {
            lower == "i" || lower.startsWith("i'") -> "I" + lower.drop(1)
            i == 0 -> lower.replaceFirstChar { it.uppercase() }
            else -> lower
        }
    }

    /** The word of [spoken] being said [playedMs] into the push: its index, or -1 before the first. */
    fun at(starts: List<Int>, playedMs: Long): Int {
        var found = -1
        for (i in starts.indices) if (starts[i] <= playedMs) found = i else break
        return found
    }
}

/**
 * Voice bubbles as text (2026-11-30, hen; docs/design.md, "Pushes as text"). Changed 2026-12-01 (hen: "everyone
 * transcribing for itself", "it happens automatically, it can be disabled from settings", not everything I send): each
 * phone writes out, from its own copy of the voice, the clips it shows as bubbles: a push it missed (kept, neither
 * played nor heard live), a voice message it got, a voice message it sent, a live push it sent that the server kept for
 * someone away. Nothing is sent: another phone's words may differ a little, since each writes its own. Pushes heard
 * live, and ones sent live that nobody missed, stay the quiet line they were; pushes shorter than [MIN_MS] aren't
 * written out.
 */
internal class PushTexts(
    private val scope: CoroutineScope,
    private val store: MessagingStore,
    /** A clip's voice, opened (Talk.clipContents). */
    private val voice: suspend (id: String) -> List<ByteArray>?,
    private val publish: () -> Unit,
) {
    /** Writes out pushes on this phone; null: it can't (iOS for now). */
    var speech: SpeechToText? = null

    /** Settings › Talk › Write out voice (on by default). */
    var enabled: () -> Boolean = { true }

    /** The language a chat's voice is written out in (Settings › Talk's Speech language, and the chat's own). */
    var language: (chat: String) -> SpeechLanguage = { SpeechLanguage.HEBREW }

    /** A missed push's words came: its notification may show them (Android: TalkNotifications). */
    var onText: (chat: String, from: String, id: String, text: String) -> Unit = { _, _, _, _ -> }

    /** One at a time: the model is one. */
    private val running = Mutex()

    /**
     * The words in [opus] as said in [chat] now, one at a time with the bubbles' (the model is one): a push of mine being
     * said, or just said (2026-12-10, hen: Send my pushes as text). Null: no model, or it can't now.
     */
    suspend fun hear(opus: List<ByteArray>, chat: String): Spoken? {
        val speech = speech ?: return null
        return running.withLock { speech.transcribe(opus, language(chat)) }
    }

    /** Whether a clip [durationMs] long would be written out here (a model, the setting on, long enough). */
    fun wants(durationMs: Long): Boolean = speech != null && enabled() && durationMs >= MIN_MS

    /** Clip [id] (from [from], [durationMs] long) shows as a bubble in [chat] here: written out and kept on it. */
    fun bubble(id: String, chat: String, from: String, durationMs: Long) {
        val speech = speech ?: return
        if (!wants(durationMs)) return
        scope.launch {
            try {
                val spoken = running.withLock {
                    if (store.message(id)?.clip?.text != null) return@launch
                    val opus = voice(id) ?: return@launch
                    speech.transcribe(opus, language(chat))
                } ?: return@launch
                if (spoken.text.isBlank()) return@launch
                val message = store.message(id) ?: return@launch
                val clip = message.clip ?: return@launch
                if (clip.text != null) return@launch
                store.putMessage(message.copy(clip = clip.copy(text = spoken.text, textStarts = spoken.starts)))
                publish()
                if (!message.outgoing && !clip.heard) onText(message.user, from, id, spoken.text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("PushTexts: clip $id not written out: $e")
            }
        }
    }

    companion object {
        /** Shorter pushes aren't written out (a tap, a cough). */
        const val MIN_MS = 1_000L
    }
}

/** Talk's 48 kHz voice as speech models take it: 16 kHz floats in -1..1, low-passed first so nothing folds back. */
object SpeechDownsample {
    private const val TAPS = 33
    private const val FACTOR = 3

    /** A Hann-windowed sinc low-pass at 7.2 kHz (of 48 kHz), its taps summing to 1. */
    private val taps: FloatArray = run {
        val cutoff = 7_200.0 / 48_000.0
        val mid = (TAPS - 1) / 2
        val raw = DoubleArray(TAPS) { i ->
            val n = (i - mid).toDouble()
            val sinc = if (n == 0.0) 2 * cutoff else kotlin.math.sin(2 * kotlin.math.PI * cutoff * n) / (kotlin.math.PI * n)
            sinc * (0.5 - 0.5 * kotlin.math.cos(2 * kotlin.math.PI * i / (TAPS - 1)))
        }
        val sum = raw.sum()
        FloatArray(TAPS) { (raw[it] / sum).toFloat() }
    }

    fun from48k(pcm: ShortArray): FloatArray {
        val out = FloatArray(pcm.size / FACTOR)
        val mid = (TAPS - 1) / 2
        for (o in out.indices) {
            val centre = o * FACTOR
            var acc = 0f
            for (t in 0 until TAPS) {
                val i = centre + t - mid
                if (i in pcm.indices) acc += pcm[i] * taps[t]
            }
            out[o] = acc / 32768f
        }
        return out
    }
}
