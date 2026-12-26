package com.chencohen.ptt.ui.contacts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.chencohen.ptt.messaging.BoxRect
import com.chencohen.ptt.messaging.ReplyBox
import com.chencohen.ptt.messaging.ReplyBoxMotion
import com.chencohen.ptt.messaging.SentBox
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget

/**
 * The in-place writing box on this screen (2026-12-02, hen): the shared [ReplyBox] (which phase it is in) with the one
 * progress [p] every part of the move reads ([ReplyBoxMotion]), and where its parts are laid out. The screen only
 * renders: the composer's seat ([composerSeat]), the box's seat in its tray ([BoxSeat], [boxGrow]) and the travelling
 * box ([ReplyBoxFlight]) each read the phase and the progress while they are measured and placed, so they move in the
 * same frame. Places are read from the layout itself as the travelling box is placed (never a rectangle kept from an
 * earlier frame), in the screen's own left-to-right pixels, so nothing flips in Hebrew.
 */
internal class ReplyBoxUi {
    var box by mutableStateOf(ReplyBox())
        private set

    /** The box's field has the focus (PageReplyBox): what is written in it shows live there only while it has. */
    var hasFocus by mutableStateOf(false)

    /** The progress of the phase's move, 0 to 1, eased (driven by the screen's one effect). */
    var p: Float
        get() = drive?.invoke() ?: progress
        set(value) { progress = value }
    private var progress by mutableFloatStateOf(0f)

    /**
     * What the progress is read from while it follows the keyboard's own animation frame by frame (Send, 2026-12-02,
     * hen: "can you get the keyboard animation and adjust to it?"): read where it is drawn and laid out, so every part
     * moves in the very frame the keyboard does. Null: [progress], driven by the screen's own ease.
     */
    var drive by mutableStateOf<(() -> Float)?>(null)

    /** Cancelling: the travel back has started (before it, the keyboard drops and the box loses its focus where it stands). */
    var flying by mutableStateOf(false)

    /** The box that last went back: its slot has no height until its row is gone from the list. */
    private var cancelled by mutableStateOf<String?>(null)

    /** Each frame while the box travels, so it is placed again when only the list moved (the keyboard, a scroll). */
    var tick by mutableLongStateOf(0L)

    /** Draws the chat's box where a tray holds its chip (its key). */
    var content: @Composable (String) -> Unit = {}

    /** The main writing bubble, the box's seat in its tray, the box's bubble there, and its reply's chip. */
    var composer: LayoutCoordinates? = null
    /** The main writing box is the pill (ComposeBubble's `pill`), its words starting [homeLead] further in: how the travelling box looks at home. */
    var homePill = false
    var homeLead = 0.dp
    var seat: LayoutCoordinates? = null
    var bubble: LayoutCoordinates? = null
    var chip: LayoutCoordinates? = null

    /** The time its reply's chip shows beside its words (null: none there), so the box turning into it leaves room for it from the start. */
    var chipTime by mutableStateOf<String?>(null)

    /** The travelling box's last place on Send (window pixels) and its progress then, for the frame log. */
    var lastFlight: Pair<BoxRect, Float>? = null

    /** The reply's chip's place now (window pixels), for the frame log. */
    fun chipRect(): BoxRect? = chip?.takeIf { it.isAttached }?.let { c -> val at = c.localToWindow(Offset.Zero); BoxRect(at.x, at.y, c.size.width.toFloat(), c.size.height.toFloat()) }

    /** The width its reply's chip gives its words, as the chip laid them out (0: not laid out yet). */
    var chipWordsWidth by mutableIntStateOf(0)

    /**
     * How far its reply's chip has gone from my words on their way to the reply the server took (0 to 1, the chip's own
     * eased change as the reply lands): the box turns into the chip as it looks in that very frame, so a reply that lands
     * during the move is part of the move and one that lands after it changes the chip itself (hen, 16:33: "update the
     * status from server while the animation").
     */
    var chipLook by mutableStateOf<() -> Float>({ 0f })

    /** How filled its reply's chip is once landed (BubbleLook.fill): 0 an outline (not on every phone yet), 1 filled. */
    var chipFill by mutableStateOf<() -> Float>({ 1f })

    /** The last ask the box took the focus for ([ReplyBox.asks]): a box scrolled out of the list and back is not focused again by itself. */
    var focusedAsk = -1

    /** Where the box's bubble was on the screen (in the window's pixels) when it was sent: the turn into the chip starts there. */
    private var sentFrom: BoxRect? = null

    /** The box's width when it was sent (its field's room is this less its sides and its Send button). */
    val sentWidth: Float get() = sentFrom?.width ?: 0f

    /**
     * Where the rows the box is in stand on the screen (window pixels), as last laid out ([boxShift]): the chat's, the
     * bottom edge of its rows (they stand on it); the message page's, the top of its content.
     */
    internal val edges = HashMap<ReplyBox.Place, Float>()
    internal val tops = HashMap<ReplyBox.Place, Float>()
    private var edgeFrom = 0f

    private fun edge(): Float? = edges[box.place]

    /** How far [place]'s rows, standing at [now], are drawn from where they are laid out ([ReplyBoxMotion.listShift]): on Send, from where they were to where they end. */
    fun listShift(place: ReplyBox.Place, now: Float): Float {
        if (box.place != place) return 0f
        // An opening that keeps its start laid out: drawn going up to where its end will be laid out (openRise).
        if (phase == ReplyBox.Phase.Opening && ReplyBoxMotion.opensHeld(place)) return ReplyBoxMotion.openShift(p, openRise())
        // Just opened: drawn where the opening left them while the end's layout settles (openEdge).
        if (phase == ReplyBox.Phase.Open) return openEdge?.let { it - now } ?: 0f
        return ReplyBoxMotion.listShift(phase, p, edgeFrom, now)
    }

    /** How far up the chat's rows end when the box has opened ([ReplyBoxMotion.openRise]), from what is laid out now; the screen's. */
    var openRiseNow: () -> Float = { 0f }

    /**
     * The rise this opening goes to, kept as its progress starts ([keepRise]): the keyboard's whole height is known as it
     * starts up, and one that starts only after the box set off without it doesn't change where the move is going
     * half-way (it is followed as it comes, once the box is open).
     */
    private var riseKept by mutableStateOf<Float?>(null)
    fun keepRise() { riseKept = openRiseNow() }
    fun openRise(): Float = riseKept ?: openRiseNow()

    /** The keyboard's inset now (the screen's), and what it was as this box was asked for: the room an opening keeps laid out. */
    var keyboardNow: () -> Int = { 0 }
    var keyboardFrom = 0
        private set

    /** The main writing box's seat's height as last measured, whole (what the bottom gives up when the box has left it). */
    var composerSeatHeight = 0
        internal set

    /** How far the chat's rows are drawn from where they are laid out now (what floats over them by the bottom moves the same). */
    fun chatShift(): Float = edges[ReplyBox.Place.Chat]?.let { listShift(ReplyBox.Place.Chat, it) } ?: 0f

    val phase: ReplyBox.Phase get() = box.phase
    val key: String? get() = box.key

    fun ask(id: String, item: String, place: ReplyBox.Place) {
        val was = box
        box = box.ask(id, item, place)
        if (was.phase == ReplyBox.Phase.Closed && box.phase == ReplyBox.Phase.Opening) { fresh(); edgeFrom = edge() ?: 0f; keyboardFrom = keyboardNow() }
        if (box.phase == ReplyBox.Phase.Cancelling && was.phase != ReplyBox.Phase.Cancelling) { edgeFrom = edgeDrawn(); openEdge = null; keepOpenAt() }
    }

    /**
     * The box has arrived: the end is laid out in this frame (the keyboard's room, no composer room, the button row
     * folded). That takes a frame or two to settle (the bottom's new height reaches the list a frame after it is
     * measured), so until it has ([openSettled], then [openRelease]) the rows are drawn where the opening left them
     * ([openEdge]: their edge on the screen then), each layout in place, as Send's and going back's are.
     */
    fun arrived() {
        if (box.phase == ReplyBox.Phase.Opening && ReplyBoxMotion.opensHeld(box.place)) openEdge = edge()?.let { it - openRise() }
        box = box.arrived()
    }

    private var openEdge by mutableStateOf<Float?>(null)

    /** The end of the opening is laid out where its rows were drawn (or there is nothing to wait for). */
    fun openSettled(): Boolean = openEdge?.let { to -> edge()?.let { kotlin.math.abs(it - to) < 0.75f } } ?: true

    fun openRelease() {
        sendLog { "open settled edge=${edge()} drawn=$openEdge" }
        openEdge = null
    }

    /** Where the rows are drawn now: a move that starts before an opening's end has settled starts from there. */
    private fun edgeDrawn(): Float = openEdge ?: edge() ?: 0f

    /** Going back: where the rows stand now is where the list is drawn from ([listShift]) as its end is laid out at once. */
    fun cancel() {
        val was = box.phase
        box = box.cancel()
        if (box.phase == ReplyBox.Phase.Cancelling && was != ReplyBox.Phase.Cancelling) { edgeFrom = edgeDrawn(); openEdge = null; keepOpenAt() }
    }

    /** Where the box stands on the screen (window pixels) as it starts back: the far end of its straight line home. */
    private var openAt: BoxRect? = null

    private fun keepOpenAt() {
        val b = bubble
        openAt = if (b != null && b.isAttached) b.localToWindow(Offset.Zero).let { BoxRect(it.x, it.y, b.size.width.toFloat(), b.size.height.toFloat()) } else null
    }

    /**
     * What the travelling box's straight line needs of the layout as it is this frame ([ReplyBoxMotion.ahead]): how much
     * height the box's seat ([seatLeft]) and what holds and grows around it ([growLeft]) still gain, the line of faces
     * under my last message (where it is, its height now and whole), and how much of the list's glide to the box is left.
     */
    internal var seatLeft = 0
    internal var growLeft = 0
    internal var facesAt: LayoutCoordinates? = null
    internal var facesNow = 0
    internal var facesFull = 0
    var glideLeft: () -> Float = { 0f }

    /** How far down the screen [what] (the box in its seat, its reply's chip) still goes before this move is over. */
    private fun ahead(what: LayoutCoordinates): Float {
        val place = box.place
        val now = edges[place] ?: return 0f
        val shiftNow = listShift(place, now)
        val shiftEnd = if (phase == ReplyBox.Phase.Opening && ReplyBoxMotion.opensHeld(place)) ReplyBoxMotion.openShift(1f, openRise()) else 0f
        // The faces' line counts where it stands under the box (its fold or its coming back moves what is over it).
        val f = facesAt?.takeIf { place == ReplyBox.Place.Chat && it.isAttached && what.isAttached && it.localToWindow(Offset.Zero).y >= what.localToWindow(Offset.Zero).y }
        val facesEnd = if (phase == ReplyBox.Phase.Sending) facesFull else 0
        return ReplyBoxMotion.ahead(shiftNow, shiftEnd, seatLeft + growLeft, if (f != null) facesNow else 0, if (f != null) facesEnd else 0, if (phase == ReplyBox.Phase.Opening) glideLeft() else 0f)
    }

    /** Send from the open box: the words it sent ([SentBox], its chip's key the box's); null when nothing was sent. */
    fun send(text: String, at: Long): SentBox? {
        val next = box.send(text, at)
        if (next.phase != ReplyBox.Phase.Sending || box.phase == ReplyBox.Phase.Sending) return null
        val b = bubble
        sentFrom = if (b != null && b.isAttached) {
            val at0 = b.localToWindow(Offset.Zero)
            BoxRect(at0.x, at0.y, b.size.width.toFloat(), b.size.height.toFloat())
        } else null
        edgeFrom = edgeDrawn()
        openEdge = null
        chip = null
        chipTime = null
        chipWordsWidth = 0
        chipLook = { 0f }
        chipFill = { 1f }
        p = 0f
        box = next
        return next.sent
    }

    fun settled() {
        val was = box
        box = box.settled()
        flying = false
        if (was.phase == ReplyBox.Phase.Cancelling) cancelled = was.key
        if (box.phase == ReplyBox.Phase.Opening) { fresh(); edgeFrom = edge() ?: 0f; keyboardFrom = keyboardNow() }
    }

    /** Gone with no move (its page closed). */
    fun drop() {
        box = box.dropped()
        flying = false
    }

    private fun fresh() {
        p = 0f
        flying = false
        seat = null
        bubble = null
        chip = null
        sentFrom = null
        openAt = null
        openEdge = null
        riseKept = null
        seatLeft = 0
        growLeft = 0
        glideLeft = { 0f }
    }

    /** How much of its height the slot of the box with [key] takes ([ReplyBoxMotion.slot]); others are whole. */
    fun growOf(key: String?): Float = when {
        key == null -> 1f
        key == cancelled -> 0f
        key == box.key -> ReplyBoxMotion.slot(phase, p)
        else -> 1f
    }

    /** Whether [key] is this box's, now or just gone back. */
    fun isMine(key: String?): Boolean = key != null && (key == box.key || key == cancelled)

    /** The box (now, or just gone back) whose later part at the chat's end is row [row]; null: not a part a box starts. */
    fun boxOfPart(row: String): String? {
        val now = box.key
        val gone = cancelled
        return when {
            now != null && com.chencohen.ptt.messaging.ChatRows.partOf(now) == row -> now
            gone != null && com.chencohen.ptt.messaging.ChatRows.partOf(gone) == row -> gone
            else -> null
        }
    }

    /** The box in its seat is the one seen and written in (else the travelling one is drawn, or nothing yet). */
    fun seated(): Boolean = phase == ReplyBox.Phase.Open || (phase == ReplyBox.Phase.Cancelling && !flying)

    /** The travelling box is drawn. */
    fun flies(): Boolean = phase == ReplyBox.Phase.Opening || phase == ReplyBox.Phase.Sending || (phase == ReplyBox.Phase.Cancelling && flying)

    /** Whether the reply's chip with [key] is hidden: the box is turning into it. */
    fun hides(key: String): Boolean = phase == ReplyBox.Phase.Sending && key == box.key

    /** Where the travelling box is now, in [root]'s pixels, from the layout as it is this frame. */
    fun frame(root: LayoutCoordinates): BoxRect? {
        if (!root.isAttached) return null
        val window = root.findRootCoordinates()
        fun rect(c: LayoutCoordinates?): BoxRect? {
            if (c == null || !c.isAttached || c.findRootCoordinates() != window) return null
            val at = root.localPositionOf(c, Offset.Zero)
            return BoxRect(at.x, at.y, c.size.width.toFloat(), c.size.height.toFloat())
        }
        if (phase == ReplyBox.Phase.Sending) {
            val sent = sentFrom?.let { f -> val at = root.windowToLocal(Offset(f.left, f.top)); BoxRect(at.x, at.y, f.width, f.height) }
            // One straight line from where the box stood to where its reply's chip will stand when the move is over (the
            // chip as laid out now, less what is left of the list's and its seat's own moves): it goes with the list, its
            // turn into the chip on top, every edge by the one progress (2026-12-02, hen 19:24).
            val c = chip
            val to = rect(c)
            if (sent != null && to != null && c != null) return ReplyBoxMotion.straight(p, sent, to.moved(0f, ahead(c)))
            // (Its chip not laid out yet: riding with the list.)
            return ReplyBoxMotion.sendFrame(p, sent, to, edgeFrom, edge() ?: edgeFrom)
        }
        fun window(r: BoxRect): BoxRect = root.windowToLocal(Offset(r.left, r.top)).let { BoxRect(it.x, it.y, r.width, r.height) }
        val home = rect(composer)
        val b = bubble
        // Going back: the same straight line home, from where the box stood as it started back.
        if (phase == ReplyBox.Phase.Cancelling) openAt?.let { return ReplyBoxMotion.straight(p, home, window(it)) }
        // The chat's opening: a straight line from the main box at rest to where the box in its seat will stand at the end
        // (as laid out now, less what is left of the rows' rise, the seat's growing, the faces' fold and the glide).
        if (phase == ReplyBox.Phase.Opening && ReplyBoxMotion.opensHeld(box.place) && b != null) rect(b)?.let { return ReplyBoxMotion.straight(p, home, it.moved(0f, ahead(b))) }
        // Opening and going back: between the main box where it rests (laid out there through both moves) and the box in
        // its seat, each where the layout has it this frame.
        return ReplyBoxMotion.frame(phase, p, home, rect(bubble), rect(chip))
    }
}

/** The screen's writing box, for what draws its seat, its chip and the composer. */
internal val LocalReplyBox = compositionLocalOf<ReplyBoxUi?> { null }

/**
 * Whether a chip stands where the box stood (its own seat in the tray it was written in; on the message page, its thread's
 * run): only that chip is what the box turns into. The same reply shows in other places too (the message's own tray and
 * its later part both have it), and those are not where the travelling box goes.
 */
internal val LocalBoxHome = compositionLocalOf { false }

/** Whether what is around a box's seat grows with it already (a tray of only the box, a later part it starts). */
internal val LocalBoxHeld = compositionLocalOf { false }

/**
 * Grows and shrinks with the box whose chip is [key] ([ReplyBoxUi.growOf]), clipped: what is in it keeps its top
 * ([fromBottom]: its bottom, for a part rising at the chat's end, so its box stays by the bottom edge).
 */
internal fun Modifier.boxGrow(ui: ReplyBoxUi, key: String?, fromBottom: Boolean = false): Modifier = this.clipToBounds().layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val h = (placeable.height * ui.growOf(key)).toInt()
    // What stands on top in it rises by what it still gains; what stands on its bottom (a part rising at the chat's end) doesn't.
    if (key != null && key == ui.key) ui.growLeft = if (fromBottom) 0 else placeable.height - h
    layout(placeable.width, h) { placeable.place(0, if (fromBottom) h - placeable.height else 0) }
}

/**
 * A chip's seat in a tray that the writing box takes part in: the box's own, which grows as it comes and shrinks as it
 * goes, and the chip of the words it sent, whose seat goes from the box's height to the chip's on Send
 * ([ReplyBoxMotion.seatHeight]). The same seat under the same key holds the box, then its sent words, then the reply.
 */
@Composable
internal fun BoxSeat(key: String, isBox: Boolean, home: Boolean = false, content: @Composable () -> Unit) {
    val ui = LocalReplyBox.current
    if (ui == null) { content(); return }
    val held = LocalBoxHeld.current
    val boxHeight = remember { intArrayOf(-1) }
    // This seat held the box itself: what stands in it next is the box's own chip.
    val hadBox = remember { booleanArrayOf(false) }
    if (isBox) hadBox[0] = true
    Box(
        Modifier.clipToBounds()
            .onPlaced { if (ui.key == key && isBox) ui.seat = it }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                if (isBox) boxHeight[0] = placeable.height
                val h = when {
                    !ui.isMine(key) -> placeable.height
                    ui.key != key -> 0
                    else -> ReplyBoxMotion.seatHeight(ui.phase, ui.p, isBox, held, boxHeight[0], placeable.height)
                }
                // What it still gains (loses, on Send) by the end of the move: the box's own seat as it opens, its reply's as it is sent.
                if (ui.key == key && (if (ui.phase == ReplyBox.Phase.Sending) !isBox && (hadBox[0] || home) else isBox)) ui.seatLeft = placeable.height - h
                layout(placeable.width, h) { placeable.place(0, 0) }
            },
    ) { CompositionLocalProvider(LocalBoxHome provides (hadBox[0] || home), content = content) }
}

/**
 * The main writing box's seat at the bottom: it gives up its room as the box goes into a thread and takes it again as
 * it comes back ([ReplyBoxMotion.composerRoom]), its bottom edge staying where it is; while the box is in the thread it
 * isn't there at all. Through the chat's opening it keeps its room (the start stays laid out until the box has arrived);
 * on Send and going back it is at rest at its place from the start, the keyboard uncovering it as it goes.
 */
internal fun Modifier.composerSeat(ui: ReplyBoxUi?): Modifier = if (ui == null) this else this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val phase = ui.phase
    ui.composerSeatHeight = placeable.height
    val h = (placeable.height * ReplyBoxMotion.composerRoom(phase, ui.box.place)).roundToInt()
    layout(placeable.width, h) {
        // What is in it shows by the move itself: the bubble not at all while the travelling box is it, the + fading
        // with the progress (ChatDraft.bubbleShown, sideShown).
        if (phase != ReplyBox.Phase.Open) placeable.place(0, h - placeable.height)
    }
}

/**
 * The travelling box, over the screen: the main writing bubble on its way into the thread and back, and on Send the
 * box turning into its reply's chip (its outline, fill, corners and size eased into the chip's, its words staying).
 * Placed by its left and top in the screen's own pixels as the layout is this frame.
 */
@Composable
internal fun ReplyBoxFlight(ui: ReplyBoxUi, words: String, modifier: Modifier = Modifier) {
    // Its own place on the screen is known before the box first travels, so the travelling box is there from the first frame.
    var root by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(modifier.fillMaxSize().zIndex(6f).onPlaced { root = it }) {
    if (!ui.flies()) return@Box
    LaunchedEffect(Unit) { while (true) withFrameNanos { ui.tick = it } }
    val sending = ui.phase == ReplyBox.Phase.Sending
    val sent = ui.box.sent?.text.orEmpty()
    Box(
        Modifier.fillMaxSize().layout { measurable, constraints ->
            val f = root?.let { ui.frame(it) }
            val placeable = measurable.measure(
                if (f == null) Constraints.fixed(0, 0) else Constraints.fixed(f.width.roundToInt().coerceAtLeast(0), f.height.roundToInt().coerceAtLeast(0)),
            )
            layout(constraints.maxWidth, constraints.maxHeight) {
                // Read again as it is placed: the list and the bottom were placed before it this frame.
                ui.tick
                val now = root?.let { ui.frame(it) }
                if (now == null) return@layout
                if (ui.phase == ReplyBox.Phase.Sending) ui.lastFlight = now.moved(root!!.localToWindow(Offset.Zero).x, root!!.localToWindow(Offset.Zero).y) to ui.p
                sendLog { val o = root!!.localToWindow(Offset.Zero); val b = ui.bubble?.takeIf { it.isAttached }?.localToWindow(Offset.Zero)?.y; "fly ${ui.phase} p=${ui.p} top=${now.top + o.y} left=${now.left + o.x} w=${now.width} h=${now.height} shift=${ui.chatShift()} bubble=$b chip=${ui.chipRect()?.top} seatLeft=${ui.seatLeft} growLeft=${ui.growLeft} faces=${ui.facesNow}/${ui.facesFull}" }
                placeable.place(now.left.roundToInt(), now.top.roundToInt())
            }
        },
    ) {
        if (!sending) {
            // On its way in it is already the box being written in (the keyboard is up for it: its outline and Send come as it
            // travels, as the box in its seat has them when it arrives); on its way home it rests.
            // Its look is the move's own too (the resting dashed line into the writing outline with its Send, and back),
            // by the one progress: on a clock of its own it changed while the box stood still waiting for the keyboard, and
            // going back it lost the outline in one frame (hen's recording of 19:05). With words in it, it is written in all along.
            val t = ui.p.coerceIn(0f, 1f)
            // Its shadow goes as it comes into the thread (the box in a thread has none) and is back as it comes home.
            ComposeBubble(text = words, editing = false, focus = remember { FocusRequester() }, startEditing = {}, change = {}, send = {}, modifier = Modifier.fillMaxSize(), lift = 1f - t, openBy = if (words.isEmpty()) t else null, pill = if (ui.homePill) 1f - t else 0f, lead = ui.homeLead * (1f - t))
        } else {
            // The box's look (the page's fill, the writing outline) into the look of my words on their way (the chip
            // before its reply lands: a faint fill, a thin line), which the chip then has.
            // The box's own fill: the page's, with the writing outline's faint tint over it.
            val fillFrom = LibraryColors.Writing.copy(alpha = 0.08f).compositeOver(LibraryColors.Background)
            // The chip's look in this frame (ThreadChipBody): on its way (a faint fill, a thin line) or landed (solid).
            val mine = LibraryColors.Mine
            val lineFrom = LibraryColors.Writing
            val wordsFrom = LibraryColors.OnBackground
            val theirLine = LibraryColors.TheirLine
            val onMine = LibraryColors.OnMine
            val mineLine = LibraryColors.MineLine
            // Landed, the chip is my bubble's look ([chipFill]): an outline until every phone has the reply, then filled.
            fun fillTo(s: Float) = ui.chipFill().coerceIn(0f, 1f).let { f -> mine.copy(alpha = mine.alpha * (0.5f * (1f - s) + s * f)) }
            fun lineTo(s: Float) = ui.chipFill().coerceIn(0f, 1f).let { f -> lerp(theirLine.copy(alpha = 0.5f * (1f - s)), mineLine, s * (1f - f)) }
            fun wordsTo(s: Float) = ui.chipFill().coerceIn(0f, 1f).let { f -> lerp(onMine.copy(alpha = 0.75f), lerp(wordsFrom, onMine, f), s) }
            Box(
                Modifier.fillMaxSize().drawBehind {
                    val t = ReplyBoxMotion.morph(ui.phase, ui.p)
                    val s = ui.chipLook().coerceIn(0f, 1f)
                    val fillTo = fillTo(s)
                    val lineTo = lineTo(s)
                    val r = (16f + t).dp.toPx()
                    drawRoundRect(lerp(fillFrom, fillTo, t), cornerRadius = CornerRadius(r))
                    drawRoundRect(lerp(lineFrom, lineTo, t), cornerRadius = CornerRadius(r), style = Stroke((1.5f - 0.5f * t).dp.toPx()))
                },
            ) {
                val t = ReplyBoxMotion.morph(ui.phase, ui.p)
                val time = ui.chipTime
                // Laid out as the chip lays them out (its row: the words, then its time 8 dp after them), the words' width
                // the chip's from the start: they land where they will sit with the time beside them, and the time fades in
                // in the same move (2026-12-02, hen: the time used to come at the end and push the words in one frame).
                val chip = ui.chip
                val chipWords = if (chip != null && chip.isAttached) chip.size.width else 0
                val rtlScreen = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
                val across = remember(sent, rtlScreen) { sentIsRtl(sent)?.let { it != rtlScreen } ?: false }
                val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                val timeWidth = remember(time) { if (time == null) 0 else measurer.measure(time, LibraryType.Tiny).size.width }
                // The words and the time laid out on their own, not in a row that fits them into the box: the time's room
                // came out of the box's own width, and words that fill the box broke in two at the first frame (hen's
                // recording of 16:54). The words get the width the chip itself gives them from the start (a pixel of
                // slack), the time stands 8 dp after them and fades in; what doesn't fit the box yet runs over its end,
                // where the Send button fades.
                androidx.compose.ui.layout.Layout(
                    content = {
                        Text(
                            sent, maxLines = 3, overflow = TextOverflow.Ellipsis, style = LibraryType.Message, color = lerp(wordsFrom, wordsTo(ui.chipLook().coerceIn(0f, 1f)), t),
                            modifier = Modifier.graphicsLayer {
                                // Words written the other way from the screen (English in Hebrew, Hebrew in English) stand on the
                                // field's far side, as the field lays them out: they travel from there to the chip's place in the
                                // same move (they jumped across the box at the tap: hen's recording of 16:30).
                                if (across) {
                                    val room = (ui.sentWidth - 66.dp.toPx() - size.width).coerceAtLeast(0f)
                                    translationX = (if (rtlScreen) -room else room) * (1f - ReplyBoxMotion.morph(ui.phase, ui.p))
                                }
                            },
                        )
                        if (time != null) Text(
                            time, style = LibraryType.Tiny, color = LibraryColors.OnMine.copy(alpha = 0.7f * t),
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    },
                    modifier = Modifier.align(Alignment.CenterStart).fillMaxWidth().padding(start = (14f - 2f * t).dp, end = (52f - 40f * t).dp),
                ) { measurables, constraints ->
                    val gap = 8.dp.roundToPx()
                    val most = when {
                        ui.chipWordsWidth > 0 -> ui.chipWordsWidth + 1
                        chipWords > 0 -> (chipWords - 24.dp.roundToPx() - (if (time != null) timeWidth + gap else 0)).coerceAtLeast(0)
                        else -> (constraints.maxWidth - (if (time != null) timeWidth + gap else 0)).coerceAtLeast(0)
                    }
                    val words = measurables[0].measure(Constraints(maxWidth = most.coerceAtLeast(1)))
                    val clock = measurables.getOrNull(1)?.measure(Constraints())
                    val h = maxOf(words.height, clock?.height ?: 0)
                    layout(constraints.maxWidth, h) {
                        // Bottom aligned, as the chip's row has them; placeRelative puts them from the start, each language its side.
                        words.placeRelative(0, h - words.height)
                        clock?.placeRelative(words.width + gap, h - clock.height)
                    }
                }
                // The box's new-line button (or Send, where Enter breaks the line), where the box has it, fading with the same progress (it used to vanish at the
                // Send, before anything moved: hen's recording of 16:26).
                Box(
                    Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).size(36.dp)
                        .graphicsLayer {
                            val m = ReplyBoxMotion.morph(ui.phase, ui.p)
                            alpha = 1f - m
                            scaleX = 1f - 0.3f * m
                            scaleY = 1f - 0.3f * m
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (rememberEnterSends()) androidx.compose.material3.Icon(com.chencohen.ptt.ui.style.LibraryIcons.NewLine, null, tint = LibraryColors.OnBackground, modifier = Modifier.size(22.dp))
                    else Box(Modifier.fillMaxSize().background(LibraryColors.Writing, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.Icon(com.chencohen.ptt.ui.style.LibraryIcons.ArrowUp, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
    }
}

/** What is in it has its box's seat held: it grows around the box itself ([LocalBoxHeld]). Always the same group, so a box inside keeps its state as [held] changes. */
@Composable
internal fun BoxHeld(held: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalBoxHeld provides held, content = content)
}

/** [onPlaced], for files that have a member of that name in scope. */
internal fun Modifier.onPlacedAt(placed: (LayoutCoordinates) -> Unit): Modifier = this.onPlaced(placed)

/**
 * Room for [px] pixels under this, taken as it is measured and placed (as padding(bottom) would, but read in the layout,
 * not while composing): what follows the floating bottom's height follows it frame by frame without being composed again.
 */
internal fun Modifier.roomBelow(px: () -> Int): Modifier = this.layout { measurable, constraints ->
    val room = px().coerceAtLeast(0)
    val placeable = measurable.measure(constraints.copy(minHeight = (constraints.minHeight - room).coerceAtLeast(0), maxHeight = if (constraints.hasBoundedHeight) (constraints.maxHeight - room).coerceAtLeast(0) else constraints.maxHeight))
    layout(placeable.width, placeable.height + room) { placeable.place(0, 0) }
}

/** A list's content padding whose bottom is read as the list is measured ([bottom]), so a change of it only measures the list again. */
internal class LiveRoom(
    private val side: androidx.compose.ui.unit.Dp,
    private val top: androidx.compose.ui.unit.Dp,
    /**
     * More room over the rows, read as the list measures: the call at the top hanging under the header (CallTopRoom).
     * Padding only: the rows scroll under the call, seen round it up to the header (2026-12-09, hen: no band behind it).
     */
    private val topMore: () -> androidx.compose.ui.unit.Dp = { 0.dp },
    private val bottom: () -> androidx.compose.ui.unit.Dp,
) : androidx.compose.foundation.layout.PaddingValues {
    override fun calculateLeftPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection) = side
    override fun calculateRightPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection) = side
    override fun calculateTopPadding() = top + topMore()
    override fun calculateBottomPadding() = bottom().also { last = it }

    /** The bottom as the list last measured it (what its rows stand on now). */
    var last: androidx.compose.ui.unit.Dp = 0.dp
        private set
}

/** How long the chat takes to follow the keyboard in a writing box's moves (2026-12-02, hen: "a bit slower and eased"). */
internal const val KEYBOARD_ROOM_MS = 350

/** How long the chat takes to follow a keyboard inset that jumps with no move of its own. */
internal const val KEYBOARD_JUMP_MS = 220

/**
 * The keyboard's room under the chat ([px], in the IME inset's pixels, navigation bar included). Normally the keyboard's
 * own inset, frame by frame (2026-11-24, hen). In a writing box's moves ([gentle]: the keyboard's move started while a box
 * was out) the chat follows it through its own eased move of [KEYBOARD_ROOM_MS] instead, never lower than the keyboard
 * itself: as the keyboard drops, the chat comes down after it, slower, and lands smoothly (the chat's own background fills
 * the room it leaves for a moment); as it rises, the chat is never under it.
 */
internal class KeyboardRoom(private val ime: androidx.compose.foundation.layout.WindowInsets, private val density: androidx.compose.ui.unit.Density) {
    val eased = androidx.compose.animation.core.Animatable(0f)
    var gentle by mutableStateOf(false)

    /**
     * The room a writing box's move lays out ([ReplyBoxMotion.keyboardRoom]; null: the keyboard's own): none on Send and
     * going back (their end, the list drawn from where it was, [ReplyBoxUi.listShift]), none through the chat's opening
     * (its start, the list drawn going up), the keyboard's whole height while the box is open.
     */
    var pin: () -> Int? = { null }

    /** Where the keyboard's move goes (its whole height as it opens, nothing as it goes). */
    var target: () -> Int = { 0 }

    fun raw(): Int = ime.getBottom(density).also { if (it > full) full = it }

    /** The keyboard's height when last open (its full height), kept after it is down. */
    var full = 0
        private set

    /**
     * The keyboard's inset jumped with no move of its own (hen's recording of 17:50: opened a second time, it stopped
     * 114 px short, then its last strip came in one frame, the chat with it): the chat goes there in a short eased move.
     */
    var jump by mutableStateOf(false)

    /**
     * A writing box's move is over: nothing of a follow started meanwhile keeps going after it (hen's recording of 18:48:
     * the eased follow of the keyboard, started as it began down, ran on past the move's end and the bottom dipped 17 px
     * and came back).
     */
    suspend fun settle() {
        gentle = false
        jump = false
        landed = target() == 0 && raw() > 0
        eased.snapTo(if (landed) 0f else raw().toFloat())
    }

    /**
     * The move that just ended took the keyboard as down while its last pixels were still going ([ReplyBoxMotion.LANDED]):
     * they give no room and fold nothing (hen's recording of 19:05: the button row lost 3 px for three frames after a box
     * went back, the chat with it, and came back). Until the keyboard is down, or on its way up again.
     */
    var landed by mutableStateOf(false)

    /** What [px] gave last, where a jump starts from. */
    var last = -1
        private set

    fun px(): Int {
        pin()?.let { return it }
        val r = raw()
        if (landed && target() == 0) return 0.also { last = 0 }
        return (if (jump) eased.value.roundToInt() else if (gentle) maxOf(r, eased.value.roundToInt()) else r).also { last = it }
    }
}

/** The chat's [KeyboardRoom]; [gentleNow]: whether a keyboard move starting now is a writing box's. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun rememberKeyboardRoom(gentleNow: () -> Boolean, pinNow: (KeyboardRoom) -> Int?): KeyboardRoom {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val ime = WindowInsets.ime
    val room = remember(density, ime) { KeyboardRoom(ime, density) }
    val target = WindowInsets.imeAnimationTarget.getBottom(density)
    val gentle = androidx.compose.runtime.rememberUpdatedState(gentleNow)
    val pinned = androidx.compose.runtime.rememberUpdatedState(pinNow)
    room.pin = { pinned.value(room) }
    val targetInsets = WindowInsets.imeAnimationTarget
    room.target = { targetInsets.getBottom(density) }
    val off = { pinned.value(room) != null }
    val jumpPx = with(density) { 40.dp.toPx() }
    LaunchedEffect(room) { androidx.compose.runtime.snapshotFlow { room.landed && (room.raw() == 0 || room.target() > 0) }.collect { if (it) room.landed = false } }
    LaunchedEffect(room, target) {
        if (!gentle.value() || off()) {
            room.gentle = false
            val from = room.last
            // Already there as its target changes, and far from where the chat was: a jump, not a move. Eased.
            if (!off() && from >= 0 && kotlin.math.abs(target - from) > jumpPx && room.raw() == target) {
                room.eased.snapTo(from.toFloat())
                room.jump = true
                try {
                    room.eased.animateTo(target.toFloat(), androidx.compose.animation.core.tween(KEYBOARD_JUMP_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                } finally {
                    room.jump = false
                }
                return@LaunchedEffect
            }
            room.jump = false
            room.eased.snapTo(target.toFloat())
            return@LaunchedEffect
        }
        // From where the chat is now (the keyboard's own place when it wasn't easing).
        if (!room.gentle) room.eased.snapTo(room.raw().toFloat())
        room.gentle = true
        room.eased.animateTo(target.toFloat(), androidx.compose.animation.core.tween(KEYBOARD_ROOM_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        // Back to the keyboard's own inset once it is where the eased move landed (a keyboard slower than the move is followed to its end).
        kotlinx.coroutines.withTimeoutOrNull(600) { androidx.compose.runtime.snapshotFlow { room.raw() }.first { it == target } }
        room.gentle = false
    }
    return room
}

/** Room for the keyboard under this ([KeyboardRoom.px]), less what [below] took already (the navigation bar), read as it is measured. */
internal fun Modifier.keyboardRoom(room: KeyboardRoom, below: androidx.compose.foundation.layout.WindowInsets): Modifier = this.layout { measurable, constraints ->
    val pad = (room.px() - below.getBottom(this)).coerceAtLeast(0)
    val placeable = measurable.measure(constraints.copy(minHeight = (constraints.minHeight - pad).coerceAtLeast(0), maxHeight = if (constraints.hasBoundedHeight) (constraints.maxHeight - pad).coerceAtLeast(0) else constraints.maxHeight))
    layout(placeable.width, placeable.height + pad) { placeable.place(0, 0) }
}

/**
 * Send's one move for [place]'s rows (2026-12-02, hen 15:44 and 16:19): they are laid out where they end and drawn from
 * where they were. Worked out as they are laid out, from what was just measured ([edge]: where the rows stand, given the
 * top of this on the screen and its measured height), so every layout of the end as it settles (the keyboard's room gone
 * one frame, the main box's height a frame later) is drawn in place in the same frame; a layer worked out only when the
 * progress changed was drawn with an old offset for those frames (the jump at the start of Send in hen's recording of 16:19).
 */
internal fun Modifier.boxShift(ui: ReplyBoxUi, place: ReplyBox.Place, edge: (top: Float, height: Int) -> Float): Modifier =
    this.onPlaced { ui.tops[place] = it.localToWindow(Offset.Zero).y }
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val now = edge(ui.tops[place] ?: 0f, placeable.height)
            if (ui.edges[place] != now) sendLog { "edge $place ${ui.edges[place]} -> $now h=${placeable.height} phase=${ui.phase} p=${ui.p}" }
            ui.edges[place] = now
            layout(placeable.width, placeable.height) {
                placeable.placeWithLayer(0, 0) { translationY = ui.listShift(place, now) }
            }
        }

/** Whether [text] reads right to left, by its first letter that has a direction; null: none has. */
internal fun sentIsRtl(text: String): Boolean? {
    for (c in text) {
        when (Character.getDirectionality(c)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
        }
    }
    return null
}

/** Send's moves, frame by frame, for checking on a phone: adb shell setprop log.tag.SendMove DEBUG (off otherwise). */
internal inline fun sendLog(line: () -> String) {
    if (android.util.Log.isLoggable(SEND_MOVE_TAG, android.util.Log.DEBUG)) android.util.Log.d(SEND_MOVE_TAG, line())
}

internal const val SEND_MOVE_TAG = "SendMove"
