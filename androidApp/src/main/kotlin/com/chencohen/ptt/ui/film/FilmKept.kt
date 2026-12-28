package com.chencohen.ptt.ui.film

import android.content.Context
import androidx.core.content.edit
import com.chencohen.ptt.film.FilmRoom
import com.chencohen.ptt.film.FilmSteady

/**
 * What the camera keeps between films on this phone: how to film (never what was set by hand for one film, and never that
 * the live film was off: Film live opens to go live), and what the phone's microphones were found to give.
 */
class FilmKept(context: Context) {
    private val prefs = context.getSharedPreferences("film", Context.MODE_PRIVATE)

    fun choice(): FilmChoice = FilmChoice().let {
        it.copy(
            hdr = prefs.getBoolean("hdr", it.hdr), liveHdr = prefs.getBoolean("liveHdr", it.liveHdr), fps = prefs.getInt("fps", it.fps),
            liveBitrate = prefs.getInt("liveBitrate", it.liveBitrate), originalBitrate = original(),
            steady = steady() ?: it.steady, natural = natural(it.natural),
            soundBitrate = prefs.getInt("soundBitrate", it.soundBitrate), placed = prefs.getBoolean("placed", it.placed),
            whole = prefs.getBoolean("whole", it.whole), clean = prefs.getBoolean("clean", it.clean),
            hear = prefs.getBoolean("hear", it.hear),
        )
    }

    /** Kept under a new name since the choices and the default changed (2026-12-22, FilmRoom.original). */
    private fun original(): Int = if (prefs.contains("original")) prefs.getInt("original", FilmRoom.ORIGINAL)
        else FilmRoom.original(prefs.getInt("originalBitrate", 0).takeIf { it > 0 })

    /** Before there were two kinds it was on or off (2026-12-22). */
    private fun steady(): FilmSteady? = FilmSteady.entries.find { it.name == prefs.getString("steadyBy", null) }
        ?: FilmSteady.OFF.takeIf { !prefs.getBoolean("steady", true) }

    /** Whether Natural was chosen here: until then it is on only where it doesn't cost the sound its two sides. */
    val naturalChosen get() = prefs.contains("natural")

    private fun natural(usual: Boolean) = if (naturalChosen) prefs.getBoolean("natural", usual) else usual && rawIsStereo != false

    /** From the photo series' camera, which films in its own way: only what is set there. */
    fun keepPhotos(choice: FilmChoice) = prefs.edit {
        putBoolean("clean", choice.clean)
        putBoolean("placed", choice.placed)
        putBoolean("hear", choice.hear)
    }

    fun keep(choice: FilmChoice) = prefs.edit {
        putBoolean("hdr", choice.hdr)
        putBoolean("liveHdr", choice.liveHdr)
        putInt("fps", choice.fps)
        putInt("liveBitrate", choice.liveBitrate)
        putInt("original", choice.originalBitrate)
        putString("steadyBy", choice.steady.name)
        if (naturalChosen || choice.natural != natural(FilmChoice().natural)) putBoolean("natural", choice.natural)
        putInt("soundBitrate", choice.soundBitrate)
        putBoolean("placed", choice.placed)
        putBoolean("whole", choice.whole)
        putBoolean("hear", choice.hear)
    }

    /** [SoundProbe]'s finding; null: not listened yet. */
    var rawIsStereo: Boolean?
        get() = if (prefs.contains("rawIsStereo")) prefs.getBoolean("rawIsStereo", false) else null
        set(value) = prefs.edit { if (value == null) remove("rawIsStereo") else putBoolean("rawIsStereo", value) }
}
