package com.chencohen.ptt.ui.film

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * Which of the phone's microphone sources gives a true left and right (2026-12-22: the S25's natural one seems to give the
 * same sound on both). Half a second of each is listened to, once, before a film with Natural sound;
 * of it only the answer is kept ([FilmKept]), and the log says what each gave.
 */
object SoundProbe {
    private const val RATE = 48_000
    private var asked = false

    /** [MediaRecorder.AudioSource.UNPROCESSED] gives two different sides here, although the phone may not offer it; null: not listened yet. */
    @Volatile var rawIsStereo: Boolean? = null
        private set

    /** What was found before; asked as the camera opens. */
    fun remember(context: Context) {
        FilmKept(context).rawIsStereo?.let {
            rawIsStereo = it
            asked = true
        }
    }

    /** Listens, the first time here; [found]: whether Natural has two sides, on another thread. */
    fun once(context: Context, found: (Boolean) -> Unit) {
        if (asked) return
        asked = true
        thread(name = "film-sound-probe") {
            Log.i("FilmTest", "sound effects a source may have: level ${AutomaticGainControl.isAvailable()}, noise ${NoiseSuppressor.isAvailable()}")
            val sources = listOf(
                MediaRecorder.AudioSource.UNPROCESSED to "unprocessed", MediaRecorder.AudioSource.VOICE_RECOGNITION to "recognition",
                MediaRecorder.AudioSource.MIC to "plain", MediaRecorder.AudioSource.CAMCORDER to "camcorder",
            )
            for ((source, name) in sources) {
                val stereo = runCatching { listen(source, name) }.onFailure { Log.i("FilmTest", "sound $name: ${it.message}") }.getOrDefault(false)
                if (source == MediaRecorder.AudioSource.UNPROCESSED) {
                    rawIsStereo = stereo
                    FilmKept(context).rawIsStereo = stereo
                    found(stereo)
                }
            }
        }
    }

    @SuppressLint("MissingPermission") // The screen asks before the camera opens.
    private fun listen(source: Int, name: String): Boolean {
        val record = AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT, RATE)
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED) { "can't be used" }
            record.startRecording()
            val pcm = ShortArray(RATE)
            var got = 0
            while (got < pcm.size) got += record.read(pcm, got, pcm.size - got).also { check(it > 0) { "stopped ($it)" } }
            // The first fifth of a second is often silence.
            var left = 0
            var right = 0
            var apart = 0
            for (i in RATE * 2 / 5 until got - 1 step 2) {
                left = maxOf(left, abs(pcm[i].toInt()))
                right = maxOf(right, abs(pcm[i + 1].toInt()))
                apart = maxOf(apart, abs(pcm[i] - pcm[i + 1]))
            }
            fun words(peak: Int) = if (peak == 0) "silent" else "${(20 * log10(peak / 32768.0)).roundToInt()} dB"
            // A copy with a little noise of its own is still a copy.
            val stereo = left > 0 && right > 0 && apart > maxOf(left, right) / 20
            Log.i("FilmTest", "sound $name: left ${words(left)}, right ${words(right)}, apart ${words(apart)}, ${if (stereo) "two sides" else "one sound"}")
            return stereo
        } finally {
            runCatching { record.stop() }
            record.release()
        }
    }
}
