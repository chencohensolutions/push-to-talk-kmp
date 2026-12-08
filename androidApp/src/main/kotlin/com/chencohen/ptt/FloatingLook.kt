package com.chencohen.ptt

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.widget.ImageView
import com.chencohen.ptt.FloatingBar.chat

/** The floating window's sizes, colours, timings and small helpers, shared by its windows, bar and row. */
internal object FloatingLook {
    internal const val TAG = "TalkBubble"
    internal const val SLIDE_MS = 250L
    /** The top box's height: this share of the screen's (hen). */
    internal const val TOP_SHARE = 0.236f
    /** How long their item stays after a burst ends, in case the next (voice into video) follows at once. */
    internal const val BURST_HOLD_MS = 1_000L
    /** The pill window's fixed width. */
    internal const val PILL_WINDOW_DP = 300
    /** How long after its chat leaves the app's screen the top row takes its items over in place ([inPlace]). */
    internal const val IN_PLACE_MS = 1_500L
    /** How long a press handed to the chat by Chat waits for the chat to take it. */
    internal const val PENDING_BACK_MS = 5_000L
    /** Upright on a side edge: Stop is this tall (its icon over the time). */
    internal const val STOP_UPRIGHT_DP = 84
    /** The room kept beside the bar for the lock while Push is held. */
    internal const val HINTS_DP = 58
    /** Folded into its edge, this much of the bar still shows: a handle at the top or bottom, a tab at the sides. */
    internal const val PEEK_DP = 20
    internal const val PEEK_SIDE_DP = 24
    /** Over a system bar taller than the peek (three buttons), the handle that shows just above it. */
    internal const val PEEK_ABOVE_DP = 8
    /** Folded, the handle or tab takes touches this much further in than it shows. */
    internal const val PEEK_TOUCH_DP = 20
    /**
     * The grip (2026-11-27, hen: "make the gripper a little bigger, not visually, just to grip and drag more easily"):
     * a finger up to [GRIP_OUT_DP] beyond the bar's inside edge moves the bar at once, no hold, as a drag from anywhere on
     * the bar but Push does (FloatDock.dragLifts; the grip's 18 dp inside the bar went with it, 2026-11-30).
     */
    internal const val GRIP_OUT_DP = com.chencohen.ptt.talk.live.BarGrip.OUT_DP.toInt()

    internal val main = Handler(Looper.getMainLooper())

    /** The live view now (refactor step 1: who talks to me, in each chat, is the shared code's). */
    internal fun view(context: Context): com.chencohen.ptt.talk.live.LiveView = com.chencohen.ptt.liveView(context)

    /**
     * The video box's height: 23.6% of the screen's height as the app's own screens count it (the chat's boxes use the
     * same), so the two are the same size (2026-11-25, hen: the floating one looked taller).
     */
    internal fun topHeight(context: Context): Int =
        (context.resources.configuration.screenHeightDp * TOP_SHARE * context.resources.displayMetrics.density).toInt()

    @SuppressLint("InternalInsetResource", "DiscouragedApi")
    internal fun statusBarHeight(context: Context): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else dp(context, 24)
    }

    internal fun dp(context: Context, v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

    // ---- The bottom pill ----------------------------------------------------------------------------------------

    // A voice pill's sizes, the chat's own (LivePanels: PILL_PAD, FACE_BOX, RING_RADIUS, FACE_PHOTO, FACE_LETTER,
    // JOINED_FACE_GAP, JOINED_CLOCK_BOTTOM), in the same dp.
    internal const val PILL_PAD_DP = 2
    internal const val FACE_BOX_DP = 52
    internal const val RING_RADIUS_DP = 18f
    internal const val RING_THICK_DP = 2f
    internal const val FACE_PHOTO_DP = 36
    internal const val FACE_LETTER_DP = 36
    internal const val JOINED_OVERLAP_DP = 10
    internal const val JOINED_CLOCK_BOTTOM_DP = 2
    /** The hands-free timer under a face: up into the face box's room under its ring. */
    internal const val PILL_TIMER_UP_DP = 4
    internal const val HANDS_FREE_TIMER = com.chencohen.ptt.ui.contacts.HANDS_FREE_TIMER
    internal const val PILL_CORNER_DP = 32f
    /** The video pill (VideoPill, the chat's): the padding round the picture, the clock's row under it, the corners (2026-12-01, hen). */
    internal const val VIDEO_PILL_PAD_DP = 6
    internal const val VIDEO_CLOCK_ROW_DP = 24
    internal const val VIDEO_PILL_CORNER_DP = 28f
    internal const val VIDEO_PICTURE_CORNER_DP = 22f
    /** The letter circle's letter on my bubbles' default green (LibraryPalette.OnMine). */
    internal const val LETTER_INK = 0xFFF2FBF5.toInt()
    /** How many faces of those who can't hear my push the floating pill shows before "+N" (the chat's UNHEARD_FACES). */
    internal const val UNHEARD_FACES = 4

    /**
     * Hands-free as the face's ring filled into a disc (LivePanels' HANDS_FREE_FILL), and as a handset beside the face:
     * off (2026-11-29, hen: "keep the fill color circle, without handsfree icon"; the chat has no handset at all now).
     * On, the handset comes back here with its room in the pill (markRoom) and in the joined pill.
     */
    internal const val HANDS_FREE_FILL = com.chencohen.ptt.ui.contacts.HANDS_FREE_FILL
    internal const val HANDS_FREE_MARK = false

    /** A voice pill's handset (the chat's HANDS_FREE_ICON), and the room after it (HANDS_FREE_GAP + HANDS_FREE_END). */
    internal const val MARK_DP = 13
    internal const val MARK_END_DP = 14

    /** The hands-free mark: a small teal handset (ic_bubble_call), hidden until set. */
    internal fun handsFreeMark(context: Context) = ImageView(context).apply {
        setImageResource(R.drawable.ic_bubble_call)
        imageTintList = android.content.res.ColorStateList.valueOf(TEAL)
        contentDescription = context.getString(R.string.talk_hands_free_mark)
        visibility = View.GONE
    }

    internal const val PINK = 0xFFE9504F.toInt()

    /** My pill's dashes while my push still connects (the palette's muted grey): dark theme, light theme. */
    internal const val DASH_INK = 0xFFA9B4B1.toInt()
    internal const val DASH_INK_LIGHT = 0xFF5E6866.toInt()
    /** A voice pill's fill (the palette's Raised), and the text on it (OnBackground): dark theme, light theme. */
    internal const val RAISED_DARK = 0xFF24272B.toInt()
    internal const val RAISED_LIGHT = 0xFFECEAEF.toInt()
    /** A voice pill's coloured outline (before 2026-11-29, hen's "A": none). */
    internal const val PILL_OUTLINE = false
    /** My pill's outline in grey dashes while my push connects (before 2026-12-08, hen: only my face's ring shows it). */
    internal const val PILL_DASHES = false
    internal const val ON_RAISED_DARK = 0xFFFFFFFF.toInt()
    internal const val ON_RAISED_LIGHT = 0xFF17201F.toInt()

    /** The system's theme is the light one (the app's screens follow it: LibraryTheme). */
    internal fun lightPage(context: Context): Boolean =
        (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) != android.content.res.Configuration.UI_MODE_NIGHT_YES
    /** The bar: solid, whatever is behind it; a light rim inside a dark hairline (2026-11-26, hen's pick from the mock). */
    internal const val BAR = 0xFF191D1C.toInt()
    internal const val RIM = 0x59FFFFFF
    internal const val BAR_DP = 76
    /**
     * Push on the bar, and Mute (Stop sending) in its place: the one size Push has everywhere (PushRing.SIZE_DP), 8 dp
     * inside the bar all round.
     */
    internal const val PUSH_DP = com.chencohen.ptt.talk.live.PushRing.SIZE_DP
    /** Hang up's number's fill: the soft red of its handset. */
    internal const val HANG_RED = 0xFFE2686A.toInt()
    /** Push's centre from the bar's, dp, with Chat, Silence and Push alone: where a side edge's `along` puts Push. */
    internal const val IDLE_PUSH_DP = 60
    /** Mute's fill: the bar's neutral round button (Chat's). */
    internal const val MUTE_FILL = 0x33FFFFFF
    /** The card's divider between the pills and the buttons, and the room round its pills. */
    internal const val CARD_DIVIDER = 0x33FFFFFF
    internal const val CARD_PAD_DP = 6

    /** The one button while I send hands-free: the bar's calm grey (2026-11-30, hen: "the red button is alarming"). */
    /** Another chat's pill in the row (two or more talking to me): its key's prefix, and how faint beside the chosen chat's. */
    internal const val OTHER_CHAT = "chat:"
    internal const val OTHER_CHAT_FADE = 0.85f
    /** The light capsule behind the chosen face on the dark bar, and how dim the other faces are. */
    internal const val CAPSULE = 0xFF3A3940.toInt()
    internal const val FACE_DIM = 0.7f
    /** Silence lit while the chat is silenced: teal, its crossed bell white on it. */
    internal const val MUTED_FILL = 0xFF1F8A75.toInt()
    /** Room at each end of the bar's window: for the side target's label while it shows, else only for the shadow. */
    internal const val BAR_LABEL_ROOM_DP = 24
    internal const val BAR_SHADOW_ROOM_DP = 8
    internal fun rimPx(context: Context) = (1.5f * context.resources.displayMetrics.density).toInt().coerceAtLeast(2)
    /** An urgent push's red (2026-11-25, hen). */
    internal const val URGENT = 0xFFD93025.toInt()
    internal const val TEAL = 0xFF2BB3A3.toInt()
    /** Where the bar and the videos rest (SharedPreferences). */
    internal const val PLACES = "talk_bubble_places"
    internal const val HERE = 0xFF34C759.toInt()
}
