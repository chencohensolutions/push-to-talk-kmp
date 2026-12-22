package com.chencohen.ptt.ui.film

import android.content.Context
import androidx.core.content.edit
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
            liveBitrate = prefs.getInt("liveBitrate", it.liveBitrate), originalBitrate = prefs.getInt("originalBitrate", it.originalBitrate),
            steady = steady() ?: it.steady, natural = natural(it.natural),
            soundBitrate = prefs.getInt("soundBitrate", it.soundBitrate), placed = prefs.getBoolean("placed", it.placed),
            whole = prefs.getBoolean("whole", it.whole),
        ).run { copy(steadyKind = FilmSteady.entries.find { kind -> kind.name == prefs.getString("steadyKind", null) } ?: steady.takeIf { kind -> kind != FilmSteady.OFF } ?: steadyKind) }
    }

    /** Before there were two kinds it was on or off (2026-12-22). */
    private fun steady(): FilmSteady? = FilmSteady.entries.find { it.name == prefs.getString("steadyBy", null) }
        ?: FilmSteady.OFF.takeIf { !prefs.getBoolean("steady", true) }

    /** Whether Natural was chosen here: until then it is on only where it doesn't cost the sound its two sides. */
    val naturalChosen get() = prefs.contains("natural")

    private fun natural(usual: Boolean) = if (naturalChosen) prefs.getBoolean("natural", usual) else usual && rawIsStereo != false

    fun keep(choice: FilmChoice) = prefs.edit {
        putBoolean("hdr", choice.hdr)
        putBoolean("liveHdr", choice.liveHdr)
        putInt("fps", choice.fps)
        putInt("liveBitrate", choice.liveBitrate)
        putInt("originalBitrate", choice.originalBitrate)
        putString("steadyBy", choice.steady.name)
        if (naturalChosen || choice.natural != natural(FilmChoice().natural)) putBoolean("natural", choice.natural)
        putInt("soundBitrate", choice.soundBitrate)
        putBoolean("placed", choice.placed)
        putBoolean("whole", choice.whole)
        putString("steadyKind", choice.steadyKind.name)
    }

    /** [SoundProbe]'s finding; null: not listened yet. */
    var rawIsStereo: Boolean?
        get() = if (prefs.contains("rawIsStereo")) prefs.getBoolean("rawIsStereo", false) else null
        set(value) = prefs.edit { if (value == null) remove("rawIsStereo") else putBoolean("rawIsStereo", value) }
}
