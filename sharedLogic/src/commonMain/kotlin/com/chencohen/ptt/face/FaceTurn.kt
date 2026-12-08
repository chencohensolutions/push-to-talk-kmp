package com.chencohen.ptt.face

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A face turned to look at the camera (2026-12-07, hen: "can i use images with not direct faces and the algorithm will
 * make the face look straight?", "use 3ddfa_v2"). 3DDFA_V2 (cleardusk, MIT; its LiteRT port litert-community/
 * 3DDFA-V2-LiteRT, release face-models-2) reads a 120 px crop into 62 numbers: the head's pose (a 3×4 matrix), 40
 * shape and 10 expression weights over the Basel Face Model's bases (non-commercial), which give 68 points in 3D. The
 * same points with the pose taken out are where the face would be looking straight; the photo is warped from the one
 * to the other (FaceMotion's thin-plate spline), the hair and the background moving with the head.
 */
object FaceTurn {
    /** The model's input: a [INPUT] px square, BGR, channels first, (x − 127.5) / 128. */
    const val INPUT = 120
    const val POINTS = 68
    /** More than this (degrees, either way) and the hidden side is too much to make up: the screen asks for another. */
    const val MOST_YAW = 40f
    /** Less than this and the face is left as it is (a warp for nothing). */
    const val LEAST_TURN = 4f
    /** The most turn (degrees) made up; a head turned more is turned this much toward the camera. */
    const val MOST_TURNED = 25f

    /** The model's numbers: the 62 outputs' mean and spread, the mean face, the shape and expression bases. */
    class Bases(val mean: FloatArray, val std: FloatArray, val u: FloatArray, val shape: FloatArray, val expression: FloatArray) {
        init {
            require(mean.size == 62 && std.size == 62 && u.size == POINTS * 3 && shape.size == POINTS * 3 * 40 && expression.size == POINTS * 3 * 10)
        }
    }

    /**
     * Where the face is: [posed], its 68 points in the picture; [front], where they would be looking straight (the same
     * size, centred on the same place); the head's turn in degrees ([yaw] left and right, [pitch] up and down, [roll]).
     */
    data class Pose(val posed: List<Pt>, val front: List<Pt>, val yaw: Float, val pitch: Float, val roll: Float) {
        val tooTurned: Boolean get() = abs(yaw) > MOST_YAW
    }

    /** The square the model reads around a face's box (3DDFA_V2's parse_roi_box_from_bbox): left, top, right, bottom. */
    fun roi(left: Float, top: Float, right: Float, bottom: Float): FloatArray {
        val old = (right - left + bottom - top) / 2
        val cx = (left + right) / 2
        val cy = (top + bottom) / 2 + old * 0.14f
        val size = old * 1.58f
        return floatArrayOf(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2)
    }

    /** The model's [out] (62 numbers, as it gives them) for a crop of [roi] (the picture's pixels), as a [Pose]. */
    fun pose(out: FloatArray, b: Bases, roi: FloatArray): Pose {
        val p = FloatArray(62) { out[it] * b.std[it] + b.mean[it] }
        // The face in the model's space: the mean face plus the shape and expression it has.
        val verts = Array(POINTS) { k ->
            FloatArray(3) { c ->
                val row = k * 3 + c
                var v = b.u[row]
                for (j in 0 until 40) v += b.shape[row * 40 + j] * p[12 + j]
                for (j in 0 until 10) v += b.expression[row * 10 + j] * p[52 + j]
                v
            }
        }
        val r = Array(3) { i -> floatArrayOf(p[i * 4], p[i * 4 + 1], p[i * 4 + 2]) }
        val offset = floatArrayOf(p[3], p[7], p[11])
        // The matrix is a scale times a turn: the scale from its first two rows, the turn from them made unit length.
        val n0 = norm(r[0])
        val n1 = norm(r[1])
        val r1 = r[0].map { it / n0 }
        val r2 = r[1].map { it / n1 }
        val r3 = listOf(r1[1] * r2[2] - r1[2] * r2[1], r1[2] * r2[0] - r1[0] * r2[2], r1[0] * r2[1] - r1[1] * r2[0])
        // 3DDFA_V2's matrix2angle.
        val yaw: Double
        val pitch: Double
        val roll: Double
        if (abs(r3[0]) < 0.9999f) {
            yaw = asin(r3[0].toDouble())
            pitch = atan2(r3[1].toDouble() / cos(yaw), r3[2].toDouble() / cos(yaw))
            roll = atan2(r2[0].toDouble() / cos(yaw), r1[0].toDouble() / cos(yaw))
        } else {
            yaw = if (r3[0] > 0) PI / 2 else -PI / 2
            pitch = atan2(r1[1].toDouble(), r1[2].toDouble())
            roll = 0.0
        }
        // Into the picture (similar_transform): the model's y points up, its crop is [INPUT] px over [roi].
        val sx = (roi[2] - roi[0]) / INPUT
        val sy = (roi[3] - roi[1]) / INPUT
        fun picture(x: Float, y: Float) = Pt((x - 1) * sx + roi[0], (INPUT - y) * sy + roi[1])
        val posed = verts.map { v ->
            picture(
                r[0][0] * v[0] + r[0][1] * v[1] + r[0][2] * v[2] + offset[0],
                r[1][0] * v[0] + r[1][1] * v[1] + r[1][2] * v[2] + offset[1],
            )
        }
        // Looking straight: the same face turned only up or down as it was (2026-12-08, hen: "the face turns algorithm is
        // making the face very distorted": taking the nod out too squashed faces, the model's guess of it being
        // rough), with no turn to the side and no tilt (FaceFrame levels the eyes anyway). Each axis keeps the matrix's
        // own scale: its rows' lengths differ (the model's camera isn't square), and one scale for both stretched
        // every face one way. Its middle stays where the posed face's middle is.
        val c = cos(pitch).toFloat()
        val sn = sin(pitch).toFloat()
        val straight = verts.map { v -> picture(n0 * v[0], n1 * (c * v[1] - sn * v[2])) }
        val pc = centre(posed)
        val fc = centre(straight)
        val front = straight.map { Pt(it.x - fc.x + pc.x, it.y - fc.y + pc.y) }
        fun deg(a: Double) = (a * 180 / PI).toFloat()
        return Pose(posed, front, deg(yaw), deg(pitch), deg(roll))
    }

    /**
     * The moves that turn [pose]'s face to look straight in a [size] px picture whose eyes are already where FaceFrame
     * puts them: the face's points to where they'd be, aligned so the straight face's eyes land at FaceFrame's place;
     * a ring around the head moves only as the eyes do, so the hair and the background go with the head and nothing
     * far from it bends. Empty when the face looks straight already.
     */
    fun moves(pose: Pose, size: Int): List<FaceMotion.Move> {
        if (abs(pose.yaw) < LEAST_TURN) return emptyList()
        val ideal = listOf(
            Pt(size / 2f - FaceFrame.EYE_DIST * size / 2, FaceFrame.EYE_Y * size),
            Pt(size / 2f + FaceFrame.EYE_DIST * size / 2, FaceFrame.EYE_Y * size),
        )
        // The straight face, eyes to FaceFrame's place.
        val front = similar(eyes(pose.front), ideal).let { t -> pose.front.map { t(it) } }
        // The ring: as the posed eyes go to FaceFrame's place (a turn, a scale, a shift; nearly nothing after FaceFrame).
        val rigid = similar(eyes(pose.posed), ideal)
        val c = centre(pose.posed)
        val radius = pose.posed.maxOf { hypot(it.x - c.x, it.y - c.y) } * 1.9f
        val out = ArrayList<FaceMotion.Move>()
        // The far side's jaw points are hidden behind the cheek when the head is well turned: left out, so the warp
        // doesn't fold over the nose to reach them.
        val hidden = farJaw(pose)
        // The inner lips (60–67) lie a pixel or two from the outer ones: a spline through both bends sharply between.
        // At most [MOST_TURNED] degrees made up: past it the hidden side would be stretched out of too little.
        val k = min(1f, MOST_TURNED / abs(pose.yaw))
        val at = rigid
        for (i in 0 until 60) if (i !in hidden) {
            val from = pose.posed[i]
            val still = at(from)
            out += FaceMotion.Move(from, Pt(still.x + k * (front[i].x - still.x), still.y + k * (front[i].y - still.y)))
        }
        for (k in 0 until 16) {
            val a = 2 * PI * k / 16
            val p = Pt(c.x + radius * cos(a).toFloat(), c.y + radius * sin(a).toFloat())
            out += FaceMotion.Move(p, rigid(p))
        }
        return out.distinctBy { (kotlin.math.round(it.from.x).toInt() shl 16) + kotlin.math.round(it.from.y).toInt() }
    }

    /** The jaw points (0–16) on the side the face is turned away from, when it is turned enough to hide them. */
    private fun farJaw(pose: Pose): Set<Int> {
        if (abs(pose.yaw) < 20f) return emptySet()
        val nose = pose.posed[30]
        val left = abs(nose.x - pose.posed[0].x)
        val right = abs(pose.posed[16].x - nose.x)
        return if (left < right) (0..4).toSet() else (12..16).toSet()
    }

    /** The middles of the two eyes (points 36–41 and 42–47), left first. */
    private fun eyes(p: List<Pt>): List<Pt> = listOf(centre(p.subList(36, 42)), centre(p.subList(42, 48))).sortedBy { it.x }

    /** The turn, scale and shift taking [a]'s two points to [b]'s. */
    private fun similar(a: List<Pt>, b: List<Pt>): (Pt) -> Pt {
        val ax = a[1].x - a[0].x
        val ay = a[1].y - a[0].y
        val bx = b[1].x - b[0].x
        val by = b[1].y - b[0].y
        val d = max(ax * ax + ay * ay, 1e-6f)
        // b = z a as complex numbers: z = (b · conj a) / |a|².
        val zr = (bx * ax + by * ay) / d
        val zi = (by * ax - bx * ay) / d
        return { p ->
            val x = p.x - a[0].x
            val y = p.y - a[0].y
            Pt(zr * x - zi * y + b[0].x, zi * x + zr * y + b[0].y)
        }
    }

    private fun centre(p: List<Pt>) = Pt(p.sumOf { it.x.toDouble() }.toFloat() / p.size, p.sumOf { it.y.toDouble() }.toFloat() / p.size)

    private fun norm(v: FloatArray) = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
}
