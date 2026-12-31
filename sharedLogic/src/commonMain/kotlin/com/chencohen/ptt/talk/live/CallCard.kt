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
 *   centred, hanging just under the header as the card does (2026-12-09, hen).
 * - Any camera on: the pill grows down into a card hanging centred under the header, one row always: a video tile with
 *   a camera, a narrow face tile without; tiles shrink when the row is too wide, then three tiles and "+N".
 * - The ear switch ([Placement.ear]; 2026-12-31, hen; EarListen): at the pill's end after a thin line, on the card
 *   beside the time's chip; in full screen it is one of the bar's buttons.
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

    // The pill's sizes (the faces 34, were 30: 2026-12-10, hen: "make the faces in the pill a little bigger").
    const val PILL_FACE = 34f
    const val PILL_GAP = 4f
    const val PILL_PAD = 5f
    /** The handset and the time beside the faces. */
    const val PILL_CLOCK_W = 54f
    /** The handset's part of it (the call's only; one alone has the time without it). */
    const val HANDSET_W = 15f
    val PILL_H: Float get() = PILL_FACE + 2 * PILL_PAD

    /** The ear switch: its circle in the pill (as big as a face), and on the card's edge beside the time. */
    const val EAR = 34f
    const val EAR_CARD = 28f
    /** The thin line before it in the pill, and the room at each side of the line. */
    const val EAR_LINE_W = 1f
    const val EAR_LINE_H = 20f
    const val EAR_GAP = 4f
    /** What it all takes of the pill. */
    const val EAR_ROOM = EAR_GAP + EAR_LINE_W + EAR_GAP + EAR

    /** A push-only person's own round pill, and the room between it and the call. */
    const val PUSHER = 44f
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
    data class Screen(val width: Float, val height: Float, val top: Float, val headerBottom: Float, val rtl: Boolean = false, val bottom: Float = 0f) {
        /** Wider than high: full screen's bar stands on the right edge. */
        val landscape: Boolean get() = width > height
    }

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
        /**
         * In a header (placeInHeader): the round expand button, the far end's last item while a call is on
         * (2026-12-20, hen chose A of docs/screens/mocks/floating-full-screen; only on the pill, not on the videos:
         * "don't show the full screen button twice").
         */
        val expand: LiveRect? = null,
        /** Full screen: its one solid bar (shown, or just past its edge while the UI is hidden). */
        val bar: LiveRect? = null,
        /** Full screen: the voice faces' names under them (only while the UI shows). */
        val names: Boolean = false,
        /** Full screen: the videos' area (where my small window may be dragged). */
        val area: LiveRect? = null,
        /** In a header ([placeInHeader]): the videos' own grey card in the row under the header, the [shell] the pill. */
        val card: LiveRect? = null,
        /** The ear switch (EarListen; mark = 1 on a card's edge, on a ground of its own), and the thin line before it in a pill. */
        val ear: LiveRect? = null,
        val earLine: LiveRect? = null,
    ) {
        /** Every frame, the shell's first, for a check that nothing sits past the screen. */
        val all: List<LiveRect> get() = listOfNotNull(shell, card, more, clock, ear, earLine) + tiles.values + pushers.values
    }

    /**
     * The floating chat's header is one grey pill, the call in it (2026-12-20: hen chose C of
     * docs/screens/mocks/floating-header-call, then A, "the header is the pill"). Its first line: [centreY]; the x of
     * the start face ([start]) and of the line's far end ([end]), measured from the line's start side (the drawing
     * turns them over in Hebrew); where the videos' part under the line starts ([rowTop]); and the one-to-one
     * chat's [contact] (null in a group), whose own face at the start takes their ring instead of a second face.
     */
    data class HeaderLine(val centreY: Float, val start: Float, val end: Float, val rowTop: Float, val contact: String? = null)

    /** The room under the videos, inside the pill grown into a card. */
    const val HEADER_ROW_PAD = 6f

    /** Between the name (or the unread pill) and the far end's time and faces. */
    const val HEADER_GAP = 8f

    /** The one-to-one contact's own tile when they are hands-free on voice: their face at the start takes the ring. */
    fun headerContact(plan: Plan, contact: String?): Tile? =
        contact?.let { c -> plan.tiles.firstOrNull { it.user == c && !it.video } }

    /** The ringed faces at the line's far end: everyone hands-free on voice but the contact at the start. */
    fun headerFaces(plan: Plan, contact: String? = null): List<Tile> = plan.tiles.filter { !it.video && it.user != contact }

    /** Who shows by a tile under the line: the call's people on camera (not also a face). */
    fun headerVideos(plan: Plan): List<Tile> = plan.tiles.filter { it.video }

    /** The status word ("· connected", "· typing…") shows beside the name only while nobody is hands-free. */
    fun headerStatus(plan: Plan): Boolean = plan.tiles.isEmpty()

    private fun clockWidth(plan: Plan) = if (plan.call) PILL_CLOCK_W else PILL_CLOCK_W - HANDSET_W

    /** How many far-end faces fit in [room] beside the time, the rest "+N" (the call pill's own rule). */
    private fun endFaces(count: Int, clock: Float, room: Float): Int {
        var n = count
        fun w(k: Int, more: Boolean) = clock + (k + if (more) 1 else 0) * (PILL_FACE + PILL_GAP)
        while (n > 1 && w(n, n < count) > room) n--
        return n
    }

    /**
     * [plan] in the header pill ([HeaderLine]): the contact's ringed face at the start (one to one, on voice); at the
     * far end the time, then the other voice faces in their rings (others first, "+N", mine last); the push-only
     * people's round pills before them; the videos in one row under the line, centred, today's tile rules, with
     * [card] their part of the pill. [shell] is the far end's tap target (the pill's own grey: unseen on it). [room]
     * is what the far end may take of the line. [ear]: the call has the ear switch, after the faces and its thin line,
     * before the expand button. Not mirrored for Hebrew: the drawing turns it over.
     */
    /** The header's expand button: its circle and its gap to the faces. */
    const val EXPAND = 30f
    const val EXPAND_GAP = 8f

    fun placeInHeader(plan: Plan, screen: Screen, header: HeaderLine, room: Float = (header.end - header.start) / 2, ear: Boolean = false): Placement {
        val earOn = ear && plan.call
        var earAt: LiveRect? = null
        var earLine: LiveRect? = null
        val tiles = LinkedHashMap<String, LiveRect>()
        var expand: LiveRect? = null
        var more: LiveRect? = null
        var moreCount = 0
        var shell: LiveRect? = null
        var clock: LiveRect? = null
        var card: LiveRect? = null
        headerContact(plan, header.contact)?.let { c ->
            tiles[c.user] = LiveRect(header.start, header.centreY - PILL_FACE / 2, PILL_FACE, PILL_FACE, 0f, 0f)
        }
        if (plan.tiles.isNotEmpty()) {
            val faces = headerFaces(plan, header.contact)
            val clockW = clockWidth(plan)
            // The expand button is the far end's last item, always there while the call is: the faces give way first.
            val buttons = header.end - EXPAND - EXPAND_GAP
            // The switch before it, as big as it, its line after the last face.
            val earRoom = if (earOn) EAR_LINE_W + EAR_GAP + EXPAND else 0f
            val far = buttons - earRoom
            if (earOn) {
                earLine = LiveRect(far, header.centreY - EAR_LINE_H / 2, EAR_LINE_W, EAR_LINE_H, 0f)
                earAt = LiveRect(buttons - EXPAND, header.centreY - EXPAND / 2, EXPAND, EXPAND, 0f, 0f)
            }
            expand = LiveRect(header.end - EXPAND, header.centreY - EXPAND / 2, EXPAND, EXPAND, 0f)
            val n = if (faces.isEmpty()) 0 else endFaces(faces.size, clockW, room - EXPAND - EXPAND_GAP - earRoom)
            val mine = faces.filter { it.mine }
            val listed = if (n >= faces.size) faces else faces.filter { !it.mine }.take((n - mine.size).coerceAtLeast(0)) + mine
            val extra = faces.size - listed.size
            val count = listed.size + if (extra > 0) 1 else 0
            val w = clockW + count * (PILL_FACE + PILL_GAP)
            var x = far - w
            val top = header.centreY - PILL_H / 2
            // The time's frame as in the call pill (its width less 4: the handset shows by how much wider it is).
            clock = LiveRect(x, top, clockW - 4f, PILL_H, 0f)
            shell = LiveRect(x - PILL_PAD, top, header.end - x + 2 * PILL_PAD, PILL_H, 0f)
            x += clockW + PILL_GAP
            for ((i, t) in listed.withIndex()) {
                if (extra > 0 && i == listed.size - mine.size) {
                    more = LiveRect(x, header.centreY - PILL_FACE / 2, PILL_FACE, PILL_FACE, 0f, 0f)
                    moreCount = extra
                    x += PILL_FACE + PILL_GAP
                }
                tiles[t.user] = LiveRect(x, header.centreY - PILL_FACE / 2, PILL_FACE, PILL_FACE, 0f, 0f)
                x += PILL_FACE + PILL_GAP
            }
            if (extra > 0 && more == null) {
                more = LiveRect(x, header.centreY - PILL_FACE / 2, PILL_FACE, PILL_FACE, 0f, 0f)
                moreCount = extra
            }
            val videos = headerVideos(plan)
            if (videos.isNotEmpty()) {
                val row = row(videos, header.end - header.start)
                val cw = rowWidth(row.shown, row.more > 0, row.scale)
                val ch = 2 * PAD + VIDEO_H * row.scale
                val mid = (header.start + header.end) / 2
                val c = LiveRect(mid - cw / 2, header.rowTop, cw, ch, 0f)
                var vx = c.x + PAD
                for (t in row.shown) {
                    val tw = widthOf(t) * row.scale
                    tiles[t.user] = LiveRect(vx, c.y + PAD, tw, VIDEO_H * row.scale, 1f, 1f)
                    vx += tw + GAP
                }
                if (row.more > 0) {
                    // The tiles' "+N" (the faces' one, if any, already took the far end's).
                    if (more == null) { more = LiveRect(vx, c.y + PAD, MORE_W * row.scale, VIDEO_H * row.scale, 0f, 1f); moreCount = row.more }
                }
                card = c
            }
        }
        // Push-only people: their own round pills on the line, before the far end (or at it with nobody hands-free).
        val pushers = LinkedHashMap<String, LiveRect>()
        var px = shell?.x?.minus(PUSHER_GAP) ?: header.end
        for (u in plan.pushers.reversed()) {
            px -= PUSHER
            pushers[u] = LiveRect(px, header.centreY - PUSHER / 2, PUSHER, PUSHER, 0f)
            px -= PUSHER_GAP
        }
        return Placement(
            shell, PILL_H / 2, tiles, more, moreCount, clock, if (clock != null) Clock.PILL else Clock.NONE,
            plan.pushers.associateWith { pushers.getValue(it) }, card = card, expand = expand, ear = earAt, earLine = earLine,
        )
    }

    /** What the far end takes of the header's line (0: nothing hands-free or pushing), from the start of its first item. */
    fun headerEnd(placed: Placement, header: HeaderLine): Float {
        val items = listOfNotNull(placed.shell) + placed.pushers.values
        return if (items.isEmpty()) 0f else header.end - items.minOf { it.x }
    }

    /** How far the pill grows down for the videos (0: none): their part and the room under it. */
    fun headerRow(placed: Placement): Float = placed.card?.let { it.h + HEADER_ROW_PAD } ?: 0f

    /** The voice pill's face count at most, the rest "+N". */
    private fun pillFaces(count: Int, room: Float, ear: Boolean): Int {
        var n = count
        while (n > 1 && pillWidth(n, n < count, ear = ear) > room) n--
        return n
    }

    private fun pillWidth(faces: Int, more: Boolean, clock: Boolean = true, ear: Boolean = false): Float {
        val n = faces + if (more) 1 else 0
        return (if (ear) EAR_ROOM else 0f) + 2 * PILL_PAD + n * PILL_FACE + (n - 1) * PILL_GAP + if (clock) PILL_CLOCK_W else PILL_CLOCK_W - HANDSET_W
    }

    /**
     * [plan] placed on [screen]: at the top ([full] false) or grown into the full call screen. [ear]: the call has the
     * ear switch (EarListen.Out.switchIn), which only a call of two or more shows.
     */
    fun place(
        plan: Plan, screen: Screen, full: Boolean = false, ui: Boolean = true, mine: Pair<Float, Float>? = null, allowAlone: Boolean = false,
        ear: Boolean = false,
    ): Placement {
        // Full screen is for a call; once open, it stays while anyone (me too) is still hands-free in it (the call's
        // other side left, or opened on my own run from the floating window), and with nobody it is its bar alone.
        val placed = if (full && (plan.call || allowAlone)) placeFull(plan, screen, ui, mine) else placeTop(plan, screen, ear && plan.call)
        return if (screen.rtl) mirror(placed, screen.width) else placed
    }

    private fun placeTop(plan: Plan, screen: Screen, ear: Boolean): Placement {
        var earAt: LiveRect? = null
        var earLine: LiveRect? = null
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
            // The ear switch right after it, the two centred together.
            val chipX = mid - (CHIP_W + if (ear) GAP + EAR_CARD else 0f) / 2
            clock = LiveRect(chipX, card.bottom - CHIP_H / 2, CHIP_W, CHIP_H, 0f)
            if (ear) earAt = LiveRect(chipX + CHIP_W + GAP, card.bottom - EAR_CARD / 2, EAR_CARD, EAR_CARD, 0f, 1f)
            clockAt = Clock.CARD
        } else if (plan.tiles.isNotEmpty()) {
            // The pill hangs just under the header like the card (2026-12-09, hen), so it grows into the card from
            // its top edge; alone: a face, no handset.
            val faces = pillFaces(plan.tiles.size, room, ear)
            val mine = plan.tiles.filter { it.mine }
            val shown = if (faces >= plan.tiles.size) plan.tiles else plan.tiles.filter { !it.mine }.take(faces - mine.size) + mine
            val extra = plan.tiles.size - shown.size
            val w = pillWidth(shown.size, extra > 0, plan.call, ear)
            val pill = LiveRect(mid - w / 2, screen.headerBottom + HANG, w, PILL_H, 0f)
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
            if (ear) {
                // Its round end is the pill's own.
                val at = pill.x + w - PILL_PAD - EAR
                earAt = LiveRect(at, pill.y + PILL_PAD, EAR, EAR, 0f, 0f)
                earLine = LiveRect(at - EAR_GAP - EAR_LINE_W, pill.y + (PILL_H - EAR_LINE_H) / 2, EAR_LINE_W, EAR_LINE_H, 0f)
            }
            clockAt = Clock.PILL
        }
        return Placement(shell, corner, tiles, more, moreCount, clock, clockAt, pushers(plan.pushers, shell, screen), ear = earAt, earLine = earLine)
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
            shell == null -> lineAt(screen.width / 2 - line / 2, screen.headerBottom + HANG + PILL_H / 2 - PUSHER / 2)
            shell.x + shell.w + PUSHER_GAP + line <= screen.width - MARGIN -> {
                // Beside: level with a pill, at the top of a card.
                val y = if (shell.h <= PILL_H + 1f) shell.y + shell.h / 2 - PUSHER / 2 else shell.y + PAD
                lineAt(shell.x + shell.w + PUSHER_GAP, y)
            }
            // Under it, clear of the time's chip on the card's edge and the ear switch beside it.
            else -> lineAt(screen.width / 2 - line / 2, shell.bottom + CHIP_H / 2 + PUSHER_GAP)
        }
        return out
    }

    /** The small faces of who in a group can't hear my push (ChatLive.unheard), under the call: at most this many, then "+N". */
    const val UNHEARD_MAX = 4
    const val UNHEARD_FACE = 26f
    const val UNHEARD_GAP = 4f
    const val UNHEARD_MORE_W = 24f

    /**
     * Their row's frame for [count] of them: centred under my face or pill ([me]), below everything of [placed] (the
     * time's chip on the card's edge too), kept inside the screen's margins.
     */
    fun unheardRow(placed: Placement, me: LiveRect, count: Int, screen: Screen): LiveRect {
        val items = min(count, UNHEARD_MAX)
        val w = items * UNHEARD_FACE + (items - 1).coerceAtLeast(0) * UNHEARD_GAP + if (count > UNHEARD_MAX) UNHEARD_GAP + UNHEARD_MORE_W else 0f
        val bottom = (listOfNotNull(placed.shell, placed.clock, placed.ear) + placed.pushers.values).maxOfOrNull { it.bottom } ?: me.bottom
        val x = (me.centreX - w / 2).coerceIn(MARGIN, (screen.width - MARGIN - w).coerceAtLeast(MARGIN))
        return LiveRect(x, bottom + UNHEARD_GAP, w, UNHEARD_FACE, 0f)
    }

    /**
     * The full call screen (2026-12-08, hen: "make videos take as much screen space as possible, the UI should be
     * togglable by tap, when UI hidden the voices' faces are at the bottom on portrait and on the right on landscape;
     * the UI is a bar, not floating"):
     * - ONE solid bar holds every control: along the bottom in portrait ([BAR] plus the navigation room), upright
     *   along the right edge in landscape (physical right, also in Hebrew). Hidden, it waits just past its edge.
     * - The voice faces (the call's people without a camera, then whoever only holds Push) are a slim band on the
     *   videos' side of the bar: [BAND_FACE] with names while the UI shows, [BAND_FACE_HIDDEN] without once hidden.
     * - The videos take everything else, edge to edge with a [SEAM]: the split (rows x columns) that gives the
     *   biggest tiles closest to a camera's 3:4. My camera is always the small window ([smallWindow], the card's tile
     *   size, dragged anywhere). No other camera: the faces big in the middle.
     */
    const val BAR = 72f
    const val SEAM = 2f
    /** My own video in full screen: always the small window, the card's video tile's size (2026-12-08, hen). */
    const val SMALL_W = VIDEO_W
    const val SMALL_H = VIDEO_H
    /** The room it keeps from the video area's edges wherever it is dragged. */
    const val SMALL_INSET = 8f

    /**
     * My small window in [area] at [at]: where it was left, as a fraction (0..1 across, 0..1 down) of the room it can
     * move in, so it keeps its relative place when the area changes (the bar, the band, a rotation); null: the
     * corner away from the bar (top end in portrait, top left in landscape). Always inside, [SMALL_INSET] from edges.
     */
    fun smallWindow(area: LiveRect, at: Pair<Float, Float>?, landscape: Boolean): LiveRect {
        val f = at ?: ((if (landscape) 0f else 1f) to 0f)
        val roomW = (area.w - 2 * SMALL_INSET - SMALL_W).coerceAtLeast(0f)
        val roomH = (area.h - 2 * SMALL_INSET - SMALL_H).coerceAtLeast(0f)
        return LiveRect(area.x + SMALL_INSET + roomW * f.first.coerceIn(0f, 1f), area.y + SMALL_INSET + roomH * f.second.coerceIn(0f, 1f), SMALL_W, SMALL_H, 1f, 1f)
    }

    /** Where a small window dragged to [x], [y] (its top left) is left: the fraction [smallWindow] takes, clamped. */
    fun smallFraction(area: LiveRect, x: Float, y: Float): Pair<Float, Float> {
        val roomW = area.w - 2 * SMALL_INSET - SMALL_W
        val roomH = area.h - 2 * SMALL_INSET - SMALL_H
        val fx = if (roomW <= 0f) 0f else ((x - area.x - SMALL_INSET) / roomW).coerceIn(0f, 1f)
        val fy = if (roomH <= 0f) 0f else ((y - area.y - SMALL_INSET) / roomH).coerceIn(0f, 1f)
        return fx to fy
    }
    /** The band's faces with the UI, and once it is hidden. */
    const val BAND_FACE = 44f
    const val BAND_FACE_HIDDEN = 32f
    const val BAND_PAD = 8f
    const val STRIP_FACE_MIN = 36f
    const val STRIP_GAP = 10f
    const val STRIP_PUSH_GAP = 12f
    /** The room under a band face for its name. */
    const val STRIP_NAME = 18f
    /** The voice-only call screen's big faces: two side by side, three or more in a centred wrap. */
    const val BIG_FACE_TWO = 120f
    const val BIG_FACE = 96f
    const val BIG_GAP = 28f
    /** A phone camera's picture, width over height: what the tiles' split is chosen for. */
    const val CAMERA_SHAPE = 3f / 4f

    /** The band's thickness for faces of [size] ([names] under them in a row). */
    fun bandThickness(size: Float, names: Boolean, vertical: Boolean): Float =
        size + 2 * BAND_PAD + if (names && !vertical) STRIP_NAME else 0f

    /**
     * The voice faces along a band: the call's people without a camera ([voices], in call order) and then,
     * [STRIP_PUSH_GAP] further, the push-only ones ([pushers]), centred along [length] from [start], their other
     * coordinate [cross]; down a column when [vertical]. [size] each, [STRIP_FACE_MIN] when they don't fit (never
     * bigger than asked), then the last voices behind "+N" (mine kept last). Null when both are empty.
     */
    fun strip(
        voices: List<Tile>, pushers: List<String>, start: Float, length: Float, cross: Float,
        size: Float = BAND_FACE, names: Boolean = true, vertical: Boolean = false,
    ): Strip? {
        if (voices.isEmpty() && pushers.isEmpty()) return null
        val room = length - 2 * MARGIN
        fun span(faces: Int, more: Boolean, sz: Float): Float {
            val n = faces + pushers.size + if (more) 1 else 0
            val unit = sz + if (vertical && names) STRIP_NAME else 0f
            val gaps = (n - 1).coerceAtLeast(0) * STRIP_GAP + if (pushers.isNotEmpty() && faces + (if (more) 1 else 0) > 0) STRIP_PUSH_GAP - STRIP_GAP else 0f
            return n * unit + gaps
        }
        var sz = size
        var shown = voices
        if (span(voices.size, false, sz) > room) sz = min(size, STRIP_FACE_MIN)
        if (span(voices.size, false, sz) > room) {
            val mine = voices.filter { it.mine }
            var keep = voices.size - 1
            while (keep > mine.size && span(keep, true, sz) > room) keep--
            shown = voices.filter { !it.mine }.take(keep - mine.size) + mine
        }
        val more = voices.size - shown.size
        val step = sz + (if (vertical && names) STRIP_NAME else 0f) + STRIP_GAP
        var a = start + length / 2 - span(shown.size, more > 0, sz) / 2
        fun at(): LiveRect = if (vertical) LiveRect(cross, a, sz, sz, 0f, 0f) else LiveRect(a, cross, sz, sz, 0f, 0f)
        val faces = LinkedHashMap<String, LiveRect>()
        var moreRect: LiveRect? = null
        shown.forEachIndexed { i, t ->
            if (more > 0 && t.mine && i == shown.size - 1) { moreRect = at(); a += step }
            faces[t.user] = at(); a += step
        }
        if (more > 0 && moreRect == null) { moreRect = at(); a += step }
        if (pushers.isNotEmpty() && (shown.isNotEmpty() || more > 0)) a += STRIP_PUSH_GAP - STRIP_GAP
        val push = LinkedHashMap<String, LiveRect>()
        pushers.forEach { u -> push[u] = at(); a += step }
        return Strip(faces, moreRect, more, push, sz)
    }

    /** The voice band's frames: the voices' faces, "+N", the push-only faces, and the faces' [size]. */
    data class Strip(val faces: Map<String, LiveRect>, val more: LiveRect?, val moreCount: Int, val pushers: Map<String, LiveRect>, val size: Float)

    /**
     * [count] equal tiles in [area], [SEAM] apart: the rows x columns whose tiles are biggest once a camera's
     * picture ([CAMERA_SHAPE]) is cropped to them: area times how close the tile's shape is to it. A last row with
     * fewer tiles is centred. Two in portrait: one over the other; two in landscape: side by side.
     */
    fun grid(count: Int, area: LiveRect): List<LiveRect> {
        if (count <= 0) return emptyList()
        var best = 1
        var bestScore = -1f
        for (cols in 1..count) {
            val rows = (count + cols - 1) / cols
            val w = (area.w - SEAM * (cols - 1)) / cols
            val h = (area.h - SEAM * (rows - 1)) / rows
            if (w <= 0f || h <= 0f) continue
            val shape = w / h
            val fit = min(shape / CAMERA_SHAPE, CAMERA_SHAPE / shape)
            val score = w * h * fit
            if (score > bestScore + 0.01f) { best = cols; bestScore = score }
        }
        val cols = best
        val rows = (count + cols - 1) / cols
        val w = (area.w - SEAM * (cols - 1)) / cols
        val h = (area.h - SEAM * (rows - 1)) / rows
        return (0 until count).map { i ->
            val r = i / cols
            val inRow = if (r == rows - 1) count - r * cols else cols
            val x0 = area.x + (area.w - (inRow * w + (inRow - 1) * SEAM)) / 2
            LiveRect(x0 + (i % cols) * (w + SEAM), area.y + r * (h + SEAM), w, h, 0f)
        }
    }

    private fun placeFull(plan: Plan, screen: Screen, ui: Boolean, at: Pair<Float, Float>?): Placement {
        val w = screen.width
        val h = screen.height
        val land = screen.landscape
        // The bar, and the edge it leaves the screen at.
        val barH = BAR + screen.bottom
        val bar = when {
            land -> LiveRect(if (ui) w - BAR else w, 0f, BAR, h, 0f)
            else -> LiveRect(0f, if (ui) h - barH else h, w, barH, 0f)
        }
        val edge = if (land) bar.x else bar.y
        val videos = plan.tiles.filter { it.video }
        // The band is for voices beside someone else's video; with no other camera they are the big faces.
        val voices = if (videos.none { !it.mine }) emptyList() else plan.tiles.filter { !it.video }
        // The faces' band on the videos' side of the bar.
        val faceSize = if (ui) BAND_FACE else BAND_FACE_HIDDEN
        val banded = voices.isNotEmpty() || plan.pushers.isNotEmpty()
        val band = if (banded) bandThickness(faceSize, ui, land) else 0f
        val s = if (!banded) null else if (land) {
            strip(voices, plan.pushers, 0f, h, edge - band + BAND_PAD, faceSize, ui, vertical = true)
        } else {
            strip(voices, plan.pushers, 0f, w, edge - band + BAND_PAD, faceSize, ui, vertical = false)
        }
        val area = if (land) LiveRect(0f, 0f, edge - band, h, 0f) else LiveRect(0f, 0f, w, edge - band, 0f)
        val tiles = LinkedHashMap<String, LiveRect>()
        val strip = mutableSetOf<String>()
        s?.let { tiles.putAll(it.faces); strip += it.faces.keys }
        val mine = videos.firstOrNull { it.mine }
        val others = videos.filter { !it.mine }
        if (others.isEmpty()) {
            // No one else's camera: the faces big in the middle of the area (mine among them unless my camera is on).
            val faces = plan.tiles.filter { it != mine }
            val size = if (faces.size <= 2) BIG_FACE_TWO else BIG_FACE
            val cols = if (faces.size <= 2) faces.size.coerceAtLeast(1) else min(3, ((area.w - 2 * MARGIN + BIG_GAP) / (size + BIG_GAP)).toInt().coerceAtLeast(1))
            val rows = (faces.size + cols - 1) / cols
            val blockH = rows * size + (rows - 1) * BIG_GAP
            val y0 = area.y + area.h / 2 - blockH / 2
            faces.forEachIndexed { i, t ->
                val r = i / cols
                val inRow = if (r == rows - 1) faces.size - r * cols else cols
                val x0 = area.x + area.w / 2 - (inRow * size + (inRow - 1) * BIG_GAP) / 2
                tiles[t.user] = LiveRect(x0 + (i % cols) * (size + BIG_GAP), y0 + r * (size + BIG_GAP), size, size, 0f, 0f)
            }
        } else {
            grid(others.size, area).forEachIndexed { i, r -> tiles[others[i].user] = r.copy(video = 1f, mark = 1f) }
        }
        // My camera: always the small window over the others, where I left it.
        if (mine != null) tiles[mine.user] = smallWindow(area, at, land)
        // The time in the bar: under the chat's name in portrait (starting where the name starts: the row's 12 dp,
        // the 40 dp chevron, 10 dp, the name's 2 dp), under the chevron in landscape.
        val clock = if (land) LiveRect(bar.x + 4f, bar.y + 64f, BAR - 8f, 18f, 0f) else LiveRect(bar.x + 64f, bar.y + 38f, 72f, 18f, 0f)
        return Placement(
            LiveRect(0f, 0f, w, h, 0f), 0f, tiles, s?.more, s?.moreCount ?: 0, clock, Clock.FULL, s?.pushers ?: emptyMap(),
            full = true, strip = strip, bar = bar, names = ui, area = area,
        )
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
        val y = if (last.full) screen.headerBottom + HANG else min(shell.y, screen.headerBottom + HANG)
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
            shell = p.shell?.let(::m), card = p.card?.let(::m), tiles = p.tiles.mapValues { m(it.value) }, more = p.more?.let(::m),
            clock = p.clock?.let(::m), ear = p.ear?.let(::m), earLine = p.earLine?.let(::m), pushers = p.pushers.mapValues { m(it.value) },
        )
    }
}
