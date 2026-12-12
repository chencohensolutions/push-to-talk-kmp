package com.chencohen.ptt.talk.live

import com.chencohen.ptt.calls.CallGrid
import com.chencohen.ptt.talk.RoomView
import kotlin.math.max


/**
 * How full screen shows one person's video (2026-12-12, hen chose Fable's A: "a chip on every video"): **Face** (it
 * fills the tile, the crop keeping their face in it, from the face seen in their picture here), **Fill** (the middle
 * of their picture, filling the tile) or **Fit** (their whole picture, a blurred copy of it behind). A chip beside
 * their name cycles Face, Fill, Fit; a double tap switches between Fit and the last of Face or Fill. Kept per person.
 * Outside full screen (the pill, the card) a video always fills. The part shown goes to them (RoomView), so their own
 * picture can show it: one line for what everybody sees, each person's line when they tap it.
 */
object VideoView {
    enum class Mode { FACE, FILL, FIT }

    /** A new person's video starts on Face. */
    val FIRST = Mode.FACE

    /** The chip's tap: Face, Fill, Fit, and round again. */
    fun next(mode: Mode): Mode = when (mode) {
        Mode.FACE -> Mode.FILL
        Mode.FILL -> Mode.FIT
        Mode.FIT -> Mode.FACE
    }

    /** A double tap: to Fit, or from Fit back to [lastFill] (Face or Fill). */
    fun doubleTap(mode: Mode, lastFill: Mode): Mode = if (mode == Mode.FIT) (if (lastFill == Mode.FIT) Mode.FACE else lastFill) else Mode.FIT

    /** Follow face at most this much closer than filling the tile. */
    const val MOST_ZOOM = 1.5f

    /** Where the face goes down the tile (a share of its height). */
    const val FACE_AT = 0.4f

    /**
     * Where a picture of [aspect] (width for 1 high) goes in a [w]×[h] tile in [mode]: laid out whole and centred
     * (CallGrid.content, not cropped), then scaled from its top left and moved (CallGrid.Placement). [face]: the face
     * seen in it, for Face; without one Face is Fill.
     */
    fun place(w: Float, h: Float, aspect: Float, mode: Mode, face: CallGrid.Face?): CallGrid.Placement {
        val (cw, ch) = CallGrid.content(w, h, aspect, false)
        if (mode == Mode.FIT || cw <= 0f || ch <= 0f) return CallGrid.Placement(1f, 0f, 0f)
        val cover = max(w / cw, h / ch)
        val centred = CallGrid.place(w, h, cw, ch, 0.5f, 0.5f, 0f, cover, targetY = 0.5f, fixedZoom = cover)
        if (mode == Mode.FILL || face == null) return centred
        val p = CallGrid.frame(w, h, cw, ch, face, FACE_AT, null, cover * MOST_ZOOM) ?: return centred
        // Never less than filling the tile: Face only slides and closes in on the fill crop.
        return if (p.scale >= cover) p else CallGrid.frame(w, h, cw, ch, face, FACE_AT, cover, cover * MOST_ZOOM) ?: centred
    }

    /** The part of the picture a [w]×[h] tile shows with [p] ([place]): shares of the picture, with its [aspect]. */
    fun seen(w: Float, h: Float, aspect: Float, p: CallGrid.Placement): RoomView.Seen {
        val (cw, ch) = CallGrid.content(w, h, aspect, false)
        val ox = (w - cw) / 2 + p.x
        val oy = (h - ch) / 2 + p.y
        val sw = cw * p.scale
        val sh = ch * p.scale
        fun share(v: Float, size: Float) = if (size <= 0f) 0f else (v / size).coerceIn(0f, 1f)
        return RoomView.Seen(share(-ox, sw), share(-oy, sh), share(w - ox, sw), share(h - oy, sh), aspect)
    }

    /** What everybody of [all] sees of my picture: the part they all show; null when nobody shows a part or they share none. */
    fun common(all: List<RoomView.Seen>): RoomView.Seen? {
        if (all.isEmpty()) return null
        val l = all.maxOf { it.left }
        val t = all.maxOf { it.top }
        val r = all.minOf { it.right }
        val b = all.minOf { it.bottom }
        if (l >= r || t >= b) return null
        return RoomView.Seen(l, t, r, b, all.first().aspect)
    }

    /** [seen] as my own preview draws it: mirrored like a mirror (left and right swapped). */
    fun mirrored(seen: RoomView.Seen): RoomView.Seen = seen.copy(left = 1f - seen.right, right = 1f - seen.left)

    /** A share eased from [from] toward [to] by [k] (0..1), for the tile's glide between placements. */
    fun ease(from: CallGrid.Placement, to: CallGrid.Placement, k: Float): CallGrid.Placement =
        CallGrid.Placement(from.scale + (to.scale - from.scale) * k, from.x + (to.x - from.x) * k, from.y + (to.y - from.y) * k)

}
