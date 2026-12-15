package com.chencohen.ptt.face

import kotlin.math.min
import kotlin.math.sqrt

/**
 * The portrait's head cut out of the photo (2026-12-14, hen: "i think we can do better"; a concert selfie's cut-out
 * kept the crowd, the gallery's zoom thumbnail and the face of the person beside him, and the drawing copied them).
 * MediaPipe's multiclass selfie segmenter tells hair, face skin and accessories (glasses) apart from the body, clothes
 * and background, so the head is those classes only; then only this face's: each pixel goes to the nearest face, other
 * people's face skin counted as theirs, within [ROOM] face heights of this face and no lower than its chin, and only what
 * joins this face. MODNet was tried on the photo first: in a dark, busy picture it marks almost everything.
 */
object PortraitHead {
    /** How far from the face hair may go, in face heights. */
    const val ROOM = 0.75f
    /** A pixel is this face's only when it is nearer to it than [NEARER] times its distance to another face. */
    const val NEARER = 0.8f
    /** Accessories (glasses, earrings) count only this close to the face, in face heights: elsewhere they are signs. */
    const val GLASSES = 0.12f
    /** Another face is a piece of face skin at least this part of this face's size. */
    private const val OTHER_FACE = 0.02f

    /**
     * The head's mask (0..1, [side]²). [hair], [faceSkin], [accessories]: the segmenter's chances of each class, at
     * [side]². [ours]: the pixels inside this face's outline. Null when the outline is empty.
     */
    fun mask(hair: FloatArray, faceSkin: FloatArray, accessories: FloatArray, ours: BooleanArray, side: Int): FloatArray? {
        val n = side * side
        val inFace = (0 until n).filter { ours[it] }
        if (inFace.isEmpty()) return null
        val faceTop = inFace.minOf { it / side }
        val chin = inFace.maxOf { it / side }
        val faceHeight = (chin - faceTop + 1).toFloat()
        val toOurs = distance(ours, side)
        // Other faces: pieces of face skin that don't touch this face's outline.
        val (labels, sizes) = PortraitMatte.pieces(BooleanArray(n) { faceSkin[it] > 0.5f }, side)
        val touching = HashSet<Int>()
        for (i in inFace) if (labels[i] != 0) touching += labels[i]
        val others = BooleanArray(n) { i ->
            val l = labels[i]
            l != 0 && l !in touching && sizes[l - 1] > OTHER_FACE * inFace.size
        }
        val toOthers = if (others.any { it }) distance(others, side) else null
        val head = FloatArray(n) { i ->
            val glasses = if (toOurs[i] < GLASSES * faceHeight) accessories[i] else 0f
            val skin = if (others[i]) 0f else faceSkin[i]
            (hair[i] + skin + glasses).coerceIn(0f, 1f)
        }
        val chinLine = chin + 0.02f * faceHeight
        val keep = BooleanArray(n) { i ->
            if (ours[i]) return@BooleanArray true
            val room = toOurs[i] < ROOM * faceHeight && (toOthers == null || toOurs[i] < NEARER * toOthers[i]) && i / side < chinLine
            room && head[i] > 0.5f
        }
        // Only what joins this face.
        val (pieces, _) = PortraitMatte.pieces(keep, side)
        val mine = pieces[inFace[inFace.size / 2]]
        val joined = BooleanArray(n) { pieces[it] == mine }
        val edge = PortraitMatte.gaussian(PortraitMatte.dilate(joined, side, 2).let { m -> FloatArray(n) { if (m[it]) 1f else 0f } }, side, 1.5f)
        val face = PortraitMatte.gaussian(FloatArray(n) { if (ours[it]) 1f else 0f }, side, 2f)
        return FloatArray(n) { maxOf(head[it] * edge[it], face[it]) }
    }

    /** Each pixel's distance to the nearest pixel of [to] (a two-pass chamfer, 1 and √2). */
    internal fun distance(to: BooleanArray, side: Int): FloatArray {
        val far = 1e9f
        val d = FloatArray(side * side) { if (to[it]) 0f else far }
        val diag = sqrt(2f)
        for (y in 0 until side) for (x in 0 until side) {
            val i = y * side + x
            var v = d[i]
            if (x > 0) v = min(v, d[i - 1] + 1)
            if (y > 0) {
                v = min(v, d[i - side] + 1)
                if (x > 0) v = min(v, d[i - side - 1] + diag)
                if (x < side - 1) v = min(v, d[i - side + 1] + diag)
            }
            d[i] = v
        }
        for (y in side - 1 downTo 0) for (x in side - 1 downTo 0) {
            val i = y * side + x
            var v = d[i]
            if (x < side - 1) v = min(v, d[i + 1] + 1)
            if (y < side - 1) {
                v = min(v, d[i + side] + 1)
                if (x < side - 1) v = min(v, d[i + side + 1] + diag)
                if (x > 0) v = min(v, d[i + side - 1] + diag)
            }
            d[i] = v
        }
        return d
    }
}
