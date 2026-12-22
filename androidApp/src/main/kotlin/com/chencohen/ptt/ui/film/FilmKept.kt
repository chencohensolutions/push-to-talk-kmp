package com.chencohen.ptt.ui.film

import android.content.Context
import androidx.core.content.edit

/**
 * What the camera keeps between films on this phone: how to film (never what was set by hand for one film, and never that
 * the live film was off: Film live opens to go live), and what the phone's microphones were found to give.
 */
class FilmKept(context: Context) {
    private val prefs = context.getSharedPreferences("film", Context.MODE_PRIVATE)

    fun choice(): FilmChoice = FilmChoice().let {
        it.copy(
            hdr = prefs.getBoolean("hdr", it.hdr), liveHdr = prefs.getBoolean("liveHdr", it.liveHdr), fps = prefs.getInt("fps", it.fps),
            liveBitrate = prefs.getInt("liveBitrate", it.liveBitrate), originalBitrate = prefs.getInt("originalBitrate", it.originalBitrate),
            steady = prefs.getBoolean("steady", it.steady), natural = prefs.getBoolean("natural", it.natural),
            soundBitrate = prefs.getInt("soundBitrate", it.soundBitrate), placed = prefs.getBoolean("placed", it.placed),
        )
    }

    fun keep(choice: FilmChoice) = prefs.edit {
        putBoolean("hdr", choice.hdr)
        putBoolean("liveHdr", choice.liveHdr)
        putInt("fps", choice.fps)
        putInt("liveBitrate", choice.liveBitrate)
        putInt("originalBitrate", choice.originalBitrate)
        putBoolean("steady", choice.steady)
        putBoolean("natural", choice.natural)
        putInt("soundBitrate", choice.soundBitrate)
        putBoolean("placed", choice.placed)
    }

    /** [SoundProbe]'s finding; null: not listened yet. */
    var rawIsStereo: Boolean?
        get() = if (prefs.contains("rawIsStereo")) prefs.getBoolean("rawIsStereo", false) else null
        set(value) = prefs.edit { if (value == null) remove("rawIsStereo") else putBoolean("rawIsStereo", value) }
}
