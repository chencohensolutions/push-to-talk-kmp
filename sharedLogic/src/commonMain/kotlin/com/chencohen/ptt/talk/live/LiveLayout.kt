package com.chencohen.ptt.talk.live

// The live overlay's geometry and motion (2026-11-25, hen: "every combined animation in the app should be in one
// move"), the same for the chat's panel (LivePanels) and the floating window (FloatingRow; shared since refactor step 8, so iOS's live row draws the same): where each voice pill or
// video box rests, and how all of them get there together. Plain numbers, left to right from the overlay's left edge
// whatever the language: nothing here is mirrored, the language only picks the order. docs/screens/style.md, "Motion".

/**
 * What one side shows now: [key] whose it is, its size, and whether it is a video box (else a voice pill). [mark]: a
 * hands-free pill, its face's ring filled into a disc (2026-11-29, hen picked "B": no handset, the same width).
 */
data class LiveItem(
    val key: String, val w: Float, val h: Float, val video: Boolean, val mark: Boolean = false,
    /**
     * A pill held beside a standing video pill (2026-12-01, hen: "yours doesn't move when she lets go"): the others are
     * centred as if it weren't there and it sits beside them, so it comes and goes without moving them. Only while
     * there is room for it; else everything is centred together as before.
     */
    val guest: Boolean = false,
)

/**
 * An item's frame: [x] from the overlay's left edge and [y] below the items' resting top (negative: above it, on the
 * way in or out through the screen's top edge); [video] from 0, a voice pill, to 1, a video box; [mark] from 0, the
 * thin ring, to 1, the hands-free disc all filled (2026-11-29, hen: it fills and empties in the row's own move, and a
 * pill that leaves keeps it as it was).
 */
data class LiveRect(val x: Float, val y: Float, val w: Float, val h: Float, val video: Float, val mark: Float = 0f) {
    val centreX: Float get() = x + w / 2
    val bottom: Float get() = y + h
}

object LiveLayout {
    const val THEIRS = "theirs"
    const val MINE = "mine"

    /**
     * The video boxes' height: [full], or less, all shrunk together, when the boxes (each [shapes] wide for 1 high)
     * and the [pills] beside them, [gap] apart, would be wider than [width].
     */
    fun boxHeight(full: Float, shapes: List<Float>, pills: List<Float>, width: Float, gap: Float, pad: Float = 0f): Float {
        if (shapes.isEmpty()) return full
        // [pad]: the room a video pill's padding takes round each picture (VideoPill), both sides.
        val room = width - pills.sum() - gap * (shapes.size + pills.size - 1) - 2 * pad * shapes.size
        return if (full * shapes.sum() > room) (room / shapes.sum()).coerceAtLeast(0f) else full
    }

    /**
     * Where each of [items] rests in a space [width] wide that starts [left] of the overlay's left edge (0: the
     * overlay is the space): side by side, [gap] apart, centred as a group, tops level. [items] come in reading order
     * (theirs first, mine last): the first sits at the language's start side, the right when [rtl]. The frames
     * themselves are counted from the left edge either way. A guest ([LiveItem.guest]) beside the others sits with its
     * middle at [guestMiddle] when given (a voice pill level with the middle of a video's picture).
     */
    fun place(items: List<LiveItem>, width: Float, gap: Float, rtl: Boolean, left: Float = 0f, guestMiddle: Float? = null): Map<String, LiveRect> {
        val leftToRight = if (rtl) items.asReversed() else items
        val out = LinkedHashMap<String, LiveRect>()
        // [guestMiddle]: where a guest's middle is (the video picture's), else its top is level with the others'.
        fun rect(item: LiveItem, x: Float) = LiveRect(x, if (item.guest && guestMiddle != null) guestMiddle - item.h / 2 else 0f, item.w, item.h, if (item.video) 1f else 0f, if (item.mark && !item.video) 1f else 0f)
        val hosts = leftToRight.filter { !it.guest }
        if (hosts.isNotEmpty() && hosts.size < leftToRight.size) {
            // The others centred as a group; each guest beside them, outward from the side it reads on.
            val hostsW = hosts.sumOf { it.w.toDouble() }.toFloat() + gap * (hosts.size - 1)
            val total = hostsW + leftToRight.filter { it.guest }.sumOf { it.w + gap.toDouble() }.toFloat()
            if (total <= width) {
                val start = left + (width - hostsW) / 2
                val firstHost = leftToRight.indexOfFirst { !it.guest }
                var x = start
                for (item in leftToRight) if (!item.guest) {
                    out[item.key] = rect(item, x)
                    x += item.w + gap
                }
                var before = start
                var after = start + hostsW
                for ((i, item) in leftToRight.withIndex()) if (item.guest && i > firstHost) {
                    out[item.key] = rect(item, after + gap)
                    after += gap + item.w
                }
                for (item in leftToRight.take(firstHost).asReversed()) {
                    before -= gap + item.w
                    out[item.key] = rect(item, before)
                }
                return LinkedHashMap<String, LiveRect>().also { m -> leftToRight.forEach { m[it.key] = out.getValue(it.key) } }
            }
        }
        val all = leftToRight.sumOf { it.w.toDouble() }.toFloat() + gap * (items.size - 1).coerceAtLeast(0)
        var x = left + (width - all) / 2
        for (item in leftToRight) {
            out[item.key] = rect(item, x)
            x += item.w + gap
        }
        return out
    }
}

/**
 * The video pill (2026-12-01, hen: "the timer and the video inside a pill", "compact", "keep video size"): a video's grey
 * pill, its picture inset [PAD] on the top and sides with rounded corners, and under it a row for the call time (no name,
 * no dot). Both of us hands-free, one of them on video: ONE pill round both (the voice as a face in a slot of the
 * picture's height), [PAD] between the pictures as at the pill's edge, the clock centred under all and, between two
 * videos, a name under each picture. Plain numbers, left to right: the language only picks the reading order, as
 * [LiveLayout.place]'s.
 */
object VideoPill {
    /** The padding round a picture and between two, dp. */
    const val PAD = 6f

    /** The room under a picture for the clock (and the names), dp. */
    const val CLOCK_ROW = 24f

    /** A pill's width and height round a picture [boxW] x [boxH]. */
    fun size(boxW: Float, boxH: Float, pad: Float = PAD, clockRow: Float = CLOCK_ROW): Pair<Float, Float> =
        (boxW + 2 * pad) to (pad + boxH + clockRow)

    /**
     * Where a picture shows while its pill grows into the video pill or shrinks back ([p] from 0, the voice pill, to 1),
     * in the frame as it is now, [frameW] x [frameH] (2026-12-01, hen: "symmetrical, without jumping, in one move"):
     * inset by [p] of what it rests inset by, [left] and [right] (both the pad, but in a joined pill), the pad on top
     * and the clock's row under. So the grey rim grows evenly on both sides with the frame, from the first frame to the
     * last; the picture, [boxW] x [boxH] at rest, fills this opening ([cover]). Before, the picture kept its full size
     * and slid from the frame's middle to its place: the rim came on one side first and the picture drifted.
     */
    fun opening(frameW: Float, frameH: Float, p: Float, left: Float, right: Float, pad: Float = PAD, clockRow: Float = CLOCK_ROW): LiveRect {
        val x = left * p
        val y = pad * p
        return LiveRect(x, y, (frameW - x - right * p).coerceAtLeast(0f), (frameH - y - clockRow * p).coerceAtLeast(0f), p)
    }

    /** How much a [boxW] x [boxH] picture is scaled, about its middle, to fill [opening] (cropped, never stretched). */
    fun cover(opening: LiveRect, boxW: Float, boxH: Float): Float =
        if (boxW <= 0f || boxH <= 0f) 1f else maxOf(opening.w / boxW, opening.h / boxH)

    /** One slot of a joined pill: [key] whose, [w] wide for the picture ([video]) or the voice's face. */
    data class Part(val key: String, val w: Float, val video: Boolean)

    /**
     * The joined pill's layout: [cells] each key's frame, abutting and tiling [union] (each holds half of the [pad] gap
     * between pictures, the outer ones the pad at the pill's edge), [pictures] where each picture or face slot is, and
     * [clockX] the centre of it all. Frames are as high as the union.
     */
    data class Joint(val cells: Map<String, LiveRect>, val pictures: Map<String, LiveRect>, val union: LiveRect) {
        val clockX: Float get() = union.centreX
        /** Where a picture's name is centred. */
        fun nameX(key: String): Float? = pictures[key]?.centreX

        /** The same layout [dx] to the right (a pill placed with others in a row). */
        fun shifted(dx: Float): Joint {
            fun LiveRect.by() = copy(x = x + dx)
            return Joint(cells.mapValues { it.value.by() }, pictures.mapValues { it.value.by() }, union.by())
        }
    }

    /**
     * [parts] in reading order (theirs first), pictures [boxH] high, centred in a space [width] wide that starts [left]
     * from the overlay's left edge. [rtl] puts the first one at the right, the frames themselves counted from the left.
     */
    fun joined(parts: List<Part>, boxH: Float, width: Float, rtl: Boolean, left: Float = 0f, pad: Float = PAD, clockRow: Float = CLOCK_ROW): Joint {
        val ordered = if (rtl) parts.asReversed() else parts
        val total = ordered.sumOf { it.w.toDouble() }.toFloat() + pad * (ordered.size + 1)
        val h = pad + boxH + clockRow
        val x = left + (width - total) / 2
        val union = LiveRect(x, 0f, total, h, 1f)
        val cells = LinkedHashMap<String, LiveRect>()
        val pictures = LinkedHashMap<String, LiveRect>()
        var at = x
        for ((i, p) in ordered.withIndex()) {
            // The first and last hold the pill's edge pad, the others half the gap.
            val before = if (i == 0) pad else pad / 2
            val after = if (i == ordered.size - 1) pad else pad / 2
            val w = before + p.w + after
            cells[p.key] = LiveRect(at, 0f, w, h, if (p.video) 1f else 0f, if (p.video) 0f else 1f)
            pictures[p.key] = LiveRect(at + before, pad, p.w, boxH, if (p.video) 1f else 0f)
            at += w
        }
        return Joint(cells, pictures, union)
    }

    /** The bounding frame of the [keys]' [rects] that are there (null: none). */
    fun union(rects: Map<String, LiveRect>, keys: Collection<String>): LiveRect? {
        val r = keys.mapNotNull { rects[it] }
        if (r.isEmpty()) return null
        val x = r.minOf { it.x }
        val y = r.minOf { it.y }
        return LiveRect(x, y, r.maxOf { it.x + it.w } - x, r.maxOf { it.bottom } - y, 1f)
    }
}

/**
 * One person in a group's live overlay: [key] whose ("mine", or the talker's "user.device"), on video (a box) or voice
 * (a pill [pillW] × [pillH] with the name, [faceW] wide with the face alone; [mark]: hands-free, its ring filled).
 */
data class LiveSlot(val key: String, val video: Boolean, val pillW: Float = 0f, val pillH: Float = 0f, val faceW: Float = pillH, val mark: Boolean = false)

/**
 * A group's live overlay (2026-11-25, hen: several people talking at once in a group): the videos in one row, equal
 * widths, each picture cropped to fill its box; the voice talkers as slim pills under them (in the top row when no
 * one is on video), face only when the names don't fit; under all, the chip for those live but not in view.
 */
object LiveGroupLayout {
    /** The chip "+N talking · Name": its frame's key. */
    const val MORE = "more"

    /** A box is never narrower than this for 1 high: past it the row's height shrinks instead (4 boxes on a phone). */
    const val SLIMMEST = 9f / 16f

    /**
     * The boxes' size, width × height, for [count] of them: [full] high and [shape] wide for 1 high each, narrower (more
     * of each picture cropped) when they'd be wider than [width] together, and lower too only past [SLIMMEST].
     */
    fun boxSize(count: Int, full: Float, shape: Float, width: Float, gap: Float): Pair<Float, Float> {
        if (count <= 0) return 0f to full
        val each = (width - gap * (count - 1)) / count
        val w = minOf(full * shape, each).coerceAtLeast(0f)
        return w to if (w < full * SLIMMEST) w / SLIMMEST else full
    }

    /**
     * Where each of [slots] rests, in reading order (the first at the language's start side: the right when [rtl]),
     * in a space [width] wide that starts [left] of the overlay's left edge: the videos' row at the top, centred, [gap]
     * apart, each box [shape] for 1 high at most ([boxSize]); the pills' row under it, centred ([faces]: face only,
     * else when the names don't fit); the chip [chip] (width × height, null: none) centred under everything.
     */
    fun place(
        slots: List<LiveSlot>, width: Float, gap: Float, full: Float, shape: Float, rtl: Boolean,
        left: Float = 0f, chip: Pair<Float, Float>? = null, faces: Boolean = false,
    ): Map<String, LiveRect> {
        val out = LinkedHashMap<String, LiveRect>()
        var y = 0f
        val videos = slots.filter { it.video }
        if (videos.isNotEmpty()) {
            val (w, h) = boxSize(videos.size, full, shape, width, gap)
            row(videos.map { LiveItem(it.key, w, h, true) }, width, gap, rtl, left, y, out)
            y += h + gap
        }
        val pills = slots.filter { !it.video }
        if (pills.isNotEmpty()) {
            val named = pills.sumOf { it.pillW.toDouble() }.toFloat() + gap * (pills.size - 1)
            val faceOnly = faces || named > width
            val h = pills.maxOf { it.pillH }
            // Each pill's top so the row's middles are level.
            row(pills.map { LiveItem(it.key, if (faceOnly) it.faceW else it.pillW, it.pillH, false, it.mark) }, width, gap, rtl, left, y, out) { item -> (h - item.h) / 2 }
            y += h + gap
        }
        if (chip != null && slots.isNotEmpty()) out[MORE] = LiveRect(left + (width - chip.first) / 2, y, chip.first, chip.second, 0f)
        return out
    }

    /** The pills in view are face only: their names together wouldn't fit in [width]. */
    fun facesOnly(slots: List<LiveSlot>, width: Float, gap: Float): Boolean {
        val pills = slots.filter { !it.video }
        return pills.isNotEmpty() && pills.sumOf { it.pillW.toDouble() }.toFloat() + gap * (pills.size - 1) > width
    }

    private fun row(items: List<LiveItem>, width: Float, gap: Float, rtl: Boolean, left: Float, y: Float, out: MutableMap<String, LiveRect>, drop: (LiveItem) -> Float = { 0f }) {
        LiveLayout.place(items, width, gap, rtl, left).forEach { (key, r) ->
            out[key] = r.copy(y = y + drop(items.first { it.key == key }))
        }
    }
}

/** Someone live in a group now: [key] whose, [since] when their push began. */
data class LivePerson(val key: String, val since: Long)

/**
 * Who of a group's talkers is in view (2026-11-25, hen): at most [most], the ones who spoke last; a newcomer past
 * [most] pushes out the one who has been quiet longest, and the others close up (one move). Mine ([LiveLayout.MINE])
 * counts as one of them, always in view and always last. The rest are [hidden]: the chip says how many and who, and
 * [choose] swaps one into view in the place of the quietest.
 */
class LiveCast(private val most: Int = 4) {
    /** In view, in reading order (mine last). */
    var shown: List<String> = emptyList()
        private set

    /** Live but not in view, the newest first. */
    var hidden: List<LivePerson> = emptyList()
        private set

    /** When each was last heard of: their push began, or they were chosen into view. */
    private val heard = HashMap<String, Long>()

    /** Who was live at the last [update] (each push once). */
    private val known = HashMap<String, Long>()

    /** Everyone live now ([live], mine among them or not): who is in view after it. */
    fun update(live: List<LivePerson>): List<String> {
        val now = live.associateBy { it.key }
        known.keys.retainAll(now.keys)
        heard.keys.retainAll(now.keys)
        var others = shown.filter { it != LiveLayout.MINE && it in now }.toMutableList()
        // New pushes (a newcomer, or someone who let go and pushed again), oldest first, after the others.
        val fresh = live.filter { it.key != LiveLayout.MINE && known[it.key] != it.since }.sortedBy { it.since }
        for (p in fresh) {
            known[p.key] = p.since
            heard[p.key] = maxOf(heard[p.key] ?: 0L, p.since)
            if (p.key !in others) others += p.key
        }
        val room = most - if (LiveLayout.MINE in now) 1 else 0
        while (others.size > room) others.remove(others.minBy { heard[it] ?: 0L })
        shown = others + listOfNotNull(LiveLayout.MINE.takeIf { it in now })
        hidden = live.filter { it.key != LiveLayout.MINE && it.key !in others }.sortedByDescending { heard[it.key] ?: it.since }
        return shown
    }

    /** [key], live but not in view, takes the place of the one quiet longest; it counts as heard [at]. */
    fun choose(key: String, at: Long): List<String> {
        val person = hidden.firstOrNull { it.key == key } ?: return shown
        val others = shown.filter { it != LiveLayout.MINE }.toMutableList()
        val mine = shown.filter { it == LiveLayout.MINE }
        if (others.size + mine.size < most) others += key
        else if (others.isNotEmpty()) {
            val quiet = others.minBy { heard[it] ?: 0L }
            others[others.indexOf(quiet)] = key
            hidden = hidden.filter { it.key != key } + LivePerson(quiet, heard[quiet] ?: 0L)
        } else return shown
        heard[key] = at
        hidden = hidden.filter { it.key != key }.sortedByDescending { heard[it.key] ?: it.since }
        shown = others + mine
        known[key] = person.since
        return shown
    }
}

/**
 * Moves the live items to where [LiveLayout.place] wants them, all in ONE move of [ms] with an ease: sizes, places,
 * a pill growing into a box, the hands-free handset coming or going as its pill widens or narrows, items coming and
 * going. A new item drops in from above the screen's top edge straight into its own place while the others glide to
 * theirs; one leaving goes back up, as it looked, while the others close in. Each change starts from wherever
 * everything is at that moment, so nothing ever moves in steps.
 */
class LiveMotion(private val ms: Long = 300L) {
    private class Move(var from: LiveRect, var to: LiveRect, var now: LiveRect, var leaving: Boolean)

    private val moves = LinkedHashMap<String, Move>()
    /** When the move running now began; [WAITING] until its first frame. */
    private var began = IDLE

    /** Where everything is now, leaving items too (gone from here once they are out). */
    var rects: Map<String, LiveRect> = emptyMap()
        private set

    /** Where everything is going: each item's frame at the end of the move (a leaving one's, above the top edge). */
    val goals: Map<String, LiveRect> get() = moves.mapValues { it.value.to }

    /** A move is under way: [frame] wants calling each frame. */
    val running: Boolean get() = began != IDLE

    /**
     * [key] is gone at once, with no way out: another item has taken over where it was drawn (the call-ended pill, which
     * draws the joined pill's other face leaving by itself, as it narrows).
     */
    fun drop(key: String) {
        if (moves.remove(key) != null) publish()
    }

    /**
     * An item that starts as [from], at once: the grey of a joined video pill as the call-ended pill takes it over, which
     * the next [target] narrows round my frame in the same move.
     */
    fun place(key: String, from: LiveRect) {
        moves[key] = Move(from, from, from, false)
        publish()
    }

    /** [key] is on its way out. */
    fun leaving(key: String): Boolean = moves[key]?.leaving == true

    /**
     * The items should rest at [targets] (LiveLayout.place). A change of who is there or of pill and box starts one
     * move for all (true); a frame only a little different ([small]: a pill's time getting a digit wider) is taken as
     * it is, without starting over. [offTop]: how far the items' resting top is below the screen's top edge.
     * [inPlace]: new items are simply there, in their place (the chat's row handed over to the floating window as the
     * app went: 2026-11-27, hen, "the videos or voices should stay put, not exit and enter").
     */
    fun target(
        targets: Map<String, LiveRect>, offTop: Float, small: Float = 0f, inPlace: Boolean = false,
        away: ((LiveRect) -> LiveRect)? = null,
        /** Where a new item starts instead (null: the usual way in): where it was in the place that handed it over. */
        from: ((String, LiveRect) -> LiveRect?)? = null,
    ): Boolean {
        // Off the screen: above its top edge, or through the edge [away] names (the floating videos rest at the bottom
        // or a side: 2026-11-27, hen, "if the video is docked to any edge it should exit and enter from that edge").
        val off: (LiveRect) -> LiveRect = away ?: { r -> r.copy(y = -(r.h + offTop)) }
        var restart = moves.any { (key, m) -> key !in targets && !m.leaving }
        for ((key, t) in targets) {
            val m = moves[key]
            if (m == null || m.leaving || m.to.video != t.video || m.to.mark != t.mark || far(m.to, t, small)) restart = true
        }
        if (!restart) {
            var changed = false
            for ((key, t) in targets) {
                val m = moves.getValue(key)
                if (m.to == t) continue
                m.to = t
                if (!running) m.now = t
                changed = true
            }
            if (changed && !running) publish()
            return false
        }
        for ((key, m) in moves) {
            m.from = m.now
            if (key !in targets && !m.leaving) {
                // Out through the edge from where it is, as it is (its handset too, if it has one).
                m.leaving = true
                m.to = off(m.now)
            }
        }
        for ((key, t) in targets) {
            val m = moves[key]
            if (m == null) {
                // In from above the top edge, already in its own place sideways and at its final size.
                val above = from?.invoke(key, t) ?: if (inPlace) t else off(t)
                moves[key] = Move(above, t, above, false)
            } else {
                m.to = t
                m.leaving = false
            }
        }
        began = WAITING
        publish()
        return true
    }

    /** A frame at [now] (ms, any clock that only goes forward); [scale]: the system's animation speed (0: at once). */
    fun frame(now: Long, scale: Float = 1f) {
        if (began == IDLE) return
        if (began == WAITING) began = now
        val length = ms * scale
        val t = if (length <= 0f) 1f else ((now - began) / length).coerceIn(0f, 1f)
        val e = ease(t)
        for (m in moves.values) m.now = if (t >= 1f) m.to else lerp(m.from, m.to, e)
        if (t >= 1f) {
            moves.values.removeAll { it.leaving }
            moves.values.forEach { it.from = it.to }
            began = IDLE
        }
        publish()
    }

    /** Everything gone at once (the overlay itself went). */
    fun clear() {
        moves.clear()
        began = IDLE
        publish()
    }

    private fun publish() {
        rects = LinkedHashMap<String, LiveRect>().also { out -> moves.forEach { (key, m) -> out[key] = m.now } }
    }

    private fun far(a: LiveRect, b: LiveRect, small: Float) =
        kotlin.math.abs(a.x - b.x) > small || kotlin.math.abs(a.y - b.y) > small ||
            kotlin.math.abs(a.w - b.w) > small || kotlin.math.abs(a.h - b.h) > small

    private fun lerp(a: LiveRect, b: LiveRect, f: Float) = LiveRect(
        a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f, a.w + (b.w - a.w) * f, a.h + (b.h - a.h) * f,
        a.video + (b.video - a.video) * f, a.mark + (b.mark - a.mark) * f,
    )

    companion object {
        private const val IDLE = -1L
        private const val WAITING = -2L

        /** Slow at both ends, quick between (the standard curve: cubic-bezier 0.4, 0, 0.2, 1). */
        fun ease(t: Float): Float {
            if (t <= 0f) return 0f
            if (t >= 1f) return 1f
            fun bezier(s: Float, p1: Float, p2: Float) = 3 * (1 - s) * (1 - s) * s * p1 + 3 * (1 - s) * s * s * p2 + s * s * s
            var lo = 0f
            var hi = 1f
            repeat(20) {
                val mid = (lo + hi) / 2
                if (bezier(mid, 0.4f, 0.2f) < t) lo = mid else hi = mid
            }
            return bezier((lo + hi) / 2, 0f, 1f)
        }
    }
}

/**
 * A place that glides to where it should be on [LiveMotion]'s own curve and in its length (2026-11-29, hen: "fix
 * animations"; before, the floating row's window moved in 250 ms on another curve beside the items' 300 ms): the
 * floating row's window, which may move while the items move in it. Begun in the same frame as a [LiveMotion] move and
 * given the same frames, the two are one move: what shows goes from where it was to where it rests on one curve.
 */
class LiveGlide(private val ms: Long = 300L) {
    /** Where it is now. */
    var x = 0f
        private set
    var y = 0f
        private set

    /** Where it is going (where it is, at rest). */
    var toX = 0f
        private set
    var toY = 0f
        private set
    private var fromX = 0f
    private var fromY = 0f
    private var began = IDLE

    /** A glide is under way: [frame] wants calling each frame. */
    val running: Boolean get() = began != IDLE

    /** Glides to [x], [y] from where it is now (true: a glide began, or the one under way has a new goal). */
    fun to(x: Float, y: Float): Boolean {
        if (x == toX && y == toY) return false
        fromX = this.x
        fromY = this.y
        toX = x
        toY = y
        began = WAITING
        return true
    }

    /** At [x], [y] at once (nothing shows that could be seen moving, or a finger put it there). */
    fun jump(x: Float, y: Float) {
        this.x = x
        this.y = y
        stop()
    }

    /** Stays where it is now (a finger took it). */
    fun stop() {
        toX = x
        toY = y
        began = IDLE
    }

    /** A frame at [now] (ms, the same clock as [LiveMotion.frame]'s); [scale]: the system's animation speed. */
    fun frame(now: Long, scale: Float = 1f) {
        if (began == IDLE) return
        if (began == WAITING) began = now
        val length = ms * scale
        val t = if (length <= 0f) 1f else ((now - began) / length).coerceIn(0f, 1f)
        if (t >= 1f) {
            x = toX
            y = toY
            began = IDLE
            return
        }
        val e = LiveMotion.ease(t)
        x = fromX + (toX - fromX) * e
        y = fromY + (toY - fromY) * e
    }

    private companion object {
        const val IDLE = -1L
        const val WAITING = -2L
    }
}

/**
 * Where the live items were on the screen as one place handed them to the other (2026-11-27, hen: "when leaving the
 * video should move to the new position without leaving the screen", and back into the chat on coming back): the
 * chat's row as it went ([chat]), the floating window's as it gave them back ([floating]). Screen pixels from the
 * top left; keys as LiveLayout's (theirs, mine).
 */
object LiveHandoff {
    @kotlin.concurrent.Volatile var chat: Map<String, ScreenRect> = emptyMap()
        private set
    @kotlin.concurrent.Volatile var floating: Map<String, ScreenRect> = emptyMap()
        private set
    @kotlin.concurrent.Volatile private var floatingAt = 0L

    /** The chat's row now: [left], [top] its stage's resting top on the screen, [rects] its items there. */
    fun chatRow(left: Float, top: Float, rects: Map<String, LiveRect>) {
        chat = rects.mapValues { (_, r) -> ScreenRect(left + r.x, top + r.y, left + r.x + r.w, top + r.y + r.h) }
    }

    /** The floating window gave its items back to the chat now, from [rects] on the screen. */
    fun fromFloating(rects: Map<String, ScreenRect>, now: Long) {
        floating = rects
        floatingAt = now
    }

    /** The floating window's items, if it gave them back within [withinMs] of [now]. */
    fun recentFloating(now: Long, withinMs: Long = 1_500L): Map<String, ScreenRect> =
        if (now - floatingAt > withinMs) emptyMap() else floating
}
