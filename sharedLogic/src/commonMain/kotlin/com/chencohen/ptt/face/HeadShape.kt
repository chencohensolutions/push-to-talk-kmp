package com.chencohen.ptt.face

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Where the chosen person's head can be in its picture (2026-12-13, hen: "the avatar not working good"). The person
 * segmenter marks every person, so in a crowded photo (a selfie at a show, people right behind) it marks the whole
 * picture, and the people behind came out cut by straight lines with the face. The head is an egg around the face
 * FaceFrame has already put in place: as wide as the jaw and a little more for the hair and the ears, narrowing to
 * the jaw below the ears, from well above the brows (the hair) to just under the chin; its edge soft. The cut-out is the
 * segmenter's outline inside it, so nobody beside or behind the head is kept, and a plain photo keeps its head whole.
 */
object HeadShape {
    /** The hair's room beside the face above the eyes, as a part of the jaw's half width. */
    const val HAIR_SIDE = 1.25f
    /** Below the ears the head narrows to the jaw's half width times this: the cheeks and a little hair. */
    const val CHEEKS = 1.12f
    /** The ears (2026-12-13, hen: "also include the ears"): beside the eyes down to under the nose, this far out. */
    const val EARS = 1.32f
    /** How far below the eyes the ears reach, in eye distances, before the head narrows to the cheeks. */
    const val EAR_BOTTOM = 0.85f
    /** The head's top above the eyes, in eye distances (FaceFrame.EYE_DIST of the picture). */
    const val HAIR_TOP = 1.7f

    /**
     * The head's room in a [size] px picture whose eyes are where FaceFrame puts them, from the face's [jaw] (its
     * points from ear to ear, in the picture's pixels): 1 inside, 0 outside, each pixel, row by row.
     */
    fun mask(jaw: List<Pt>, size: Int): FloatArray {
        val eyeDist = FaceFrame.EYE_DIST * size
        val eyeY = FaceFrame.EYE_Y * size
        val left = jaw.minOf { it.x }
        val right = jaw.maxOf { it.x }
        val chin = max(jaw.maxOf { it.y }, eyeY + eyeDist)
        val jawHalf = max((right - left) / 2, eyeDist * 0.8f)
        val cx = (left + right) / 2
        val above = max(jawHalf * max(HAIR_SIDE, EARS), eyeDist * 1.2f)
        val earBottom = min(eyeY + EAR_BOTTOM * eyeDist, chin)
        val below = jawHalf * CHEEKS
        val top = eyeY - HAIR_TOP * eyeDist
        val bottom = chin + 0.2f * eyeDist
        val soft = 0.1f * eyeDist
        val out = FloatArray(size * size)
        for (y in 0 until size) {
            // As wide as the ears down to their lobes, then in to the cheeks by the chin.
            val t = ((y - earBottom) / max(chin - earBottom, 1f)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
            val rx = above + (below - above) * t
            val ry = if (y < eyeY) eyeY - top else bottom - eyeY
            val dy = (y - eyeY) / ry
            for (x in 0 until size) {
                val dx = (x - cx) / rx
                // How far inside the edge, in pixels, about: the egg's own size times how far in from 1 the point is.
                val d = sqrt(dx * dx + dy * dy)
                val inPx = (1 - d) * min(rx, ry)
                out[y * size + x] = (inPx / soft + 0.5f).coerceIn(0f, 1f)
            }
        }
        return out
    }

    /**
     * The face's parts from 3DDFA_V2's 68 points (FaceTurn.Pose.posed; the iBUG order: the jaw 0–16, the brows 17–26,
     * the nose 27–35, the eyes 36–47, the lips' outer edge 48–59 and inner edge 60–67), for a face ML Kit gave no
     * outlines for: it draws them for the most prominent face only, and without them every expression came out as the
     * same face.
     */
    fun partsOf(points: List<Pt>): FaceParts {
        require(points.size == FaceTurn.POINTS)
        fun r(range: IntRange) = range.map { points[it] }
        return FaceParts(
            upperLip = r(48..54),
            lowerLip = r(54..59) + points[48],
            // The inner corners (60, 64) lie a pixel from the outer ones: a spline through both bends sharply between.
            upperInner = r(61..63),
            lowerInner = r(65..67),
            leftEye = r(36..41),
            rightEye = r(42..47),
            leftBrow = r(17..21),
            rightBrow = r(22..26),
            nose = r(27..35),
            outline = r(0..16),
        )
    }

    /** The jaw from ear to ear from the 68 points: the outline's lower part, left to right. */
    fun jawOf(points: List<Pt>): List<Pt> = (1..15).map { points[it] }.sortedBy { it.x }
}
