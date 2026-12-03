package com.chencohen.ptt

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.asAndroidBitmap
import com.chencohen.ptt.FloatingBar.app
import com.chencohen.ptt.FloatingBar.pill
import com.chencohen.ptt.FloatingBar.title
import com.chencohen.ptt.FloatingBar.urgent
import com.chencohen.ptt.FloatingLook.DASH_INK
import com.chencohen.ptt.FloatingLook.FACE_BOX_DP
import com.chencohen.ptt.FloatingLook.FACE_LETTER_DP
import com.chencohen.ptt.FloatingLook.FACE_PHOTO_DP
import com.chencohen.ptt.FloatingLook.HANDS_FREE_FILL
import com.chencohen.ptt.FloatingLook.HANDS_FREE_MARK
import com.chencohen.ptt.FloatingLook.HANDS_FREE_TIMER
import com.chencohen.ptt.FloatingLook.JOINED_CLOCK_BOTTOM_DP
import com.chencohen.ptt.FloatingLook.JOINED_OVERLAP_DP
import com.chencohen.ptt.FloatingLook.LETTER_INK
import com.chencohen.ptt.FloatingLook.MARK_DP
import com.chencohen.ptt.FloatingLook.MARK_END_DP
import com.chencohen.ptt.FloatingLook.PILL_CORNER_DP
import com.chencohen.ptt.FloatingLook.VIDEO_CLOCK_ROW_DP
import com.chencohen.ptt.FloatingLook.VIDEO_PICTURE_CORNER_DP
import com.chencohen.ptt.FloatingLook.VIDEO_PILL_PAD_DP
import com.chencohen.ptt.FloatingLook.VIDEO_PILL_CORNER_DP
import com.chencohen.ptt.FloatingLook.PILL_OUTLINE
import com.chencohen.ptt.FloatingLook.PILL_PAD_DP
import com.chencohen.ptt.FloatingLook.PILL_TIMER_UP_DP
import com.chencohen.ptt.FloatingLook.RAISED_DARK
import com.chencohen.ptt.FloatingLook.RING_RADIUS_DP
import com.chencohen.ptt.FloatingLook.RING_THICK_DP
import com.chencohen.ptt.FloatingLook.UNHEARD_FACES
import com.chencohen.ptt.FloatingLook.URGENT
import com.chencohen.ptt.FloatingLook.dp
import com.chencohen.ptt.FloatingLook.handsFreeMark
import com.chencohen.ptt.FloatingLook.main
import com.chencohen.ptt.FloatingLook.view
import com.chencohen.ptt.FloatingRow.size
import com.chencohen.ptt.talk.live.LiveRect
import com.chencohen.ptt.ui.live.PillRings
import com.chencohen.ptt.ui.contacts.ENDED_BADGE_DP
import com.chencohen.ptt.ui.contacts.ENDED_MIC_DP
import com.chencohen.ptt.ui.contacts.ENDED_RING
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The live row's drawing pieces (refactor step 5): a cell that grows from pill to box, the voice pill, its face ring. */
internal object FloatingPills {
    /**
     * One side's item in the row (2026-11-25, hen: "the voice pill should transform to a video box"): ONE view whose
     * frame is the voice pill or the video box and grows from one into the other about its centre, its corners, colour
     * and inside changing with it: the pill's face and words fade as the box's picture and tag show. It never leaves
     * and comes back for that. Put by its left edge and top (LiveMotion's frame), never by start or end.
     */
    internal class LiveCell(context: Context, val key: String, color: Int, val pill: VoicePill, val box: FrameLayout, val both: JoinedPill? = null) {
        val view = FrameLayout(context)
        /** How far this cell shows the joined pill instead of its own (theirs, both hands-free; 2026-11-29, hen). */
        var merge = 0f
        /** How far this cell shows at all: mine fades as it glides into theirs, the joined pill. */
        var fade = 1f
        /** In the row now; as a video box (else a voice pill). */
        var on = false
        var video = false
        /**
         * In a group's row: a frame narrower than its pill (face only: the names don't fit) keeps the face, at the
         * language's start side, in view, the pill sliding to that edge and the frame covering the words.
         */
        var slides = false
        /** The box's tag (who): it keeps under the frame's top edge while the frame is smaller than the box. */
        var tag: View? = null

        /**
         * One to one, a video is a pill round its picture (2026-12-01, hen: "the timer and the video inside a pill"): the
         * picture inset [VIDEO_PILL_PAD_DP] with rounded corners, the call time under it. Not on the bar's card or in a group.
         */
        var videoPill = false
        /** Hands-free (a video pill joins another hands-free side). */
        var free = false
        /** How far this cell is in a video join, 0 to 1: its own shell and timer give way to the union's. */
        var vJoin = 0f
        /** Of a joined video the call-ended pill took over (EndedVideo): only the one narrowing grey shows. */
        var shellGone = false
        /** Once joined: the picture's slot's left edge in this cell, and the voice's face centre in it, in px (-1: not known). */
        var slotX = -1f
        /** Once joined: the room right of the picture's slot in this cell (-1: not known). */
        var slotEnd = -1f
        /** The picture's opening in the frame as it is now ([VideoPill.opening]), in the box's own unscaled place. */
        private val opening = android.graphics.RectF()
        private var openingRadius = 0f
        var faceX = -1f
        var faceY = -1f
        private var shellAlpha = 1f

        /**
         * On the top-docked card's video (option A): the talker's face pill on the video's bottom corner at the start
         * side, left whatever the language (the row is laid out left to right). It shows as far as the frame is a box.
         */
        val corner = FaceRing(context)

        /** A video pill's call time under its picture. */
        val videoTimer = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 11.5f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            maxLines = 1
            roomForClock()
            visibility = View.GONE
        }

        fun timerInk(color: Int) = videoTimer.setTextColor(color)

        /** The video timer's time, from [since] (0: now). */
        fun tickVideoTimer(since: Long) {
            if (videoTimer.visibility != View.VISIBLE) return
            val t = com.chencohen.ptt.util.Elapsed.since(since.takeIf { it > 0 } ?: System.currentTimeMillis(), System.currentTimeMillis())
            if (videoTimer.text.toString() != t) videoTimer.text = t
        }
        private val cornerPill = FrameLayout(context).apply {
            visibility = View.GONE
            alpha = 0f
            elevation = 4 * context.resources.displayMetrics.density
            background = GradientDrawable().apply { cornerRadius = PILL_CORNER_DP * context.resources.displayMetrics.density; setColor(RAISED_DARK) }
        }

        /** The card's face pill is on (and its pill's grey, the theme's raised colour). */
        var cornerOn = false
        fun cornerRaised(color: Int) = (cornerPill.background as? GradientDrawable)?.setColor(color)
        /** The pill's own width now (with its handset only when it has one), and with the handset's room, last measured. */
        private var pillW = 0
        private var pillFull = 0
        private val density = context.resources.displayMetrics.density
        private val fill = GradientDrawable()
        private val edge = GradientDrawable()
        private var radius = -1f
        /** Where the frame's middle was while it was a pill: the face stays there as the frame grows (hen, 2026-12-01). */
        private var restCentre = Float.NaN

        /** Its outline's colour: the person's bubble colour (PillRings), mine red while my push is urgent (2026-11-25, hen). */
        fun edgeColor(color: Int) {
            if (edgeInk == color) return
            edgeInk = color
            drawEdge()
        }

        private var edgeInk = color

        /** The outline's strength: whole on a pill, fainter as it grows into a box (the chat's, 1 - 0.6 of the way). */
        private var edgeAlpha = 1f

        /**
         * The pill's own fill, the chat's (the page's raised colour in the theme: 2026-11-29, hen: "the pills on
         * floating and in chat should look the same"), and the outline's dashes' grey (the page's Muted).
         */
        var raised = RAISED_DARK
        var dashInk = DASH_INK
            set(value) {
                if (field == value) return
                field = value
                drawEdge()
            }

        /** How far the outline's dashes have joined into its line: 0 while my push connects, 1 otherwise. */
        private var joined = 1f
        private var connectingNow = false
        private var joining: android.animation.ValueAnimator? = null

        /**
         * My push still connects ([on]): the outline in still grey dashes (6 dp of every 11), which lengthen until they
         * meet and take its colour when the push is live, in one 300 ms move. Nothing turns.
         */
        fun connecting(on: Boolean) {
            if (connectingNow == on) return
            connectingNow = on
            joining?.cancel()
            joining = android.animation.ValueAnimator.ofFloat(joined, if (on) 0f else 1f).apply {
                duration = 300
                addUpdateListener {
                    joined = it.animatedValue as Float
                    drawEdge()
                }
                start()
            }
        }

        private fun drawEdge() {
            // 1 dp, as the chat's.
            val w = kotlin.math.round(density).toInt().coerceAtLeast(1)
            val a = (255 * edgeAlpha).toInt().coerceIn(0, 255)
            // No coloured outline (2026-11-29, hen picked "A"); only my push still connecting shows its grey dashes.
            if (joined >= 1f && !PILL_OUTLINE) edge.setStroke(0, Color.TRANSPARENT)
            else if (joined >= 1f) edge.setStroke(w, androidx.core.graphics.ColorUtils.setAlphaComponent(edgeInk, a))
            else {
                val on = (6f + 5f * joined) * density
                edge.setStroke(w, androidx.core.graphics.ColorUtils.setAlphaComponent(androidx.core.graphics.ColorUtils.blendARGB(dashInk, edgeInk, joined), a), on, 11f * density - on)
            }
        }

        init {
            view.layoutDirection = View.LAYOUT_DIRECTION_LTR
            view.visibility = View.GONE
            // The chat's shadow (6 dp).
            view.elevation = 6 * density
            view.background = fill
            edge.setColor(Color.TRANSPARENT)
            edge.setStroke(kotlin.math.round(density).toInt().coerceAtLeast(1), color)
            view.foreground = edge
            view.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, v.width, v.height, radius.coerceAtLeast(0f))
                    // The shadow goes with the shell: in a video join the one pill's takes over.
                    outline.alpha = shellAlpha
                }
            }
            view.clipToOutline = true
            // Cut by the frame's own outline only: the call-ended pill's faces draw past their narrow pill while the
            // frame is still the joined pill's width.
            view.clipChildren = false
            // At the frame's top, centred sideways: the picture's place in it is [place]'s translation (inset, or a join's slot).
            view.addView(box, FrameLayout.LayoutParams((120 * density).toInt(), (160 * density).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            box.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, outline: android.graphics.Outline) =
                    outline.setRoundRect(opening.left.toInt(), opening.top.toInt(), kotlin.math.ceil(opening.right).toInt(), kotlin.math.ceil(opening.bottom).toInt(), openingRadius)
            }
            view.addView(videoTimer, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = ((VIDEO_CLOCK_ROW_DP - 14) / 2 * density).toInt()
            })
            // At the frame's top (its top edge stays put in every move): a pill growing down for its timer keeps its face.
            view.addView(pill.view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            both?.let { view.addView(it.view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)) }
            val pad = (PILL_PAD_DP * density).toInt()
            cornerPill.setPadding(pad, pad, pad, pad)
            cornerPill.addView(corner.view, FrameLayout.LayoutParams((FACE_BOX_DP * density).toInt(), (FACE_BOX_DP * density).toInt()))
            view.addView(cornerPill, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.LEFT).apply {
                val m = (6 * density).toInt()
                setMargins(m, m, m, m)
            })
        }

        /** The pill's own size, whatever the cell's is now ([most]: the screen's width). */
        fun pillSize(most: Int): Pair<Int, Int> {
            // Asked afresh, as a window would ask it (a text keeps the width it was last laid out at otherwise).
            pill.forceLayout()
            pill.view.measure(View.MeasureSpec.makeMeasureSpec(most, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            // The handset's room is always in the pill's own layout; the pill counts as wide as what belongs in it now.
            pillFull = pill.view.measuredWidth
            pillW = pillFull - if (pill.marked) 0 else pill.markRoom
            // A timer only fading out doesn't count: the frame shrinks over it as it goes.
            return pillW to pill.view.measuredHeight - pill.timerRoomNotCounted
        }

        /** Placed by the merged card now ([placeInCard]); [place] puts its own look back. */
        private var inCard = false

        /**
         * The cell as the merged card's video (FloatingMerged), its left, top, [w] and [h] in the window: the frame
         * grows from her face's circle to the video's rectangle and back, uncovering the box ([boxW] by [boxH], its
         * own size all the way) from its centre. No pill, no timer, no face on its corner, no shell round it.
         */
        fun placeInCard(left: Float, top: Float, w: Float, h: Float, corner: Float, alpha: Float, boxW: Int, boxH: Int) {
            if (alpha <= 0f || w < 1f) {
                if (view.visibility != View.GONE) view.visibility = View.GONE
                return
            }
            if (!inCard) {
                inCard = true
                view.elevation = 0f
                view.foreground = null
                pill.view.visibility = View.GONE
                both?.view?.visibility = View.GONE
                videoTimer.visibility = View.GONE
                cornerPill.visibility = View.GONE
                tag?.alpha = 0f
                box.clipToOutline = false
                box.scaleX = 1f
                box.scaleY = 1f
                box.translationX = 0f
                fill.setColor(Color.BLACK)
                fill.alpha = 255
                shellAlpha = 1f
            }
            val pw = kotlin.math.round(w).toInt()
            val ph = kotlin.math.round(h).toInt()
            val lp = view.layoutParams
            if (lp.width != pw || lp.height != ph) {
                lp.width = pw
                lp.height = ph
                view.layoutParams = lp
            }
            view.translationX = left
            view.translationY = top
            if (corner != radius) {
                radius = corner
                fill.cornerRadius = corner
                view.invalidateOutline()
            }
            val bl = box.layoutParams
            if (bl.width != boxW || bl.height != boxH) {
                bl.width = boxW
                bl.height = boxH
                box.layoutParams = bl
            }
            box.alpha = 1f
            box.translationY = (h - boxH) / 2f
            if (box.visibility != View.VISIBLE) box.visibility = View.VISIBLE
            view.alpha = alpha
            if (view.visibility != View.VISIBLE) view.visibility = View.VISIBLE
        }

        /** Back to the row's own: what [placeInCard] changed and [place] doesn't set on every call. */
        fun leaveCard() {
            if (!inCard) return
            inCard = false
            view.elevation = 6 * density
            view.foreground = edge
            radius = -1f
            edgeAlpha = -1f
            tag?.alpha = 1f
            view.visibility = View.GONE
        }

        /** The cell at [rect] (null: not in the row), [rest] below the window's top. */
        fun place(rect: LiveRect?, rest: Int) {
            leaveCard()
            if (rect == null) {
                if (view.visibility != View.GONE) view.visibility = View.GONE
                return
            }
            // Both edges from the centre: growing, the frame's centre stays where it is to the pixel.
            val left = kotlin.math.round(rect.centreX - rect.w / 2).toInt()
            val right = kotlin.math.round(rect.centreX + rect.w / 2).toInt()
            val h = kotlin.math.round(rect.h).toInt()
            val lp = view.layoutParams
            if (lp.width != right - left || lp.height != h) {
                lp.width = right - left
                lp.height = h
                view.layoutParams = lp
            }
            view.translationX = left.toFloat()
            view.translationY = rest + rect.y
            val p = rect.video.coerceIn(0f, 1f)
            if (p <= 0f) restCentre = rect.centreX
            val pillVideo = videoPill && (video || p > 0f)
            val r = (PILL_CORNER_DP - (if (pillVideo) PILL_CORNER_DP - VIDEO_PILL_CORNER_DP else 14f) * p) * density
            if (r != radius) {
                radius = r
                fill.cornerRadius = r
                edge.cornerRadius = r
                view.invalidateOutline()
            }
            // The hands-free handset as far as the frame has it by now (2026-11-29, hen: "fix animations"; it had
            // switched on and off at once, uncovered or left behind by the frame): it fades and grows in beside the
            // face as the frame widens for it, and out as the frame narrows, in the frame's own move.
            val mark = rect.mark.coerceIn(0f, 1f)
            pill.showMark(mark, if (p > 0f) 0f else vJoin)
            val a = 1f - (if (pillVideo) 0f else 0.6f) * p
            if (a != edgeAlpha) {
                edgeAlpha = a
                drawEdge()
            }
            // The pill always at its own full width, the handset's room in it (never squeezed into the frame), slid
            // so that what shows of it, the face and as much of the handset as is there, sits in the frame's middle:
            // the face keeps its place in the frame while the handset comes in beside it. Face only (a group's frame
            // narrower than its pill): slid so its face shows; less so as it grows into a box.
            val pillLp = pill.view.layoutParams
            val wantW = if (pillFull > 0) pillFull else FrameLayout.LayoutParams.WRAP_CONTENT
            if (pillLp.width != wantW) {
                pillLp.width = wantW
                pill.view.layoutParams = pillLp
            }
            val own = pillFull - pill.markRoom * (1f - mark)
            val fit = if (slides && rect.w < own - 0.5f) rect.w + (own - rect.w) * p else own
            val dir = if (pill.view.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1
            pill.view.translationX = if (pillFull > 0) (pillFull - fit) / 2 * dir else 0f
            // A voice beside a video in one pill: its face glides to the picture's height and the slot's middle (the face
            // is at the pill view's top centre; the pill is centred in its frame).
            if (!video && vJoin > 0f && faceX >= 0f && faceY >= 0f) {
                pill.view.translationX += vJoin * (faceX - rect.w / 2f)
                pill.view.translationY = vJoin * (faceY - (PILL_PAD_DP + FACE_BOX_DP / 2f) * density)
            } else pill.view.translationY = 0f
            // Growing into a video, the face fades where it was, whatever the frame's centre does beside another item.
            if (p > 0f && vJoin <= 0f && merge <= 0f && !restCentre.isNaN()) pill.view.translationX += restCentre - rect.centreX
            // A video pill stays the pill's grey (no black); its shell and shadow fade as a join's one pill comes (vJoin).
            val shell = if (shellGone) 0f else if (videoPill) 1f - vJoin else 1f
            fill.setColor(if (pillVideo) raised else androidx.core.graphics.ColorUtils.blendARGB(raised, Color.BLACK, p))
            fill.alpha = (255 * shell).toInt().coerceIn(0, 255)
            if (shell != shellAlpha) {
                shellAlpha = shell
                view.invalidateOutline()
            }
            box.alpha = p
            // The picture: inset evenly as the frame grows, filling what the rim leaves (VideoPill.opening, the chat's:
            // one move, the same on both sides); in a join, toward its slot's own insets. Else (the card, a group) at
            // its own size, uncovered from the frame's centre.
            val pad = VIDEO_PILL_PAD_DP * density
            val bh = box.layoutParams.height.toFloat()
            val bw = box.layoutParams.width.toFloat()
            val centreY = (rect.h - bh) / 2f
            if (pillVideo && bw > 0f && bh > 0f) {
                val lead = if (slotX >= 0f) pad + (slotX - pad) * vJoin else pad
                val trail = if (slotEnd >= 0f) pad + (slotEnd - pad) * vJoin else pad
                val o = com.chencohen.ptt.talk.live.VideoPill.opening(rect.w, rect.h, p, lead, trail, pad, VIDEO_CLOCK_ROW_DP * density)
                val s = com.chencohen.ptt.talk.live.VideoPill.cover(o, bw, bh).coerceAtLeast(0.01f)
                box.scaleX = s
                box.scaleY = s
                // The box is laid out at the frame's top, centred: its middle goes to the opening's.
                box.translationX = o.centreX - rect.w / 2f
                box.translationY = o.y + o.h / 2f - bh / 2f
                opening.set(bw / 2f - o.w / 2f / s, bh / 2f - o.h / 2f / s, bw / 2f + o.w / 2f / s, bh / 2f + o.h / 2f / s)
                openingRadius = (PILL_CORNER_DP + (VIDEO_PILL_CORNER_DP - PILL_CORNER_DP) * p) * density - o.y
                openingRadius = openingRadius.coerceAtLeast(0f) / s
                box.invalidateOutline()
            } else {
                box.scaleX = 1f
                box.scaleY = 1f
                box.translationX = 0f
                box.translationY = centreY
            }
            box.clipToOutline = pillVideo
            val timerShows = if (pillVideo && p > 0f && vJoin < 1f && !shellGone) View.VISIBLE else View.GONE
            if (videoTimer.visibility != timerShows) videoTimer.visibility = timerShows
            videoTimer.alpha = p * (1f - vJoin)
            // The box's inside is at its full size, centred, so its top is above the frame's while the frame is still
            // (or again) smaller: the tag keeps its place under the frame's top edge and fades with the box, where the
            // frame's edge used to cut it off before the rest (2026-11-29, hen: "fix animations").
            tag?.translationY = (-centreY).coerceAtLeast(0f)
            val boxShows = if (p > 0f) View.VISIBLE else View.GONE
            if (box.visibility != boxShows) box.visibility = boxShows
            // The face pill on the card's video: as far as the frame is a box (the video grows out of the face and back).
            val c = if (cornerOn) p else 0f
            cornerPill.alpha = c
            val cornerShows = if (c > 0f) View.VISIBLE else View.GONE
            if (cornerPill.visibility != cornerShows) cornerPill.visibility = cornerShows
            tag?.alpha = if (cornerOn) 0f else 1f
            pill.view.alpha = (1f - p) * (1f - merge)
            val pillShows = if (p < 1f) View.VISIBLE else View.GONE
            if (pill.view.visibility != pillShows) pill.view.visibility = pillShows
            both?.let { pair ->
                val j = pair.view
                // At its own width, not squeezed into a frame still growing to it: the frame uncovers it.
                val at = j.layoutParams
                val w = if (pair.natural > 0) pair.natural else FrameLayout.LayoutParams.WRAP_CONTENT
                if (at.width != w) {
                    at.width = w
                    j.layoutParams = at
                }
                j.alpha = merge * (1f - p)
                val shows = if (merge > 0f && p < 1f) View.VISIBLE else View.GONE
                if (j.visibility != shows) j.visibility = shows
            }
            view.alpha = fade
            if (view.visibility != View.VISIBLE) view.visibility = View.VISIBLE
        }
    }

    /**
     * One pill round a joined video (2026-12-01, hen): the grey, the shadow, the one clock centred under all and, between
     * two videos, a name under each picture. Drawn under the cells, whose own shells give way to it as the frames glide
     * together (LiveCell.vJoin): the same move. Placed at the bounding frame of the joined cells ([show]).
     */
    internal class UnionShell(context: Context) {
        private val density = context.resources.displayMetrics.density
        val view = FrameLayout(context)
        private val fill = GradientDrawable()
        private val clock = TextView(context)
        private val names = listOf(TextView(context), TextView(context))
        private var shownKey: List<Any?>? = null

        init {
            view.layoutDirection = View.LAYOUT_DIRECTION_LTR
            view.visibility = View.GONE
            view.elevation = 6 * density
            fill.cornerRadius = VIDEO_PILL_CORNER_DP * density
            fill.setColor(RAISED_DARK)
            view.background = fill
            view.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, outline: android.graphics.Outline) = outline.setRoundRect(0, 0, v.width, v.height, VIDEO_PILL_CORNER_DP * density)
            }
            view.clipToOutline = false
            clock.apply {
                textSize = 11.5f
                typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false)
                fontFeatureSettings = "tnum"
                includeFontPadding = false
                maxLines = 1
                roomForClock()
            }
            view.addView(clock, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = ((VIDEO_CLOCK_ROW_DP - 14) / 2 * density).toInt()
            })
            names.forEach { n ->
                n.apply {
                    textSize = 12f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    visibility = View.GONE
                }
                view.addView(n, FrameLayout.LayoutParams(0, (14 * density).toInt(), Gravity.BOTTOM or Gravity.LEFT).apply { bottomMargin = ((VIDEO_CLOCK_ROW_DP - 14) / 2 * density).toInt() })
            }
        }

        fun colors(raised: Int, ink: Int) {
            fill.setColor(raised)
            clock.setTextColor(ink)
            names.forEach { it.setTextColor(ink) }
        }

        /** The clock's time, from [since]. */
        fun tick(since: Long) {
            val t = com.chencohen.ptt.util.Elapsed.since(since.takeIf { it > 0 } ?: System.currentTimeMillis(), System.currentTimeMillis())
            if (clock.text.toString() != t) clock.text = t
        }

        /**
         * The pill at [r] ([rest] below the window's top), as far as it shows ([alpha]); null hides it. [named]: a name
         * under each picture, centred at x with at most that width (two videos), else none.
         */
        fun show(r: LiveRect?, rest: Int, alpha: Float, named: List<Triple<String, Float, Float>>, words: Float = 1f) {
            // [words]: the clock and the names on their own, fading out as the call-ended pill takes the grey over.
            clock.alpha = words
            names.forEach { it.alpha = words }
            if (r == null || alpha <= 0f) {
                if (view.visibility != View.GONE) view.visibility = View.GONE
                return
            }
            val w = kotlin.math.round(r.w).toInt()
            val h = kotlin.math.round(r.h).toInt()
            val lp = view.layoutParams
            if (lp.width != w || lp.height != h) {
                lp.width = w
                lp.height = h
                view.layoutParams = lp
            }
            view.translationX = r.x
            view.translationY = rest + r.y
            view.alpha = alpha
            names.forEachIndexed { i, n ->
                val item = named.getOrNull(i)
                if (item == null) {
                    if (n.visibility != View.GONE) n.visibility = View.GONE
                    return@forEachIndexed
                }
                val (text, centre, width) = item
                if (n.text.toString() != text) n.text = text
                val nl = n.layoutParams as FrameLayout.LayoutParams
                val nw = width.toInt().coerceAtLeast(0)
                val nx = kotlin.math.round(centre - r.x - nw / 2f).toInt()
                if (nl.width != nw || nl.leftMargin != nx) {
                    nl.width = nw
                    nl.leftMargin = nx
                    n.layoutParams = nl
                }
                if (n.visibility != View.VISIBLE) n.visibility = View.VISIBLE
            }
            if (view.visibility != View.VISIBLE) view.visibility = View.VISIBLE
        }
    }

    // ---- The pulse, calls, leaving --------------------------------------------------------------------------------

    /**
     * A voice pill at the top (2026-11-24, hen, "B"): the talker's face in a still ring, the ring in
     * their chat bubble colour (2026-11-29, hen: "the circle around the avatar in the pill should be the same colour
     * as in chat"; [ringColor], red for mine while urgent); no name and no time (hen: "remove the text and time from
     * pills"). Hands-free, the ring fills into a disc of its colour under the face ([showMark]; hen picked "B", no
     * handset: [HANDS_FREE_MARK] off). Only the inside: its frame (shape, colour, outline, shadow) is its LiveCell's, which grows into the
     * video box. Every size is the chat's (LivePanels' VoicePillRow and TalkingFace), in the same dp.
     */
    internal class VoicePill(context: Context, val mine: Boolean, rtl: Boolean) {
        private fun dp(v: Int) = dp(view.context, v)
        val view = LinearLayout(context)
        val face = FaceRing(context)
        /**
         * Hands-free (2026-11-29, hen: "a phone icon"): a small teal handset after the face. Its room is always in the
         * pill's layout; how far it shows is the frame's to say ([showMark], LiveRect.mark), so it comes and goes with
         * the frame's own widening and narrowing, in the same move, and a pill on its way out keeps it.
         */
        private val mark = handsFreeMark(context).apply {
            visibility = if (HANDS_FREE_MARK) View.VISIBLE else View.GONE
            alpha = 0f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        /** Their push (or mine) goes on hands-free: said by the row; its timer shows as far as the frame's move has it. */
        var handsFree = false
            set(value) {
                if (field == value) return
                field = value
                showTimer()
            }

        /** The face in its own frame, so the ended pill's other face can leave from over it. */
        private val faceStack = FrameLayout(context)

        // The call-ended pill's pieces: declared before init, which builds its slot (addEndedSlot).
        /** The clock's slot under the face in the ended pill: the clock fading out, the crossed microphone fading in. */
        private var endedSlot: FrameLayout? = null
        private var endedClock: TextView? = null
        private var endedBadge: ImageView? = null
        private val badgeFill = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        /** The joined pill's other face, on its way out. */
        private var leaver: FaceRing? = null
        private var ending: android.animation.ValueAnimator? = null

        /** The call end this pill shows ([HungUp.at]; 0: none). Kept while it goes up, until a push of mine. */
        var endedAt = 0L
            private set

        /** The timer's start as it last showed: the ended pill's clock fades out from it. */
        var shownSince = 0L
            private set

        /** The face and (off) the handset, side by side; the timer under them. */
        private val faceRow = LinearLayout(context)

        /** In a group, the members who can't hear my push, below the face and its timer (mine only). */
        val unheard = UnheardRow(context)

        /**
         * Hands-free (2026-11-29, hen picked "A"): a timer just below the face, in the pill, from that person's own
         * hands-free start ([timerSince]; HandsFreeClock.single). It is in the pill's layout only while hands-free, so
         * the pill grows down for it; it fades in as far as the frame's move has it ([showMark]). The chat's look.
         */
        private val timer = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 11.5f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            maxLines = 1
            roomForClock()
            visibility = View.GONE
            translationY = -dp(context, PILL_TIMER_UP_DP).toFloat()
        }

        /** When the timer counts from (0: the push's own start, [timerFallback]). */
        var timerSince = 0L
        var timerFallback = 0L

        /** The timer's colour: the page's text on the pill. */
        fun timerInk(color: Int) = timer.setTextColor(color)

        /**
         * The timer is in the pill while hands-free, and while it still fades out after (its alpha going to 0 with the
         * frame's move); then it goes. Its room counts in the pill's size only while hands-free ([timerRoomNotCounted]),
         * so the frame shrinks over it as it fades: one move, never an empty bottom (2026-11-29).
         */
        private fun showTimer() {
            val on = HANDS_FREE_TIMER && endedAt == 0L && (marked || timer.alpha > 0f)
            val shows = if (on) View.VISIBLE else View.GONE
            if (timer.visibility != shows) timer.visibility = shows
        }

        /** The timer's room in the pill's measured height that doesn't count now (it is only fading out). */
        val timerRoomNotCounted: Int get() = if (timer.visibility == View.VISIBLE && !marked) timer.measuredHeight else 0

        /** The handset belongs in the pill now: hands-free, and not while my push still connects. */
        val marked: Boolean get() = handsFree && !connecting

        /** The room the handset takes in the pill's width: itself and the space after it (the chat's 13 + 4 + 10 dp). */
        val markRoom: Int get() = if (HANDS_FREE_MARK) dp(MARK_DP) + dp(MARK_END_DP) else 0
        private var markShown = 0f

        /**
         * The handset [shown] of the way in, 0 to 1: it fades in and grows to its size as it comes out from beside
         * the face to its place (half its room's width), so it is inside the frame all the way while the frame
         * widens for it, never cut by the frame's edge. (With [HANDS_FREE_FILL], the ring fills as far instead.)
         */
        fun showMark(shown: Float, join: Float = 0f) {
            // [join]: in a video join the face's circle fills (2026-12-01, hen) and its timer gives way to the pill's.
            face.fill(maxOf(if (HANDS_FREE_FILL) shown else 0f, join))
            timer.alpha = shown * (1f - join)
            if (shown == 0f && !marked && timer.visibility != View.GONE) timer.visibility = View.GONE
            if (markShown == shown || !HANDS_FREE_MARK) return
            // Said aloud only while it is there.
            if ((shown > 0f) != (markShown > 0f)) mark.importantForAccessibility = if (shown > 0f) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_NO
            markShown = shown
            mark.alpha = shown
            mark.scaleX = 0.6f + 0.4f * shown
            mark.scaleY = 0.6f + 0.4f * shown
            // Toward the face: the pill's start side (the right in Hebrew).
            val toFace = if (faceRow.layoutDirection == View.LAYOUT_DIRECTION_RTL) 1 else -1
            mark.translationX = toFace * (1f - shown) * markRoom / 2f
        }

        /** Whose face shows ("" mine); null: hidden. */
        var shown: String? = null
            private set

        /** Mine, while my push still connects: the ring in still dashes. */
        var connecting = false
            set(value) {
                if (field == value) return
                field = value
                face.ring.connecting = value
                showTimer()
            }

        /** The person's chat bubble colour, for the ring (PillRings). */
        var ringColor: Int = if (mine) PillRings.MINE_DEFAULT else PillRings.THEIRS_DEFAULT
            set(value) {
                field = value
                if (!urgent) face.ring.color = value
            }

        /** Mine, urgent (the red bell; 2026-11-25, hen): the ring red. */
        var urgent = false
            set(value) {
                if (field == value) return
                field = value
                face.ring.color = if (value) URGENT else ringColor
            }

        init {
            face.ring.color = ringColor
            view.orientation = LinearLayout.VERTICAL
            view.gravity = Gravity.CENTER_HORIZONTAL
            view.clipChildren = false
            view.setPaddingRelative(dp(PILL_PAD_DP), dp(PILL_PAD_DP), dp(PILL_PAD_DP), dp(PILL_PAD_DP))
            faceRow.orientation = LinearLayout.HORIZONTAL
            faceRow.gravity = Gravity.CENTER_VERTICAL
            faceRow.clipChildren = false
            // Its inside in the language's direction, said outright (the cell around it is laid out left to right): the
            // face at the start, the handset after it.
            faceRow.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            faceStack.clipChildren = false
            faceStack.addView(face.view, FrameLayout.LayoutParams(dp(FACE_BOX_DP), dp(FACE_BOX_DP), Gravity.CENTER))
            faceRow.addView(faceStack, LinearLayout.LayoutParams(dp(FACE_BOX_DP), dp(FACE_BOX_DP)))
            faceRow.addView(mark, LinearLayout.LayoutParams(dp(MARK_DP), dp(MARK_DP)).apply { marginEnd = dp(MARK_END_DP) })
            view.addView(faceRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            view.addView(timer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            if (mine) addEndedSlot()
            view.addView(unheard.view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        /** Shows [user]'s face ("" mine; null hides), titled [title] (theirs). */
        fun show(context: Context, user: String?, title: String) {
            shown = user
            if (user == null) return
            face.show(context, user, if (mine) context.getString(R.string.talk_panel_you) else title)
        }

        /** It measures itself anew at the next measure. */
        fun forceLayout() {
            view.forceLayout()
        }

        // ---- The call-ended pill (CallEnded; 2026-12-01, hen, "B") -------------------------------------------------

        private fun addEndedSlot() {
            val context = view.context
            val slot = FrameLayout(context).apply {
                clipChildren = false
                visibility = View.GONE
                translationY = -dp(PILL_TIMER_UP_DP).toFloat()
            }
            val clock = TextView(context).apply {
                textSize = 11.5f
                typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false)
                fontFeatureSettings = "tnum"
                includeFontPadding = false
                maxLines = 1
                roomForClock()
            }
            val badge = ImageView(context).apply {
                background = badgeFill
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageResource(R.drawable.ic_bubble_mic_off)
                val pad = dp(ENDED_BADGE_DP - ENDED_MIC_DP) / 2
                setPadding(pad, pad, pad, pad)
            }
            slot.addView(clock, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            slot.addView(badge, FrameLayout.LayoutParams(dp(ENDED_BADGE_DP), dp(ENDED_BADGE_DP), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            // The timer's own room (the chat's: 1.2 of its type), so the pill is as high as a hands-free one.
            val room = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 11.5f * 1.2f, context.resources.displayMetrics).toInt()
            view.addView(slot, LinearLayout.LayoutParams(dp(ENDED_BADGE_DP), room))
            endedSlot = slot
            endedClock = clock
            endedBadge = badge
        }

        /** The joined pill's other face as it was: [user] titled [title], its ring [ring]; [rtl]: theirs was at the right. */
        internal data class Leaver(val user: String, val title: String, val ring: Int, val letterFill: Int, val letterInk: Int)

        /**
         * Becomes the ended pill of the call ended [at]: my face stays, its ring dimmed, the crossed microphone where
         * the clock was ([clockSince]; 0: none showed). From the joined pill ([other]) its face slides out its side and
         * fades while mine glides to the middle, in the row's own 300 ms and curve (the frame narrows beside it: one
         * move). The chat's EndedPillRow, in the same dp.
         */
        fun end(at: Long, other: Leaver?, clockSince: Long, rtl: Boolean, ink: Int) {
            if (endedAt == at) return
            clearEnd()
            endedAt = at
            showTimer()
            endedSlot?.visibility = View.VISIBLE
            endedClock?.setTextColor(ink)
            endedClock?.text = if (clockSince > 0L) com.chencohen.ptt.util.Elapsed.since(clockSince, System.currentTimeMillis()) else ""
            face.fill(0f)
            face.ring.unheard = false
            unheard.set(emptyList())
            // Where the two faces were in the joined pill, from its middle: theirs at the language's start side.
            val half = dp(FACE_BOX_DP - JOINED_OVERLAP_DP) / 2f * (if (rtl) -1f else 1f)
            val theirsWas = if (other != null) -half else 0f
            val mineWas = if (other != null) half else 0f
            val gone = other?.let { o ->
                FaceRing(view.context).also {
                    it.letterColors(o.letterFill, o.letterInk)
                    it.ring.color = o.ring
                    it.show(view.context, o.user, o.title)
                    faceStack.addView(it.view, 0, FrameLayout.LayoutParams(dp(FACE_BOX_DP), dp(FACE_BOX_DP), Gravity.CENTER))
                }
            }
            leaver = gone
            fun frame(t: Float) {
                face.view.translationX = mineWas * (1f - t)
                gone?.view?.translationX = theirsWas * (1f + t)
                gone?.view?.alpha = 1f - t
                face.ring.quiet = t
                badgeFill.setColor(face.ring.color)
                endedBadge?.alpha = t
                endedClock?.alpha = 1f - t
            }
            frame(0f)
            ending = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 300
                interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
                addUpdateListener { frame(it.animatedValue as Float) }
                start()
            }
        }

        /** A pill of a push again. */
        fun clearEnd() {
            if (endedAt == 0L) return
            ending?.cancel()
            ending = null
            endedAt = 0L
            endedSlot?.visibility = View.GONE
            leaver?.let { faceStack.removeView(it.view) }
            leaver = null
            face.view.translationX = 0f
            face.ring.quiet = 0f
            showTimer()
        }

        /** The timer's time. */
        fun tick() {
            if (timer.visibility == View.VISIBLE) {
                val since = com.chencohen.ptt.talk.HandsFreeClock.single(timerSince, timerFallback.takeIf { it > 0 } ?: System.currentTimeMillis())
                shownSince = since
                val t = com.chencohen.ptt.util.Elapsed.since(since, System.currentTimeMillis())
                if (timer.text.toString() != t) timer.text = t
            }
        }
    }

    /**
     * In a group, who can't hear my push while I hold it (ChatLive.unheardBy; 2026-12-01, hen): a centred row of small
     * faces, each in grey dashes with the crossed speaker at its bottom right, at most [UNHEARD_FACES] and then "+N",
     * below my pill's face (and below all the faces of a joined pill). The chat's UnheardRow, in the same dp. Gone (no
     * room in the pill) with nobody.
     */
    internal class UnheardRow(private val context: Context) {
        val view = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            clipChildren = false
            visibility = View.GONE
        }
        private var users = emptyList<String>()

        private fun dp(v: Int) = dp(context, v)

        /** Shows [now] (empty hides); true when it changed, so the pill's size did. */
        fun set(now: List<String>): Boolean {
            if (now == users) return false
            users = now
            view.removeAllViews()
            view.visibility = if (now.isEmpty()) View.GONE else View.VISIBLE
            now.take(UNHEARD_FACES).forEach { user ->
                view.addView(face(user), LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginStart = dp(2); marginEnd = dp(2) })
            }
            if (now.size > UNHEARD_FACES) view.addView(
                TextView(context).apply { text = "+${now.size - UNHEARD_FACES}"; setTextColor(DASH_INK); textSize = 11f; includeFontPadding = false },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(3) },
            )
            view.requestLayout()
            return true
        }

        /** One small face: the grey dashed ring, the picture (the letter circle until it loads), the badge. */
        private fun face(user: String): View {
            val box = object : FrameLayout(context) {
                private val p = Paint(Paint.ANTI_ALIAS_FLAG)
                override fun dispatchDraw(canvas: Canvas) {
                    val d = resources.displayMetrics.density
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 1.5f * d
                    p.color = DASH_INK
                    val r = width / 2f - d
                    val period = (2 * Math.PI * r / 10).toFloat()
                    p.pathEffect = android.graphics.DashPathEffect(floatArrayOf(period * 0.55f, period * 0.45f), 0f)
                    canvas.drawCircle(width / 2f, height / 2f, r, p)
                    super.dispatchDraw(canvas)
                    // The badge: a grey disc, the crossed speaker in white, at the bottom right.
                    val br = 5.5f * d
                    val x = width - br
                    val y = height - br
                    p.pathEffect = null
                    p.style = Paint.Style.FILL
                    p.color = Color.WHITE
                    canvas.drawCircle(x, y, br + d, p)
                    p.color = DASH_INK
                    canvas.drawCircle(x, y, br, p)
                    p.color = Color.WHITE
                    val u = br / 8f
                    canvas.drawPath(android.graphics.Path().apply {
                        moveTo(x - 4.5f * u, y - 1.5f * u); lineTo(x - 2.5f * u, y - 1.5f * u); lineTo(x - 0.3f * u, y - 3.5f * u)
                        lineTo(x - 0.3f * u, y + 3.5f * u); lineTo(x - 2.5f * u, y + 1.5f * u); lineTo(x - 4.5f * u, y + 1.5f * u); close()
                    }, p)
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 1.2f * u
                    p.strokeCap = Paint.Cap.ROUND
                    canvas.drawLine(x + 1.5f * u, y - 2f * u, x + 4.5f * u, y + 2f * u, p)
                    canvas.drawLine(x + 4.5f * u, y - 2f * u, x + 1.5f * u, y + 2f * u, p)
                }
            }.apply { clipChildren = false; setWillNotDraw(false) }
            val letter = TextView(context).apply {
                setTextColor(LETTER_INK)
                textSize = 9f
                gravity = Gravity.CENTER
                includeFontPadding = false
                text = com.chencohen.ptt.messaging.FaceLetter.of(user).orEmpty()
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(PillRings.MINE_DEFAULT) }
            }
            val photo = ImageView(context).apply { visibility = View.GONE; scaleType = ImageView.ScaleType.FIT_CENTER }
            box.addView(letter, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            box.addView(photo, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            val app = context.applicationContext as? TalkApp
            app?.scope?.launch {
                val id = kotlinx.coroutines.withTimeoutOrNull(1_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey(user) } }?.get(user) ?: "-"
                val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, user, id) }.getOrNull() ?: return@launch
                main.post {
                    photo.setImageBitmap(bitmap.asAndroidBitmap())
                    photo.visibility = View.VISIBLE
                    letter.visibility = View.GONE
                }
            }
            return box
        }
    }

    /**
     * A face in its ring ([FACE_BOX_DP]), the picture loaded for [show]'s user ("" mine), on its letter circle
     * until then (the chat's: my bubbles' colour, its ink; [letterColors]).
     */
    internal class FaceRing(context: Context) {
        private fun dp(v: Int) = dp(view.context, v)
        val view = FrameLayout(context).apply { clipChildren = false }
        val ring = GlowRing(context)
        private val face = ImageView(context).apply { visibility = View.GONE; scaleType = ImageView.ScaleType.FIT_CENTER }
        private val letterFill = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(PillRings.MINE_DEFAULT) }
        private val letter = TextView(context).apply {
            setTextColor(LETTER_INK)
            textSize = 12f
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = letterFill
        }
        private var shown: String? = null

        init {
            view.addView(ring, FrameLayout.LayoutParams(dp(FACE_BOX_DP), dp(FACE_BOX_DP), Gravity.CENTER))
            view.addView(letter, FrameLayout.LayoutParams(dp(FACE_LETTER_DP), dp(FACE_LETTER_DP), Gravity.CENTER))
            view.addView(face, FrameLayout.LayoutParams(dp(FACE_PHOTO_DP), dp(FACE_PHOTO_DP), Gravity.CENTER))
            fill(0f)
        }

        /**
         * The disc [f] of the way filled (hands-free), and the face as large as its circle lets it with it (2026-11-29,
         * hen: "the face should be bigger"): the ring's inside held, the disc less 1 dp hands-free (LivePanels' faceScale).
         */
        fun fill(f: Float) {
            ring.fill = f
            val s = com.chencohen.ptt.ui.contacts.faceScale(f)
            if (face.scaleX != s) {
                face.scaleX = s
                face.scaleY = s
                letter.scaleX = s
                letter.scaleY = s
            }
        }

        /** The letter circle's fill and its letter's colour. */
        fun letterColors(fill: Int, ink: Int) {
            letterFill.setColor(fill)
            letter.setTextColor(ink)
        }

        fun show(context: Context, user: String, title: String) {
            letter.text = com.chencohen.ptt.messaging.FaceLetter.of(title).orEmpty()
            if (shown == user) return
            shown = user
            letter.visibility = View.VISIBLE
            face.visibility = View.GONE
            val app = context.applicationContext as? TalkApp ?: return
            app.scope.launch {
                val id = kotlinx.coroutines.withTimeoutOrNull(1_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey(user) } }?.get(user) ?: "-"
                val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, user, id) }.getOrNull() ?: return@launch
                main.post {
                    if (shown != user) return@post
                    face.setImageBitmap(bitmap.asAndroidBitmap())
                    face.visibility = View.VISIBLE
                    letter.visibility = View.GONE
                }
            }
        }
    }

    /**
     * Both of us hands-free on voice, in one pill (2026-11-29, hen: "one pill with both avatars", the faces side by
     * side, never overlapping): their face, then mine, each in its filled disc, and under them one clock, the call's
     * time (hen: "add timer centered below the avatars, time starting from the last hands free, this is the call
     * time"): from when the later of us went hands-free. Drawn in their cell, which grows to it while mine glides into
     * it and fades (one move); the clock comes with it. The chat's JoinedPillRow, in the same dp.
     */
    internal class JoinedPill(context: Context, rtl: Boolean) {
        private fun dp(v: Int) = dp(view.context, v)
        val view = LinearLayout(context)
        val theirs = FaceRing(context)
        val mine = FaceRing(context)
        private val faces = LinearLayout(context)

        /** The members who can't hear my push, below the faces and the clock (mine is one of the faces). */
        val unheard = UnheardRow(context)
        private val time = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 11.5f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            maxLines = 1
            roomForClock()
            translationY = -dp(context, PILL_TIMER_UP_DP).toFloat()
        }

        init {
            view.orientation = LinearLayout.VERTICAL
            view.gravity = Gravity.CENTER_HORIZONTAL
            view.setPadding(dp(PILL_PAD_DP), dp(PILL_PAD_DP), dp(PILL_PAD_DP), dp(JOINED_CLOCK_BOTTOM_DP))
            view.visibility = View.GONE
            view.clipChildren = false
            // Theirs at the language's start side.
            faces.orientation = LinearLayout.HORIZONTAL
            faces.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            faces.clipChildren = false
            faces.addView(theirs.view, LinearLayout.LayoutParams(dp(FACE_BOX_DP), dp(FACE_BOX_DP)))
            // The rings 6 dp apart: the boxes are wider than the rings.
            faces.addView(mine.view, LinearLayout.LayoutParams(dp(FACE_BOX_DP), dp(FACE_BOX_DP)).apply { marginStart = -dp(JOINED_OVERLAP_DP) })
            // The handset after the faces (the chat's: 6 dp before it, 4 after, 6 more to the pill's end).
            faces.gravity = Gravity.CENTER_VERTICAL
            if (HANDS_FREE_MARK) faces.addView(
                handsFreeMark(context).apply { visibility = View.VISIBLE },
                LinearLayout.LayoutParams(dp(MARK_DP), dp(MARK_DP)).apply { marginStart = dp(6); marginEnd = dp(4 + 6) },
            )
            view.addView(faces, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            view.addView(time, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            view.addView(unheard.view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            theirs.fill(if (HANDS_FREE_FILL) 1f else 0f)
            mine.fill(if (HANDS_FREE_FILL) 1f else 0f)
        }

        /** [user] titled [title] and me. */
        fun show(context: Context, user: String, title: String) {
            theirs.show(context, user, title)
            mine.show(context, "", context.getString(R.string.talk_panel_you))
        }

        /** The clock's colour: the page's text on the pill (the chat's OnBackground). */
        fun ink(color: Int) = time.setTextColor(color)

        /** The clock's start as it last showed (the ended pill's clock fades out from it). */
        var shownSince = 0L
            private set

        /** The clock counts from [since], the moment the pill joined. */
        fun tick(since: Long) {
            if (view.visibility == View.VISIBLE) shownSince = since
            val t = com.chencohen.ptt.util.Elapsed.since(since, System.currentTimeMillis())
            if (time.text.toString() != t) time.text = t
        }

        /** Its own width, last measured ([size]). */
        var natural = 0
            private set

        /** Its own size ([most]: the screen's width). */
        fun size(most: Int): Pair<Int, Int> {
            time.forceLayout()
            view.forceLayout()
            view.measure(View.MeasureSpec.makeMeasureSpec(most, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            natural = view.measuredWidth
            return view.measuredWidth to view.measuredHeight
        }
    }

    /**
     * (The name is from when it glowed.) A ring around the talker's face in their colour, still: one width and one brightness whatever the voice does
     * (2026-12-01, hen: "dont change the border"; it glowed with the voice before). [fill] of the way, the circle
     * inside it is filled with its colour, under the face (hands-free).
     */
    internal class GlowRing(context: Context) : View(context) {
        private var last = 0L
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = PillRings.THEIRS_DEFAULT }
        private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        /** The person's bubble colour (PillRings), red for my urgent push. */
        var color: Int
            get() = paint.color
            set(value) {
                if (paint.color == value) return
                paint.color = value
                invalidate()
            }

        /** How far the circle is filled with the colour, 0 to 1 (hands-free). */
        var fill = 0f
            set(value) {
                if (field == value) return
                field = value
                invalidate()
            }

        /** The dashes' grey while my push connects (the page's Muted). */
        var dashInk = DASH_INK
        private val density = context.resources.displayMetrics.density

        /**
         * My push still connects: the ring in twelve still grey dashes, which lengthen until they meet and
         * take its colour when the push is live (300 ms). Nothing turns.
         */
        var connecting = false
            set(value) {
                if (field == value) return
                field = value
                postInvalidateOnAnimation()
            }

        /**
         * They can't hear me now (ChatLive.ringOf; 2026-11-30, hen): the same ring in still grey dashes, as
         * a push that connects, morphing there and back in place (300 ms).
         */
        var cantHear = false
            set(value) {
                if (field == value) return
                field = value
                postInvalidateOnAnimation()
            }
        /**
         * Someone can't hear my push (ChatLive.unheardBy; 2026-12-01, hen): a small crossed speaker at the face's bottom
         * right, in and out with a scale (220 ms).
         */
        var unheard = false
            set(value) {
                if (field == value) return
                field = value
                postInvalidateOnAnimation()
            }
        /** The call ended (the call-ended pill), 0 to 1: the ring dims to [ENDED_RING] of an idle one. */
        var quiet = 0f
            set(value) {
                if (field == value) return
                field = value
                invalidate()
            }
        private var badge = 0f
        private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var joined = 1f

        /** A grey disc with a white crossed speaker, [r] its radius, at ([x], [y]). */
        private fun drawUnheard(canvas: Canvas, x: Float, y: Float, r: Float) {
            badgePaint.style = Paint.Style.FILL
            badgePaint.color = dashInk
            canvas.drawCircle(x, y, r, badgePaint)
            badgePaint.color = android.graphics.Color.WHITE
            val u = r / 8f
            val speaker = android.graphics.Path().apply {
                moveTo(x - 4.5f * u, y - 1.5f * u); lineTo(x - 2.5f * u, y - 1.5f * u); lineTo(x - 0.3f * u, y - 3.5f * u)
                lineTo(x - 0.3f * u, y + 3.5f * u); lineTo(x - 2.5f * u, y + 1.5f * u); lineTo(x - 4.5f * u, y + 1.5f * u); close()
            }
            canvas.drawPath(speaker, badgePaint)
            badgePaint.style = Paint.Style.STROKE
            badgePaint.strokeWidth = 1.2f * u
            badgePaint.strokeCap = Paint.Cap.ROUND
            canvas.drawLine(x + 1.5f * u, y - 2f * u, x + 4.5f * u, y + 2f * u, badgePaint)
            canvas.drawLine(x + 4.5f * u, y - 2f * u, x + 1.5f * u, y + 2f * u, badgePaint)
        }

        override fun onDraw(canvas: Canvas) {
            val now = android.os.SystemClock.uptimeMillis()
            val dt = if (last == 0L) 16f else (now - last).toFloat().coerceIn(1f, 100f)
            last = now
            val to = if (connecting || cantHear) 0f else 1f
            joined = if (joined < to) (joined + dt / 300f).coerceAtMost(to) else (joined - dt / 300f).coerceAtLeast(to)
            val ink = paint.color
            val cx = width / 2f
            val cy = height / 2f
            // The ring just outside the face, as the chat's.
            val r = RING_RADIUS_DP * density
            val thick = RING_THICK_DP * density
            // Hands-free: the whole circle in the colour, the face drawn on it.
            if (fill > 0f) {
                disc.color = ink
                disc.alpha = (255 * fill.coerceIn(0f, 1f)).toInt()
                canvas.drawCircle(cx, cy, r + thick / 2, disc)
            }
            paint.strokeWidth = thick
            if (joined < 1f) {
                val period = (2 * Math.PI * r / 12).toFloat()
                val on = period * (0.53f + 0.47f * joined)
                paint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(on, period - on), 0f)
                paint.color = androidx.core.graphics.ColorUtils.blendARGB(dashInk, ink, joined)
            }
            // Full colour; the ended call's pill dims it to what it was before it stood still (0.55 of ENDED_RING).
            paint.alpha = (255 * (1f - (1f - 0.55f * ENDED_RING) * quiet)).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, r, paint)
            paint.pathEffect = null
            paint.color = ink
            val badgeTo = if (unheard) 1f else 0f
            badge = if (badge < badgeTo) (badge + dt / 220f).coerceAtMost(badgeTo) else (badge - dt / 220f).coerceAtLeast(badgeTo)
            if (badge > 0f) drawUnheard(canvas, cx + 13f * density, cy + 13f * density, 8f * density * badge)
            if (joined != to || badge != badgeTo) postInvalidateOnAnimation()
        }
    }
}

/** Reserves the width of a full clock ("888:88") so a growing call time is never clipped, centred in it. */
private fun TextView.roomForClock() {
    minWidth = kotlin.math.ceil(paint.measureText("888:88")).toInt()
    gravity = Gravity.CENTER_HORIZONTAL
}
