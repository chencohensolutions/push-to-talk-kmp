package com.chencohen.ptt

import android.annotation.SuppressLint
import com.chencohen.ptt.calls.callStage
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.asAndroidBitmap
import com.chencohen.ptt.FloatingLook.BAR
import com.chencohen.ptt.FloatingLook.BAR_SHADOW_ROOM_DP
import com.chencohen.ptt.FloatingLook.HANG_RED
import com.chencohen.ptt.FloatingWindows.barSpan
import com.chencohen.ptt.FloatingWindows.holdWindow
import com.chencohen.ptt.FloatingWindows.placeRow
import com.chencohen.ptt.FloatingLook.BAR_DP
import com.chencohen.ptt.FloatingLook.CAPSULE
import com.chencohen.ptt.FloatingLook.CARD_DIVIDER
import com.chencohen.ptt.FloatingLook.FACE_DIM
import com.chencohen.ptt.FloatingLook.HERE
import com.chencohen.ptt.FloatingLook.MUTED_FILL
import com.chencohen.ptt.FloatingLook.MUTE_FILL
import com.chencohen.ptt.FloatingLook.PENDING_BACK_MS
import com.chencohen.ptt.FloatingLook.PINK
import com.chencohen.ptt.FloatingLook.PUSH_DP
import com.chencohen.ptt.FloatingLook.LOCK_GAP_DP
import com.chencohen.ptt.FloatingLook.LOCK_HINT_DP
import com.chencohen.ptt.FloatingLook.LOCK_WORDS_DP
import com.chencohen.ptt.FloatingLook.RIM
import com.chencohen.ptt.FloatingLook.TAG
import com.chencohen.ptt.FloatingLook.TEAL
import com.chencohen.ptt.FloatingLook.URGENT
import com.chencohen.ptt.FloatingLook.dp
import com.chencohen.ptt.FloatingLook.lightPage
import com.chencohen.ptt.FloatingLook.main
import com.chencohen.ptt.FloatingLook.rimPx
import com.chencohen.ptt.FloatingLook.view
import com.chencohen.ptt.FloatingRow.freezeMineUnlessLive
import com.chencohen.ptt.FloatingRow.fromChat
import com.chencohen.ptt.FloatingRow.groupCells
import com.chencohen.ptt.FloatingRow.outside
import com.chencohen.ptt.FloatingRow.outsideChat
import com.chencohen.ptt.FloatingRow.pickPreview
import com.chencohen.ptt.FloatingRow.refreshTop
import com.chencohen.ptt.FloatingRow.restTop
import com.chencohen.ptt.FloatingRow.size
import com.chencohen.ptt.FloatingRow.theirPill
import com.chencohen.ptt.FloatingRow.topCard
import com.chencohen.ptt.FloatingRow.topMotion
import com.chencohen.ptt.FloatingRow.topOnScreen
import com.chencohen.ptt.FloatingWindows.lockHost
import com.chencohen.ptt.FloatingWindows.acrossDir
import com.chencohen.ptt.FloatingWindows.addPill
import com.chencohen.ptt.FloatingWindows.along
import com.chencohen.ptt.FloatingWindows.awayAt
import com.chencohen.ptt.FloatingWindows.awayDir
import com.chencohen.ptt.FloatingWindows.barDrag
import com.chencohen.ptt.FloatingWindows.barShown
import com.chencohen.ptt.FloatingWindows.burstLive
import com.chencohen.ptt.FloatingWindows.burstVideo
import com.chencohen.ptt.FloatingWindows.canLift
import com.chencohen.ptt.FloatingWindows.dismissNow
import com.chencohen.ptt.FloatingWindows.dock
import com.chencohen.ptt.FloatingWindows.dragBar
import com.chencohen.ptt.FloatingWindows.dragSample
import com.chencohen.ptt.FloatingWindows.dropBar
import com.chencohen.ptt.FloatingWindows.dropMove
import com.chencohen.ptt.FloatingWindows.fadeOff
import com.chencohen.ptt.FloatingWindows.fitBar
import com.chencohen.ptt.FloatingWindows.floating
import com.chencohen.ptt.FloatingWindows.folded
import com.chencohen.ptt.FloatingWindows.fullScreen
import com.chencohen.ptt.FloatingWindows.inwardDir
import com.chencohen.ptt.FloatingWindows.liftBar
import com.chencohen.ptt.FloatingWindows.longPress
import com.chencohen.ptt.FloatingWindows.moveBar
import com.chencohen.ptt.FloatingWindows.moving
import com.chencohen.ptt.FloatingWindows.pillWindow
import com.chencohen.ptt.FloatingWindows.refloat
import com.chencohen.ptt.FloatingWindows.remove
import com.chencohen.ptt.FloatingWindows.rowTouch
import com.chencohen.ptt.FloatingWindows.sideDir
import com.chencohen.ptt.FloatingWindows.store
import com.chencohen.ptt.FloatingWindows.swipedAway
import com.chencohen.ptt.FloatingWindows.unfold
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.talk.live.DockEdge
import com.chencohen.ptt.talk.live.PushRing
import com.chencohen.ptt.ui.contacts.LiveKind
import com.chencohen.ptt.ui.live.PillRings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The floating bar (refactor step 5): draws the bar (Chat or the faces, Push or Stop, End call or Mute, Answer and
 * Decline while a call rings) from the chat's BarButtons, and turns touches on it into events (my press, the lock, the
 * side target, a swipe or lift handed to [FloatingWindows]). Its shape changes in one move ([morphPill]).
 */
internal object FloatingBar {
    internal var pill: FrameLayout? = null
    /** The pill's frame now: how far its middle is Stop (0: Push) and how far the Chat button is there (0: not). */
    internal var pillStop = 0f
    internal var pillChat = 1f
    /** How far Decline is there (1 while a call rings, else 0: the bar has no ✕, it is swiped down; 2026-11-26, hen). */
    internal var pillDecline = 0f
    /**
     * How far the bar's Mute button is there (2026-11-29, hen: "or mute, use a mute button"): part of the bar's one
     * move. Left of Push; Hang up, right of it, is its own ([pillHang]).
     */
    internal var pillMute = 0f
    /** It belongs in the bar now ([updateHang]). */
    internal var muteShown = false
    /**
     * Mute is a toggle (2026-11-29, hen: "in the floating bar the mute button should be togglable"): how far it shows
     * the chat muted (1: filled white, the speaker crossed out; 0: the plain speaker), and whether it is now.
     */
    internal var pillMuted = 0f
    internal var chatMuted = false
    internal var muteButton: FrameLayout? = null

    // ---- The one Hang up, right of Push (HangUps, HangUpButton; 2026-12-01, hen) -----------------------------------

    internal var hangButton: FrameLayout? = null
    internal var hangBadge: TextView? = null
    /** How far Hang up is there, and how far its number is: both part of the bar's one move ([morphPill]). */
    internal var pillHang = 0f
    internal var pillBadge = 0f
    /** A chat is on it ([HangUps]), and there are several: where [pillHang] and [pillBadge] go. */
    internal var hangThere = false
    internal var hangSeveral = false

    /** The bar is the merged card (FloatingMerged): docked at the top, not on the lock view, no call ringing on it. */
    internal fun mergedTop(): Boolean = dock.edge == DockEdge.TOP && lockHost == null && ringing == null

    /** The grab line (the merged card's handle). */

    /** How long after a tap on the merged card's face the chat opens: the cancel of the tap's push goes first. */
    private const val TAP_CHAT_MS = 150L

    /** The shared list of who is on it, held over a hands-free renewal's gap. */
    private val hangList = com.chencohen.ptt.talk.live.HangUps()
    private var hangLooks: List<com.chencohen.ptt.HangUpLook> = emptyList()
    private var looksOf: Any? = null
    // ---- Two (or more) chats talking to me at once (2026-11-29, hen, option 2) ------------------------------------

    /** What the floating view last said for each chat ([showChat]): its title, live, with video, who. */
    internal data class Shown(val title: String, val live: Boolean, val video: Boolean, val who: String?)
    internal val shownFor = HashMap<String, Shown>()
    /** The chats shown as faces on the bar, in the order they started (two or more), else none. */
    internal var faceChats: List<String> = emptyList()
    internal val faceViews = LinkedHashMap<String, ImageView>()
    internal var capsule: View? = null
    /** How far the bar shows its faces (0: the one chat button, 1: the faces), and the capsule's place (a face index). */
    internal var pillFaces = 0f
    internal var capsuleAt = 0f
    /** The faces' count and the capsule's goal as last laid out. */
    internal var facesCount = 0
    internal var capsuleGoal = 0f

    /** The chosen chat, when two or more are live to me (the store's target: FloatingView.bar); null otherwise. */
    @Suppress("UNUSED_PARAMETER")
    internal fun chosenChat(context: Context): String? = floating.bar?.takeIf { it.faces.size >= 2 }?.chat

    // ---- What the floating window shows: the shared FloatingView (refactor step 3) --------------------------------

    /**
     * The bar's faces as the chats live to me are now: one per chat when two or more are (the chosen one in the
     * capsule, the others dimmed), else the one chat button. The bar's chat follows the chosen one. Only a change moves
     * the bar, in one move.
     */
    internal fun updateFaces(context: Context) {
        val row = pill ?: return
        // In the order they started, each run of renewals one start (the store's TalkTarget): the faces don't swap
        // places; the chosen one is the store's target (FloatingView.bar).
        val faces = floating.bar?.faces.orEmpty()
        val chosen = if (faces.isNotEmpty()) floating.bar?.chat else null
        // The bar talks to the chosen chat.
        if (chosen != null && chosen != chat) {
            val s = shownFor[chosen]
            val app = context.applicationContext
            setHere(app, chosen)
            chat = chosen
            title = s?.title ?: chosen
            if (s?.who != null) from = s.who
            burstLive = s?.live == true
            burstVideo = s?.live == true && s.video
            chatFaceOf = null
            showChatFace(context)
            refreshTop(app)
            Log.i(TAG, "two or more talking: Push talks to $chosen")
        }
        if (faces != faceChats) {
            faceChats = faces
            // A face for each, made once; the gone ones' views stay until the move ends (they fade with it).
            for (c in faces) if (c !in faceViews) faceViews[c] = faceView(context, row, c)
        }
        val goal = chosen?.let { faces.indexOf(it).toFloat() } ?: capsuleGoal
        val count = if (faces.isNotEmpty()) faces.size else facesCount
        val toFaces = if (faces.isNotEmpty()) 1f else 0f
        if (toFaces == facesGoal && goal == capsuleGoal && count == facesCount) return
        // Part of the bar's one move (morphPill), with whatever else changes in it at the same time.
        capsuleGoal = goal
        facesGoal = toFaces
        if (count > facesCount || toFaces > 0f) facesCount = maxOf(count, 1)
        morphPill()
    }

    /** Where the faces are going ([morphPill]): shown (1) or not, the capsule's face. */
    internal var facesGoal = 0f

    /** The faces' move ended: the faces of chats no longer live go, once the bar is back without them. */
    internal fun facesSettled() {
        faceViews.keys.filter { it !in faceChats }.forEach { k -> faceViews.remove(k)?.let { v -> (v.parent as? android.view.ViewGroup)?.removeView(v) } }
        if (faceChats.isEmpty() && pillFaces == 0f) facesCount = 0
    }

    /** [chat]'s face on the bar: its picture (or letter) in a ring of its bubble colour; a tap chooses it, or opens it. */
    internal fun faceView(context: Context, row: FrameLayout, chat: String): ImageView {
        fun dp(v: Int) = dp(context, v)
        val title = shownFor[chat]?.title ?: chat
        val state = messagingState(context).value
        val ring = PillRings.ringOf(state.talkSettings, chat, false, chat.takeIf { Group.idOf(it) == null }, emptyList(), myUser(context), lightPage(context))
        val v = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF); setStroke(dp(2), ring) }
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            setImageBitmap(letterFace(context, title))
            contentDescription = title
            alpha = 0f
            setOnClickListener {
                if (FloatingBar.chat == chat) intoChat(context, chat)
                else {
                    store.tap(chat)
                    (context.applicationContext as? TalkApp)?.let { refloat(it) }
                }
            }
        }
        // Over the capsule, under the bar's other buttons.
        row.addView(v, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.LEFT or Gravity.TOP))
        if (Group.idOf(chat) == null) (context.applicationContext as? TalkApp)?.let { app ->
            app.scope.launch {
                val id = kotlinx.coroutines.withTimeoutOrNull(1_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey(chat) } }?.get(chat) ?: return@launch
                val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, chat, id) }.getOrNull() ?: return@launch
                main.post { v.setImageBitmap(bitmap.asAndroidBitmap()) }
            }
        }
        return v
    }

    internal var muteIcon: ImageView? = null
    /** The bar's own face (solid, with its light rim): the voice's ring is drawn on it. */
    internal var barFace: GradientDrawable? = null
    /** Under the Chat button's place while Push is held: what sliding onto it does ("Hands-free", "Urgent"). */
    internal var sideLabel: TextView? = null
    internal var pillMorph: android.animation.ValueAnimator? = null
    /** The slide targets are there (Push is held): the lock, and the microphone or the bell in Chat's place. */
    internal var hintsOn = false
    /** How far the side target has Chat's place, 0 to 1: Chat's face fades out under it and back in after it. */
    internal var hintsShown = 0f
    internal var hintsFade: android.animation.ValueAnimator? = null
    /** "■ Stop": the Stop pill's width. */
    internal var stopWidth = 0
    internal var chatButton: ImageView? = null
    internal var button: ImageView? = null
    internal var closeButton: ImageView? = null
    /** The finger started sliding up: the camera opens, so the video starts fast at the lock. */
    internal var warming = false
    internal var pushBox: FrameLayout? = null
    internal var pushRing: PushRingView? = null
    private var pushRingNow: com.chencohen.ptt.talk.live.PushRing? = null
    private var pushGrey = false
    /** The red Push's size now, as its ring has it (PushRing.redShare): whole in the room, inside the ring out of it. */
    private var pushScale = PushRing.redShare(0f)

    /** Push is drawn silenced now: grey, a crossed microphone. */
    private var pushSilenced = false

    /** The finger went down on a silenced Push: nothing of it sends, and letting go on it turns the silence off. */
    private var unsilencing = false

    /** Push as silenced or not, as [chat]'s silence says (not under my own press, nor on the lock view). */
    private fun silencedPush(context: Context, chat: String): Boolean =
        !talking && !locked && ringing == null && lockHost == null && view(context).chat(chat).bar.pushSilenced

    /**
     * Draws Push silenced, or back as it was once; true while it is silenced. Drawn again on every call while it is:
     * other news of the bar (a push's end, the chat changed) sets Push's own look.
     */
    private fun updateSilencedPush(context: Context, chat: String): Boolean {
        val now = silencedPush(context, chat)
        if (!now && !pushSilenced) return false
        pushSilenced = now
        button?.let { b ->
            (b.background as? GradientDrawable)?.setColor(if (now) com.chencohen.ptt.talk.live.BarButtons.STOP_GREY else if (urgent) URGENT else PINK)
            if (ringing == null && !FloatingFace.on()) b.setImageResource(if (now) R.drawable.ic_bubble_mic_off else R.drawable.ic_bubble_mic)
            b.contentDescription = context.getString(if (now) R.string.talk_unsilence else R.string.bubble_talk_hint)
        }
        if (now) return true
        // The ring's own look is worked out again once the silence is off.
        pushRingNow = null
        pushGrey = false
        return now
    }

    /**
     * Push's ring as the chat's live view and the room say (PushRing): grey dashes out of the room, the red grown over
     * them in it, grey with a bell while someone can't hear. Only a change moves it (one 300 ms move).
     */
    internal fun updatePushRing(context: Context) {
        val ring = pushRing ?: return
        val c = chat ?: return
        if (updateSilencedPush(context, c)) {
            ring.visibility = View.INVISIBLE
            return
        }
        val now = view(context).chat(c).pushRing
        ring.visibility = if (locked || ringing != null || mergedTop()) View.INVISIBLE else View.VISIBLE
        val grey = now == com.chencohen.ptt.talk.live.PushRing.CANT_HEAR && !talking && !urgent && ringing == null
        if (grey != pushGrey) {
            pushGrey = grey
            (button?.background as? GradientDrawable)?.setColor(if (grey) PushRingView.GREY else if (urgent) URGENT else PINK)
            if (!urgent && ringing == null && !FloatingFace.on()) button?.setImageResource(if (grey) R.drawable.ic_bubble_bell else R.drawable.ic_bubble_mic)
        }
        if (now == pushRingNow) return
        pushRingNow = now
        ring.coverTo(now.cover)
    }
    /**
     * Stop sending in Push's place while I send hands-free (2026-11-30, hen: in place of Stop and Hang up; no red): grey
     * with a crossed microphone, a tap stops my sending. Hang up stays beside it ([hangButton]).
     */
    internal var stopPill: FrameLayout? = null
    /**
     * Stop sending's slide ("Mute's slide": MuteGesture, muteOffer, muteTouch, muteHolding). Not the 5-minute Mute
     * toggle ([muteButton], [mute], [muteShown]), which is another button.
     */
    internal var muteGesture: com.chencohen.ptt.talk.live.MuteGesture? = null
    internal var cameraOffHint: ImageView? = null
    private var muteDownX = 0f
    private var muteDownY = 0f
    internal var stopIcon: ImageView? = null

    // ---- Docked at the top: the bar and the voice pills, one card (2026-11-30, hen picked "B: card with two levels")
    // The live voice pills on the card's top level (drawn by the row's own window, over the card), a thin divider, and
    // the bar's buttons on the level below. Idle: the buttons only. Videos rest in their own place under the card.

    /** The card's top level now (pixels, the divider in it) and its goal; its width the pills need, now and its goal. */
    internal var pillCard = 0f
    internal var cardGoal = 0f
    internal var cardWidth = 0f
    internal var cardWidthGoal = 0f
    /** The row is on the card's top level now (docked at the top, voice pills only). */
    internal var cardOn = false

    /**
     * How far down the buttons are in the card now, and where they are going (pixels; [pillCard] is the card's level):
     * at the top, the card's levels above them, or none while Push is held (the lower level grows under them).
     */
    internal var pillDown = 0f
    internal var downGoal = 0f

    /** The card's levels now ([BarCard.levels]) and its plan ([BarCard.plan]; null: the bar alone). */
    internal var cardLevels = com.chencohen.ptt.talk.live.CardLevels.NONE
    internal var cardPlan: com.chencohen.ptt.talk.live.CardPlan? = null

    /** The pills go in and out of the card's lower level tucked, from no height ([FloatingRow.moveTop]). */
    internal var cardTuck = false

    /** Where the pills rest in the card: their bounding box's left from the card's centre and top from the card's top. */
    internal var cardAnchorX = 0f
    internal var cardAnchorY = 0f

    /** What the card was when my finger went down on Push, and how far down the buttons were: held, they stay there. */
    internal var cardAtDown = com.chencohen.ptt.talk.live.CardLevels.NONE
    internal var downAtDown = 0f

    /** My finger is on Push now: my push is held, not hands-free. */
    internal fun heldHere(): Boolean = (talking && !locked) || muteHolding

    /** A finger holds Mute with its camera target shown: the card makes its hold level, as under Push. */
    private var muteHolding = false

    internal var divider: View? = null
    /** What the bar shows now (ChatLive.bar), decided in [updateHang]. */
    internal var barMain = com.chencohen.ptt.talk.live.BarButtons.Main.PUSH
    internal var lockHint: ImageView? = null
    /** The lock's room on the screen's inside of the bar: in the window only while the targets show ([showLockHint]). */
    internal var hintsRoom: View? = null
    /** The bar's own length along its edge, last shaped ([shapePill]): [fitBar] fits the window to it. */
    internal var barLength = 0
    /** The red bell beside Push while it is held: slid onto it, the push is urgent (2026-11-25, hen). */
    internal var bellHint: ImageView? = null
    /**
     * The microphone in the bell's place while everyone can hear (2026-11-26, hen: "the urgent indicator should be only
     * if the user didn't hear; until then it should be a microphone icon, and sliding to it turns into hands-free voice
     * transmission"): slid onto it and let go, the push goes on hands-free, voice, until Stop.
     */
    internal var micHint: ImageView? = null
    /** The side target is the bell now (someone can't hear), not the microphone. */
    internal var sideBell = false
    /** This press is urgent. */
    internal var urgent = false
    /** Slid onto the microphone: this press goes on hands-free, voice, when let go (and until Stop). */
    internal var sideVoice = false
    internal var downX = 0f
    /** When the finger went down on Push, by the touch's own clock (a tap on the merged card's face). */
    private var downEventAt = 0L
    internal var chat: String? = null
    internal var title: String = ""
    internal var from: String? = null
    internal var talking = false
    internal var talkStarted = 0L
    /** When the finger went down on Push: a quick tap is nothing ([touch]). */
    internal var pressedAt = 0L
    /**
     * The bar draws my push as hands-free (Stop shown). Only a drawing of it: my push's run, hands-free and its renewals
     * are the shared store's (PushRuns, refactor step 2), told by [lockPush] and [stopPush]; [followRun] keeps this in
     * step with it.
     */
    internal var locked = false
    /** When the bar last began drawing a press of mine (its own, or the chat's taken over): the store's grace. */
    internal var drawnSince = 0L
    /** The application (the store's state, the joined pill's clock). */
    internal var app: Context? = null
    /** Slid up to the lock: between the voice burst's end and the video one's start, the pill is already the box. */
    internal var goingLive = false
    /** When this run of mine began (voice, then video): one time that keeps counting. */
    internal var runStarted = 0L
    internal var lockSince = 0L
    internal var downY = 0f
    internal var sendingVideo = false
    internal var previewOn = false
    internal var ringing: com.chencohen.ptt.calls.CallUi? = null
    /**
     * The bar's own views for a bar at [edge] (its window is [FloatingWindows.addPill]'s): the bar itself, whose
     * touches it turns into events (a swipe toward its edge, a lift, a tap on the handle), and the lock's room beside
     * it. Left, not start: the buttons are put by their left edge whatever the language ([shapePill]).
     */
    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    internal fun makeBar(context: Context, edge: DockEdge): Pair<FrameLayout, FrameLayout> {
        fun dp(v: Int) = dp(context, v)
        val upright = edge.upright
        // One frame that grows and shrinks about its centre in one move ([shapePill]; 2026-11-25, hen: "the bottom pill
        // transition is juggling when morphing"): Chat at its left end, Push or Stop after it, each put by its left
        // edge, the same in Hebrew and English. No LinearLayout and LayoutTransition any more. Upright on a side edge
        // (2026-11-27), the same from top to bottom: Chat above Push.
        //
        // The bar hen chose (2026-11-26, the floating-bar mock: "option A + button layout 1"): fully solid, a light rim
        // inside a dark hairline and a deep shadow, so one of its edges shows over any app, light or dark; two buttons
        // only, Chat (48 dp) and Push (60 dp), 12 dp apart, Push right of the middle for a right thumb; no ✕: the bar
        // is swiped toward its edge to fold it or flung to send it away ([dragBar], a small grab line hints at it).
        // While Push is held the Chat button's place is the slide target (hands-free voice, or the urgent bell).
        val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        val density = context.resources.displayMetrics.density
        // The bar's own touches are the shared BarTouch's (a hold or a drag lifts it, a swipe toward its edge folds it
        // or sends it away, folded a tap or a swipe in brings it out); Push's are the shared PushGesture's ([touch]).
        val barTouch = com.chencohen.ptt.talk.live.BarTouch(slop / density)
        rowTouch = barTouch
        // The merged card's targets are nearer: they light where they are drawn.
        pushGesture = com.chencohen.ptt.talk.live.PushGesture(
            if (edge == DockEdge.TOP && lockHost == null) com.chencohen.ptt.talk.live.PushOffer.MERGED_TOP else com.chencohen.ptt.talk.live.PushOffer.bar(edge),
        )
        // New views (the bar moved to another edge, or shown again): nothing of the merged card's old ones.
        FloatingMerged.forget()
        val row = object : FrameLayout(context) {
            private var downX = 0f
            private var downY = 0f

            /** A button's round touch area, in dp from the bar's top left; null when it isn't shown. */
            private fun circle(v: View?): com.chencohen.ptt.talk.live.BarCircle? {
                v ?: return null
                // A faint button (Hang up with nobody to hang up on) is still a button where it is drawn: held, it is
                // not the bar's empty part, so it doesn't lift the bar (2026-12-09, hen).
                if (v.visibility != View.VISIBLE || v.alpha < 0.1f || v.width == 0) return null
                val d = v.width * v.scaleX
                return com.chencohen.ptt.talk.live.BarCircle(
                    (v.left + v.translationX + v.width / 2f) / density, (v.top + v.translationY + v.height / 2f) / density, d / 2f / density,
                )
            }

            /**
             * What is under the finger (the shared BarSpot.at): Push (its circle, which has its own touches), another
             * button ("···", the menu's), or the bar's empty part.
             */
            private fun spotAt(e: MotionEvent): com.chencohen.ptt.talk.live.BarSpot {
                // Stop sending while its slide offers the camera is as Push: its own touches (MuteGesture), so a slide on
                // it neither moves the bar nor swipes it. Hang up and Silence are buttons of their own.
                // Not on the merged card: her face is Push there while I send too (a tap stops).
                val slides = !mergedTop() && !FloatingFace.on() && stopShown && muteOffer(context) != null
                val others = listOfNotNull(chatButton, closeButton, muteButton, stopPill.takeIf { !slides }, hangButton, FloatingFace.more, FloatingFace.close) + faceViews.values.toList()
                return com.chencohen.ptt.talk.live.BarSpot.at(
                    e.x / density, e.y / density, circle(if (slides) stopPill else pushBox), others.mapNotNull { circle(it) },
                )
            }

            /** Not while Push talks (or its own swipe of the bar goes on) or a call rings. */
            private fun canSwipe() = !talking && ringing == null && !barDrag

            /** Does what the shared touch says; true when the bar has the touch now. */
            private fun follow(e: MotionEvent, steps: List<com.chencohen.ptt.talk.live.BarTouch.Step>): Boolean {
                if (barTouch.longPressAt < 0) main.removeCallbacks(longPress)
                for (step in steps) when (step) {
                    com.chencohen.ptt.talk.live.BarTouch.Step.Lift -> liftBar()
                    is com.chencohen.ptt.talk.live.BarTouch.Step.Move -> if (moving) moveBar(step.dx * density, step.dy * density)
                    is com.chencohen.ptt.talk.live.BarTouch.Step.DropMove -> if (moving) dropMove(context, step.cancelled)
                    com.chencohen.ptt.talk.live.BarTouch.Step.Unfold -> unfold()
                    is com.chencohen.ptt.talk.live.BarTouch.Step.Swipe -> {
                        dragSample(awayAt(e), e.eventTime, first = false)
                        dragBar(step.dp * density)
                    }
                    is com.chencohen.ptt.talk.live.BarTouch.Step.DropSwipe -> dropBar(context, step.dp * density, step.cancelled)
                }
                return barTouch.takes
            }

            private fun moved(e: MotionEvent): Boolean {
                return follow(e, barTouch.move((e.rawX - downX) / density, (e.rawY - downY) / density, canLift() && !moving, canSwipe()))
            }

            private fun ended(e: MotionEvent): Boolean {
                return follow(e, barTouch.up((e.rawX - downX) / density, (e.rawY - downY) / density, e.actionMasked == MotionEvent.ACTION_CANCEL))
            }

            override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        lockHost?.touched?.invoke()
                        FloatingFace.touched()
                        QuickReplyWindow.ownTouch()
                        downX = e.rawX
                        downY = e.rawY
                        dragSample(awayAt(e), e.eventTime, first = true)
                        main.removeCallbacks(longPress)
                        val spot = spotAt(e)
                        barTouch.down(e.eventTime, dock.edge, folded, spot, canLift = canLift())
                        Log.i(TAG, "touch down on the bar: ${if (folded) "folded" else spot.name}")
                        if (barTouch.longPressAt >= 0) main.postDelayed(longPress, barTouch.longPressAt - e.eventTime)
                        // Folded: the whole tab is one target, a tap or a swipe in.
                        return barTouch.takes
                    }
                    // From a button (Chat, a face, End call), any way but toward the edge (that still folds it) moves
                    // the bar: the button gets a cancel, not a click.
                    MotionEvent.ACTION_MOVE -> return moved(e)
                    // Lifted and let go without moving: Chat under the finger isn't opened.
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val lifted = moving || barTouch.mode == com.chencohen.ptt.talk.live.BarTouch.Mode.LIFTED
                        ended(e)
                        return lifted
                    }
                }
                return false
            }

            @SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(e: MotionEvent): Boolean {
                // Down on the bar's empty part, the bar itself has the touch (no intercept comes again): the same
                // drag moves it from here.
                when (e.actionMasked) {
                    MotionEvent.ACTION_MOVE -> moved(e)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> ended(e)
                }
                return true
            }
        }.apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            clipChildren = false
            val face = GradientDrawable().apply { cornerRadius = dp(44).toFloat(); setColor(BAR); setStroke(rimPx(context), RIM) }
            barFace = face
            // The dark hairline outside the light rim.
            background = android.graphics.drawable.LayerDrawable(
                arrayOf(GradientDrawable().apply { cornerRadius = dp(44).toFloat(); setColor(0xA6000000.toInt()) }, face),
            ).apply { setLayerInset(1, dp(1), dp(1), dp(1), dp(1)) }
            elevation = dp(12).toFloat()
            // On the lock view the buttons stand on the black alone, each with its word under it, as a call screen's
            // (2026-12-21, hen chose Fable's B of lock-screen-call): no card round them.
            if (lockHost != null) {
                background = null
                elevation = 0f
            }
        }
        fun round(icon: Int, label: Int, size: Int, color: Int, onClick: () -> Unit) = ImageView(context).apply {
            setImageResource(icon)
            val pad = size / 4
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            contentDescription = context.getString(label)
            setOnClickListener { onClick() }
        }
        // On the lock view, Dismiss · 5 min has Chat's place (the chat doesn't open on a locked phone).
        chatButton = if (lockHost == null) {
            round(R.drawable.ic_bubble_chat, R.string.talk_action_chat, dp(48), 0x33FFFFFF) { FloatingFace.fold(); chat?.let { if (mergedTop()) toggleCardChat(context, it) else intoChat(context, it) } }.apply { id = R.id.float_chat }
        } else {
            round(R.drawable.ic_bubble_mute, R.string.playing_dismiss, dp(48), 0x33FFFFFF) { dismissOnLock(context) }.apply { id = R.id.float_dismiss }
        }
        // The push button: hold for voice, slide toward the screen's inside to the lock for hands-free video, onto
        // Chat's place for hands-free voice.
        val push = FrameLayout(context).apply { clipChildren = false; clipToPadding = false }
        button = ImageView(context).apply {
            id = R.id.float_push
            setImageResource(R.drawable.ic_bubble_mic)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(15), dp(15), dp(15), dp(15))
            scaleX = pushScale
            scaleY = pushScale
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(PINK) }
            contentDescription = context.getString(R.string.bubble_talk_hint)
            setOnTouchListener { v, e -> touch(context, v, e) }
        }
        // Push's ring before it is pressed (PushRing, 2026-11-30, hen): grey dashes around it, the red growing over them
        // once in the chat's room. Push is its one size everywhere (PushRing.SIZE_DP, the Mute button's: hen on the
        // S25, "the push button should be the size as the mute button, across all app"): the ring takes all of it, the
        // red sits inside the ring out of the room, and in the room the red is the whole of it.
        pushRing = PushRingView(context) { cover ->
            pushScale = PushRing.redShare(cover)
            if (!talking) button?.let { it.scaleX = pushScale; it.scaleY = pushScale }
        }.also { push.addView(it, FrameLayout.LayoutParams(dp(PUSH_DP), dp(PUSH_DP), Gravity.CENTER)) }
        push.addView(button, FrameLayout.LayoutParams(dp(PUSH_DP), dp(PUSH_DP), Gravity.CENTER))
        pushBox = push
        // Hands-free: the push button's place shows my live microphone, teal (2026-12-09, hen chose "Teal microphone
        // that stops"; it was a grey crossed microphone, before that a coral "■ Stop"); a tap stops. No time
        // (2026-11-29, hen: "remove the timer from the stop button"): the pills at the top have it.
        stopWidth = dp(PUSH_DP)
        fun white(res: Int) = ImageView(context).apply {
            setImageResource(res)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(17), dp(17), dp(17), dp(17))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        stopIcon = white(R.drawable.ic_bubble_mic)
        stopPill = FrameLayout(context).apply {
            id = R.id.float_stop
            visibility = View.INVISIBLE
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(com.chencohen.ptt.talk.live.BarButtons.LIVE_TEAL) }
            addView(stopIcon, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            contentDescription = context.getString(R.string.talk_stop_sending)
            setOnClickListener {
                // Stop my sending: my hands-free run ends; a call they are still on goes on (Push comes back, End
                // call beside it).
                locked = false
                endTalk(context, send = true)
                chat?.let { c -> updateHang(context) }
            }
            // A tap is the click above; a slide to the lit target switches the camera, sending on (MuteGesture).
            setOnTouchListener { v, e -> muteTouch(context, v, e) }
        }
        muteGesture = com.chencohen.ptt.talk.live.MuteGesture(com.chencohen.ptt.talk.live.PushAxes.bar(edge))
        // Decline, only while a call rings (the bar itself has no ✕).
        closeButton = round(R.drawable.ic_bubble_close, R.string.call_decline, dp(48), Color.RED) { closeOrDecline(context) }.apply { id = R.id.float_decline; visibility = View.INVISIBLE }
        // Mute (neutral, the speaker crossed out) while they only hold Push to me (2026-11-29, hen): beside Push,
        // smaller, with the bar's own move.
        fun icon(res: Int) = ImageView(context).apply {
            setImageResource(res)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        muteIcon = icon(R.drawable.ic_bubble_bell_off)
        muteButton = FrameLayout(context).apply {
            id = R.id.float_mute
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(MUTE_FILL) }
            contentDescription = context.getString(R.string.talk_silence)
            visibility = View.INVISIBLE
            addView(muteIcon, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            setOnClickListener { mute(context); FloatingFace.fold() }
        }
        looksOf = null
        hangButton = hangView(context)
        // The slide target, in the Chat button's own place while Push is held (2026-11-26, hen: no new target popping
        // up beside the bar): a teal microphone, "Hands-free" (voice until Stop), or, only while someone in the chat
        // can't hear now, the red bell, "Urgent". On the left of Push on the screen in either language (above it,
        // upright): a right thumb doesn't hide it.
        fun target(icon: Int, color: Int, ring: Int, label: Int) = ImageView(context).apply {
            setImageResource(icon)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color); setStroke(dp(2), ring) }
            contentDescription = context.getString(label)
            visibility = View.INVISIBLE
        }
        micHint = target(R.drawable.ic_bubble_mic, 0xFF1F8A75.toInt(), 0xFF7FE6D0.toInt(), R.string.talk_hands_free)
        bellHint = target(R.drawable.ic_bubble_bell, URGENT, 0xFFFFB3A8.toInt(), R.string.talk_urgent)
        sideLabel = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            maxLines = 1
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(7), dp(1), dp(7), dp(1))
            background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(0xC0000000.toInt()) }
            visibility = View.INVISIBLE
        }
        // No grip (2026-12-10, hen: "remove the gripper"): a long press anywhere but Push moves the bar.
        val corner = Gravity.LEFT or Gravity.TOP
        row.addView(chatButton, FrameLayout.LayoutParams(dp(48), dp(48), corner))
        // Mute's camera-off target, in the Chat button's own place while Mute is held on video.
        cameraOffHint = ImageView(context).apply {
            id = R.id.float_camera_off
            setImageResource(R.drawable.ic_bubble_video_off)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = context.getString(R.string.call_camera_off)
            visibility = View.INVISIBLE
        }
        row.addView(micHint, FrameLayout.LayoutParams(dp(48), dp(48), corner))
        row.addView(cameraOffHint, FrameLayout.LayoutParams(dp(48), dp(48), corner))
        row.addView(bellHint, FrameLayout.LayoutParams(dp(48), dp(48), corner))
        // Push and Mute (Stop sending, in its place): the one size.
        row.addView(push, FrameLayout.LayoutParams(dp(PUSH_DP), dp(PUSH_DP), corner))
        row.addView(stopPill, FrameLayout.LayoutParams(dp(PUSH_DP), dp(PUSH_DP), corner))
        row.addView(closeButton, FrameLayout.LayoutParams(dp(48), dp(48), corner))
        row.addView(muteButton, FrameLayout.LayoutParams(dp(48), dp(48), corner))
        row.addView(hangButton, FrameLayout.LayoutParams(dp(48), dp(48), corner))
        if (lockHost != null) addLockWords(context, row) else lockWords = null
        // Beside the target (the window's own room around the bar).
        row.addView(sideLabel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, corner))
        // The lock, on the screen's inside of the push button while it is held (above it at the bottom). Its room is
        // always there (unseen), so the window never changes size and the pill never moves when it shows.
        lockHint = ImageView(context).apply {
            setImageResource(R.drawable.ic_bubble_lock)
            setPadding(dp(9), dp(9), dp(9), dp(9))
            background = GradientDrawable().apply { cornerRadius = dp(21).toFloat(); setColor(BAR); setStroke(rimPx(context), RIM) }
            visibility = View.INVISIBLE
        }
        val hints = FrameLayout(context).apply {
            clipChildren = false
            // Out of the window until Push is held: a window bigger than what it draws blocks taps under it
            // (Android doesn't let a touch through another app's overlay, with its "isn't adapted to the latest
            // Android version" toast; 2026-11-29, hen: "when the floating bar is docked to the side I can't tap on the
            // screen around it at the same height", "also problems when docked to bottom").
            visibility = View.GONE
            addView(lockHint, if (upright) FrameLayout.LayoutParams(dp(58), dp(42), Gravity.CENTER) else FrameLayout.LayoutParams(dp(42), dp(58), Gravity.CENTER))
        }
        hintsRoom = hints
        FloatingFace.makeViews(context, row, push)
        return row to hints
    }

    /** The bar's window went ([FloatingWindows.remove]): its views, its moves and what it drew of my press go too. */
    internal fun forget(context: Context) {
        FloatingFace.forget()
        // The camera first (2026-12-01, hen: the camera was on while nothing was pushed): nothing of the bar may keep
        // it warm, and its preview goes off, before the chat is let go of.
        warming = false
        if (previewOn) preview(context, false)
        previewOn = false
        setHere(context, null)
        ringing = null
        chatButton = null
        chatFaceOf = null
        button = null
        closeButton = null
        muteButton = null
        pushSilenced = false
        unsilencing = false
        FloatingHangMenu.close()
        FloatingMerged.forget()
        hangButton = null
        lockWords = null
        lockArm?.let { main.removeCallbacks(it) }
        lockArm = null
        lockDown?.recycle()
        lockDown = null
        lockArmed = false
        hangBadge = null
        pillHang = 0f
        pillBadge = 0f
        hangThere = false
        hangSeveral = false
        hangLooks = emptyList()
        looksOf = null
        faceViews.clear()
        faceChats = emptyList()
        capsule = null
        pillFaces = 0f
        capsuleAt = 0f
        facesCount = 0
        facesGoal = 0f
        capsuleGoal = 0f
        fitLocked = false
        muteIcon = null
        pushBox = null
        pushRing = null
        pushRingNow = null
        pushGrey = false
        pushScale = PushRing.redShare(0f)
        stopPill = null
        muteGesture = null
        muteHolding = false
        cameraOffHint = null
        divider = null
        pillCard = 0f
        cardGoal = 0f
        cardWidth = 0f
        cardWidthGoal = 0f
        cardOn = false
        pillDown = 0f
        downGoal = 0f
        cardLevels = com.chencohen.ptt.talk.live.CardLevels.NONE
        cardPlan = null
        cardAnchorX = 0f
        cardAnchorY = 0f
        cardTuck = false
        cardAtDown = com.chencohen.ptt.talk.live.CardLevels.NONE
        downAtDown = 0f
        stopIcon = null
        lockHint = null
        bellHint = null
        micHint = null
        sideLabel = null
        barFace = null
        sideVoice = false
        urgent = false
        main.removeCallbacks(sideWatch)
        hintsFade?.cancel()
        hintsFade = null
        hintsOn = false
        hintsShown = 0f
        pillMorph?.cancel()
        pillMorph = null
        stopShown = false
        talking = false
        locked = false
        sendingVideo = false
        goingLive = false
        chat = null
        from = null
    }

    internal fun cameraAllowed(context: Context) =
        context.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** The push button's icon, and the camera kept open while warming or sending video. */
    internal fun showMode(context: Context) {
        // Not while locked: between the lock and the video's own push the button keeps its check, which Stop grows out
        // of (2026-11-29, hen: "fix animations"; the check had snapped to the microphone one frame before the move).
        if (!talking && ringing == null && !locked) {
            button?.setImageResource(R.drawable.ic_bubble_mic)
            button?.contentDescription = context.getString(R.string.bubble_talk_hint)
        }
        val wantCamera = (warming || sendingVideo) && ringing == null
        if (wantCamera && !previewOn) preview(context, true) else if (!wantCamera && previewOn) preview(context, false)
        pickPreview()
        showChatFace(context)
    }

    /** My press, handed to [chat]'s screen by a tap on Chat [at], until that screen takes it ([handBack]). */
    internal class PendingBack(val chat: String, val video: Boolean, val urgent: Boolean, val at: Long)
    internal var pendingBack: PendingBack? = null

    /** The chat whose face [chatButton] shows. */
    internal var chatFaceOf: String? = null

    /**
     * Chat's button is the other person's face (2026-11-27, hen: "replace the chat icon with the recipient avatar"):
     * their picture, else the first letter of the chat's name on the button's circle (a group's always).
     */
    internal fun showChatFace(context: Context) {
        // On the lock view that place is Dismiss, with its own icon.
        if (lockHost != null) return
        // The face mode: the face is on Push (or the merged card's), Chat shows its bubble (FloatingFace).
        if (FloatingFace.menuHere()) return
        val button = chatButton ?: return
        val chat = chat ?: return
        val key = "$chat|$title"
        if (chatFaceOf == key) return
        chatFaceOf = key
        button.setPadding(0, 0, 0, 0)
        button.scaleType = ImageView.ScaleType.CENTER_CROP
        button.clipToOutline = true
        button.setImageBitmap(letterFace(context, title))
        if (com.chencohen.ptt.messaging.Group.idOf(chat) != null) return
        val app = context.applicationContext as? TalkApp ?: return
        app.scope.launch {
            val id = kotlinx.coroutines.withTimeoutOrNull(1_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey(chat) } }?.get(chat) ?: return@launch
            val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, chat, id) }.getOrNull() ?: return@launch
            main.post { if (chatButton === button && chatFaceOf == key) button.setImageBitmap(bitmap.asAndroidBitmap()) }
        }
    }

    /** The first letter of [name], white on the button's circle. */
    internal fun letterFace(context: Context, name: String): android.graphics.Bitmap {
        val size = dp(context, 48)
        val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val letter = com.chencohen.ptt.messaging.FaceLetter.of(name) ?: "?"
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size * 0.42f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val canvas = Canvas(bitmap)
        canvas.drawText(letter, size / 2f, size / 2f - (paint.descent() + paint.ascent()) / 2, paint)
        return bitmap
    }

    /** Asks Talk's service to keep the camera open for the window's preview ([on]) or let it go. */
    internal fun preview(context: Context, on: Boolean) {
        val chat = chat ?: return
        previewOn = on
        runCatching {
            context.startForegroundService(
                Intent(context, TalkReadyService::class.java).setAction(TalkReadyService.ACTION_PREVIEW)
                    .putExtra(TalkReadyService.EXTRA_CHAT, chat).putExtra(TalkReadyService.EXTRA_VIDEO, on),
            )
        }.onFailure { Log.w(TAG, "no camera preview", it) }
    }

    /**
     * Push's gesture, the shared one (PushGesture; docs/design.md, "One Push gesture"), for the bar at its edge: hold for
     * voice, slide toward the screen's inside to the lock for hands-free video, onto Chat's place for hands-free voice
     * (or the urgent bell), toward the bar's edge to let the press go and swipe the bar. Made with the bar ([makeBar]).
     */
    internal var pushGesture: com.chencohen.ptt.talk.live.PushGesture? = null

    internal fun touch(context: Context, v: View, e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_UP) FloatingFace.trace(context, "push ${MotionEvent.actionToString(e.actionMasked)}")
        // Ringing: the button answers.
        ringing?.let {
            if (e.actionMasked == MotionEvent.ACTION_UP) answer(context)
            return true
        }
        // Only a finger that went down on Push's own circle is Push's: the grip and the bar's empty part are the bar's, and
        // a drag or a tap that starts there never starts a push (2026-12-01, hen).
        if (e.actionMasked == MotionEvent.ACTION_DOWN && rowTouch?.pushes != true) return false
        // The face while I'm hands-free (FloatingFace, its teal microphone): a tap stops my sending, as Stop did.
        if (FloatingFace.on() && locked) {
            val inside = e.x >= 0 && e.y >= 0 && e.x <= v.width && e.y <= v.height
            if (e.actionMasked == MotionEvent.ACTION_UP && inside && e.eventTime - e.downTime < android.view.ViewConfiguration.getLongPressTimeout()) {
                stopPill?.performClick()
            }
            return true
        }
        // A silenced Push (BarButtons.Press.UNSILENCE): this whole touch sends nothing; let go on it, the silence goes.
        if (e.actionMasked == MotionEvent.ACTION_DOWN) unsilencing = !folded && chat?.let { silencedPush(context, it) } == true
        if (unsilencing) {
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                unsilencing = false
                if (e.x >= 0 && e.y >= 0 && e.x <= v.width && e.y <= v.height) chat?.let { com.chencohen.ptt.silence(context, it, false) }
            }
            if (e.actionMasked == MotionEvent.ACTION_CANCEL) unsilencing = false
            return true
        }
        // The lock view's guard against talking by accident (2026-12-21, hen: "dangerous that the push button in lock
        // screen is without some gesture"): nothing while the phone is in a pocket, and the microphone opens only after
        // Push has been held still for a moment.
        if (lockHost != null && !talking && !lockArmed) return lockGuard(context, v, e)
        if (lockArmed && (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL)) lockArmed = false
        val gesture = pushGesture ?: return true
        val density = context.resources.displayMetrics.density
        fun follow(steps: List<com.chencohen.ptt.talk.live.PushGesture.Step>) {
            for (step in steps) when (step) {
                com.chencohen.ptt.talk.live.PushGesture.Step.Down -> {
                    startTalk(context, video = false)
                    runStarted = talkStarted
                    showLockHint(true)
                }
                // Slid onto the side target: it only lights; the push goes hands-free (voice, or urgent on the bell) once
                // let go on it, and sliding off puts it out (2026-12-01, hen).
                com.chencohen.ptt.talk.live.PushGesture.Step.Target -> {
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    if (!gesture.urgent) sideVoice = true
                    // Taken: the target swells a little.
                    (if (gesture.bell) bellHint else micHint)?.animate()?.scaleX(1.15f)?.scaleY(1.15f)?.setDuration(120)?.start()
                }
                com.chencohen.ptt.talk.live.PushGesture.Step.LockTarget ->
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                com.chencohen.ptt.talk.live.PushGesture.Step.Leave -> {
                    sideVoice = false
                    listOf(bellHint, micHint).forEach { it?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(120)?.start() }
                }
                // Starting to slide up: the camera opens now, so the video starts fast at the lock.
                // Sliding back down (or away, or let go) closes it again; the chat's camera lets go after COOL_AFTER_MS.
                is com.chencohen.ptt.talk.live.PushGesture.Step.Warm -> if (step.on) {
                    if (!warming && cameraAllowed(context)) {
                        warming = true
                        showMode(context)
                    }
                } else if (warming && !locked && !sendingVideo) {
                    warming = false
                    showMode(context)
                }
                com.chencohen.ptt.talk.live.PushGesture.Step.AskCamera -> {
                    gesture.reset()
                    chat?.let { askCamera(context, it) }
                }
                is com.chencohen.ptt.talk.live.PushGesture.Step.Lock -> if (talking && !locked) {
                    locked = true
                    lockSince = System.currentTimeMillis()
                    if (step.kind == com.chencohen.ptt.talk.live.LockKind.URGENT) becomeUrgent(context)
                    if (step.kind == com.chencohen.ptt.talk.live.LockKind.VIDEO) {
                        // At the lock: hands-free video until Stop. The voice so far goes as it is; the video burst
                        // follows, one run (the store's: it renews it).
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                        showLockHint(false)
                        showLocked(true)
                        sendingVideo = !messagingState(context).value.callStage.going
                        goingLive = false
                        com.chencohen.ptt.lockPush(context, step.kind)
                        showMode(context)
                        refreshTop(context)
                        Log.i(TAG, "hands-free video")
                    } else {
                        // Let go on the side target: hands-free voice until Stop (2026-11-26, hen), urgent when it was the bell.
                        showLocked(true)
                        com.chencohen.ptt.lockPush(context, step.kind)
                        refreshTop(context)
                        Log.i(TAG, if (step.kind == com.chencohen.ptt.talk.live.LockKind.URGENT) "urgent lock: hands-free voice until Stop" else "voice lock: hands-free voice until Stop")
                    }
                }
                // Let go, held: it sends. A quick tap is nothing (2026-11-29, hen: "tap shouldn't do anything"): the
                // store decides (PushRuns: let go unsent, nothing kept).
                is com.chencohen.ptt.talk.live.PushGesture.Step.Up -> {
                    if (gesture.phase == com.chencohen.ptt.talk.live.PushGesture.Phase.SWIPING) {
                        // Toward the bar's edge: the bar is being swiped, though the finger started on Push. What was
                        // said so far goes; the microphone is off from here.
                        barDrag = true
                        v.isPressed = false
                        showLockHint(false)
                    }
                    // The merged card's face: a tap opens the chat. By the touch's own times: starting the push can hold
                    // this thread past the tap's time before the lift is read.
                    val tapped = mergedTop() && e.actionMasked == MotionEvent.ACTION_UP &&
                        e.eventTime - downEventAt < com.chencohen.ptt.talk.live.PushGesture.TAP_MS
                    // A tap's push is cancelled outright: the store's own tap rule goes by when it hears of the lift,
                    // and opening the chat holds that back, so the tap went out as a push (seen on a slow emulator,
                    // 2026-12-03).
                    // A grab of the bar from the face (off it soon after going down, or swiped): nothing is sent
                    // (2026-12-12, hen: "it many times send push accidently"; PushGesture.GRAB_MS).
                    if (step.grab) Log.i(TAG, "a grab of the bar, not a push: nothing sent")
                    endTalk(context, send = !tapped && !step.grab)
                    if (tapped) {
                        Log.i(TAG, "face tapped: the chat opens")
                        // After the cancel has reached the service, which waits for this thread too.
                        chat?.let { c -> main.postDelayed({ if (pill != null) toggleCardChat(context, c) }, TAP_CHAT_MS) }
                    }
                }
                is com.chencohen.ptt.talk.live.PushGesture.Step.Swipe -> {
                    dragSample(awayAt(e), e.eventTime, first = false)
                    dragBar(step.dp * density)
                }
                is com.chencohen.ptt.talk.live.PushGesture.Step.SwipeEnd -> {
                    barDrag = false
                    dropBar(context, step.dp * density, step.cancelled)
                }
            }
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                barDrag = false
                downEventAt = e.eventTime
                // Folded: Push isn't there to press; the bar comes out first.
                if (folded) {
                    unfold()
                    return true
                }
                dragSample(awayAt(e), e.eventTime, first = true)
                if (talking) {
                    // A tap (or the lock) started it; this one sends.
                    gesture.reset()
                    locked = false
                    endTalk(context, send = true)
                } else {
                    locked = false
                    // The card as it is at the press: while Push is held its buttons stay where they are, whatever joins
                    // the card or leaves it (BarCard).
                    cardAtDown = cardLevels
                    downAtDown = downGoal
                    // A plain push never opens the camera: only the slide up does (the gesture's Warm).
                    warming = false
                    downY = e.rawY
                    downX = e.rawX
                    urgent = false
                    sideVoice = false
                    goingLive = false
                    pressedAt = System.currentTimeMillis()
                    follow(gesture.down(System.currentTimeMillis(), someoneCantHear(context), cameraAllowed(context)))
                    FloatingMerged.update(context)
                }
                v.isPressed = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (folded) return true
                // The press couldn't start (the Talk screen opened instead): nothing more of it here.
                if (!talking && gesture.phase == com.chencohen.ptt.talk.live.PushGesture.Phase.HELD) gesture.reset()
                gesture.camera(cameraAllowed(context))
                follow(gesture.move((e.rawX - downX) / density, (e.rawY - downY) / density, System.currentTimeMillis()))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (folded) return true
                val cancelled = e.actionMasked == MotionEvent.ACTION_CANCEL
                if (gesture.phase != com.chencohen.ptt.talk.live.PushGesture.Phase.SWIPING) {
                    v.isPressed = false
                    showLockHint(false)
                }
                val now = System.currentTimeMillis()
                follow(if (cancelled) gesture.cancel(now) else gesture.up(now))
            }
        }
        return true
    }

    /** The phone's proximity sensor is covered (a pocket, a face) while the lock view is up: Push does nothing. */
    @Volatile internal var pocket = false

    /** The lock view's press has been held long enough: the push runs from here, the touch going on as Push's own. */
    private var lockArmed = false
    private var lockDown: MotionEvent? = null
    private var lockArm: Runnable? = null

    /**
     * A press on Push on the lock view before it opens the microphone ([com.chencohen.ptt.talk.live.LockWake.ARM_MS]):
     * Push shrinks a little while it is held; lifted or moved off before then, nothing at all; held, a buzz and the
     * push starts as if the finger had just gone down, the rest of the touch Push's as everywhere.
     */
    private fun lockGuard(context: Context, v: View, e: MotionEvent): Boolean {
        fun disarm() {
            lockArm?.let { main.removeCallbacks(it) }
            lockArm = null
            lockDown?.recycle()
            lockDown = null
            v.isPressed = false
            button?.animate()?.scaleX(pushScale)?.scaleY(pushScale)?.setDuration(120)?.start()
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                disarm()
                if (pocket) {
                    Log.i(TAG, "lock view: Push pressed with the phone covered, ignored")
                    return true
                }
                lockDown = MotionEvent.obtain(e)
                v.isPressed = true
                button?.animate()?.scaleX(pushScale * 0.9f)?.scaleY(pushScale * 0.9f)?.setDuration(com.chencohen.ptt.talk.live.LockWake.ARM_MS)?.start()
                val arm = Runnable {
                    val down = lockDown ?: return@Runnable
                    lockArm = null
                    if (pocket) return@Runnable disarm()
                    lockArmed = true
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                    Log.i(TAG, "lock view: Push held, the push starts")
                    lockDown = null
                    touch(context, v, down)
                    down.recycle()
                }
                lockArm = arm
                main.postDelayed(arm, com.chencohen.ptt.talk.live.LockWake.ARM_MS)
            }
            MotionEvent.ACTION_MOVE -> {
                val down = lockDown ?: return true
                val density = context.resources.displayMetrics.density
                if (kotlin.math.hypot((e.rawX - down.rawX) / density, (e.rawY - down.rawY) / density) > com.chencohen.ptt.talk.live.LockWake.ARM_SLOP_DP) disarm()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> disarm()
        }
        return true
    }

    /**
     * This press turned urgent (slid onto the bell; or on the microphone as someone stopped hearing: the target turns
     * into the bell under the thumb, the chat's way).
     */
    internal fun becomeUrgent(context: Context) {
        if (sideVoice) {
            sideVoice = false
            sideBell = true
            micHint?.animate()?.alpha(0f)?.setDuration(220)?.start()
            bellHint?.apply { scaleX = 1.15f; scaleY = 1.15f }?.animate()?.alpha(1f)?.setDuration(220)?.start()
            sideLabel?.setText(R.string.talk_urgent)
        }
        urgent = true
        markUrgent(context)
        showUrgent(context)
    }

    /** The push button red with a bell while my push is urgent; Pink again after. */
    internal fun showUrgent(context: Context) {
        (button?.background as? GradientDrawable)?.setColor(if (urgent) URGENT else PINK)
        if (urgent) button?.setImageResource(R.drawable.ic_bubble_bell)
        refreshTop(context)
        FloatingMerged.update(context)
    }

    /** The lock on the screen's inside of the push button while it is held (above it at the bottom). */
    internal fun showLockHint(on: Boolean) {
        val lock = lockHint ?: return
        val push = pushBox ?: return
        val upright = dock.edge.upright
        if (on) {
            // Level with the push button, wherever it sits in the pill.
            val holder = pillWindow ?: return
            hintsOn = true
            // The label's room at the bar's ends, while it shows.
            fitBar(holder.context)
            // Docked at the bottom with the card: the lock is on the card's hold level, in the bar's own view, and the
            // lock's room beside the bar stays out of the window (BarCard.stack).
            val inRow = mergedTop() || com.chencohen.ptt.talk.live.FloatDock.card(dock, FloatingWindows.videoPlace) == com.chencohen.ptt.talk.live.CardSide.BOTTOM
            homeLock(inRow)
            hintsRoom?.visibility = if (inRow) View.GONE else View.VISIBLE
            lock.animate().cancel()
            sideLabel?.animate()?.cancel()
            // The lock as Push's (Mute's slide may have drawn it as the camera on).
            paintTarget(lock, null)
            lock.scaleX = 1f
            lock.scaleY = 1f
            lock.setImageResource(R.drawable.ic_bubble_lock)
            lock.id = View.NO_ID
            lock.contentDescription = null
            cameraOffHint?.apply { animate().cancel(); visibility = View.INVISIBLE }
            placeLock()
            lock.alpha = 0f
            lock.visibility = View.VISIBLE
            lock.animate().alpha(1f).setDuration(150).start()
            // The slide target, in Chat's place: the bell only while someone can't hear now. Chat gives way to it in the
            // same 150 ms.
            sideBell = someoneCantHear(push.context)
            listOf(micHint to !sideBell, bellHint to sideBell).forEach { (hint, shown) ->
                hint ?: return@forEach
                hint.animate().cancel()
                hint.scaleX = 1f
                hint.scaleY = 1f
                hint.alpha = 0f
                hint.visibility = View.VISIBLE
                if (shown) hint.animate().alpha(1f).setDuration(150).start()
            }
            fadeHints(1f, 150, null)
            sideLabel?.let { label ->
                label.setText(if (sideBell) R.string.talk_urgent else R.string.talk_hands_free)
                label.alpha = 0f
                label.visibility = View.VISIBLE
                label.animate().alpha(1f).setDuration(150).start()
            }
            placeSide()
            main.removeCallbacks(sideWatch)
            main.postDelayed(sideWatch, 300)
        } else if (hintsOn) {
            // They go as they came, faded, and Chat's face comes back under the target, in the 300 ms and curve of the
            // bar's own move ([morphPill]): at a lock, the targets going and Push growing into Stop are one move
            // (2026-11-29, hen: "fix animations"; they had vanished in one frame).
            hintsOn = false
            val ease = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
            listOf(lock, micHint, bellHint, cameraOffHint, sideLabel).forEach { v ->
                v ?: return@forEach
                v.animate().cancel()
                v.animate().alpha(0f).setDuration(300).setInterpolator(ease).withEndAction { if (!hintsOn) v.visibility = View.INVISIBLE }.start()
            }
            fadeHints(0f, 300, ease)
            main.removeCallbacks(sideWatch)
            main.postDelayed({
                if (hintsOn) return@postDelayed
                // The face bar keeps the room (its window never moves for a hold: FloatingWindows.fitBar).
                if (!FloatingFace.shape() || mergedTop()) hintsRoom?.visibility = View.GONE
                // Faded out: the window back to the bar and its shadow.
                pillWindow?.let { fitBar(it.context) }
            }, 320)
        }
    }

    // ---- Mute's slide (the shared MuteGesture; 2026-12-01, hen) -------------------------------------------------

    /** What a slide on Mute can do now in the bar's chat (the shared MuteGesture.offerFor); null: only the tap. */
    internal fun muteOffer(context: Context): com.chencohen.ptt.talk.live.MuteGesture.Target? {
        val chat = chat ?: return null
        if (ringing != null || folded) return null
        val state = messagingState(context).value
        val run = state.talk.runs[chat]
        return com.chencohen.ptt.talk.live.MuteGesture.offerFor(run?.handsFree == true, run?.state, run?.video == true, state.callStage.going)
    }

    /**
     * Mute's own touches while its slide offers something (else the plain click): a tap stops as before; held, the
     * camera's target shows where Push's would (on: the lock's place; off: Chat's), lights while the finger is on it,
     * and only letting go there switches.
     */
    private fun muteTouch(context: Context, v: View, e: MotionEvent): Boolean {
        val gesture = muteGesture ?: return false
        val density = context.resources.displayMetrics.density
        fun follow(steps: List<com.chencohen.ptt.talk.live.MuteGesture.Step>) {
            for (step in steps) when (step) {
                com.chencohen.ptt.talk.live.MuteGesture.Step.Stop -> v.performClick()
                com.chencohen.ptt.talk.live.MuteGesture.Step.Light -> v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                com.chencohen.ptt.talk.live.MuteGesture.Step.Leave -> Unit
                is com.chencohen.ptt.talk.live.MuteGesture.Step.Camera -> {
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                    switchCamera(context, step.on)
                }
                is com.chencohen.ptt.talk.live.MuteGesture.Step.Warm -> coolOrWarm(context, step.on)
                com.chencohen.ptt.talk.live.MuteGesture.Step.AskCamera -> {
                    gesture.reset()
                    coolOrWarm(context, false)
                    showLockHint(false)
                    letGoOfMute(context)
                    v.isPressed = false
                    chat?.let { askCameraSending(context, it) }
                }
            }
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val offer = muteOffer(context)?.takeIf { rowTouch?.pushes == true } ?: return false
                muteDownX = e.rawX
                muteDownY = e.rawY
                v.isPressed = true
                follow(gesture.down(offer, cameraAllowed(context)))
                // The card as under Push (BarCard): the buttons stay where they are, my face makes the target room.
                cardAtDown = cardLevels
                downAtDown = downGoal
                muteHolding = true
                refreshTop(context)
                showMuteHint(offer)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!gesture.held) return true
                gesture.camera(cameraAllowed(context))
                val had = gesture.target
                follow(gesture.offers(muteOffer(context)))
                if (had != null && gesture.target == null) {
                    showLockHint(false)
                    letGoOfMute(context)
                }
                follow(gesture.move((e.rawX - muteDownX) / density, (e.rawY - muteDownY) / density))
                paintMute(gesture)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!gesture.held) return true
                v.isPressed = false
                follow(gesture.offers(muteOffer(context)))
                showLockHint(false)
                // Before the switch: the card and my pill move together, one move.
                letGoOfMute(context)
                follow(if (e.actionMasked == MotionEvent.ACTION_CANCEL) gesture.cancel() else gesture.up())
            }
        }
        return true
    }

    /** Mute's hold is over: the card folds its hold level. */
    private fun letGoOfMute(context: Context) {
        if (!muteHolding) return
        muteHolding = false
        refreshTop(context)
    }

    /** The camera warms for a slide toward it, or cools again; never while my video goes. */
    private fun coolOrWarm(context: Context, on: Boolean) {
        if (on) {
            if (!warming && cameraAllowed(context)) {
                warming = true
                showMode(context)
            }
        } else if (warming && !sendingVideo) {
            warming = false
            showMode(context)
            releaseCamera(context)
        }
    }

    /**
     * The bar doesn't want the camera while my talk goes on: said to the store (it lets go a moment later, once no
     * video of mine goes). Talk is ready keeps it through its talk back, which here goes on (hands-free, now voice).
     */
    private fun releaseCamera(context: Context) = com.chencohen.ptt.warmTalkCamera(context.applicationContext, null)

    /**
     * My hands-free goes on with the camera [on] or off (the store's Lock(VIDEO) or Lock(VOICE): the burst changes,
     * one run, one time). The bar's own drawing follows: my pill grows into the box, or the box goes back into it.
     */
    private fun switchCamera(context: Context, on: Boolean) {
        val callOn = messagingState(context).value.callStage.going
        if (talking) {
            if (on) {
                sideVoice = false
                sendingVideo = !callOn
            } else {
                // The box goes back into the pill with its last picture.
                freezeMineUnlessLive()
                sendingVideo = false
                warming = false
                sideVoice = true
            }
            goingLive = false
        } else if (!on) {
            warming = false
        }
        com.chencohen.ptt.lockPush(context, if (on) com.chencohen.ptt.talk.live.LockKind.VIDEO else com.chencohen.ptt.talk.live.LockKind.VOICE)
        showMode(context)
        if (!on) releaseCamera(context)
        refreshTop(context)
        Log.i(TAG, "mute slide: camera ${if (on) "on" else "off"}")
    }

    /** The camera isn't allowed yet: the chat opens, where Android asks; my hands-free goes on. */
    private fun askCameraSending(context: Context, chat: String) {
        // Android can't ask over the lock screen (the lock view, as Push's askCamera): the slide just does nothing.
        if (lockHost != null) return
        if (talking) letGoOfPress(context)
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java).setAction(TalkNotifications.ACTION_TALK).putExtra(Notifications.EXTRA_USER, chat)
                    .putExtra(MainActivity.EXTRA_ASK_CAMERA, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        dismissNow()
    }

    /**
     * Mute's target while it is held, shown as Push's targets are: the camera on at the lock's place on the screen's
     * inside, or the camera off in Chat's place, which gives way to it.
     */
    private fun showMuteHint(target: com.chencohen.ptt.talk.live.MuteGesture.Target) {
        val lock = lockHint ?: return
        val off = cameraOffHint ?: return
        val holder = pillWindow ?: return
        val on = target == com.chencohen.ptt.talk.live.MuteGesture.Target.CAMERA_ON
        hintsOn = true
        fitBar(holder.context)
        val inRow = com.chencohen.ptt.talk.live.FloatDock.card(dock, FloatingWindows.videoPlace) == com.chencohen.ptt.talk.live.CardSide.BOTTOM
        homeLock(inRow)
        hintsRoom?.visibility = if (inRow || !on) View.GONE else View.VISIBLE
        listOf(lock, micHint, bellHint, off, sideLabel).forEach {
            it ?: return@forEach
            it.animate().cancel()
            it.visibility = View.INVISIBLE
        }
        val hint = if (on) lock else off
        hint.tag = null
        hint.scaleX = 1f
        hint.scaleY = 1f
        if (on) {
            lock.setImageResource(R.drawable.ic_bubble_video)
            lock.id = R.id.float_camera_on
            lock.contentDescription = lock.context.getString(R.string.call_camera_on)
            placeLock()
        }
        paintTarget(hint, 0f)
        hint.alpha = 0f
        hint.visibility = View.VISIBLE
        hint.animate().alpha(1f).setDuration(150).start()
        fadeHints(if (on) 0f else 1f, 150, null)
        if (!on) {
            sideLabel?.let { label ->
                label.setText(R.string.call_camera_off)
                label.alpha = 0f
                label.visibility = View.VISIBLE
                label.animate().alpha(1f).setDuration(150).start()
            }
            placeSide()
        }
    }

    private fun paintMute(gesture: com.chencohen.ptt.talk.live.MuteGesture) {
        val target = gesture.target ?: return
        val hint = (if (target == com.chencohen.ptt.talk.live.MuteGesture.Target.CAMERA_ON) lockHint else cameraOffHint) ?: return
        paintTarget(hint, gesture.toTarget)
        val scale = if (gesture.onTarget) 1.15f else 1f
        if (hint.tag != scale) {
            hint.tag = scale
            hint.animate().scaleX(scale).scaleY(scale).alpha(1f).setDuration(120).start()
        }
    }

    /** A target's fill: [near] null the lock's plain look; else faint as the thumb nears it, full only while on it. */
    private fun paintTarget(hint: View, near: Float?) {
        val context = hint.context
        val fill = when {
            near == null -> BAR
            near >= 1f -> PINK
            else -> androidx.core.graphics.ColorUtils.blendARGB(BAR, PINK, near * 0.35f)
        }
        hint.background = GradientDrawable().apply {
            cornerRadius = dp(context, if (hint === lockHint) 21 else 24).toFloat()
            setColor(fill)
            setStroke(rimPx(context), RIM)
        }
    }

    /**
     * The side target and its label, in the place right beside Push on its left (Silence's, which steps aside for it;
     * Chat's where there is no Silence) and put again on every frame of the bar's shaping ([shapePill]):
     * that place moves with the card, and they are never left where the press found it (2026-12-01, hen: my face
     * landed on the microphone). The label above the target at the top, under it at the bottom, above it upright.
     */
    internal fun placeSide() {
        if (mergedTop()) return FloatingMerged.placeSide()
        if (FloatingFace.on()) return pill?.let { FloatingFace.placeSide(it.context) } ?: Unit
        val chat = chatButton ?: return
        val c = chat.context
        // From Chat's place to the one right left of Push: past Chat (or the faces) as far as Silence is there.
        val past = sideSlotAt(c) - dp(c, 8)
        val x = chat.translationX + if (dock.edge.upright) 0f else past
        val y = chat.translationY + if (dock.edge.upright) past else 0f
        listOf(micHint, bellHint, cameraOffHint).forEach { it?.translationX = x; it?.translationY = y }
        val label = sideLabel ?: return
        if (label.visibility != View.VISIBLE) return
        label.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        if (dock.edge.upright) {
            // Above the target, centred on the bar.
            label.translationX = (dp(c, BAR_DP) - label.measuredWidth) / 2f
            label.translationY = y - label.measuredHeight - dp(c, 6)
        } else {
            // Centred on the target, 9 dp above it (the bar is at the top), else 9 dp under it.
            label.translationX = x + dp(c, 24) - label.measuredWidth / 2f
            label.translationY = if (dock.edge == DockEdge.TOP) y - label.measuredHeight - dp(c, 9)
            else y + dp(c, 48) + dp(c, 9)
        }
    }

    /**
     * The lock level with Push, on the screen's inside of it: in its room beside the bar ([hintsRoom], moved onto the
     * card's lower level at the top dock by [shapePill]), or, at the bottom card, on the hold level in the bar's own view.
     */
    internal fun placeLock() {
        if (mergedTop()) return FloatingMerged.placeLock()
        val lock = lockHint ?: return
        val push = pushBox ?: return
        val holder = pillWindow ?: return
        val c = holder.context
        if (lock.parent === pill) {
            // On the hold level just above the buttons, over Push; the level is a hold's height ([BarCard.HOLD_DP]) tall.
            val down = pill?.let { (it.height - dp(c, BAR_DP) - (if (lockWords != null) dp(c, LOCK_WORDS_DP) else 0)).coerceAtLeast(0) } ?: 0
            lock.translationX = push.translationX + push.width / 2f - lock.width.coerceAtLeast(dp(c, 42)) / 2f
            lock.translationY = down - dp(c, com.chencohen.ptt.talk.live.BarCard.HOLD_DP.toInt()) + (dp(c, com.chencohen.ptt.talk.live.BarCard.HOLD_DP.toInt()) - dp(c, 58)) / 2f
            return
        }
        val upright = dock.edge.upright
        val at = IntArray(2).also { push.getLocationInWindow(it) }
        if (upright) {
            lock.translationX = 0f
            lock.translationY = (at[1] + push.height / 2 - holder.height / 2).toFloat()
        } else {
            lock.translationX = (at[0] + push.width / 2 - holder.width / 2).toFloat()
            lock.translationY = 0f
        }
    }

    /** The lock's view in the bar itself ([inRow]) or in its room beside it. */
    internal fun homeLock(inRow: Boolean) {
        val lock = lockHint ?: return
        val row = pill ?: return
        val room = hintsRoom as? FrameLayout ?: return
        val c = row.context
        if (inRow && lock.parent !== row) {
            (lock.parent as? android.view.ViewGroup)?.removeView(lock)
            row.addView(lock, FrameLayout.LayoutParams(dp(c, 42), dp(c, 58), Gravity.LEFT or Gravity.TOP))
        } else if (!inRow && lock.parent !== room) {
            (lock.parent as? android.view.ViewGroup)?.removeView(lock)
            lock.translationX = 0f
            lock.translationY = 0f
            room.addView(lock, if (dock.edge.upright) FrameLayout.LayoutParams(dp(c, 58), dp(c, 42), Gravity.CENTER) else FrameLayout.LayoutParams(dp(c, 42), dp(c, 58), Gravity.CENTER))
        }
    }

    /** Chat's face gives its place to the side target ([to] 1) or takes it back (0), in [ms]. */
    internal fun fadeHints(to: Float, ms: Long, ease: android.animation.TimeInterpolator?) {
        hintsFade?.cancel()
        hintsFade = android.animation.ValueAnimator.ofFloat(hintsShown, to).apply {
            duration = ms
            if (ease != null) interpolator = ease
            addUpdateListener {
                hintsShown = it.animatedValue as Float
                if (mergedTop()) {
                    pill?.let { row -> FloatingMerged.shape(row.context) }
                    return@addUpdateListener
                }
                // The face: its slide target's slot grows or goes before it, the face kept put.
                if (FloatingFace.on()) return@addUpdateListener shapePill()
                chatButton?.alpha = pillChat * barShown * (1f - hintsShown)
                muteButton?.alpha = pillMute * barShown * (1f - hintsShown)
            }
            start()
        }
    }

    /**
     * Someone in this chat can't hear a push now (ChatLive.cantHear, as the chat's own side target and chips): this push
     * was saved there, or, told nothing, their phone says Do Not Disturb, silent, a call, or a mute of my pushes.
     */
    internal fun someoneCantHear(context: Context): Boolean = chat?.let { view(context).chat(it).cantHear.isNotEmpty() } == true

    /**
     * While Push is held: the side target follows who can hear, the microphone and the bell changing places in one
     * move (a cross-fade, 220 ms). Once slid onto it, it stays what it was.
     */
    internal val sideWatch = object : Runnable {
        override fun run() {
            val lock = lockHint ?: return
            if (!hintsOn || pillWindow == null) return
            val bell = someoneCantHear(lock.context)
            // The shared gesture hears of it too: with the thumb on the microphone, letting go is urgent.
            pushGesture?.hearing(bell)
            if (bell != sideBell && !urgent && !sideVoice) {
                sideBell = bell
                micHint?.animate()?.alpha(if (bell) 0f else 1f)?.setDuration(220)?.start()
                bellHint?.animate()?.alpha(if (bell) 1f else 0f)?.setDuration(220)?.start()
                sideLabel?.let { label ->
                    val middle = label.translationX + label.width / 2f
                    label.setText(if (bell) R.string.talk_urgent else R.string.talk_hands_free)
                    label.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                    label.translationX = middle - label.measuredWidth / 2f
                }
            }
            main.postDelayed(this, 300)
        }
    }

    /** Hands-free: the push button's place is "■ Stop". */
    internal fun showLocked(on: Boolean) {
        stopShown = on
        updateStop()
        morphPill()
    }

    internal var stopShown = false

    internal fun shapePill() {
        val row = pill ?: return
        val context = row.context
        if (mergedTop()) return FloatingMerged.shape(context)
        FloatingMerged.leave(context)
        if (FloatingFace.shape()) return shapeFace(row)
        FloatingFace.leave(context)
        val upright = dock.edge.upright
        val pad = dp(context, 8)
        val gap = barGap(context)
        val side = dp(context, 48)
        val bar = dp(context, BAR_DP)
        val stopLength = dp(context, PUSH_DP)
        val middle = dp(context, PUSH_DP) + (stopLength - dp(context, PUSH_DP)) * pillStop
        // The faces when several chats talk to me: one per chat, 6 dp apart, where the one chat button was.
        val faceGap = dp(context, 6)
        val faces = (side + faceGap) * (facesCount - 1).coerceAtLeast(0) * pillFaces * pillChat
        val chat = (side + gap) * pillChat + faces
        // Docked with the pills' card (the top, or the bottom with the pills there): its levels beside the buttons, as wide
        // as they need. The row is as tall as the bar and the card; the buttons are [down] in it.
        val card = if (upright) 0f else pillCard
        // The lock view's words: the slide's hint over the buttons, each one's word under it.
        val wordsAbove = if (lockWords != null && !upright) dp(context, LOCK_HINT_DP) else 0
        val wordsUnder = if (lockWords != null && !upright) dp(context, LOCK_WORDS_DP) else 0
        val length = maxOf(barLength(context, pillStop, pillChat, pillDecline, pillMute, pillFaces, pillHang), if (upright) 0 else (cardWidth.toInt() / 2) * 2)
        fitBar(context, length)
        // During a move the window keeps one size: the row goes where the bar is now in it, Push staying put.
        placeRow(context, length)
        val lp = row.layoutParams
        val (w, h) = if (upright) bar to length else length to (bar + card.toInt() + wordsAbove + wordsUnder)
        // At the top the card grows downward under the buttons ([pillDown] is how far down they are); at the bottom the
        // buttons are always the lowest level, and the bar's window grows upward from them: they stay at the row's own
        // bottom as the row is laid out (a frame behind this one), so Push never moves.
        val down = if (upright) 0f else if (dock.edge == DockEdge.BOTTOM) (row.height - bar - wordsUnder).coerceAtLeast(0).toFloat() else pillDown + wordsAbove
        hintsRoom?.translationY = if (dock.edge == DockEdge.TOP) pillDown - pillCard else 0f
        if (lp.width != w || lp.height != h) {
            lp.width = w
            lp.height = h
            row.layoutParams = lp
        }
        // [at] along the bar (left to right, or top to bottom upright), centred across it.
        fun put(v: View, at: Float, across: Int) {
            if (upright) {
                v.translationX = (bar - across) / 2f
                v.translationY = at
            } else {
                v.translationX = at + (length - barLength(context, pillStop, pillChat, pillDecline, pillMute, pillFaces, pillHang)) / 2f
                v.translationY = down + (bar - across) / 2f
            }
        }
        // The card's divider between its two levels.
        val line = divider ?: View(context).apply {
            setBackgroundColor(CARD_DIVIDER)
            row.addView(this, FrameLayout.LayoutParams(1, maxOf(1, dp(context, 1) / 2), Gravity.LEFT or Gravity.TOP))
        }.also { divider = it }
        if (card > 0.5f) {
            val lineLp = line.layoutParams
            val lineW = (length - 2 * dp(context, 16)).coerceAtLeast(1)
            if (lineLp.width != lineW) {
                lineLp.width = lineW
                line.layoutParams = lineLp
            }
            line.translationX = dp(context, 16).toFloat()
            // Under the buttons (the lower level) or above them (the pills' level).
            line.translationY = if (cardLevels == com.chencohen.ptt.talk.live.CardLevels.PILLS_BELOW) bar.toFloat() else down - line.height
            line.alpha = (card / maxOf(cardGoal, card)).coerceIn(0f, 1f) * barShown
            line.visibility = View.VISIBLE
        } else line.visibility = View.INVISIBLE
        // Push's start: past Chat (or the faces) and Silence.
        val pushAt = pad + chat + (side + gap) * pillMute
        val centre = pushAt + middle / 2
        chatButton?.let {
            put(it, pad.toFloat(), side)
            // While Push is held the slide target has its place ([showLockHint]). The faces take its place.
            it.alpha = pillChat * barShown * (1f - hintsShown) * (1f - pillFaces)
            it.visibility = if (pillChat > 0f && pillFaces < 1f) View.VISIBLE else View.INVISIBLE
        }
        // The capsule behind the chosen face, sliding to another on a tap (one move); the others dimmed.
        val cap = capsule ?: View(context).apply {
            background = GradientDrawable().apply { cornerRadius = dp(context, 28).toFloat(); setColor(CAPSULE) }
            row.addView(this, 0, FrameLayout.LayoutParams(dp(context, 56), dp(context, 56), Gravity.LEFT or Gravity.TOP))
        }.also { capsule = it }
        put(cap, pad - dp(context, 4) + (side + faceGap) * capsuleAt, dp(context, 56))
        cap.alpha = pillFaces * pillChat * barShown * (1f - hintsShown)
        cap.visibility = if (pillFaces > 0f) View.VISIBLE else View.INVISIBLE
        val order = faceChats.ifEmpty { faceViews.keys.toList() }
        faceViews.forEach { (c, v) ->
            val i = order.indexOf(c).coerceAtLeast(0)
            put(v, pad + (side + faceGap) * i * pillFaces, side)
            val chosen = c == this.chat
            v.alpha = pillFaces * pillChat * barShown * (1f - hintsShown) * (if (chosen) 1f else FACE_DIM) * (if (c in faceChats) 1f else pillFaces)
            v.visibility = if (pillFaces > 0f) View.VISIBLE else View.INVISIBLE
        }
        // Stop comes in over the button it grows out of, over the whole of the move: the button stays whole under
        // it until Stop is all there, so the red is never thinner on the way (2026-11-29, hen: "fix animations"; the
        // two had cross-faded in the move's first third, each half gone at its middle: the button went dark for a
        // moment and Stop was there before its shape had grown).
        pushBox?.let {
            put(it, centre - dp(context, PUSH_DP) / 2f, dp(context, PUSH_DP))
            it.alpha = barShown
            it.visibility = if (pillStop < 1f) View.VISIBLE else View.INVISIBLE
        }
        stopPill?.let {
            put(it, centre - stopLength / 2f, dp(context, PUSH_DP))
            it.alpha = pillStop * barShown
            it.visibility = if (pillStop > 0f) View.VISIBLE else View.INVISIBLE
        }
        closeButton?.let {
            put(it, (length - pad - side).toFloat(), side)
            it.alpha = pillDecline * barShown
            it.visibility = if (pillDecline > 0f) View.VISIBLE else View.INVISIBLE
        }
        // Silence right before Push (above it, upright), always in the same place; it steps aside while the side target
        // has that place.
        muteButton?.let {
            put(it, (pad + chat).toFloat(), side)
            it.alpha = pillMute * barShown * (1f - hintsShown)
            it.visibility = if (pillMute > 0f) View.VISIBLE else View.INVISIBLE
            (it.background as? GradientDrawable)?.setColor(androidx.core.graphics.ColorUtils.blendARGB(MUTE_FILL, MUTED_FILL, pillMuted))
        }
        // Hang up right after Push (under it, upright), as far in as the bar has grown for it.
        hangButton?.let {
            put(it, pushAt + middle + gap * pillHang, side)
            it.alpha = pillHang * barShown
            it.scaleX = 0.6f + 0.4f * pillHang
            it.scaleY = it.scaleX
            it.visibility = if (pillHang > 0f) View.VISIBLE else View.INVISIBLE
            hangBadge?.alpha = pillBadge
        }
        lockWords?.let { placeLockWords(context, it, down + (bar + dp(context, PUSH_DP)) / 2f) }
        // The side target, its label and the lock keep Chat's and Push's place as the card moves.
        if (hintsOn) {
            placeSide()
            placeLock()
        }
    }

    /** [shapePill] in the face mode (FloatingFace): the window fitted, the row sized, the views put along the bar. */
    private fun shapeFace(row: FrameLayout) {
        val context = row.context
        val upright = dock.edge.upright
        val bar = FloatingFace.barAcross(context)
        val length = FloatingFace.length(context, pillChat)
        fitBar(context, length)
        placeRow(context, length)
        val lp = row.layoutParams
        val (w, h) = if (upright) bar to length else length to bar
        if (lp.width != w || lp.height != h) {
            lp.width = w
            lp.height = h
            row.layoutParams = lp
        }
        hintsRoom?.translationY = 0f
        divider?.visibility = View.INVISIBLE
        FloatingFace.place(context, pillChat, barShown) { v, at, across ->
            if (upright) {
                v.translationX = (bar - across) / 2f
                v.translationY = at
            } else {
                v.translationX = at
                v.translationY = (bar - across) / 2f
            }
        }
        if (hintsOn || hintsShown > 0f) {
            placeSide()
            placeLock()
        }
    }

    /**
     * The bar's numbers for the card ([BarCard]), in pixels: its length, and where Chat's and Push's centres are from its
     * centre, as [shapePill] puts them now.
     */
    internal fun barSizes(context: Context): com.chencohen.ptt.talk.live.BarSizes {
        val density = context.resources.displayMetrics.density
        val pad = dp(context, 8)
        val gap = barGap(context)
        val side = dp(context, 48)
        val faceGap = dp(context, 6)
        val len = barLength(context, pillStop, pillChat, pillDecline, pillMute, pillFaces, pillHang).toFloat()
        val faces = (side + faceGap) * (facesCount - 1).coerceAtLeast(0) * pillFaces * pillChat
        val chat = (side + gap) * pillChat + faces
        val stopLength = dp(context, PUSH_DP)
        val middle = dp(context, PUSH_DP) + (stopLength - dp(context, PUSH_DP)) * pillStop
        // "Chat's place" to the card is the side target's: right left of Push (Silence's place).
        return com.chencohen.ptt.talk.live.BarSizes.at(
            density, len, sideSlotAt(context) + side / 2f - len / 2f, pad + chat + (side + gap) * pillMute + middle / 2 - len / 2f,
        )
    }

    /**
     * Where the place right left of Push starts, from the bar's start: Silence's, Chat's without it. The side target
     * and Mute's camera off show there.
     */
    private fun sideSlotAt(context: Context): Float {
        val side = dp(context, 48)
        val gap = barGap(context)
        val faces = (side + dp(context, 6)) * (facesCount - 1).coerceAtLeast(0) * pillFaces * pillChat
        val chat = (side + gap) * pillChat + faces
        return dp(context, 8) + chat - (side + gap) * (1f - pillMute).coerceAtMost(pillChat)
    }

    /** The card gone at once (the bar is lifted, or a drag of it began): no move, the buttons where the bar alone has them. */
    internal fun closeCardNow() {
        if (pillCard == 0f && cardGoal == 0f && pillDown == 0f && cardWidth == 0f) return
        pillMorph?.cancel()
        pillMorph = null
        pillCard = 0f
        cardGoal = 0f
        pillDown = 0f
        downGoal = 0f
        cardWidth = 0f
        cardWidthGoal = 0f
        cardOn = false
        cardLevels = com.chencohen.ptt.talk.live.CardLevels.NONE
        cardPlan = null
        fitLocked = false
        shapePill()
    }

    // ---- Directions: everything about the bar's gestures is counted from its edge, not from the screen's bottom ----

    /** Someone is talking in the bar's chat, or I am, or a call rings, or the bar is in my hand. */
    internal fun busy(): Boolean = talking || locked || stopShown || burstLive || ringing != null || moving || barDrag ||
        outside?.let { it.theirs != LiveKind.None || it.mine != LiveKind.None } == true ||
        groupCells.values.any { it.cell.on }

    internal fun liveVideo(): Boolean = burstVideo || sendingVideo || goingLive || outside?.let { it.theirs == LiveKind.Video || it.mine == LiveKind.Video } == true

    /**
     * The chat's hands-free push goes on here (2026-11-27, hen: "when I'm transmitting hands-free from the chat screen
     * and exit to the home screen it should keep transmitting with the floating layout"): my run, the shared store's
     * (PushRuns: its renewals, the microphone and camera kept since the lock), is drawn here from now, Stop in Push's
     * place, as the floating view says ([follow]: its chat is off the screen and my run there goes on). [video]: my
     * camera; [urgent]: the bell's. Nothing is pressed or let go here. Main thread.
     */
    internal fun takeOverNow(app: Context, chat: String, title: String, video: Boolean, urgent: Boolean) {
        this.app = app
        if (pillWindow == null && !addPill(app)) return
        if (this.chat != chat) setHere(app, chat)
        this.chat = chat
        this.title = title
        // Mine shows in its place, one item (it came over in place: [inPlace]).
        this.urgent = urgent
        sideVoice = !video && !urgent
        locked = true
        lockSince = System.currentTimeMillis()
        showLocked(true)
        sendingVideo = video && cameraAllowed(app)
        goingLive = false
        talking = true
        drawnSince = System.currentTimeMillis()
        val run = messagingState(app).value.talk.runs[chat]
        talkStarted = run?.since?.takeIf { it > 0 } ?: System.currentTimeMillis()
        runStarted = talkStarted
        (button?.background as? GradientDrawable)?.apply { setColor(PINK); setStroke(dp(app, 4), 0x80FFB3A8.toInt()) }
        if (urgent) showUrgent(app)
        showMode(app)
        refreshTop(app)
        Log.i(TAG, "hands-free ${if (video) "video" else "voice"} drawn here, the same run")
    }

    /**
     * The bar's buttons: Push, or Stop sending in its place while I send hands-free (the chat's live view: BarButtons);
     * left of it Silence, always (2026-12-01, hen: the bar's chat's 5-minute mute, lit while it is on, Push grey then),
     * right of it the one Hang up while any chat is live to me ([HangUps], shared and tested). Only a change moves the
     * bar (morphPill).
     */
    internal fun updateHang(context: Context) {
        val shownNow = chat?.let { c ->
            val shown = view(context).chat(c).bar
            if (lockHost == null) shown else com.chencohen.ptt.talk.live.LockWake.bar(shown)
        } ?: com.chencohen.ptt.talk.live.BarButtons.NONE
        val mute = shownNow.silence != com.chencohen.ptt.talk.live.BarButtons.Silence.HIDDEN
        val mutedNow = if (mute) shownNow.silence == com.chencohen.ptt.talk.live.BarButtons.Silence.ON else chatMuted
        val hung = updateHangUps(context)
        if (!hung && mute == muteShown && mutedNow == chatMuted && shownNow.main == barMain) return
        barMain = shownNow.main
        muteShown = mute
        chatMuted = mutedNow
        morphPill()
    }

    /** The bar's Hang up as it should be now; true when it comes or goes, or its number does. */
    private fun updateHangUps(context: Context): Boolean {
        if (pill == null) return false
        val list = com.chencohen.ptt.withPretended(hangList.update(view(context), System.currentTimeMillis()))
        // Names and colours again only when something changed (this runs on the pulse).
        val state = messagingState(context).value
        val key = listOf(list, state.talkSettings, state.contacts, state.groups, lightPage(context))
        if (key != looksOf) {
            looksOf = key
            hangLooks = com.chencohen.ptt.hangUpLooks(context, state, list, lightPage(context))
            paintHang(context)
        }
        // A call that rings has its own buttons; an open menu closes with the last chat.
        FloatingHangMenu.rows(if (ringing == null) hangLooks else emptyList())
        val there = hangLooks.isNotEmpty()
        // The number stays as it is while the button goes.
        val several = if (there) com.chencohen.ptt.talk.live.HangUpButton.badge(hangLooks.size) != null else hangSeveral
        if (there == hangThere && several == hangSeveral) return false
        hangThere = there
        hangSeveral = several
        return true
    }

    /**
     * The one Hang up: Silence's grey disc with the flat handset in a soft red (2026-12-01, hen), and the number of
     * chats on its corner with two or more.
     */
    private fun hangView(context: Context): FrameLayout {
        fun dp(v: Int) = dp(context, v)
        val handset = ImageView(context).apply {
            setImageResource(R.drawable.ic_call_end)
            val pad = dp(10)
            setPadding(pad, pad, pad, pad)
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val badge = TextView(context).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(HANG_RED) }
            setTextColor(Color.WHITE)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 11f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
            alpha = pillBadge
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        hangBadge = badge
        return FrameLayout(context).apply {
            id = R.id.float_hang
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(MUTE_FILL) }
            visibility = View.INVISIBLE
            alpha = 0f
            clipChildren = false
            clipToPadding = false
            addView(handset, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            // On its right corner in either language.
            addView(badge, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.TOP or Gravity.RIGHT).apply {
                topMargin = -dp(3)
                rightMargin = -dp(3)
            })
            setOnClickListener { tapHang(context) }
        }
    }

    private fun paintHang(context: Context) {
        val button = hangButton ?: return
        val first = hangLooks.firstOrNull() ?: return
        val several = com.chencohen.ptt.talk.live.HangUpButton.badge(hangLooks.size)
        if (several != null) hangBadge?.text = several.toString()
        button.contentDescription = if (several != null) context.getString(R.string.talk_hang_up_menu, several)
        else context.getString(R.string.talk_hang_up_with, android.text.BidiFormatter.getInstance().unicodeWrap(first.name))
    }

    /** A tap on Hang up ([com.chencohen.ptt.talk.live.HangUpButton]): the one call ends, or the menu opens or closes. */
    private fun tapHang(context: Context) {
        if (!hangThere || ringing != null || FloatingHangMenu.justClosed()) return
        val button = hangButton ?: return
        when (val tap = com.chencohen.ptt.talk.live.HangUpButton.tap(hangLooks.map { it.chat }, FloatingHangMenu.isOpen)) {
            is com.chencohen.ptt.talk.live.HangUpButton.Tap.End -> hangUpFromBar(context, listOf(tap.chat))
            is com.chencohen.ptt.talk.live.HangUpButton.Tap.Menu ->
                if (tap.open) FloatingHangMenu.open(context, button, hangLooks) { chats -> hangUpFromBar(context, chats) }
                else FloatingHangMenu.close()
            com.chencohen.ptt.talk.live.HangUpButton.Tap.Nothing -> Unit
        }
    }

    /** [chats]' calls end, each on its own. */
    private fun hangUpFromBar(context: Context, chats: List<String>) {
        // The lock view closes with its last call, unless my own sending goes on in the bar's chat (another chat hung
        // up): its Stop stays, no microphone or camera stays on with nothing shown.
        val last = hangLooks.none { it.chat !in chats }
        chats.forEach { endCall(context, it) }
        if (last && !talking && !locked) lockHost?.acted?.invoke()
    }

    /**
     * Hang up [chat] (2026-11-30, hen: "just end the call with her, not mutes her"; one chat at a time):
     * Talk.endCall, the one shared call, does it all in its own order: my push there let go, what of theirs plays
     * stopped, that room left, they told so their hands-free ends; nobody muted. When it is the bar's own chat, the bar
     * only puts its own press away first, without letting go itself (a second let-go by the service raced it).
     */
    internal fun endCall(context: Context, chat: String) {
        Log.i(TAG, "hang up $chat")
        if (!endPretended(chat)) {
            if (chat == this.chat) dropMine(context)
            com.chencohen.ptt.endCall(context, chat)
        }
        refreshTop(context)
        updateHang(context)
    }

    /** My press here and its hands-free put away, the shared code letting it go (Talk.endCall, a hang-up that came). */
    internal fun dropMine(context: Context) {
        if (!locked && !talking) return
        locked = false
        endTalk(context, send = true, release = false)
    }

    /**
     * The bar's drawing of my press follows my push's run in the shared store (PushRuns): ended there (Stop elsewhere,
     * refused, the server's limit, a call), it stops drawing it here, after a moment for a press of its own to reach
     * the store through Talk is ready.
     */
    internal fun followRun(context: Context) {
        val chat = chat ?: return
        if (!talking && !locked) return
        if (System.currentTimeMillis() - drawnSince < com.chencohen.ptt.talk.live.LiveRun.GAP_MS) return
        if (messagingState(context).value.talk.runs[chat] != null) return
        Log.i(TAG, "my run ended in the shared store: the bar stops drawing it")
        dropMine(context)
    }

    /** The last call end seen for the bar's chat (TalkUiState.hungUp): a new one drops my hands-free here. */
    internal var hungUpSeen: com.chencohen.ptt.talk.HungUp? = null

    /** They (or I, elsewhere) ended the call in the bar's chat: my hands-free here ends too. */
    internal fun followHangUp(context: Context) {
        val chat = chat ?: return
        val h = messagingState(context).value.talk.hungUp[chat]
        val follows = com.chencohen.ptt.talk.HungUp.follows(hungUpSeen, h, System.currentTimeMillis())
        hungUpSeen = h
        if (!follows || h == null) return
        if (locked || talking) Log.i(TAG, "the call ended (${h.by.ifEmpty { "me" }}): my hands-free here ends")
        // Talk let my push go already (Talk.endCall, takeHungUp).
        dropMine(context)
    }

    /**
     * Silence, beside Push: the bar's chat's 5-minute mute on, whether or not anyone is live there, or off ([silence],
     * the chat screen's own). It ends no call and leaves no room (Hang up is [endCall]).
     */
    internal fun mute(context: Context) {
        val chat = chat ?: return
        Log.i(TAG, if (chatMuted) "unsilence" else "silence")
        com.chencohen.ptt.silence(context, chat, !chatMuted)
        refreshTop(context)
        updateHang(context)
    }

    /**
     * Dismiss · 5 min on the lock view: the one dismiss (TalkDismiss: their talker is told, urgent still comes
     * through), the chat's room left, and the view closes. My own sending ends too (sent): no microphone or camera
     * stays on with its Stop gone.
     */
    internal fun dismissOnLock(context: Context) {
        val chat = chat ?: return
        val app = context.applicationContext as? TalkApp ?: return
        Log.i(TAG, "dismiss on the lock view")
        if (talking || locked) {
            locked = false
            endTalk(context, send = true)
        }
        TalkDismiss.dismiss(app, chat, "lock screen")
        app.scope.launch { com.chencohen.ptt.hangUpTalk(app, chat) }
        lockHost?.acted?.invoke()
    }

    /** The pill to what it should be now (Push or Stop, with or without Chat), in one eased move. */
    internal fun morphPill() {
        // Stop sending in Push's place while I send hands-free.
        var toStop = if (stopShown || barMain == com.chencohen.ptt.talk.live.BarButtons.Main.STOP_MINE) 1f else 0f
        // A call rings: Answer (the push button) and Decline, no Chat.
        var toChat = if (ringing == null) 1f else 0f
        val toDecline = 1f - toChat
        // Silence and Hang up: never while a call rings (Decline is there).
        var toMute = if (muteShown && ringing == null) 1f else 0f
        // While it comes in, it is already what it will be; while it goes, it stays what it was.
        val toMuted = if (muteShown) (if (chatMuted) 1f else 0f) else pillMuted
        if (pillMute == 0f && toMute > 0f) pillMuted = toMuted
        var toHang = if (hangThere && ringing == null) 1f else 0f
        val toBadge = if (hangSeveral) 1f else 0f
        // While it comes in, its number is already there.
        if (pillHang == 0f && toHang > 0f) pillBadge = toBadge
        var toFaces = facesGoal
        val toAt = capsuleGoal
        // The face mode (FloatingFace): the menu's share is Chat's, Silence's and Hang up's; Push is the face, never
        // Stop; held, the menu is away and the slide target's slot grows before the face with the hold targets
        // (hintsShown), the face kept put.
        if (FloatingFace.on()) {
            val m = if (heldHere()) 0f else if (FloatingFace.menuOut()) 1f else 0f
            toStop = 0f
            toChat = m
            toMute = m
            toHang = m
            toFaces = 0f
        }
        pillMorph?.cancel()
        pillMorph = null
        // The merged card has its own move; the bar's numbers are only kept as they would be, for when it is the bar
        // again.
        val row = pill
        if (row != null && mergedTop()) {
            pillStop = toStop
            pillChat = toChat
            pillDecline = toDecline
            pillMute = toMute
            pillMuted = toMuted
            pillHang = toHang
            pillBadge = toBadge
            pillFaces = toFaces
            capsuleAt = toAt
            fitLocked = false
            facesSettled()
            updateStop()
            FloatingMerged.update(row.context)
            return
        }
        if (pill == null || (pillStop == toStop && pillChat == toChat && pillDecline == toDecline && pillMute == toMute && pillMuted == toMuted &&
                pillHang == toHang && pillBadge == toBadge &&
                pillFaces == toFaces && capsuleAt == toAt && pillCard == cardGoal && pillDown == downGoal && cardWidth == cardWidthGoal)) {
            fitLocked = false
            return
        }
        val fromFaces = pillFaces
        val fromAt = capsuleAt
        val fromCard = pillCard
        val toCard = cardGoal
        val fromDown = pillDown
        val toDown = downGoal
        val fromCardW = cardWidth
        val toCardW = cardWidthGoal
        // One window for the whole move, holding the bar where it is and where it is going; it is fitted to the bar
        // again when the move ends (2026-11-29: the window refitted on every frame of a move).
        pill?.context?.let { c ->
            fitLocked = false
            holdWindow(
                c,
                barSpan(c, maxOf(barLength(c, pillStop, pillChat, pillDecline, pillMute, pillFaces, pillHang), cardWidth.toInt()), pushFromCentre(c, pillStop, pillChat, pillDecline, pillMute, pillFaces, pillHang)),
                barSpan(c, maxOf(barLength(c, toStop, toChat, toDecline, toMute, toFaces, toHang), cardWidthGoal.toInt()), pushFromCentre(c, toStop, toChat, toDecline, toMute, toFaces, toHang)),
            )
        }
        val fromStop = pillStop
        val fromChat = pillChat
        val fromDecline = pillDecline
        val fromMute = pillMute
        val fromMuted = pillMuted
        val fromHang = pillHang
        val fromBadge = pillBadge
        pillMorph = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300
            interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener {
                val f = it.animatedValue as Float
                pillStop = fromStop + (toStop - fromStop) * f
                pillChat = fromChat + (toChat - fromChat) * f
                pillDecline = fromDecline + (toDecline - fromDecline) * f
                pillMute = fromMute + (toMute - fromMute) * f
                pillHang = fromHang + (toHang - fromHang) * f
                pillBadge = fromBadge + (toBadge - fromBadge) * f
                pillMuted = fromMuted + (toMuted - fromMuted) * f
                pillFaces = fromFaces + (toFaces - fromFaces) * f
                capsuleAt = fromAt + (toAt - fromAt) * f
                pillCard = fromCard + (toCard - fromCard) * f
                pillDown = fromDown + (toDown - fromDown) * f
                cardWidth = fromCardW + (toCardW - fromCardW) * f
                updateStop()
                muteButton?.let { b ->
                    b.contentDescription = b.context.getString(if (pillMuted >= 0.5f) R.string.talk_unsilence else R.string.talk_silence)
                    b.isSelected = pillMuted >= 0.5f
                }
                shapePill()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    // Cancelled: the next move carries on from here, the window still held for it.
                    if (cancelled) return
                    fitLocked = false
                    facesSettled()
                    shapePill()
                }
            })
            start()
        }
    }

    /** During a move of the bar ([morphPill]): the window keeps the size it was given for the move. */
    internal var fitLocked = false

    /** The bar's length along its edge for these shares of its parts (shapePill's sum). */
    /** The room between the bar's buttons: wider on the lock view, where each has its word under it. */
    internal fun barGap(context: Context): Int = dp(context, if (lockHost != null) LOCK_GAP_DP else 12)

    /** The lock view's words on the bar (2026-12-21, hen chose Fable's B of lock-screen-call). */
    internal class LockWords(val hint: TextView, val quiet: TextView, val push: TextView, val hang: TextView)

    internal var lockWords: LockWords? = null

    /** The lock view's words, added to the bar's [row]: the slide's hint over Push, and a word under each button. */
    private fun addLockWords(context: Context, row: FrameLayout) {
        fun word(text: Int, size: Float, color: Int) = TextView(context).apply {
            setText(text)
            textSize = size
            setTextColor(color)
            maxLines = 1
            gravity = Gravity.CENTER
            // The buttons say the same to TalkBack.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val words = LockWords(
            hint = word(R.string.lock_slide_up, 12f, 0xB3FFFFFF.toInt()).apply {
                setPadding(dp(context, 10), dp(context, 3), dp(context, 10), dp(context, 3))
                background = GradientDrawable().apply { cornerRadius = dp(context, 12).toFloat(); setStroke(dp(context, 1), 0x4DFFFFFF) }
            },
            quiet = word(R.string.lock_quiet, 13f, Color.WHITE),
            push = word(R.string.talk_button, 13f, Color.WHITE),
            hang = word(R.string.call_hang_up, 13f, Color.WHITE),
        )
        val wrap = FrameLayout.LayoutParams.WRAP_CONTENT
        listOf(words.hint, words.quiet, words.push, words.hang).forEach { row.addView(it, FrameLayout.LayoutParams(wrap, wrap, Gravity.LEFT or Gravity.TOP)) }
        lockWords = words
    }

    /** The lock view's words where their buttons are now, [under] being Push's bottom in the row. */
    private fun placeLockWords(context: Context, words: LockWords, under: Float) {
        fun centreUnder(word: TextView, button: View?, text: Int? = null) {
            if (text != null && word.tag != text) {
                word.setText(text)
                word.tag = text
            }
            if (button == null || button.visibility != View.VISIBLE || button.alpha < 0.05f) {
                word.visibility = View.INVISIBLE
                return
            }
            word.visibility = View.VISIBLE
            word.alpha = button.alpha
            word.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            word.translationX = button.translationX + button.width.coerceAtLeast(button.layoutParams.width) / 2f - word.measuredWidth / 2f
            word.translationY = under + dp(context, 6)
        }
        centreUnder(words.quiet, chatButton)
        // Push's word, or Stop's while I send hands-free (my microphone in its place).
        val stopping = pillStop > 0.5f
        centreUnder(words.push, if (stopping) stopPill else pushBox, if (stopping) R.string.lock_stop_mic else R.string.talk_button)
        centreUnder(words.hang, hangButton)
        // The slide's hint over Push, while it isn't held and I'm not sending.
        val hint = words.hint
        val push = pushBox
        if (push == null || talking || stopping || hintsShown > 0f || push.visibility != View.VISIBLE) {
            hint.visibility = View.INVISIBLE
            return
        }
        hint.visibility = View.VISIBLE
        hint.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        hint.translationX = push.translationX + dp(context, PUSH_DP) / 2f - hint.measuredWidth / 2f
        hint.translationY = under - dp(context, PUSH_DP) - hint.measuredHeight - dp(context, 10)
    }

    internal fun barLength(context: Context, stop: Float, chatShown: Float, decline: Float, mute: Float, faces: Float, hang: Float): Int {
        if (FloatingFace.shape()) return FloatingFace.length(context, chatShown)
        val pad = dp(context, 8)
        val gap = barGap(context)
        val side = dp(context, 48)
        val stopLength = dp(context, PUSH_DP)
        val middle = dp(context, PUSH_DP) + (stopLength - dp(context, PUSH_DP)) * stop
        val faceRoom = (side + dp(context, 6)) * (facesCount - 1).coerceAtLeast(0) * faces * chatShown
        val chat = (side + gap) * chatShown + faceRoom
        return ((pad + chat + middle + (gap + side) * (mute + hang + decline) + pad) / 2).toInt() * 2
    }

    /** Push's centre from the bar's centre, along its edge, for these shares of its parts. */
    internal fun pushFromCentre(context: Context, stop: Float, chatShown: Float, decline: Float, mute: Float, faces: Float, hang: Float): Float {
        if (FloatingFace.shape()) return FloatingFace.pushFromCentre(context, chatShown)
        val pad = dp(context, 8)
        val gap = barGap(context)
        val side = dp(context, 48)
        val stopLength = dp(context, PUSH_DP)
        val middle = dp(context, PUSH_DP) + (stopLength - dp(context, PUSH_DP)) * stop
        val faceRoom = (side + dp(context, 6)) * (facesCount - 1).coerceAtLeast(0) * faces * chatShown
        val chat = (side + gap) * chatShown + faceRoom
        return pad + chat + (side + gap) * mute + middle / 2f - barLength(context, stop, chatShown, decline, mute, faces, hang) / 2f
    }

    /** [pushFromCentre] as the bar is now. */
    internal fun pushNow(context: Context): Float = pushFromCentre(context, pillStop, pillChat, pillDecline, pillMute, pillFaces, pillHang)

    /** Test builds only (TestBubble): the pill as if locked hands-free ([on]) or not, nothing sent. */
    internal fun pretendLocked(on: Boolean) = main.post {
        if (pill == null) return@post
        lockSince = System.currentTimeMillis()
        showLocked(on)
    }

    /** The one button's words for TalkBack, as it is now (it has no words of its own). */
    internal fun updateStop() {
        val stop = stopPill ?: return
        stop.contentDescription = stop.context.getString(R.string.talk_stop_sending)
    }

    /** The camera isn't allowed yet: the chat opens, where Android asks. */
    internal fun askCamera(context: Context, chat: String) {
        // Android can't ask over the lock screen.
        if (lockHost != null) return
        if (talking) endTalk(context, send = true)
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java).setAction(TalkNotifications.ACTION_TALK).putExtra(Notifications.EXTRA_USER, chat)
                    .putExtra(MainActivity.EXTRA_ASK_CAMERA, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        dismissNow()
    }

    internal fun startTalk(context: Context, video: Boolean) {
        val chat = chat ?: return
        app = context.applicationContext
        // A push from the face is sending from the floating window: it reads what came before (2026-12-10, hen).
        pushedFromWindow(context, chat)
        // Video (hands-free): the camera too, unless a call has it (then voice only).
        val wantVideo = video && cameraAllowed(context)
        val callOn = messagingState(context).value.callStage.going
        sendingVideo = wantVideo && !callOn
        if (sendingVideo) goingLive = false
        talking = true
        drawnSince = System.currentTimeMillis()
        // The run's own time is the store's (MyPush.since, mySince); this is only until it has one.
        talkStarted = System.currentTimeMillis()
        // Glows while held.
        (button?.background as? GradientDrawable)?.apply { setColor(PINK); setStroke(dp(context, 4), 0x80FFB3A8.toInt()) }
        button?.setImageResource(R.drawable.ic_bubble_send)
        button?.contentDescription = context.getString(R.string.bubble_send)
        showMode(context)
        refreshTop(context)
        runCatching {
            context.startForegroundService(
                Intent(context, TalkReadyService::class.java).setAction(TalkReadyService.ACTION_TALK_BACK).putExtra(TalkReadyService.EXTRA_CHAT, chat)
                    .putExtra(TalkReadyService.EXTRA_VIDEO, sendingVideo),
            )
        }.onFailure {
            Log.w(TAG, "can't talk back from the floating window: the Talk screen opens", it)
            talking = false
            if (lockHost == null) {
                openTalk(context, chat)
                dismissNow()
            }
        }
    }

    /** My press goes on elsewhere (full screen): this window stops holding it, without letting it go. */
    internal fun letGoOfPress(context: Context) {
        talking = false
        locked = false
        sendingVideo = false
        goingLive = false
        talkStarted = 0L
        runStarted = 0L
        runCatching { context.startService(Intent(context, TalkReadyService::class.java).setAction(TalkReadyService.ACTION_HAND_BACK)) }
    }

    /**
     * My sending here ends; [release] false: the bar only stops drawing it, as the shared code lets it go. Released, it
     * goes through Talk is ready (after the press it began there, in order): a held press is let go (the store's tap
     * rule: a quick one sends nothing), a hands-free run stops.
     */
    internal fun endTalk(context: Context, send: Boolean, release: Boolean = true) {
        if (!talking) return
        // Stop: sending ends at once, and my box goes up showing my camera live: the room's track keeps reading it for
        // its linger, after the box is gone (2026-11-25, hen). With no room track, its last picture instead.
        if (sendingVideo) freezeMineUnlessLive()
        talking = false
        talkStarted = 0L
        locked = false
        warming = false
        goingLive = false
        runStarted = 0L
        showLocked(false)
        val c = chat
        val action = when {
            !release -> TalkReadyService.ACTION_HAND_BACK
            send -> TalkReadyService.ACTION_SEND
            else -> TalkReadyService.ACTION_CANCEL_TALK
        }
        val told = runCatching {
            context.startService(Intent(context, TalkReadyService::class.java).setAction(action).putExtra(TalkReadyService.EXTRA_CHAT, c))
        }.isSuccess
        // Talk is ready couldn't be reached: the store is told here, so a Stop is never lost.
        if (!told && release) (context.applicationContext as? TalkApp)?.let { a -> a.scope.launch { com.chencohen.ptt.endPush(a, c, send) } }
        (button?.background as? GradientDrawable)?.apply { setColor(PINK); setStroke(0, Color.TRANSPARENT) }
        urgent = false
        sideVoice = false
        sendingVideo = false
        showMode(context)
        refreshTop(context)
    }

    /** Close; while a call rings, Decline. */
    internal fun closeOrDecline(context: Context) {
        if (ringing != null) {
            context.sendBroadcast(Intent(context, CallActionReceiver::class.java).setAction(CallNotifications.ACTION_DECLINE))
            callGone(context)
            return
        }
        if (talking) endTalk(context, send = true)
        store.swipedAway()
        dismissNow()
    }

    // ---- The live row at the top -------------------------------------------------------------------------------

    /**
     * The bar's per-frame follow-ups. Its rim is still (2026-12-01, hen: "dont change the border"; a teal ring pulsed
     * round it with the voice before); only a ringing call draws it green.
     */
    internal val pulse = object : Runnable {
        override fun run() {
            val row = pill ?: return
            val context = row.context
            val state = messagingState(context).value
            val theirs = state.talk.playing?.takeIf { it.chat == chat }
            val level = when {
                talking -> com.chencohen.ptt.talk.TalkAudio.micLevel
                theirs != null -> com.chencohen.ptt.talk.TalkAudio.playLevel
                else -> 0f
            }.coerceIn(0f, 1f)
            val density = context.resources.displayMetrics.density
            val merged = mergedTop()
            // The merged card draws its own rim, and its Push (her face) has one size.
            if (ringing != null) barFace?.setStroke((density * 1.5f).toInt().coerceAtLeast(rimPx(context)), HERE)
            else if (!merged) barFace?.setStroke(rimPx(context), RIM)
            // Whole while it rings (Answer) or is locked; else as its ring has it, and grown with my voice.
            // The face (FloatingFace) keeps its one size: it never shrinks for their voice.
            val scale = if (merged) 1f else (if (ringing != null || locked || FloatingFace.on()) 1f else pushScale) * (1f + 0.15f * (if (talking) level else 0f))
            button?.scaleX = scale
            button?.scaleY = scale
            updateStop()
            updateFaces(context)
            followHangUp(context)
            followRun(context)
            updateHang(context)
            updatePushRing(context)
            // Their voice here: a clip playing, or anyone pushing in this chat now (the live view's talkers).
            if (FloatingFace.menuHere()) {
                val voice = theirs != null || chat?.let { c -> liveView(context, state).chats[c]?.talkers?.isNotEmpty() } == true
                if (FloatingFace.follow(context, voice) && !merged) morphPill()
            }
            FloatingFace.paint(context)
            FloatingMerged.update(context)
            main.postDelayed(this, 60)
        }
    }

    /** A call rings while the floating window shows: the pill becomes Answer (the push button) and Decline (Close). */
    fun incoming(context: Context, call: com.chencohen.ptt.calls.CallUi, @Suppress("UNUSED_PARAMETER") name: String) = main.post {
        if (pillWindow == null) return@post
        if (talking) endTalk(context, send = true)
        ringing = call
        FloatingMerged.leave(context)
        (button?.background as? GradientDrawable)?.setColor(HERE)
        button?.setImageResource(if (call.video) R.drawable.ic_bubble_video else R.drawable.ic_bubble_call)
        button?.contentDescription = context.getString(R.string.call_answer)
        morphPill()
        showMode(context)
    }

    /** The call stopped ringing (answered, declined, missed): the pill is Chat · Push · Close again. */
    fun callGone(context: Context) = main.post {
        if (ringing == null) return@post
        ringing = null
        (button?.background as? GradientDrawable)?.setColor(PINK)
        morphPill()
        showMode(context)
    }

    internal fun answer(context: Context) {
        ringing ?: return
        runCatching {
            context.startActivity(Intent(context, MainActivity::class.java).setAction(CallNotifications.ACTION_ANSWER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        callGone(context)
        dismissNow()
    }

    /**
     * To the chat: it opens under the floating window with their video already in its top panel (the same decoder
     * moves there), and the top box grows a little and fades into it (200 ms) instead of sliding away.
     */
    internal fun intoChat(context: Context, chat: String) {
        if (lockHost != null) return
        // My push in this chat goes on in the chat's screen as it is (2026-11-27, hen: "when returning from floating to
        // the chat screen the stream turned off, it should stay on"); one in another chat ends (sent).
        if (talking && this.chat == chat) {
            com.chencohen.ptt.talk.live.LiveHandoff.fromFloating(topOnScreen(), System.currentTimeMillis())
            val back = PendingBack(chat, sendingVideo, urgent, System.currentTimeMillis())
            val handsFree = locked
            pendingBack = back
            letGoOfPress(context)
            // Not taken by the chat after all (it didn't open): a held press is let go, so nothing goes on unseen; a
            // hands-free run goes on, the floating window drawing it again (2026-11-30: a chat slow to open stopped it;
            // leaving a live chat keeps hands-free going, 2026-11-27, hen).
            val app = context.applicationContext as? TalkApp
            main.postDelayed({
                if (pendingBack === back) {
                    pendingBack = null
                    if (handsFree) {
                        Log.i(TAG, "the chat didn't take my hands-free run back yet: it goes on, drawn here")
                        app?.let { refloat(it) }
                    } else {
                        Log.i(TAG, "the chat didn't take my press back: let go")
                        app?.scope?.launch { com.chencohen.ptt.endPush(app, chat, send = true) }
                    }
                }
            }, PENDING_BACK_MS)
        } else if (talking) {
            locked = false
            endTalk(context, send = true)
        }
        val row = pill
        if (outside != null) {
            // The floating chat's row: the floating chat grows into the app's chat (or, showing another, closes and
            // the chat opens the plain way), and the row goes with it.
            if (!QuickReplyWindow.intoChat(context, chat)) {
                openChat(context, chat)
                QuickReplyWindow.close(context)
            }
            row?.let { fadeOff(it, delay = 0L, ms = 200L) } ?: remove()
            return
        }
        // The pill itself grows into the chat (2026-11-26, hen: "an expanding transformation"): a window in its exact
        // place, shape and colour takes over and grows to the whole screen, the chat showing through; the pill's
        // buttons go in its first moments.
        val at = IntArray(2)
        val grows = row != null && row.isLaidOut && run {
            row.getLocationOnScreen(at)
            QuickReplyWindow.growFrom(
                context, chat, at[0], at[1] + row.translationY.toInt().coerceAtMost(0), at[0] + row.width, at[1] + row.height,
                radius = if (mergedTop()) FloatingMerged.corner(context) else minOf(row.width, row.height) / 2f, color = BAR,
            )
        }
        if (!grows) openChat(context, chat)
        topCard?.let { card ->
            // About the row's own middle.
            card.pivotX = card.width / 2f
            card.pivotY = restTop + (topMotion.rects.values.maxOfOrNull { it.bottom } ?: 0f) / 2
            card.animate().scaleX(1.1f).scaleY(1.1f).alpha(0f).setDuration(200).start()
        }
        row?.let { fadeOff(it, delay = if (grows) 80L else 0L, ms = if (grows) 120L else 200L) } ?: remove()
    }

    /** A tap on her face on the merged card: the chat opens in the card, or closes. */
    internal fun toggleCardChat(context: Context, chat: String) {
        if (QuickReplyWindow.cardOpen(chat)) {
            QuickReplyWindow.closeInCard(context)
            return
        }
        // It can't open there (no overlay window): the chat in the app, as before.
        if (!QuickReplyWindow.openInCard(context, chat, tapped = true) && QuickReplyWindow.cardChat != chat) intoChat(context, chat)
    }

    /**
     * A tap on a video of the merged card: the live talk full screen in the app, nothing dialled (docs/screens/calls.md).
     * Live now, the same press goes on there; this window only stops holding it (as the Full screen button did).
     */
    internal fun openFull(context: Context) {
        val chat = chat ?: return
        if (lockHost != null) return
        Log.i(TAG, "full screen from the card's video: $chat")
        if (talking) letGoOfPress(context)
        com.chencohen.ptt.openFullScreen(context, chat, fromFloating = true)
        openChat(context, chat)
        dismissNow()
    }

    internal fun openChat(context: Context, chat: String) = runCatching {
        context.startActivity(
            Intent(context, MainActivity::class.java).setAction(Notifications.ACTION_OPEN).putExtra(Notifications.EXTRA_USER, chat)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    internal fun openTalk(context: Context, chat: String) {
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java).setAction(TalkNotifications.ACTION_TALK).putExtra(Notifications.EXTRA_USER, chat)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
    }
}

/**
 * Push's ring on the floating bar (PushRing): a grey dashed ring the whole of its view, Push's one size
 * (PushRing.SIZE_DP, the Mute button's), and the red Push ([onCover] scales it, PushRing.redShare) inside it, growing
 * outward over it by [cover] until it is the whole of it in the room.
 */
internal class PushRingView(context: Context, private val onCover: (Float) -> Unit) : View(context) {
    private val density = context.resources.displayMetrics.density
    private val dashes = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 2 * density
        color = GREY
    }
    private var cover = 0f
    private var move: android.animation.ValueAnimator? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** One continuous move to [to] (1: the red covers the ring; 0: the grey dashes show). */
    fun coverTo(to: Float) {
        move?.cancel()
        move = android.animation.ValueAnimator.ofFloat(cover, to).apply {
            duration = 300
            addUpdateListener { cover = it.animatedValue as Float; onCover(cover); invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val stroke = com.chencohen.ptt.talk.live.PushRing.RING_DP * density
        val r = minOf(cx, cy) - stroke / 2
        val period = (2 * Math.PI * r / 16).toFloat()
        dashes.pathEffect = android.graphics.DashPathEffect(floatArrayOf(period * 0.55f, period * 0.45f), 0f)
        // Under the red Push (the view above this one), which covers the dashes once it is whole.
        if (cover < 1f) canvas.drawCircle(cx, cy, r, dashes)
    }

    companion object {
        /** The ring's grey, and Push's while someone can't hear (the library's muted grey). */
        const val GREY = 0xFF8A8F98.toInt()
    }
}
