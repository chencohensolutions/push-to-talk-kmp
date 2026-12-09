package com.chencohen.ptt.talk.live

import kotlin.math.abs
import kotlin.math.hypot

// The Push button's gesture in shared code (2026-11-30, refactor step 8's B13; docs/design.md, "One Push gesture").
// Every Push (the chat, the Talk tab, the floating chat, the floating bar, iOS) feeds its finger here (down, move,
// up, cancel, in dp from where it went down) and draws what it says; what the press does to my push's run is the
// shared store's (PushRuns): the gesture only says Down, Up, Lock, Urgent. Before, the chat (holdOrLock and its
// PushLock), the floating bar (touch) and iOS (hold only) each decided the targets, their thresholds and the release
// on their own; where they differed, the chat's way was kept.

/**
 * Where the Push gesture's targets lie from Push, on the screen (x to the right, y down), as unit directions: the lock
 * (hands-free video) along ([lockX], [lockY]), the side target (hands-free voice, or the urgent bell) along ([sideX],
 * [sideY]). [edge]: a move the other way from the lock swipes what Push sits on (the floating bar toward its edge).
 */
data class PushAxes(val lockX: Float, val lockY: Float, val sideX: Float, val sideY: Float, val edge: Boolean) {
    /** How far ([dx], [dy]) goes toward the lock. */
    fun lock(dx: Float, dy: Float): Float = dx * lockX + dy * lockY

    /** How far ([dx], [dy]) goes toward the side target. */
    fun side(dx: Float, dy: Float): Float = dx * sideX + dy * sideY

    companion object {
        /**
         * A screen's Push (the chat, the Talk tab, the floating chat, iOS): the lock above it, the side target on its
         * left on the screen in either language (2026-11-26, hen: a right thumb hides what is on the right).
         */
        val SCREEN = PushAxes(0f, -1f, -1f, 0f, false)

        /**
         * The floating bar's Push at [edge]: the lock toward the screen's inside, the side target in Chat's place
         * (left, or up when the bar stands upright on a side edge), and a move toward the bar's edge swipes the bar.
         */
        fun bar(edge: DockEdge): PushAxes {
            val side = if (edge.upright) 0f to -1f else -1f to 0f
            val inward = when (edge) {
                DockEdge.BOTTOM -> 0f to -1f
                DockEdge.TOP -> 0f to 1f
                DockEdge.LEFT -> 1f to 0f
                DockEdge.RIGHT -> -1f to 0f
            }
            return PushAxes(inward.first, inward.second, side.first, side.second, true)
        }
    }
}

/**
 * What a Push offers: where its targets are ([axes]), the side target ([sides]), the slide up to video ([video]), and
 * how far the finger goes to each ([sideDp], [lockDp]; they light where they are drawn).
 */
data class PushOffer(
    val axes: PushAxes,
    val sides: Boolean,
    val video: Boolean,
    val sideDp: Float = PushGesture.SIDE_DP,
    val lockDp: Float = PushGesture.LOCK_DP,
) {
    companion object {
        /** The chat, the Talk tab and the floating chat: everything. */
        val CHAT = PushOffer(PushAxes.SCREEN, true, true)

        /** iOS for now: hold, and the side target (no video push there yet). */
        val VOICE_ONLY = PushOffer(PushAxes.SCREEN, true, false)

        fun bar(edge: DockEdge): PushOffer = PushOffer(PushAxes.bar(edge), true, true)

        /**
         * Her face on the merged card at the top: the side target in Silence's place and the lock under the face are
         * nearer than the bar's, and light where they are ([MergedCard]).
         */
        val MERGED_TOP: PushOffer = bar(DockEdge.TOP).copy(sideDp = MergedCard.BUTTON_X, lockDp = MergedCard.LOCK_BELOW)
    }
}

/**
 * One press on Push, as a state machine over the finger. Not thread-safe: one surface's main thread feeds it.
 *
 * - **Down**: the press starts (the surface sends PushDown). A quick tap is nothing: let go within [TAP_MS] without
 *   reaching a target, [Step.Up] says `tap` (the store lets it go unsent by its own clock, PushRuns).
 * - **Hold**: the finger stays down; letting go sends ([Step.Up]).
 * - **Targets only take the press when the finger lets go on them** (2026-12-01, hen: "only when releasing the touch
 *   switch the state ... it need to be possible to drag the finger out of the button to abort"). Sliding onto one only
 *   lights it ([onTarget], [onLock], one buzz); sliding off it ([Step.Leave]) puts it out again, and letting go off any
 *   target is the plain hold's end.
 * - **The side target** ([SIDE_DP] toward it): [Step.Target] (one buzz); while someone can't hear ([down]'s and
 *   [hearing]'s `cantHear`) it is the red bell. Let go on it: [Step.Lock] VOICE, or URGENT (someone can't hear then).
 * - **The slide up** (more toward the lock than the side target, and not on the side target): past [WARM_DP]
 *   the camera warms ([Step.Warm]), at [LOCK_DP] the lock lights ([Step.LockTarget]); let go on it: hands-free video
 *   ([Step.Lock] VIDEO). Without the camera allowed, [Step.AskCamera] once per press and the press goes on held.
 * - **Toward the edge** (only where [PushAxes.edge]): past [EDGE_DP], more than sideways, before any target: the press
 *   is let go ([Step.Up]) and the finger swipes the bar from there ([Step.Swipe], [Step.SwipeEnd]).
 * - **Cancel** (the system took the touch): as a lift, but a swipe goes back. **Lost** (the screen went off): a held
 *   press is let go plainly, never hands-free.
 */
class PushGesture(private val offer: PushOffer) {
    enum class Phase {
        /** No finger on Push. */
        IDLE,

        /** Held: talking (on the side target or not). */
        HELD,

        /** Slid toward the bar's edge: the press is let go and the finger moves the bar. */
        SWIPING,
    }

    /** What the surface does now, in order. */
    sealed interface Step {
        /** The finger went down: PushDown. */
        data object Down : Step

        /** Let go: PushUp(send = true). [tap]: within [TAP_MS], no target (the store sends nothing). */
        data class Up(val tap: Boolean) : Step

        /** Hands-free from here: Lock(kind). */
        data class Lock(val kind: LockKind) : Step

        /** The side target was reached (one buzz); it takes the press only if the finger lets go on it. */
        data object Target : Step

        /** The lock (hands-free video) was reached (one buzz); it takes the press only if the finger lets go on it. */
        data object LockTarget : Step

        /** The finger left the target it was on, without letting go: nothing was taken. */
        data object Leave : Step

        /** The camera warms ([on]) as the slide up starts, or may cool (back down, let go). */
        data class Warm(val on: Boolean) : Step

        /** The lock was reached without the camera allowed: ask for it (once per press). */
        data object AskCamera : Step

        /** The bar follows the finger [dp] toward its edge. */
        data class Swipe(val dp: Float) : Step

        /** The swipe let go [dp] toward the edge ([cancelled]: the system took it, the bar goes back). */
        data class SwipeEnd(val dp: Float, val cancelled: Boolean) : Step
    }

    var phase: Phase = Phase.IDLE
        private set

    /** How far toward the lock the finger is (dp, never below 0). */
    var lift: Float = 0f
        private set

    /** How far toward the side target the finger is (dp, never below 0). */
    var side: Float = 0f
        private set

    /** The finger is on the side target now (letting go here hands-free voice, or the bell's). */
    var onTarget: Boolean = false
        private set

    /** The finger is on the lock now (letting go here is hands-free video). */
    var onLock: Boolean = false
        private set

    /** Letting go now would be urgent: on the bell. */
    val urgent: Boolean get() = onTarget && cantHear

    /** Someone can't hear now: the side target is the bell. */
    var cantHear: Boolean = false
        private set

    /** The camera is warming for the slide up. */
    var warm: Boolean = false
        private set

    private var downAt = 0L
    private var canVideo = false
    private var asked = false
    private var edge = 0f

    /** The side target is the red bell now (someone can't hear, or the press is urgent already). */
    val bell: Boolean get() = cantHear || urgent

    /** How near the lock the finger is, 0 to 1 (the target fills with it). */
    val toLock: Float get() = if (onLock) 1f else (lift / offer.lockDp).coerceIn(0f, 1f)

    /** How near the side target the finger is, 0 to 1; 1 once reached. */
    val toSide: Float get() = if (onTarget) 1f else (side / offer.sideDp).coerceIn(0f, 1f)

    /** The targets show (Push held, not locked). */
    val showsTargets: Boolean get() = phase == Phase.HELD

    /**
     * The finger went down on Push at [at] (ms); [cantHear]: someone in the chat can't hear now; [canVideo]: the
     * camera is allowed (the slide up locks; else it asks).
     */
    fun down(at: Long, cantHear: Boolean, canVideo: Boolean): List<Step> {
        reset()
        phase = Phase.HELD
        downAt = at
        this.cantHear = cantHear
        this.canVideo = canVideo
        return listOf(Step.Down)
    }

    /** The camera became allowed (or not) while held. */
    fun camera(allowed: Boolean) {
        canVideo = allowed
    }

    /**
     * Someone stopped hearing (or hears again) while Push is held: the target turns into the bell (and back); with
     * the thumb on it, letting go is urgent. Nothing is said until then.
     */
    fun hearing(cantHear: Boolean): List<Step> {
        this.cantHear = cantHear
        return emptyList()
    }

    /** The finger is [dx], [dy] dp from where it went down (the screen's x right, y down), at [at]. */
    fun move(dx: Float, dy: Float, at: Long): List<Step> {
        val axes = offer.axes
        val up = axes.lock(dx, dy)
        val sideways = if (offer.sides) axes.side(dx, dy) else 0f
        when (phase) {
            Phase.IDLE -> return emptyList()
            Phase.SWIPING -> {
                edge = -up
                return listOf(Step.Swipe(edge - EDGE_DP))
            }
            Phase.HELD -> Unit
        }
        val steps = ArrayList<Step>(3)
        // Toward the bar's edge, before any target: the press goes as it is (a tap's worth is nothing) and the
        // finger swipes the bar from here.
        if (axes.edge && !onTarget && -up > EDGE_DP && -up > abs(sideways)) {
            if (warm) steps += Step.Warm(false)
            warm = false
            steps += Step.Up(at - downAt < TAP_MS)
            phase = Phase.SWIPING
            edge = -up
            lift = 0f
            side = 0f
            steps += Step.Swipe(edge - EDGE_DP)
            return steps
        }
        lift = up.coerceAtLeast(0f)
        side = sideways.coerceAtLeast(0f)
        // Where the finger is now (nothing sticks: sliding off a target puts it out, 2026-12-01).
        val overSide = offer.sides && side >= offer.sideDp
        // Heading for the side target (more sideways than up), or on it: never the lock's video (2026-11-26, hen:
        // "when swiping to urgent stay the transmission on until pushing stop"; a thumb's arc reached the lock).
        val towardsSide = overSide || side > lift
        var overLock = false
        if (offer.video) {
            val warming = lift > WARM_DP && !towardsSide
            if (warming != warm) {
                warm = warming
                steps += Step.Warm(warming)
            }
            if (lift >= offer.lockDp && !towardsSide) {
                if (canVideo) overLock = true
                else if (!asked) {
                    asked = true
                    steps += Step.AskCamera
                }
            }
        }
        if ((onTarget && !overSide) || (onLock && !overLock)) steps += Step.Leave
        if (overSide && !onTarget) steps += Step.Target
        if (overLock && !onLock) steps += Step.LockTarget
        onTarget = overSide
        onLock = overLock
        return steps
    }

    /** The finger lifted at [at]. */
    fun up(at: Long): List<Step> = end(at, cancelled = false)

    /** The system took the touch away at [at] (the button left the screen, a parent took it): as a lift, a swipe goes back. */
    fun cancel(at: Long): List<Step> = end(at, cancelled = true)

    /**
     * The press is lost (the screen turned off or locked while held): a held press is let go as it is, never
     * hands-free (2026-11-27: a press left open stayed live until the server's 60 s limit). Hands-free goes on.
     */
    fun lost(): List<Step> {
        val steps = ArrayList<Step>(2)
        when (phase) {
            Phase.HELD -> {
                if (warm) steps += Step.Warm(false)
                steps += Step.Up(false)
            }
            Phase.SWIPING -> steps += Step.SwipeEnd(edge - EDGE_DP, true)
            Phase.IDLE -> Unit
        }
        reset()
        return steps
    }

    /** The surface let go of the press itself (it asked for the camera, a call came): back to rest, nothing said. */
    fun reset() {
        phase = Phase.IDLE
        lift = 0f
        side = 0f
        onTarget = false
        onLock = false
        warm = false
        asked = false
        edge = 0f
    }

    private fun end(at: Long, cancelled: Boolean): List<Step> {
        val steps = ArrayList<Step>(2)
        when (phase) {
            Phase.IDLE -> return emptyList()
            Phase.SWIPING -> steps += Step.SwipeEnd(edge - EDGE_DP, cancelled)
            Phase.HELD -> {
                // Let go on a target: only now the push goes hands-free until Stop (2026-11-26, hen), voice on the
                // microphone, urgent voice on the bell (as the target is at that moment), or video on the lock
                // (2026-12-01, hen: the state switches on release). Let go anywhere else: a plain hold's end.
                if (onLock) {
                    steps += Step.Lock(LockKind.VIDEO)
                    if (warm) steps += Step.Warm(false)
                } else {
                    if (warm) steps += Step.Warm(false)
                    steps += when {
                        onTarget && cantHear -> Step.Lock(LockKind.URGENT)
                        onTarget -> Step.Lock(LockKind.VOICE)
                        else -> Step.Up(at - downAt < TAP_MS)
                    }
                }
            }
        }
        reset()
        return steps
    }

    companion object {
        /** Toward the side target this far (dp): it is reached. */
        const val SIDE_DP = 72f

        /** Toward the lock this far (dp): hands-free video. */
        const val LOCK_DP = 72f

        /** Toward the lock past this (dp): the camera warms. */
        const val WARM_DP = 16f

        /** Toward the bar's edge past this (dp): the press goes, the bar is swiped. */
        const val EDGE_DP = 16f

        /** The tap rule's time, PushRuns' own: a press let go sooner sends nothing. */
        const val TAP_MS: Long = PushRuns.TAP_MS
    }
}

/**
 * The floating bar's own touches, beside Push's (notifications.md, "Moving the bar", "Folding"): a hold on its empty
 * part ([LONG_PRESS_MS]; not on a button) or a drag from anywhere but Push lifts it to move ([FloatDock.dragLifts]); a swipe toward its
 * edge folds it or sends it away ([FloatDock.drop]); folded, a tap or a swipe in brings it out; the grip (just past its
 * inside edge) lifts it at the first move. Distances in dp from where the finger went down, [slop] the platform's
 * touch slop in dp.
 */
class BarTouch(private val slop: Float) {
    enum class Mode {
        NONE,

        /** Down on the folded bar: a tap or a swipe in brings it out. */
        FOLDED,

        /** Down on the open bar, nothing decided yet (a tap, a hold, a drag or a swipe to come). */
        PRESSED,

        /** Lifted: it follows the finger. */
        LIFTED,

        /** Swiped toward its edge. */
        SWIPING,
    }

    sealed interface Step {
        /** Lift the bar to move it (a hold's buzz, the guide). */
        data object Lift : Step

        /** The lifted bar is [dx], [dy] dp from where it was lifted. */
        data class Move(val dx: Float, val dy: Float) : Step

        /** Let go of a lifted bar: it docks at the nearest edge ([cancelled]: back where it was). */
        data class DropMove(val cancelled: Boolean) : Step

        /** Bring the folded bar out. */
        data object Unfold : Step

        /** The bar follows the finger [dp] toward its edge. */
        data class Swipe(val dp: Float) : Step

        /** The swipe let go [dp] toward the edge (FloatDock.drop decides away, fold or back). */
        data class DropSwipe(val dp: Float, val cancelled: Boolean) : Step
    }

    var mode: Mode = Mode.NONE
        private set

    /**
     * The bar has the touch now (an Android parent intercepts it from its buttons): from the down for the grip and the
     * bar's empty part, which no button takes (a tap there does nothing, a drag moves the bar), else once lifted or swiped.
     */
    val takes: Boolean get() = mode == Mode.FOLDED || mode == Mode.LIFTED || mode == Mode.SWIPING ||
        (mode == Mode.PRESSED && (spot == BarSpot.GRIP || spot == BarSpot.EMPTY))

    /** Push has this touch (never from the grip or the empty part, never folded): the surface lets Push's own gesture see it. */
    val pushes: Boolean get() = mode != Mode.NONE && mode != Mode.FOLDED && spot == BarSpot.PUSH

    /** When a hold lifts the bar (ms; -1 none): the surface calls [time] then. */
    var longPressAt: Long = -1L
        private set

    private var edge = DockEdge.BOTTOM
    private var spot = BarSpot.EMPTY
    private var onPush = false
    private var grip = false
    private var far = false
    private var unfolded = false
    private var ox = 0f
    private var oy = 0f

    /**
     * Down at [at] on the bar at [edge]: [folded] (only its handle shows), [spot] (what is under the finger, [BarGrip.spot]:
     * Push has its own gesture, a button its click, the grip and the empty part are the bar's own: a hold or a drag
     * lifts it, a move toward its edge swipes it), [grip] (the unseen grip past its inside edge, which has no swipe),
     * [canLift] (not while Push is held or a call rings).
     */
    fun down(at: Long, edge: DockEdge, folded: Boolean, spot: BarSpot, grip: Boolean, canLift: Boolean) {
        this.edge = edge
        this.spot = if (folded) BarSpot.EMPTY else spot
        this.onPush = spot == BarSpot.PUSH
        this.grip = grip
        far = false
        unfolded = false
        ox = 0f
        oy = 0f
        mode = if (folded) Mode.FOLDED else Mode.PRESSED
        // A hold lifts the bar only from its own empty part: a button pressed a little long (Hang up, Stop, Chat) is
        // that button's press, and the bar stays exactly where it is (2026-12-09, hen: "when I push the red button on
        // floating layout the bar get moved slightly"). A drag past the slop still moves it from anywhere but Push.
        longPressAt = if (!folded && !grip && !onPush && canLift && spot == BarSpot.EMPTY) at + LONG_PRESS_MS else -1L
    }

    /** [dx], [dy] dp from where it went down; [canLift] as at [down]; [canSwipe]: not while Push talks or a call rings. */
    fun move(dx: Float, dy: Float, canLift: Boolean, canSwipe: Boolean): List<Step> {
        val away = away(dx, dy)
        if (hypot(dx, dy) > slop) {
            far = true
            longPressAt = -1L
        }
        return when (mode) {
            Mode.NONE -> emptyList()
            Mode.LIFTED -> listOf(Step.Move(dx - ox, dy - oy))
            Mode.FOLDED -> if (-away > slop && !unfolded) {
                unfolded = true
                listOf(Step.Unfold)
            } else emptyList()
            Mode.SWIPING -> listOf(Step.Swipe(away - slop))
            Mode.PRESSED -> {
                val swipes = !grip && canSwipe && away > slop && away > abs(across(dx, dy))
                when {
                    (if (grip) far && canLift else FloatDock.dragLifts(onPush, far, swipes, canLift)) -> lift(dx, dy)
                    swipes -> {
                        mode = Mode.SWIPING
                        listOf(Step.Swipe(away - slop))
                    }
                    else -> emptyList()
                }
            }
        }
    }

    /** The clock at [at]: a hold long enough lifts the bar ([canLift] still). */
    fun time(at: Long, canLift: Boolean): List<Step> {
        if (mode != Mode.PRESSED || longPressAt < 0 || at < longPressAt || far || !canLift) return emptyList()
        longPressAt = -1L
        mode = Mode.LIFTED
        return listOf(Step.Lift)
    }

    /** The finger lifted [dx], [dy] dp from where it went down ([cancelled]: the system took the touch). */
    fun up(dx: Float, dy: Float, cancelled: Boolean): List<Step> {
        if (hypot(dx, dy) > slop) far = true
        val steps = when (mode) {
            Mode.FOLDED -> if (!far && !cancelled && !unfolded) listOf(Step.Unfold) else emptyList()
            Mode.LIFTED -> listOf(Step.DropMove(cancelled))
            Mode.SWIPING -> listOf(Step.DropSwipe(away(dx, dy) - slop, cancelled))
            else -> emptyList()
        }
        mode = Mode.NONE
        longPressAt = -1L
        return steps
    }

    private fun lift(dx: Float, dy: Float): List<Step> {
        mode = Mode.LIFTED
        longPressAt = -1L
        // Counted from here, so the bar doesn't jump by the slop.
        ox = dx
        oy = dy
        return listOf(Step.Lift)
    }

    private fun away(dx: Float, dy: Float): Float = when (edge) {
        DockEdge.BOTTOM -> dy
        DockEdge.TOP -> -dy
        DockEdge.LEFT -> -dx
        DockEdge.RIGHT -> dx
    }

    private fun across(dx: Float, dy: Float): Float = if (edge.upright) dy else dx

    companion object {
        /** A hold this long (ms) anywhere on the bar but Push lifts it. */
        const val LONG_PRESS_MS = 400L
    }
}

/** A round button on the bar, as the bar sees it: its centre ([cx], [cy]) and radius ([r]) in dp from the bar's top left. */
data class BarCircle(val cx: Float, val cy: Float, val r: Float) {
    fun contains(x: Float, y: Float): Boolean = hypot(x - cx, y - cy) <= r
}

/** What is under a finger on the bar. */
enum class BarSpot { PUSH, BUTTON, GRIP, EMPTY }

/**
 * The grip (2026-11-27, hen: "make the gripper a little bigger, not visually, just to grip and drag more easily"; 2026-12-01:
 * "a drag from the grip must never start a push"). The handle drawn on the side of the bar that faces the screen's inside
 * ([line]), and the touch area around it ([area]): [MORE_DP] more on every side inside the bar, and a strip [OUT_DP] deep
 * beyond the bar's inside edge along all of it. Where the area meets Push, the grip wins Push's top [PUSH_TOP_DP] under the
 * handle; Push's own touch area is its circle, not its square. All in dp, from the bar's top left, [w] by [h]; [edge] is the
 * edge the bar rests on (the handle is on its inside).
 */
object BarGrip {
    const val MORE_DP = 10f
    const val OUT_DP = 18f
    const val PUSH_TOP_DP = 6f

    /** The drawn handle's length and thickness, and how far in from the bar's inside edge. */
    const val LENGTH_DP = 26f
    const val THICK_DP = 3f
    const val IN_DP = 5f

    /** The handle as drawn: [LENGTH_DP] by [THICK_DP], [IN_DP] in from the inside edge, centred along the bar. */
    fun line(edge: DockEdge, w: Float, h: Float): ScreenRect = when (edge) {
        DockEdge.BOTTOM -> ScreenRect((w - LENGTH_DP) / 2, IN_DP, (w + LENGTH_DP) / 2, IN_DP + THICK_DP)
        DockEdge.TOP -> ScreenRect((w - LENGTH_DP) / 2, h - IN_DP - THICK_DP, (w + LENGTH_DP) / 2, h - IN_DP)
        DockEdge.LEFT -> ScreenRect(w - IN_DP - THICK_DP, (h - LENGTH_DP) / 2, w - IN_DP, (h + LENGTH_DP) / 2)
        DockEdge.RIGHT -> ScreenRect(IN_DP, (h - LENGTH_DP) / 2, IN_DP + THICK_DP, (h + LENGTH_DP) / 2)
    }

    /** The grip's touch area: the handle with [MORE_DP] on every side, and the outward strip along the whole bar. */
    fun area(edge: DockEdge, w: Float, h: Float): List<ScreenRect> {
        val l = line(edge, w, h)
        val handle = ScreenRect(l.left - MORE_DP, l.top - MORE_DP, l.right + MORE_DP, l.bottom + MORE_DP)
        val strip = when (edge) {
            DockEdge.BOTTOM -> ScreenRect(0f, -OUT_DP, w, 0f)
            DockEdge.TOP -> ScreenRect(0f, h, w, h + OUT_DP)
            DockEdge.LEFT -> ScreenRect(w, 0f, w + OUT_DP, h)
            DockEdge.RIGHT -> ScreenRect(-OUT_DP, 0f, 0f, h)
        }
        return listOf(handle, strip)
    }

    private fun ScreenRect.has(x: Float, y: Float) = x >= left && x <= right && y >= top && y <= bottom

    /** How far ([x], [y]) is from the circle's side that faces the bar's inside, into the circle (negative: not past it). */
    private fun underHandle(x: Float, y: Float, edge: DockEdge, c: BarCircle): Float = when (edge) {
        DockEdge.BOTTOM -> y - (c.cy - c.r)
        DockEdge.TOP -> (c.cy + c.r) - y
        DockEdge.LEFT -> (c.cx + c.r) - x
        DockEdge.RIGHT -> x - (c.cx - c.r)
    }

    /**
     * Is ([x], [y]) in the grip's touch area as it is with Push: [area]'s rectangles, but where they run into [main] (Push's
     * circle) only its top [PUSH_TOP_DP] under the handle is the grip's; the rest of Push is Push's.
     */
    fun inArea(x: Float, y: Float, edge: DockEdge, w: Float, h: Float, main: BarCircle?): Boolean {
        if (!area(edge, w, h).any { it.has(x, y) }) return false
        return main == null || !main.contains(x, y) || underHandle(x, y, edge, main) < PUSH_TOP_DP
    }

    /**
     * What is under the finger at ([x], [y]): the handle itself is always the grip; the grip area wins the top
     * [PUSH_TOP_DP] of [main] (Push's circle; null when it isn't shown) under it; else Push, else another button's
     * circle ([others]), else the grip's area, else the bar's empty part.
     */
    fun spot(x: Float, y: Float, edge: DockEdge, w: Float, h: Float, main: BarCircle?, others: List<BarCircle>): BarSpot {
        if (line(edge, w, h).has(x, y)) return BarSpot.GRIP
        if (inArea(x, y, edge, w, h, main)) return BarSpot.GRIP
        if (main != null && main.contains(x, y)) return BarSpot.PUSH
        return if (others.any { it.contains(x, y) }) BarSpot.BUTTON else BarSpot.EMPTY
    }
}
