package com.chencohen.ptt.talk

/** The volume talk plays at (Android: the media stream), as the phone allows it to be changed. */
interface TalkVolume {
    /** The stream's level now, 0 to [max]. */
    fun level(): Int

    fun max(): Int

    /** Sets it (shown to the user as the system volume change would be). */
    fun set(level: Int)

    /** False while the app may not change it: Do Not Disturb, or a fixed volume. */
    fun changeable(): Boolean

    /**
     * Another app plays on the same stream now (music, a video): raising the stream would raise it too (2026-12-06:
     * Sharon's music went loud with each push).
     */
    fun othersPlaying(): Boolean = false

    /**
     * The volume talk plays on now (the call's, media's or the assistant's, as Settings › Talk › Play voice on says), a
     * share of its most; null: not known. Told to the talker with each push heard here (TalkHeardContent.volume).
     */
    fun playingShare(): Double? = null

    /**
     * The volume a push would play at here now, a share of the most; null: not known. Play voice on's volume, or with
     * Media volume and the Talk volume on ([talkVolume], null when off) the Talk volume, unless another app plays then
     * (it isn't raised). Told to a contact who enters the chat (VolumeContent).
     */
    fun expectedShare(talkVolume: Double?): Double? = null

    /** Where a push would play here now, as far as the phone tells it (told to a contact who opens the chat, PhoneContent). */
    fun route(): TalkRoute = TalkRoute.UNKNOWN

    /**
     * The volume talk plays on now, for an urgent push to raise (UrgentVolume); null: none the app may set (the
     * assistant's, a fixed volume, a phone call).
     */
    fun urgentStream(): TalkStream? = null
}

/** One of the phone's volumes (Android: a stream). */
interface TalkStream {
    fun level(): Int

    fun max(): Int

    /** Sets it, shown as the system's volume bar. */
    fun set(level: Int)
}

/**
 * Settings › Talk › Talk volume (2026-11-25, hen: "turn up the volume when incoming voice"; on by default, the switch
 * that was Unmute for incoming talk): while someone else's push is heard (played, or live in the room), the media
 * stream is set to the Talk volume, [share] of the most (80% unless changed), and the volume from before comes back
 * when it is over (TalkDuck: 2 s after the last push). The volume keys meanwhile change the media stream, so the level
 * found at the end, if it isn't the one set, is the new Talk volume ([save]). Nothing changes under Do Not Disturb, on
 * a fixed-volume phone or in a call, and never the ringer: only the stream talk plays on.
 *
 * Nor while another app plays (2026-12-06, hen: "when sharon listened to music and someone send her voices the music
 * volume raised to be loud"): the media volume is one for every app, so the music rose with the voice, far more than
 * the dimming (TalkDuck) takes off it. Then the volume stays as the user set it and only the dimming makes room for the
 * voice. Once raised, the old volume always comes back, even if the phone can't be changed any more by then (a talk
 * session began, Do Not Disturb came on): otherwise it stayed loud.
 */
class TalkLoudness(
    private val volume: () -> TalkVolume?,
    private val enabled: () -> Boolean,
    private val share: () -> Double,
    private val save: (Double) -> Unit,
    /** Settings › Talk › Urgent pushes at full volume's level (UrgentVolume); null: off. */
    private val urgentShare: () -> Double? = { null },
    /**
     * Everything heard now is a whisper (2026-12-16, hen; Whisper): the Talk volume doesn't raise anything for it, so
     * the volume their phone is at stays the most my voice can be.
     */
    private val soft: () -> Boolean = { false },
) {
    private var held = false
    private var before: Int? = null
    private var setTo: Int? = null

    /** The volume an urgent push raised and its level from before ([urgent]). */
    private var urgentRaised: Pair<TalkStream, Int>? = null

    /**
     * An urgent push is heard (2026-12-13, hen: "push in urgent and it will raise the phone mixer volume to max", "the
     * same mixer my voice will be playing"): the volume talk plays on goes up to the urgent level (full unless the user
     * lowered it), never down, until nothing is heard any more ([end]). Once per stretch of hearing.
     */
    fun urgent() {
        if (!held || urgentRaised != null) return
        val wanted = urgentShare() ?: return
        val s = volume()?.urgentStream() ?: return
        runCatching {
            val now = s.level()
            val to = levelFor(wanted, s.max())
            if (to <= now) return
            urgentRaised = s to now
            s.set(to)
        }
    }

    /** Someone's push starts being heard. */
    fun begin() {
        if (held) return
        held = true
        if (!enabled() || runCatching { soft() }.getOrDefault(false)) return
        val v = volume() ?: return
        runCatching {
            if (!v.changeable() || v.othersPlaying()) return
            val max = v.max()
            val to = levelFor(share(), max)
            before = v.level()
            setTo = to
            if (v.level() != to) v.set(to)
        }
    }

    /**
     * What is heard turned out to be a whisper after the Talk volume was raised for it (its clip start came after its
     * voice, in the room): the volume from before comes back now, and nothing is saved as the Talk volume. Still held,
     * so it isn't raised again before nothing is heard.
     */
    fun soften() {
        if (!held) return
        val from = before ?: return
        before = null
        setTo = null
        val v = volume() ?: return
        runCatching { if (v.level() != from) v.set(from) }
    }

    /** Nothing is heard any more: the volume from before comes back; a level changed meanwhile is the Talk volume. */
    fun end() {
        if (!held) return
        held = false
        // The urgent raise first, so the Talk volume below finds its own level back.
        urgentRaised?.let { (s, from) ->
            urgentRaised = null
            runCatching { if (s.level() != from) s.set(from) }
        }
        val from = before ?: return
        val to = setTo
        before = null
        setTo = null
        val v = volume() ?: return
        runCatching {
            val now = v.level()
            // The keys moved it: the new Talk volume (only while the app could change it, as when it was set).
            if (v.changeable() && to != null && now != to && v.max() > 0) save(now.toDouble() / v.max())
            if (now != from) v.set(from)
        }
    }

    companion object {
        const val DEFAULT_SHARE = 0.8

        /** Urgent pushes at full volume: on, at the most, unless the user lowered it (2026-12-13, hen). */
        const val DEFAULT_URGENT_SHARE = 1.0

        /** Its slider's least: an urgent push is never quieter than this. */
        const val MIN_URGENT_SHARE = 0.3

        /** The stream level for [share] of [max]: never 0 (talk is meant to be heard). */
        fun levelFor(share: Double, max: Int): Int = (kotlin.math.round(max * share.coerceIn(0.0, 1.0))).toInt().coerceIn(1, maxOf(1, max))
    }
}
