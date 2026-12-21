package com.chencohen.ptt.filmtest

import androidx.compose.ui.graphics.ImageBitmap
import com.chencohen.ptt.film.FilmSpot

/**
 * What can be set by hand, also while filming. [focus]: 0 far to 1 near; [light]: -1 to 1 over the brightness the phone
 * allows; [warmth]: -1 cool to 1 warm. Null focus and 0 for the others are the camera's own.
 */
data class FilmHand(val focus: Float? = null, val light: Float = 0f, val warmth: Float = 0f)

/**
 * What to film with: [hdr], [liveHdr], [fps] and [originalBitrate] are what is asked; [FilmState.camera] says what the
 * phone gave. [spot]: where on the picture focus and light are measured, [held]: and kept as they were found. [natural]: the
 * microphone's sound with as little of the phone's own work on it as it offers;
 * [soundBitrate]: the original's sound.
 */
data class FilmChoice(
    val hdr: Boolean = true, val liveHdr: Boolean = true, val fps: Int = 30, val zoom: Float = 1f,
    val liveBitrate: Int = 5_000_000, val originalBitrate: Int = 50_000_000,
    val colourLock: Boolean = false, val hand: FilmHand = FilmHand(), val steady: Boolean = true,
    val spot: FilmSpot? = null, val held: Boolean = false, val natural: Boolean = false, val soundBitrate: Int = 512_000,
) {
    /** Everything written while filming, in bits a second: both films (the test keeps the live one too) and their sound. */
    val written: Long get() = 0L + originalBitrate + liveBitrate + soundBitrate + liveSound

    /** The live film's sound has to be sent, so it is never the best one. */
    val liveSound: Int get() = minOf(soundBitrate, LIVE_SOUND)

    companion object {
        /** What the original's sound can be, in bits a second; AAC's stereo limit at 48 kHz is 576. */
        val SOUNDS = listOf(128_000, 256_000, 512_000)

        /** What an encoder that goes up to [most] can do of them: its own most in the best one's place (the S25: 510). */
        fun sounds(most: Int): List<Int> = SOUNDS.map { minOf(it, most) }.distinct().filter { it > 0 }.ifEmpty { listOf(SOUNDS.first()) }
        const val LIVE_SOUND = 256_000
    }
}

data class FilmState(
    val choice: FilmChoice = FilmChoice(),
    val ready: Boolean = false,
    val filming: Boolean = false,
    /** The files are being ended. */
    val ending: Boolean = false,
    /** The live film gets nothing; the original goes on. */
    val paused: Boolean = false,
    /** What the camera agreed to, in words. */
    val camera: String = "",
    val zooms: List<Float> = listOf(1f),
    /** The zoom's ends. */
    val least: Float = 1f,
    val most: Float = 1f,
    val seconds: Int = 0,
    /** Moments marked in this film, in seconds from its start. */
    val marks: List<Int> = emptyList(),
    val numbers: String = "",
    /** Bytes the phone has left. */
    val free: Long = 0,
    /** A picture can be taken while filming, how many were saved in this film, and the last one, small. */
    val takesPictures: Boolean = false,
    val pictures: Int = 0,
    val picture: ImageBitmap? = null,
    /** The sound qualities this phone's encoder can put in a film, of [FilmChoice.SOUNDS]. */
    val sounds: List<Int> = FilmChoice.SOUNDS,
    /** The camera has a stabilizer here, so it can be turned on and off, also while filming. */
    val steadies: Boolean = false,
    /** The last thing to say: where the films are, or what went wrong. */
    val message: String = "",
)

/** How loud it is: [share] from 0 (48 dB under full) to 1 (full); [hot]: it distorted in the last two seconds. */
data class FilmLevel(val share: Float, val hot: Boolean)

/** What the camera's screen asks of the camera ([Filmer]). */
interface FilmActions {
    /** Where the lens is now, 0 far to 1 near. */
    val focusNow: Float
    fun choose(choice: FilmChoice)
    fun touch(spot: FilmSpot, hold: Boolean)
    fun film()
    fun end()
    fun takePicture()
    fun pause(on: Boolean)
    fun mark()
    fun unmark()
    fun level(): FilmLevel?
}
