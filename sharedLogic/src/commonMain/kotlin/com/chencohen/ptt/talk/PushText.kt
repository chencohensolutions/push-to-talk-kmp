package com.chencohen.ptt.talk

import com.chencohen.ptt.messaging.Content
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.MessagingStore
import com.chencohen.ptt.messaging.PushText
import com.chencohen.ptt.messaging.PushTextContent
import com.chencohen.ptt.relay.PushKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

/** What was said in a push: its words, and when each starts, in milliseconds from the push's start. */
data class Spoken(val text: String, val starts: List<Int>)

/**
 * Speech to text on this phone (2026-11-30, hen: "make my voice speech to text so ignored voices I send turn into a text
 * message"). Android: ivrit.ai's Zipformer (ZipformerTranscriber), on the Snapdragon 8 Elite's NPU through QNN where
 * it runs, on the CPU through LiteRT elsewhere. Nothing leaves the phone: the text goes end to end like any message.
 */
interface SpeechToText {
    /**
     * The words in one push: [opus] is its voice, Opus packets of 20 ms at 48 kHz, mono (TalkAudioFormat). Null when it
     * can't now (no model yet, it failed); an empty [Spoken.text] when nothing was said.
     */
    suspend fun transcribe(opus: List<ByteArray>): Spoken?
}

/** A token of a speech model's answer, and when it was said, in seconds. */
data class TimedToken(val text: String, val seconds: Float)

object SpokenWords {
    /**
     * Words from a transducer's tokens (sentencepiece pieces: a word starts with a space or "▁"): the text, one start
     * per word. Pieces without letters or digits (noise marks) are left out.
     */
    fun of(tokens: List<TimedToken>): Spoken {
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
        return Spoken(words.joinToString(" "), starts)
    }

    /** The word of [spoken] being said [playedMs] into the push: its index, or -1 before the first. */
    fun at(starts: List<Int>, playedMs: Long): Int {
        var found = -1
        for (i in starts.indices) if (starts[i] <= playedMs) found = i else break
        return found
    }
}

/**
 * Missed pushes as text (2026-11-30, hen; docs/design.md, "Pushes as text"). Changed 2026-12-01 (hen: "it should happen
 * on the receiver end, and after transcribing send the transcript back so both see the same message"): the phone that
 * missed a push (a kept bubble, neither played nor heard live) writes it out from its own copy of the voice, keeps the
 * words on the bubble and sends them end to end to the chat. The talker's phone, and any other member's, keeps them by
 * the clip's id; the first words to come win. A push heard live is never written out. Pushes shorter than [MIN_MS]
 * aren't written out.
 */
internal class PushTexts(
    private val scope: CoroutineScope,
    private val store: MessagingStore,
    /** A clip's voice, opened (Talk.clipContents). */
    private val voice: suspend (id: String) -> List<ByteArray>?,
    private val sendContent: suspend (chat: String, content: Content, pushKind: Int) -> Unit,
    private val publish: () -> Unit,
) {
    /** Writes out pushes on this phone; null: it can't (iOS for now). */
    var speech: SpeechToText? = null

    /** Settings › Talk › Write out my missed pushes (on by default). */
    var enabled: () -> Boolean = { true }

    /** A missed push's words came: its notification may show them (Android: TalkNotifications). */
    var onText: (chat: String, from: String, id: String, text: String) -> Unit = { _, _, _, _ -> }

    /** One at a time: the model is one. */
    private val running = Mutex()

    /** Push [id] of [from] in [chat] was kept here as missed ([durationMs] long): written out, kept on its bubble and sent to the chat. */
    fun missed(id: String, chat: String, from: String, durationMs: Long) {
        val speech = speech ?: return
        if (!enabled() || durationMs < MIN_MS) return
        scope.launch {
            try {
                // In a group, members who missed the same push wait a random while first: the first words to come stop
                // the others, so the chat gets one hidden message per push, not one per member (2026-12-01, hen).
                if (Group.idOf(chat) != null) delay(Random.nextLong(GROUP_WAIT_MS))
                if (store.message(id)?.clip?.text != null) return@launch
                val spoken = running.withLock {
                    // Words may have come from another member while this waited its turn.
                    if (store.message(id)?.clip?.text != null) return@launch
                    val opus = voice(id) ?: return@launch
                    speech.transcribe(opus)
                } ?: return@launch
                if (spoken.text.isBlank()) return@launch
                val message = store.message(id) ?: return@launch
                val clip = message.clip ?: return@launch
                if (clip.text != null) return@launch
                store.putMessage(message.copy(clip = clip.copy(text = spoken.text, textStarts = spoken.starts)))
                publish()
                if (!clip.heard) onText(message.user, from, id, spoken.text)
                sendContent(message.user, Content(pushText = PushTextContent(id, spoken.text, spoken.starts)), PushKind.NONE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("PushTexts: push $id not written out: $e")
            }
        }
    }

    /** [from] (in [chat]: a user, or a group's chat) sent the words of a push, theirs or another member's. */
    fun take(chat: String, from: String, content: PushTextContent) {
        if (!Talk.validId(content.id) || content.text.isBlank() || content.text.length > MAX_TEXT) return
        val starts = content.starts.takeIf { it.size <= MAX_WORDS }.orEmpty()
        // Kept first: a clip's message made later has them (putMessage). The first words win.
        if (store.pushText(content.id) == null) store.putPushText(content.id, PushText(from, content.text, starts))
        val message = store.message(content.id) ?: return
        val clip = message.clip ?: return
        if (clip.text != null) return
        if (message.user != chat && Group.idOf(message.user) == null) return
        store.putMessage(message.copy(clip = clip.copy(text = content.text, textStarts = starts)))
        publish()
        val talker = message.author ?: message.user
        if (!message.outgoing && !clip.heard) onText(message.user, talker, content.id, content.text)
    }

    companion object {
        /** Shorter pushes aren't written out (a tap, a cough). */
        const val MIN_MS = 1_000L

        /** A group member waits up to this long before writing out a push, so the words of one who was quicker arrive first. */
        const val GROUP_WAIT_MS = 4_000L
        const val MAX_TEXT = 4_000
        const val MAX_WORDS = 1_000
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
