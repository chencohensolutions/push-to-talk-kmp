package com.chencohen.ptt.talk.live

import kotlin.math.max
import kotlin.math.min

/**
 * The hands-free call at the top of every screen (2026-12-08, hen; mocks docs/screens/mocks/handsfree-call/ mock4 and
 * mock5): who is in the call, the order of its tiles, the small pill or the video card, where the push-only pills go,
 * and the full call screen the card grows into. Pure rules, so the UI lab (androidApp/src/debug, docs/screens/ui-lab.md)
 * and later the real chat and floating window only draw them.
 *
 * - Two or more people hands-free in a chat are a call (groups too). One alone is not: a single pill, no handset, but
 *   the call's time already runs from their hands-free start; whoever joins joins that time ([started]; 2026-12-08,
 *   hen: "the time started on the first handsfree").
 * - Push is always voice; a camera only hands-free. Someone only holding Push is heard but not in the call: a small
 *   round pill of their own beside the call (under it when there is no room beside), no clock. It never moves the call.
 * - Voice only: a small pill, every face in it (theirs first in the order they joined, mine last) and ONE call time,
 *   centred, half over the header's bottom line.
 * - Any camera on: the pill grows down into a card hanging centred under the header, one row always: a video tile with
 *   a camera, a narrow face tile without; tiles shrink when the row is too wide, then three tiles and "+N".
 * - Full screen: the card grown to the whole screen (the group grid; one to one theirs big and mine small).
 *
 * All sizes are dp, frames are counted from the screen's top left in either language ([Screen.rtl] mirrors them).
 */
object CallCard {
    /** What one person does in the chat: nothing, holds Push (voice), hands-free on voice, hands-free with a camera. */
    enum class Way { OFF, PUSH, VOICE, VIDEO }

    /** One person in the chat, in [way] since [since] (ms; who joined first comes first). Mine: [mine]. */
    data class Person(val user: String, val way: Way, val since: Long, val mine: Boolean = false) {
        val handsFree: Boolean get() = way == Way.VOICE || way == Way.VIDEO
    }

    /** How the chat's live hands-free shows: nothing, one person alone ([SOLO]), the call's pill, the call's card. */
    enum class Kind { NONE, SOLO, PILL, CARD }

    /** One person in the call (or the one alone), as a tile: with a camera ([video]) or a face. */
    data class Tile(val user: String, val video: Boolean, val mine: Boolean)

    /** Who is shown how: the hands-free people in tile order ([tiles]) and the push-only ones ([pushers], by press). */
    data class Plan(val kind: Kind, val tiles: List<Tile>, val pushers: List<String>) {
        val call: Boolean get() = kind == Kind.PILL || kind == Kind.CARD
        val video: Boolean get() = tiles.any { it.video }
    }

    /**
     * The plan for [people]: the hands-free ones are the call when there are two or more (one alone is [Kind.SOLO]);
     * a card when any of them has a camera on. Tiles: the others in the order they went hands-free, mine last.
     */
    fun plan(people: List<Person>): Plan {
        val free = people.filter { it.handsFree }
        val ordered = free.filter { !it.mine }.sortedWith(compareBy({ it.since }, { it.user })) + free.filter { it.mine }
        val tiles = ordered.map { Tile(it.user, it.way == Way.VIDEO, it.mine) }
        val pushers = people.filter { it.way == Way.PUSH }.sortedWith(compareBy({ it.since }, { it.user })).map { it.user }
        val kind = when {
            tiles.isEmpty() -> Kind.NONE
            tiles.size == 1 -> Kind.SOLO
            tiles.any { it.video } -> Kind.CARD
            else -> Kind.PILL
        }
        return Plan(kind, tiles, pushers)
    }

    /**
     * When the call's time began: [previous] (what it was) while anyone is still hands-free, else the first hands-free
     * start among [people]; null when no one is. So the time starts with the first hands-free, alone, the second joins
     * it, and it goes on while any of them stays, also after the first has left.
     */
    fun started(previous: Long?, people: List<Person>): Long? {
        val free = people.filter { it.handsFree }
        if (free.isEmpty()) return null
        return previous ?: free.minOf { it.since }
    }

    // The card's sizes (mock 4 and 5).
    const val VIDEO_W = 84f
    const val VIDEO_H = 112f
    const val FACE_W = 56f
    /** The smallest a tile gets (72 x 96) before the row turns to three tiles and "+N". */
    const val MIN_SCALE = 96f / 112f
    const val GAP = 6f
    const val PAD = 6f
    const val CARD_CORNER = 18f
    const val TILE_CORNER = 12f
    /** Room kept free at each side of the screen. */
    const val MARGIN = 12f
    /** How far the card hangs under the header's line. */
    const val HANG = 6f
    /** The call time's chip on the card's bottom edge. */
    const val CHIP_W = 58f
    const val CHIP_H = 22f
    /** "+N": its narrow tile. */
    const val MORE_W = 44f

    // The pill's sizes.
    const val PILL_FACE = 30f
    const val PILL_GAP = 4f
    const val PILL_PAD = 5f
    /** The handset and the time beside the faces. */
    const val PILL_CLOCK_W = 54f
    /** The handset's part of it (the call's only; one alone has the time without it). */
    const val HANDSET_W = 15f
    val PILL_H: Float get() = PILL_FACE + 2 * PILL_PAD

    /** A push-only person's own round pill, and the room between it and the call. */
    const val PUSHER = 40f
    const val PUSHER_GAP = 8f

    /** Faces in the full screen's tiles at most this big. */
    const val FULL_FACE = 96f

    /** The card's row: the tiles shown ([shown]), how many are behind "+N" ([more]), and their [scale] (1: 84 x 112). */
    data class Row(val shown: List<Tile>, val more: Int, val scale: Float)

    private fun widthOf(t: Tile) = if (t.video) VIDEO_W else FACE_W

    private fun rowWidth(tiles: List<Tile>, more: Boolean, scale: Float): Float {
        val count = tiles.size + if (more) 1 else 0
        val w = tiles.sumOf { widthOf(it).toDouble() }.toFloat() + if (more) MORE_W else 0f
        return 2 * PAD + w * scale + GAP * (count - 1).coerceAtLeast(0)
    }

    /**
     * The card's one row in [room] dp: every tile at full size when it fits, else all smaller together down to
     * [MIN_SCALE]; past that three tiles (the first two others and mine last) and "+N" for the rest, as big as fits.
     */
    fun row(tiles: List<Tile>, room: Float): Row {
        if (tiles.isEmpty()) return Row(emptyList(), 0, 1f)
        val full = rowWidth(tiles, false, 1f)
        if (full <= room) return Row(tiles, 0, 1f)
        val fit = fitScale(tiles, false, room)
        if (fit >= MIN_SCALE || tiles.size <= 3) return Row(tiles, 0, max(fit, 0.1f))
        val mine = tiles.filter { it.mine }
        val shown = tiles.filter { !it.mine }.take(3 - mine.size) + mine
        val more = tiles.size - shown.size
        return Row(shown, more, min(1f, max(fitScale(shown, true, room), 0.1f)))
    }

    private fun fitScale(tiles: List<Tile>, more: Boolean, room: Float): Float {
        val fixed = rowWidth(tiles, more, 0f)
        val w = rowWidth(tiles, more, 1f) - fixed
        return (room - fixed) / w
    }

    /** The screen the call is placed on: its size, the status bar's height ([top]) and the header's line. */
    data class Screen(val width: Float, val height: Float, val top: Float, val headerBottom: Float, val rtl: Boolean = false)

    /** Where the call's time shows: nowhere, beside the faces in the pill, on the card's edge, under the full title. */
    enum class Clock { NONE, PILL, CARD, FULL }

    /**
     * Every frame of [plan] on [screen]: the grey [shell] (null: none) and its [corner], each hands-free person's
     * tile or face by user ([tiles]; video = 1 for a video tile, mark = 1 for a tile in a card or full screen, 0 for a
     * bare face in a pill), "+N" ([more], [moreCount]), the call time ([clock], [clockAt]) and each push-only person's
     * pill ([pushers]).
     */
    data class Placement(
        val shell: LiveRect?,
        val corner: Float,
        val tiles: Map<String, LiveRect>,
        val more: LiveRect?,
        val moreCount: Int,
        val clock: LiveRect?,
        val clockAt: Clock,
        val pushers: Map<String, LiveRect>,
        val full: Boolean = false,
        /** Full screen: who is in the voice strip (their names under their circles). */
        val strip: Set<String> = emptySet(),
    ) {
        /** Every frame, the shell's first, for a check that nothing sits past the screen. */
        val all: List<LiveRect> get() = listOfNotNull(shell, more, clock) + tiles.values + pushers.values
    }

    /** The voice pill's face count at most, the rest "+N". */
    private fun pillFaces(count: Int, room: Float): Int {
        var n = count
        while (n > 1 && pillWidth(n, n < count) > room) n--
        return n
    }

    private fun pillWidth(faces: Int, more: Boolean, clock: Boolean = true): Float {
        val n = faces + if (more) 1 else 0
        return 2 * PILL_PAD + n * PILL_FACE + (n - 1) * PILL_GAP + if (clock) PILL_CLOCK_W else PILL_CLOCK_W - HANDSET_W
    }

    /** [plan] placed on [screen]: at the top ([full] false) or grown into the full call screen. */
    fun place(plan: Plan, screen: Screen, full: Boolean = false): Placement {
        val placed = if (full && plan.call) placeFull(plan, screen) else placeTop(plan, screen)
        return if (screen.rtl) mirror(placed, screen.width) else placed
    }

    private fun placeTop(plan: Plan, screen: Screen): Placement {
        val room = screen.width - 2 * MARGIN
        val mid = screen.width / 2
        val tiles = LinkedHashMap<String, LiveRect>()
        var shell: LiveRect? = null
        var corner = 0f
        var more: LiveRect? = null
        var moreCount = 0
        var clock: LiveRect? = null
        var clockAt = Clock.NONE
        if (plan.video) {
            // The card: one row hanging under the header.
            val row = row(plan.tiles, room)
            val w = rowWidth(row.shown, row.more > 0, row.scale)
            val h = 2 * PAD + VIDEO_H * row.scale
            val card = LiveRect(mid - w / 2, screen.headerBottom + HANG, w, h, 0f)
            var x = card.x + PAD
            for (t in row.shown) {
                val tw = widthOf(t) * row.scale
                tiles[t.user] = LiveRect(x, card.y + PAD, tw, VIDEO_H * row.scale, if (t.video) 1f else 0f, 1f)
                x += tw + GAP
            }
            if (row.more > 0) {
                more = LiveRect(x, card.y + PAD, MORE_W * row.scale, VIDEO_H * row.scale, 0f, 1f)
                moreCount = row.more
            }
            shell = card
            corner = CARD_CORNER
            // The time from the first hands-free, alone too.
            clock = LiveRect(mid - CHIP_W / 2, card.bottom - CHIP_H / 2, CHIP_W, CHIP_H, 0f)
            clockAt = Clock.CARD
        } else if (plan.tiles.isNotEmpty()) {
            // The pill, half over the header's line; alone: a face, no handset.
            val faces = pillFaces(plan.tiles.size, room)
            val mine = plan.tiles.filter { it.mine }
            val shown = if (faces >= plan.tiles.size) plan.tiles else plan.tiles.filter { !it.mine }.take(faces - mine.size) + mine
            val extra = plan.tiles.size - shown.size
            val w = pillWidth(shown.size, extra > 0, plan.call)
            val pill = LiveRect(mid - w / 2, screen.headerBottom - PILL_H / 2, w, PILL_H, 0f)
            var x = pill.x + PILL_PAD
            for ((i, t) in shown.withIndex()) {
                // "+N" sits before mine, as in the card.
                if (extra > 0 && i == shown.size - mine.size) {
                    more = LiveRect(x, pill.y + PILL_PAD, PILL_FACE, PILL_FACE, 0f, 0f)
                    moreCount = extra
                    x += PILL_FACE + PILL_GAP
                }
                tiles[t.user] = LiveRect(x, pill.y + PILL_PAD, PILL_FACE, PILL_FACE, 0f, 0f)
                x += PILL_FACE + PILL_GAP
            }
            if (extra > 0 && more == null) {
                more = LiveRect(x, pill.y + PILL_PAD, PILL_FACE, PILL_FACE, 0f, 0f)
                moreCount = extra
                x += PILL_FACE + PILL_GAP
            }
            shell = pill
            corner = PILL_H / 2
            // The time beside the faces: the handset's room only in a call (it comes as the second joins).
            val clockW = if (plan.call) PILL_CLOCK_W else PILL_CLOCK_W - HANDSET_W
            clock = LiveRect(x - PILL_GAP + 4f, pill.y, clockW - 4f, PILL_H, 0f)
            clockAt = Clock.PILL
        }
        return Placement(shell, corner, tiles, more, moreCount, clock, clockAt, pushers(plan.pushers, shell, screen))
    }

    /**
     * The push-only pills: beside the call at its end side, in one line from it; under it (centred) when they don't
     * fit beside; with no call, centred where the pill would be.
     */
    fun pushers(users: List<String>, shell: LiveRect?, screen: Screen): Map<String, LiveRect> {
        if (users.isEmpty()) return emptyMap()
        val line = users.size * PUSHER + (users.size - 1) * PUSHER_GAP
        val out = LinkedHashMap<String, LiveRect>()
        fun lineAt(x0: Float, y: Float) = users.forEachIndexed { i, u -> out[u] = LiveRect(x0 + i * (PUSHER + PUSHER_GAP), y, PUSHER, PUSHER, 0f) }
        when {
            shell == null -> lineAt(screen.width / 2 - line / 2, screen.headerBottom - PUSHER / 2)
            shell.x + shell.w + PUSHER_GAP + line <= screen.width - MARGIN -> {
                // Beside: level with a pill, at the top of a card.
                val y = if (shell.h <= PILL_H + 1f) shell.y + shell.h / 2 - PUSHER / 2 else shell.y + PAD
                lineAt(shell.x + shell.w + PUSHER_GAP, y)
            }
            // Under it, clear of the time's chip on the card's edge.
            else -> lineAt(screen.width / 2 - line / 2, shell.bottom + CHIP_H / 2 + PUSHER_GAP)
        }
        return out
    }

    /** The full call screen's frames: the title's room at the top and the buttons' at the bottom. */
    const val FULL_TITLE = 64f
    const val FULL_BUTTONS = 150f
    const val SMALL_W = 104f
    const val SMALL_H = 140f

    /** The full screen's voice strip: its circles, smaller when they don't fit, the gap before push-only people. */
    const val STRIP_FACE = 44f
    const val STRIP_FACE_MIN = 36f
    const val STRIP_GAP = 10f
    const val STRIP_PUSH_GAP = 12f
    /** The room under a strip circle for its name. */
    const val STRIP_NAME = 18f
    /** The room between the videos' bottom edge and the strip's circles. */
    const val STRIP_EDGE = 10f
    /** The voice-only call screen's big faces: two side by side, three or more in a centred wrap. */
    const val BIG_FACE_TWO = 120f
    const val BIG_FACE = 96f
    const val BIG_GAP = 28f

    /**
     * The voice strip (2026-12-08, hen: "on full screen, don't show handsfree audio the same real estate as video"): the
     * call's people without a camera ([voices], in call order) and then, [STRIP_PUSH_GAP] further, the push-only ones
     * ([pushers]), in one centred row of [STRIP_FACE] circles, [STRIP_FACE_MIN] when that doesn't fit in [width], then
     * the last voices behind "+N" (mine kept last). Null when both are empty.
     */
    fun strip(voices: List<Tile>, pushers: List<String>, width: Float, y: Float): Strip? {
        if (voices.isEmpty() && pushers.isEmpty()) return null
        val room = width - 2 * MARGIN
        fun span(faces: Int, more: Boolean, size: Float): Float {
            val n = faces + pushers.size + if (more) 1 else 0
            val gaps = (n - 1).coerceAtLeast(0) * STRIP_GAP + if (pushers.isNotEmpty() && faces + (if (more) 1 else 0) > 0) STRIP_PUSH_GAP - STRIP_GAP else 0f
            return n * size + gaps
        }
        var size = STRIP_FACE
        var shown = voices
        if (span(voices.size, false, size) > room) size = STRIP_FACE_MIN
        if (span(voices.size, false, size) > room) {
            val mine = voices.filter { it.mine }
            var keep = voices.size - 1
            while (keep > mine.size && span(keep, true, size) > room) keep--
            shown = voices.filter { !it.mine }.take(keep - mine.size) + mine
        }
        val more = voices.size - shown.size
        val total = span(shown.size, more > 0, size)
        var x = width / 2 - total / 2
        val faces = LinkedHashMap<String, LiveRect>()
        var moreRect: LiveRect? = null
        shown.forEachIndexed { i, t ->
            if (more > 0 && t.mine && i == shown.size - 1) {
                moreRect = LiveRect(x, y, size, size, 0f, 0f); x += size + STRIP_GAP
            }
            faces[t.user] = LiveRect(x, y, size, size, 0f, 0f); x += size + STRIP_GAP
        }
        if (more > 0 && moreRect == null) { moreRect = LiveRect(x, y, size, size, 0f, 0f); x += size + STRIP_GAP }
        if (pushers.isNotEmpty() && (shown.isNotEmpty() || more > 0)) x += STRIP_PUSH_GAP - STRIP_GAP
        val push = LinkedHashMap<String, LiveRect>()
        pushers.forEach { u -> push[u] = LiveRect(x, y, size, size, 0f, 0f); x += size + STRIP_GAP }
        return Strip(faces, moreRect, more, push, size)
    }

    /** The voice strip's frames: the voices' circles, "+N", the push-only circles, and the circles' [size]. */
    data class Strip(val faces: Map<String, LiveRect>, val more: LiveRect?, val moreCount: Int, val pushers: Map<String, LiveRect>, val size: Float)

    /**
     * The full call screen (2026-12-08, hen): the grid is for cameras only, each video tile sharing all the room (one:
     * the whole screen; two: two halves; three or four: the group grid), mine the small window while my camera is on
     * and one or two other videos show (with three others, mine is in the grid). Everyone without a camera, and then whoever only holds Push, is in the voice strip just
     * above the buttons. No camera at all: the faces big and centred, no strip (push-only people still in it).
     */
    private fun placeFull(plan: Plan, screen: Screen): Placement {
        val w = screen.width
        val h = screen.height
        val top = screen.top + FULL_TITLE
        val buttons = h - FULL_BUTTONS
        val tiles = LinkedHashMap<String, LiveRect>()
        val videos = plan.tiles.filter { it.video }
        val voices = plan.tiles.filter { !it.video }
        var more: LiveRect? = null
        var moreCount = 0
        var pushers: Map<String, LiveRect> = emptyMap()
        val strip = mutableSetOf<String>()
        if (videos.isEmpty()) {
            // A voice call: big faces in the middle.
            val size = if (voices.size <= 2) BIG_FACE_TWO else BIG_FACE
            val cols = if (voices.size <= 2) voices.size else min(3, ((w - 2 * MARGIN + BIG_GAP) / (size + BIG_GAP)).toInt().coerceAtLeast(1))
            val rows = (voices.size + cols - 1) / cols
            val blockH = rows * size + (rows - 1) * BIG_GAP
            val y0 = top + (buttons - top) / 2 - blockH / 2 - 24f
            voices.forEachIndexed { i, t ->
                val r = i / cols
                val inRow = if (r == rows - 1) voices.size - r * cols else cols
                val x0 = w / 2 - (inRow * size + (inRow - 1) * BIG_GAP) / 2
                tiles[t.user] = LiveRect(x0 + (i % cols) * (size + BIG_GAP), y0 + r * (size + BIG_GAP), size, size, 0f, 0f)
            }
            strip(emptyList(), plan.pushers, w, buttons - STRIP_FACE - STRIP_NAME - 8f)?.let { pushers = it.pushers }
        } else {
            val s = strip(voices, plan.pushers, w, buttons - STRIP_FACE - STRIP_NAME - 8f)
            val stripTop = s?.let { buttons - it.size - STRIP_NAME - 8f } ?: buttons
            s?.let {
                tiles.putAll(it.faces); strip += it.faces.keys
                more = it.more; moreCount = it.moreCount; pushers = it.pushers
            }
            val mine = videos.firstOrNull { it.mine }
            // Mine is the small window beside one or two other videos; with three or more it takes its place in the grid.
            val small = mine != null && videos.size in 2..3
            val grid = if (small) videos.filter { !it.mine } else videos
            fun put(t: Tile, r: LiveRect) { tiles[t.user] = r.copy(video = 1f, mark = 1f) }
            // With a voice strip the videos end above it, so its faces sit on the videos' edge and never cover one
            // (2026-12-08, hen: "it is distracting to cover a video with the voices faces").
            val floor = if (s != null) stripTop - STRIP_EDGE else h
            when (grid.size) {
                1 -> put(grid[0], LiveRect(0f, 0f, w, floor, 0f))
                2 -> grid.forEachIndexed { i, t -> put(t, LiveRect(0f, i * floor / 2, w, floor / 2, 0f)) }
                else -> {
                    val cols = 2
                    val rows = (grid.size + 1) / 2
                    val bottom = if (s != null) stripTop - STRIP_EDGE else buttons - GAP
                    val cellW = (w - 2 * MARGIN - GAP) / cols
                    val cellH = (bottom - top - GAP * (rows - 1)) / rows
                    grid.forEachIndexed { i, t ->
                        val r = i / cols
                        val inRow = if (r == rows - 1) grid.size - r * cols else cols
                        val x0 = MARGIN + (w - 2 * MARGIN - (inRow * cellW + (inRow - 1) * GAP)) / 2
                        put(t, LiveRect(x0 + (i % cols) * (cellW + GAP), top + r * (cellH + GAP), cellW, cellH, 0f))
                    }
                }
            }
            if (small) put(mine!!, LiveRect(w - MARGIN - SMALL_W, stripTop - SMALL_H - MARGIN, SMALL_W, SMALL_H, 0f))
        }
        val clock = LiveRect(w / 2 - 40f, screen.top + 34f, 80f, 20f, 0f)
        return Placement(LiveRect(0f, 0f, w, h, 0f), 0f, tiles, more, moreCount, clock, Clock.FULL, pushers, full = true, strip = strip)
    }

    /** How big a face is drawn in [r]: the frame itself for a bare face, else inside its tile, at most [FULL_FACE]. */
    fun faceSize(r: LiveRect): Float {
        val bare = min(r.w, r.h)
        val inTile = min(min(r.w - 12f, r.h * 0.45f), FULL_FACE).coerceAtLeast(0f)
        return bare + (inTile - bare) * r.mark
    }

    /**
     * The call ended for me (Hang up; the call-ended feel, CallEnded): the shell narrows to a pill round my face at the
     * call's centre with a crossed microphone where the time was ([Placement.clock], [Clock.PILL]); the others' tiles
     * slide out sideways away from it, each as far as it is wide ([gone]). Null when I wasn't in [last].
     */
    fun ended(last: Placement, me: String, screen: Screen): Ended? {
        val shell = last.shell ?: return null
        if (me !in last.tiles) return null
        val w = 2 * PILL_PAD + PILL_FACE + PILL_GAP + PILL_FACE * 0.6f
        val mid = shell.centreX
        val y = if (last.full) screen.headerBottom - PILL_H / 2 else min(shell.y, screen.headerBottom - PILL_H / 2)
        val pill = LiveRect(mid - w / 2, y, w, PILL_H, 0f)
        val face = LiveRect(pill.x + PILL_PAD, pill.y + PILL_PAD, PILL_FACE, PILL_FACE, 0f, 0f)
        val mark = LiveRect(face.x + PILL_FACE + PILL_GAP, pill.y + PILL_PAD + PILL_FACE * 0.2f, PILL_FACE * 0.6f, PILL_FACE * 0.6f, 0f)
        val gone = last.tiles.filterKeys { it != me }.mapValues { (_, r) -> EndedVideo.away(r, face).copy(video = r.video, mark = r.mark) }
        return Ended(pill, face, mark, gone)
    }

    /** The call-ended pill: its [shell], my [face], the crossed microphone ([mark]), and where the others went. */
    data class Ended(val shell: LiveRect, val face: LiveRect, val mark: LiveRect, val gone: Map<String, LiveRect>) {
        /** [CallEnded.SHOW_MS] later: the pill leaves up past the screen's top edge. */
        fun away(): Ended {
            val dy = -(shell.bottom + 8f)
            fun up(r: LiveRect) = r.copy(y = r.y + dy)
            return Ended(up(shell), up(face), up(mark), gone)
        }
    }

    private fun mirror(p: Placement, width: Float): Placement {
        fun m(r: LiveRect) = r.copy(x = width - r.x - r.w)
        return p.copy(
            shell = p.shell?.let(::m), tiles = p.tiles.mapValues { m(it.value) }, more = p.more?.let(::m),
            clock = p.clock?.let(::m), pushers = p.pushers.mapValues { m(it.value) },
        )
    }
}
