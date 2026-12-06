package com.chencohen.ptt.talk

import com.chencohen.ptt.ios.toNSData
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSData
import kotlin.coroutines.resume

/**
 * Plays clips for the shared logic on iOS (docs/ios.md, "Voice messages"): Swift decodes the Opus packets
 * (AudioToolbox) and plays them (AVAudioEngine); when to speed up or skip a pause is [CatchUp]'s, asked by Swift per
 * frame. Calls may come from any thread; the callbacks are called on a thread of Swift's.
 */
interface IosClipPlayer {
    /**
     * A new clip: [catchUp] decides each 20 ms frame of a live one (null: play it all at normal speed).
     * [onProgress] about every 100 ms with the played and the behind milliseconds; [onDone] once, after [IosClipPlayback.finish]
     * and everything was played, or after [IosClipPlayback.stop].
     */
    fun open(catchUp: CatchUp?, onProgress: (Long, Long) -> Unit, onDone: () -> Unit): IosClipPlayback
}

/** One clip being played, as [Playback] (Swift's). */
interface IosClipPlayback {
    fun write(packets: List<NSData>)
    fun finish()
    fun stop()
}

/** [TalkPlayer] over Swift's [IosClipPlayer]. */
class IosTalkPlayer(private val host: IosClipPlayer) : TalkPlayer {
    override fun open(live: Boolean, catchUp: CatchUpMode, onProgress: (playedMs: Long, behindMs: Long) -> Unit, onDone: () -> Unit): Playback {
        val inner = host.open(if (live) CatchUp(catchUp, 250, 100, 5, 1.1f, 1.25f, 2_000) else null, onProgress, onDone)
        return object : Playback {
            override fun write(packets: List<ByteArray>) = inner.write(packets.map { it.toNSData() })
            override fun finish() = inner.finish()
            override fun stop() = inner.stop()
        }
    }
}

/**
 * Speech to text on iOS, in Swift (Apple's on-device recognizer, docs/design.md "Pushes as text"). [done] gets the
 * words and when each starts (ms), or null text when it can't be written out here.
 */
interface IosSpeech {
    /** The clip's voice as Opus packets (Talk's format), in [language] ("he", "en"). */
    fun transcribe(packets: List<NSData>, language: String, done: (String?, List<Int>) -> Unit)
}

/** [SpeechToText] over Swift's [IosSpeech]. */
class IosSpeechToText(private val host: IosSpeech) : SpeechToText {
    override suspend fun transcribe(opus: List<ByteArray>, language: SpeechLanguage): Spoken? =
        suspendCancellableCoroutine { cont ->
            host.transcribe(opus.map { it.toNSData() }, language.code) { text, starts ->
                if (cont.isActive) cont.resume(text?.let { Spoken(it, starts) })
            }
        }
}
