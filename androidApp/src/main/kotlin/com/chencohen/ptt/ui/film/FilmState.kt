package com.chencohen.ptt.ui.film

import androidx.compose.ui.graphics.ImageBitmap
import com.chencohen.ptt.film.FilmHeat
import com.chencohen.ptt.film.FilmSpot
import com.chencohen.ptt.film.FilmSteady
import com.chencohen.ptt.media.live.LiveSending
import com.chencohen.ptt.media.live.LiveViewer

/**
 * What can be set by hand, also while filming. [focus]: 0 far to 1 near; [light]: -1 to 1 over the brightness the phone
 * allows; [warmth]: -1 cool to 1 warm. Null focus and 0 for the others are the camera's own. [exposure]: ISO and the
 * shutter's time, always both, because the camera can't choose one of them alone; [light] waits meanwhile.
 */
data class FilmHand(val focus: Float? = null, val light: Float = 0f, val warmth: Float = 0f, val exposure: FilmExposure? = null)

/** [shutter]: how long each picture is lit, in nanoseconds. */
data class FilmExposure(val iso: Int, val shutter: Long)

/**
 * What to film with: [hdr], [liveHdr], [fps] and [originalBitrate] are what is asked; [FilmState.camera] says what the
 * phone gave. [spot]: where on the picture focus and light are measured, [held]: and kept as they were found. [natural]: the
 * microphone's sound with as little of the phone's own work on it as it offers;
 * [soundBitrate]: the original's sound. [placed]: where it is filmed goes into both films and the photos.
 * What each starts as is what hen had set on their own phone (2026-12-22: "make all current camera as default").
 * [whole]: the screen shows all of the picture, not filled by it.
 * [hear]: who pushes in the chat it goes to live plays on this phone's speaker (hen, 2026-12-28: "also the streamer").
 * [clean]: the camera's own grain is cleaned out of photos (hen, 2026-12-28: "make it optional, the cleaning on or off").
 * [live]: the live film is made too; off, only the original is filmed (hen, 2026-12-22: "record video without streaming").
 */
data class FilmChoice(
    val hdr: Boolean = true, val liveHdr: Boolean = true, val fps: Int = 30, val zoom: Float = 1f,
    val liveBitrate: Int = 5_000_000, val originalBitrate: Int = com.chencohen.ptt.film.FilmRoom.ORIGINAL,
    val colourLock: Boolean = false, val hand: FilmHand = FilmHand(), val steady: FilmSteady = FilmSteady.OPTICAL,
    val spot: FilmSpot? = null, val held: Boolean = false, val natural: Boolean = true, val soundBitrate: Int = 512_000,
    val placed: Boolean = true, val live: Boolean = true, val whole: Boolean = false, val clean: Boolean = true,
    val hear: Boolean = true,
) {
    /** Everything written while filming, in bits a second: both films (the test keeps the live one too) and their sound. */
    val written: Long get() = 0L + originalBitrate + soundBitrate + if (live) liveBitrate + liveSound else 0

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

    /** A film was asked for, and the camera is being set up for it: the photo series' stands ready for photos. */
    val starting: Boolean = false,
    /** The live film gets nothing; the original goes on. */
    val paused: Boolean = false,
    /** What the camera agreed to, in words. */
    val camera: String = "",
    /** The front camera films now; [flips]: the other one can be turned to, also while filming. */
    val front: Boolean = false,
    val flips: Boolean = false,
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
    /** How warm the phone is, while filming; null: not read yet. */
    val heat: FilmHeat? = null,
    /** A picture can be taken while filming, how many were saved in this film, and the last one, small. */
    val takesPictures: Boolean = false,
    val pictures: Int = 0,
    val picture: ImageBitmap? = null,
    /** Photos asked for and not in the gallery yet. */
    val coming: Int = 0,
    /** The photo series' camera: every photo taken since it opened, small, by its address in the gallery. */
    val shots: Map<String, ImageBitmap?> = emptyMap(),
    /** The camera's picture is all of its 4:3 sensor, as a photo is; a film has all of it too ([whole]), or 16:9 of it. */
    val tall: Boolean = false,
    val whole: Boolean = false,
    /** The sound qualities this phone's encoder can put in a film, of [FilmChoice.SOUNDS]. */
    val sounds: List<Int> = FilmChoice.SOUNDS,
    /** What this camera can steady the pictures with, off among them; it can be changed also while filming. */
    val steadies: List<FilmSteady> = listOf(FilmSteady.OFF),
    /** The lens in use moves to steady the picture; the S25's widest doesn't. */
    val lensSteadies: Boolean = true,
    /** What ISO and the shutter's time (nanoseconds) can be set to; null when the camera doesn't let apps. */
    val isos: IntRange? = null,
    val shutters: LongRange? = null,
    /** The lens in use can focus; the S25's widest can't. */
    val focuses: Boolean = true,
    /** The phone lets Talk know where it is, and to within how many metres it knows now; null while it is looked for. */
    val placeAllowed: Boolean = true,
    val placeWithin: Int? = null,
    /** The last thing to say: where the films are, or what went wrong. */
    val message: String = "",
    /** The camera test: nothing is sent, and it shows its numbers. */
    val test: Boolean = false,
    /** Whom the live film goes to, by name. */
    val to: String = "",
    /** The message that goes with the next live film, as it is written now; it empties once a film took it. */
    val caption: String = "",
    /** The live film's chat, and its message and film there, which its comments answer; "" while nothing is live. */
    val chat: String = "",
    val film: String = "",
    val filmItem: String = "",
    /** How the live film is going up; null: nothing is. */
    val sending: LiveSending? = null,
    /** Who watches the live film now. */
    val viewers: List<LiveViewer> = emptyList(),
)

/** How loud one side is: [share] from 0 (48 dB under full) to 1 (full); [hot]: it distorted in the last two seconds. */
data class FilmLevel(val share: Float, val hot: Boolean)

/** What the camera's screen asks of the camera ([Filmer]). */
interface FilmActions {
    /** Where the lens is now, 0 far to 1 near. */
    val focusNow: Float
    /** What the camera lights the pictures with now. */
    val exposureNow: FilmExposure
    fun choose(choice: FilmChoice)
    fun touch(spot: FilmSpot, hold: Boolean)
    /** The message that goes with the live film is [words] now. */
    fun caption(words: String)
    fun film()
    /** To the front camera, or back; a film goes on in the same file. */
    fun flip()
    fun end()
    fun takePicture()
    fun pause(on: Boolean)
    fun mark()
    fun unmark()
    /** Asks the phone's user to let Talk know where it is. */
    fun askPlace()
    /** Left and right; null when nothing is recorded. */
    fun level(): List<FilmLevel>?
}
