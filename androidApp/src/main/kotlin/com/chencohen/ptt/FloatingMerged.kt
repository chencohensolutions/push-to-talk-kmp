package com.chencohen.ptt

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.ColorUtils
import com.chencohen.ptt.FloatingBar.heldHere
import com.chencohen.ptt.FloatingLook.BAR_DP
import com.chencohen.ptt.FloatingLook.HANG_RED
import com.chencohen.ptt.FloatingLook.MUTED_FILL
import com.chencohen.ptt.FloatingLook.MUTE_FILL
import com.chencohen.ptt.FloatingLook.PINK
import com.chencohen.ptt.FloatingLook.PUSH_DP
import com.chencohen.ptt.FloatingLook.RIM
import com.chencohen.ptt.FloatingLook.TAG
import com.chencohen.ptt.FloatingLook.URGENT
import com.chencohen.ptt.FloatingLook.dp
import com.chencohen.ptt.FloatingLook.lightPage
import com.chencohen.ptt.FloatingLook.main
import com.chencohen.ptt.FloatingLook.rimPx
import com.chencohen.ptt.FloatingLook.view
import com.chencohen.ptt.FloatingWindows.barShown
import com.chencohen.ptt.FloatingWindows.floating
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.talk.live.FaceCircle
import com.chencohen.ptt.talk.live.MRect
import com.chencohen.ptt.talk.live.MergedCard
import com.chencohen.ptt.talk.live.MergedInput
import com.chencohen.ptt.talk.live.MergedLayout
import com.chencohen.ptt.talk.live.MergedTimer
import com.chencohen.ptt.talk.live.SideState
import com.chencohen.ptt.ui.live.PillRings
import com.chencohen.ptt.util.Elapsed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The bar docked at the top as the merged card (hen 2026-12-02/03; docs/screens/notifications.md): Silence, her face
 * (Push) and Hang up in one row that never moves sideways, my colour on the rim while I send, one timer above her face.
 * The shared [MergedCard] says where everything is; this only draws it, in the bar's own views ([FloatingBar]), and takes
 * it from one state to the next in one move of 300 ms.
 */
internal object FloatingMerged {
    /** How much of each look that isn't a place there is, moved with the places. */
    private data class Look(val rim: Float, val muted: Float, val dim: Float, val hang: Float) {
        fun to(b: Look, f: Float): Look {
            fun at(a: Float, z: Float) = if (f >= 1f) z else a + (z - a) * f
            return Look(at(rim, b.rim), at(muted, b.muted), at(dim, b.dim), at(hang, b.hang))
        }
    }

    private const val RIM_DP = 2.5f
    private const val GLOW_DP = 6f
    private const val BUTTON_DP = 40
    private const val LOCK_DP = 34
    /** Of the chat's area, what isn't the messages: the writing line, the handle and the overlap with the row. */
    private const val CHAT_FIXED_DP = 62f

    /** The bar's views are the merged card's now. */
    private var shown = false
    private var layout: MergedLayout? = null
    private var goal: MergedLayout? = null
    private var look = Look(0f, 0f, 0f, 0f)
    private var goalLook = look
    private var move: android.animation.ValueAnimator? = null
    private var moveFrom: MergedLayout? = null
    private var restH = 0f

    private var glow: View? = null
    private var faceBox: FrameLayout? = null
    private var face: ImageView? = null
    private var circle: FaceCircleView? = null
    private var timer: TextView? = null
    private var pushFill: android.graphics.drawable.Drawable? = null
    private var grabParams: android.view.ViewGroup.LayoutParams? = null
    private var faceOf: String? = null
    /** The call's faces after hers in the row (the face bar), by user: each a ring round a face. */
    private val callViews = mutableListOf<Pair<String, FrameLayout>>()
    /** Her side held over the gap between her pushes (the shared HerHold). */
    private var herHold = com.chencohen.ptt.talk.live.HerHold()
    /**
     * Her video has shown and her side is still video (held or not): the row keeps her cell on it, with its last
     * picture, though a renewal's new push has none yet.
     */
    var holdsHerVideo = false
        private set
    private var mine = 0
    private var logged: String? = null

    /** The face is greyed now (she can't hear me). */
    private var grey = false

    /** The bar's window went: its views with it. */
    fun forget() {
        FloatingCall.followBar(null, 0)
        move?.cancel()
        move = null
        moveFrom = null
        restH = 0f
        shown = false
        layout = null
        goal = null
        look = Look(0f, 0f, 0f, 0f)
        goalLook = look
        glow = null
        faceBox = null
        face = null
        circle = null
        timer = null
        pushFill = null
        grabParams = null
        faceOf = null
        herHold = com.chencohen.ptt.talk.live.HerHold()
        holdsHerVideo = false
        logged = null
        grey = false
    }

    /**
     * What the card should be now, from the floating view and my own press here (which never waits for the store), and
     * the one move to it when it is somewhere else. Cheap when nothing changed: the bar's pulse calls it.
     */
    fun update(context: Context) {
        if (!FloatingBar.mergedTop()) return
        val row = FloatingBar.pill ?: return
        enter(context)
        val chat = FloatingBar.chat
        val live = chat?.let { view(context).chat(it) }
        val m = floating.merged?.takeIf { it.chat == chat }
        // Her side doesn't close and open again between her pushes (HerHold): Hang up never moves under a tap.
        val muted = live?.muted == true
        val her = herHold.of(
            chat, m?.her ?: SideState.QUIET, inCall = live?.callSince != null && !muted && live.hungUpHere != true,
            justTalked = FloatingWindows.burstLive && !muted, at = System.currentTimeMillis(),
        )
        val shows = FloatingRow.videosInCard() && FloatingRow.theirCell?.let { it.on && it.video } == true
        val holdVideo = her == SideState.VIDEO && (holdsHerVideo || shows)
        if (holdVideo != holdsHerVideo) {
            holdsHerVideo = holdVideo
            // Her cell stays on (or goes, the hold over).
            FloatingRow.refreshTop(context.applicationContext)
        }
        val me = when {
            heldHere() -> SideState.HOLD
            FloatingBar.talking && FloatingBar.locked ->
                if (FloatingBar.sendingVideo || FloatingBar.goingLive) SideState.VIDEO else SideState.HANDS_FREE
            else -> SideState.QUIET
        }
        // A video is in the card once its cell shows one (her first picture, my camera's): until then that side is as
        // hands-free voice. A group's videos stay in the row.
        val inCard = FloatingRow.videosInCard()
        val herVideo = inCard && (holdsHerVideo || FloatingRow.theirCell?.let { it.on && it.video } == true)
        val myVideo = inCard && FloatingRow.myCell?.let { it.on && it.video } == true
        val herDrawn = if (herVideo) SideState.VIDEO else if (her == SideState.VIDEO) SideState.HANDS_FREE else her
        val meDrawn = if (me == SideState.HOLD) me else if (myVideo) SideState.VIDEO else if (me == SideState.VIDEO) SideState.HANDS_FREE else me
        val density = context.resources.displayMetrics.density
        val screen = context.getSystemService(android.view.WindowManager::class.java).currentWindowMetrics.bounds
        // The chat in the card: another chat on the bar, and it goes.
        if (QuickReplyWindow.cardChat != null && QuickReplyWindow.cardChat != chat) QuickReplyWindow.dropCard(context)
        val chatOpen = QuickReplyWindow.cardOpen(chat)
        // The chat's area is its content: the messages' share is what the writing line and handle leave of it.
        val want = if (chatOpen) (QuickReplyWindow.cardHeightWanted() / density - CHAT_FIXED_DP).coerceAtLeast(0f) else 0f
        // The face bar's menu (FloatingFace): "···" beside her face, Silence · Chat · Hang up a row under it; the call's
        // faces after hers and its time in the same row (no pill of its own under the card, FloatingCall).
        val herHf = her == SideState.HANDS_FREE || her == SideState.VIDEO
        val callUsers = callUsers(context, live, meDrawn)
        val clock = (herHf || (FloatingBar.talking && FloatingBar.locked)) && !FloatingCall.drawnHere
        val input = MergedInput(
            herDrawn, meDrawn, chatOpen, want, screen.width() / density, screen.height() / density,
            faceMenu = FloatingFace.menuOut(), callFaces = callUsers.size, clock = clock,
        )
        callFaces(context, chat, callUsers)
        var target = MergedCard.layout(input)
        QuickReplyWindow.cardMost.intValue = (MergedCard.layout(input.copy(chatOpen = true, chatWant = 10_000f)).chat.h * density).roundToInt()
        val herHandsFree = her == SideState.HANDS_FREE || her == SideState.VIDEO
        // With two or more calls Hang up is their menu, whoever's face is on the card.
        val lit = com.chencohen.ptt.talk.live.BarButtons.hangLit(herHandsFree) || (FloatingBar.hangThere && FloatingBar.hangSeveral)
        val sending = FloatingBar.talking && live?.sendingShown == true
        val to = Look(
            if (sending) 1f else 0f, if (FloatingBar.chatMuted) 1f else 0f, if (live?.muted == true) 1f else 0f, if (lit) 1f else 0f,
        )
        mine = chat?.let { ring(context, it, true, null) } ?: PillRings.MINE_DEFAULT
        val faceCircle = live?.faceCircle ?: FaceCircle.DASHES
        paintFace(context, chat)
        circle?.let { c ->
            val member = chat?.let { if (Group.idOf(it) == null) it else live?.them?.user }
            val color = chat?.let { ring(context, it, false, member) } ?: PillRings.THEIRS_DEFAULT
            val level = if (faceCircle == FaceCircle.TALKING_HELD) com.chencohen.ptt.talk.TalkAudio.playLevel.coerceIn(0f, 1f) else 0f
            c.show(faceCircle, color, FloatingBar.urgent && FloatingBar.talking, level)
        }
        greyFace(faceCircle == FaceCircle.CANT_HEAR)
        // A held push has no timer, though it shows a video. Nor while the call shows under the card (FloatingCall):
        // one clock, the call's (2026-12-09, hen: every screen on the new call pill).
        if ((!herHandsFree && !(FloatingBar.talking && FloatingBar.locked)) || FloatingCall.drawnHere) target = target.copy(timer = target.timer.copy(alpha = 0f))
        showTimer(target, m?.timerSince?.takeIf { it > 0 } ?: live?.callSince?.takeIf { herHandsFree } ?: 0L, me)
        paintWords(context)
        val videos = listOfNotNull("hers".takeIf { herVideo }, "mine".takeIf { myVideo }).joinToString("+").ifEmpty { "none" }
        val line = "merged her=$her me=$me circle=$faceCircle timer=${target.timerKind} sending=$sending chat=${if (chatOpen) "open" else "closed"} videos=$videos" +
            if (!inCard && chat != null && Group.idOf(chat) != null) " (a group: videos stay in the row)" else ""
        if (line != logged) {
            logged = line
            Log.i(TAG, line)
        }
        if (target == goal && to == goalLook) return
        goal = target
        goalLook = to
        move?.cancel()
        move = null
        val from = layout
        // Not on screen yet: there at once.
        if (from == null || !row.isLaidOut) {
            layout = target
            look = to
            restH = target.card.h
            shape(context)
            fitRest(context)
            FloatingRow.cardWindow(context)
            chatWindow(context, target, target)
            return
        }
        val fromLook = look
        // One window for the whole move, holding where the card is and where it is going; the videos' the same.
        fit(context, from, target)
        moveFrom = from
        FloatingRow.cardWindow(context)
        chatWindow(context, from, target)
        move = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300
            interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener {
                val f = it.animatedValue as Float
                layout = MergedLayout.between(from, target, f)
                look = fromLook.to(to, f)
                shape(context)
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (cancelled) return
                    move = null
                    moveFrom = null
                    fitRest(context)
                    val taller = restH != target.card.h
                    restH = target.card.h
                    shape(context)
                    FloatingRow.cardWindow(context)
                    chatWindow(context, target, target)
                    // Other chats' pills, or a group's videos, rest by the card as it is now.
                    if (taller) {
                        FloatingRow.placeTop(context)
                        FloatingRow.anchorTop(context)
                    }
                }
            })
            start()
        }
    }

    /** The chat rect the chat's window is put at: where it is open, at either end of the move. */
    private var chatTop = 0f

    /**
     * The chat's window for a move from [from] to [to]: where the chat is open (both ends: from the higher top to the
     * lower bottom), so its content stays put on the screen while the card's edge passes over it.
     */
    private fun chatWindow(context: Context, from: MergedLayout, to: MergedLayout) {
        if (QuickReplyWindow.cardChat == null) return
        val open = listOf(from.chat, to.chat).filter { it.h > 0f }
        if (open.isEmpty()) return
        val holder = FloatingWindows.pillWindow ?: return
        val density = context.resources.displayMetrics.density
        chatTop = open.minOf { it.y }
        val bottom = open.maxOf { it.bottom }
        val cardTop = holder.paddingTop + (FloatingBar.pill?.translationY ?: 0f)
        QuickReplyWindow.fitCard(
            context, (cardTop + chatTop * density).roundToInt(), (open.last().w * density).roundToInt(), ((bottom - chatTop) * density).roundToInt(),
        )
        layout?.let { clipChat(context, it) }
    }

    /** This frame's cut of the chat: only what the card covers now, its content moving only as the row does. */
    private fun clipChat(context: Context, l: MergedLayout) {
        if (QuickReplyWindow.cardChat == null) return
        val (from, to) = ends() ?: return
        val density = context.resources.displayMetrics.density
        val width = (maxOf(from.chat.w, to.chat.w) * density).roundToInt()
        val down = if (from.chat.h > 0f && to.chat.h > 0f) (l.chat.y - chatTop) * density else 0f
        val side = ((width - l.card.w * density) / 2).coerceAtLeast(0f)
        val seenBottom = ((l.card.h - chatTop) * density).coerceAtLeast(0f)
        val seenTop = ((l.rowY + MergedCard.FACE / 2 - chatTop) * density).coerceAtLeast(0f)
        QuickReplyWindow.clipCard(
            down, android.graphics.Rect(side.toInt(), seenTop.toInt(), (width - side).roundToInt(), seenBottom.roundToInt().coerceAtLeast(seenTop.toInt())),
        )
    }

    /** The card's corners now, pixels. */
    fun corner(context: Context): Float = (layout?.card?.radius ?: MergedCard.RADIUS) * context.resources.displayMetrics.density

    /** The card's places at the two ends of its move (both the same at rest); null: no card. */
    fun ends(): Pair<MergedLayout, MergedLayout>? {
        val to = goal?.takeIf { shown } ?: return null
        return (moveFrom ?: to) to to
    }

    /** The card's height at rest (during a move: before it), in pixels. */
    fun restHeight(context: Context): Int = px(context, restH)

    /** The card moved without being shaped (a slide, a drag, a fade): its videos go with it. */
    fun follow(context: Context) {
        if (!shown || !FloatingRow.onCard) return
        layout?.let { FloatingRow.placeCardVideos(context, it, overVideoText()) }
    }

    /** The timer's text while it is drawn over the videos (either end of the move has one); null: the bar draws it. */
    private fun overVideoText(): CharSequence? {
        val (from, to) = ends() ?: return null
        val video = FloatingRow.onCard && listOf(from, to).any { it.videoHers.alpha > 0f || it.videoMine.alpha > 0f }
        return if (video) timer?.text ?: "" else null
    }

    /** The card's one timer: a white clock in a dark pill. */
    fun timerView(context: Context): TextView = TextView(context).apply {
        id = R.id.merged_timer
        setTextColor(Color.WHITE)
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14.5f)
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 600, false)
        gravity = Gravity.CENTER
        includeFontPadding = false
        maxLines = 1
        textDirection = View.TEXT_DIRECTION_LTR
        background = GradientDrawable().apply { cornerRadius = dp(context, 11).toFloat(); setColor(0xB8000000.toInt()) }
        visibility = View.INVISIBLE
    }

    /** The window as the card rests, or, during a move, as large as the move needs. */
    fun fitRest(context: Context) {
        val to = goal ?: return
        if (move != null) {
            fit(context, layout ?: to, to)
        } else {
            FloatingWindows.fitMerged(px(context, span(to)), null)
        }
    }

    private fun fit(context: Context, from: MergedLayout, to: MergedLayout) {
        FloatingWindows.fitMerged(px(context, maxOf(span(from), span(to))), px(context, maxOf(from.card.h, to.card.h)))
    }

    /** The window's width for [l]: centred on her face (the screen's middle), as far as the card goes either way. */
    private fun span(l: MergedLayout): Float = 2 * maxOf(-l.card.x, l.card.right)

    /** Her face's centre from the row's left edge (px), for a row [width] px wide as the card is now. */
    fun faceInRow(context: Context, width: Int): Float =
        layout?.let { origin(it, width, context.resources.displayMetrics.density) } ?: width / 2f

    /** Her face's centre from the row's left edge (px) for [l] in a row [width] px wide ([shape]'s whole-pixel shift). */
    private fun origin(l: MergedLayout, width: Int, density: Float): Float = width / 2f - (width / 2f + l.card.x * density).roundToInt()

    /**
     * The call's faces after hers in the face bar's row: mine while I'm hands-free (and not on video in the card), then
     * each other one hands-free in a group, but never her (her face is Push).
     */
    private fun callUsers(context: Context, live: com.chencohen.ptt.talk.live.ChatLive?, me: SideState): List<String> {
        live ?: return emptyList()
        val her = live.them?.user
        val mine = myUser(context)
        val others = live.talkers.filter { it.handsFree && it.user != her && it.user != mine }.map { it.user }.distinct()
        return listOfNotNull(mine.takeIf { me == SideState.HANDS_FREE }) + others
    }

    /** One view per face of [users] (in order), each its face in a ring of its bubble colour; the rest go. */
    private fun callFaces(context: Context, chat: String?, users: List<String>) {
        val row = FloatingBar.pill ?: return
        if (callViews.map { it.first } == users) return
        val keep = callViews.associate { it.first to it.second }
        callViews.filter { it.first !in users }.forEach { row.removeView(it.second) }
        callViews.clear()
        val size = dp(context, MergedCard.CALL_FACE.toInt())
        val me = myUser(context)
        for (user in users) {
            val v = keep[user] ?: FrameLayout(context).apply {
                val mine = user == me
                val color = chat?.let { ring(context, it, mine, user.takeIf { !mine }) } ?: if (mine) PillRings.MINE_DEFAULT else PillRings.THEIRS_DEFAULT
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(MUTE_FILL); setStroke(dp(context, 2), color) }
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                val photo = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(MUTE_FILL) }
                    outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                    clipToOutline = true
                    setImageBitmap(FloatingBar.letterFace(context, if (mine) context.getString(R.string.talk_you) else user))
                }
                val inner = size - 2 * dp(context, 4)
                addView(photo, FrameLayout.LayoutParams(inner, inner, Gravity.CENTER))
                loadFace(context, photo, user)
                row.addView(this, FrameLayout.LayoutParams(size, size, Gravity.LEFT or Gravity.TOP))
            }
            callViews += user to v
        }
    }

    /** [user]'s own face into [photo], when there is one. */
    private fun loadFace(context: Context, photo: ImageView, user: String) {
        val app = context.applicationContext as? TalkApp ?: return
        app.scope.launch {
            val id = kotlinx.coroutines.withTimeoutOrNull(10_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey(user) } }?.get(user) ?: return@launch
            val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, user, id) }.getOrNull() ?: return@launch
            main.post { photo.setImageBitmap(bitmap.asAndroidBitmap()) }
        }
    }

    private fun px(context: Context, v: Float): Int = (v * context.resources.displayMetrics.density).roundToInt()

    private fun ring(context: Context, chat: String, mine: Boolean, member: String?): Int =
        messagingState(context).value.let { state ->
            PillRings.ringOf(state.talkSettings, chat, mine, member, PillRings.membersOf(state, chat), myUser(context), lightPage(context))
        }

    /** The bar's views turned into the merged card's, once. */
    private fun enter(context: Context) {
        if (shown) return
        val row = FloatingBar.pill ?: return
        val box = FloatingBar.pushBox ?: return
        shown = true
        layout = null
        goal = null
        FloatingBar.pillMorph?.cancel()
        FloatingBar.pillMorph = null
        FloatingWindows.mergedPadding(true)
        val glowView = View(context).apply { background = GradientDrawable().apply { setColor(Color.TRANSPARENT) } }
        row.addView(glowView, 0, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        glow = glowView
        // Her face and its one circle, under Push, which stays the touch (its own 60 dp) and draws nothing here.
        val inner = FrameLayout(context).apply { clipChildren = false }
        val photo = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(MUTE_FILL) }
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val circleView = FaceCircleView(context)
        val size = dp(context, MergedCard.FACE.toInt())
        inner.addView(photo, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        inner.addView(circleView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        box.addView(inner, 0, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        faceBox = inner
        face = photo
        circle = circleView
        faceOf = null
        grey = false
        FloatingBar.button?.let { b ->
            pushFill = b.background
            b.background = null
            b.imageAlpha = 0
            b.scaleX = 1f
            b.scaleY = 1f
        }
        FloatingBar.pushRing?.visibility = View.INVISIBLE
        val time = timerView(context)
        row.addView(time, FrameLayout.LayoutParams(dp(context, MergedCard.TIMER_W.toInt()), dp(context, MergedCard.TIMER_H.toInt()), Gravity.LEFT or Gravity.TOP))
        timer = time
        FloatingBar.grabLine?.let { g ->
            grabParams = g.layoutParams
            g.id = R.id.merged_handle
            g.layoutParams = FrameLayout.LayoutParams(dp(context, MergedCard.HANDLE_W.toInt()), dp(context, MergedCard.HANDLE_H.toInt()), Gravity.LEFT or Gravity.TOP)
            (g.background as? GradientDrawable)?.setColor(Color.WHITE)
        }
        buttonSizes(context, dp(context, BUTTON_DP), dp(context, 9), dp(context, 8))
        FloatingBar.hangButton?.id = R.id.merged_hang
        listOf(FloatingBar.chatButton, FloatingBar.stopPill, FloatingBar.closeButton, FloatingBar.capsule, FloatingBar.divider)
            .forEach { it?.visibility = View.INVISIBLE }
        FloatingBar.faceViews.values.forEach { it.visibility = View.INVISIBLE }
    }

    /** Silence's and Hang up's size and their icons' room; the slide's targets the same, and the lock. */
    private fun buttonSizes(context: Context, side: Int, mutePad: Int, hangPad: Int) {
        fun size(v: View?, w: Int) {
            v ?: return
            val lp = v.layoutParams ?: return
            if (lp.width == w && lp.height == w) return
            lp.width = w
            lp.height = w
            v.layoutParams = lp
        }
        listOf(FloatingBar.muteButton, FloatingBar.hangButton, FloatingBar.micHint, FloatingBar.bellHint, FloatingBar.cameraOffHint)
            .forEach { size(it, side) }
        FloatingBar.muteIcon?.setPadding(mutePad, mutePad, mutePad, mutePad)
        (FloatingBar.hangButton?.getChildAt(0))?.setPadding(hangPad, hangPad, hangPad, hangPad)
        listOf(FloatingBar.micHint, FloatingBar.bellHint).forEach { (it as? ImageView)?.setPadding(mutePad, mutePad, mutePad, mutePad) }
    }

    /** Not the merged card any more (a call rings on the bar): its views as they were. The bar's shaping follows. */
    fun leave(context: Context) {
        if (!shown) return
        shown = false
        FloatingCall.followBar(null, 0)
        QuickReplyWindow.dropCard(context)
        move?.cancel()
        move = null
        moveFrom = null
        layout = null
        goal = null
        logged = null
        val row = FloatingBar.pill ?: return
        glow?.let { row.removeView(it) }
        timer?.let { row.removeView(it) }
        callViews.forEach { row.removeView(it.second) }
        callViews.clear()
        FloatingFace.more?.let { FloatingFace.standMore(context, it, false) }
        faceBox?.let { FloatingBar.pushBox?.removeView(it) }
        glow = null
        timer = null
        faceBox = null
        face = null
        circle = null
        faceOf = null
        FloatingBar.button?.let { b ->
            b.background = pushFill
            b.imageAlpha = 255
        }
        FloatingBar.pushBox?.alpha = 1f
        FloatingBar.grabLine?.let { g ->
            grabParams?.let { g.layoutParams = it }
            g.id = View.NO_ID
            g.translationX = 0f
            g.translationY = 0f
            g.alpha = 1f
            (g.background as? GradientDrawable)?.setColor(0x66FFFFFF)
        }
        buttonSizes(context, dp(context, 48), dp(context, 12), dp(context, 10))
        listOf(FloatingBar.micHint, FloatingBar.bellHint).forEach { (it as? ImageView)?.setPadding(dp(context, 12), dp(context, 12), dp(context, 12), dp(context, 12)) }
        FloatingBar.hangButton?.let {
            it.id = R.id.float_hang
            it.isClickable = true
        }
        corners(context, dp(context, 44).toFloat())
        FloatingBar.barFace?.setStroke(rimPx(context), RIM)
        val lp = row.layoutParams
        lp.height = dp(context, BAR_DP)
        row.layoutParams = lp
        FloatingWindows.mergedPadding(false)
    }

    private fun corners(context: Context, radius: Float) {
        val row = FloatingBar.pill ?: return
        val layers = row.background as? LayerDrawable ?: return
        for (i in 0 until layers.numberOfLayers) (layers.getDrawable(i) as? GradientDrawable)?.cornerRadius = radius
        row.invalidateOutline()
    }

    /** Every view at the layout drawn now, with the bar's own fade (folding) over it. */
    fun shape(context: Context) {
        if (!shown) {
            update(context)
            return
        }
        val row = FloatingBar.pill ?: return
        val l = layout ?: return
        val density = context.resources.displayMetrics.density
        // Even, so the card's middle is a whole pixel: the screen's.
        val width = (l.card.w * density / 2).roundToInt() * 2
        val height = (l.card.h * density).roundToInt()
        val lp = row.layoutParams as? android.widget.LinearLayout.LayoutParams ?: return
        // Her face on the screen's middle: the card may reach further on one side of it (the face bar's row).
        // LinearLayout puts a centred child at the middle minus half its width, plus its left margin less its right;
        // the margins are whole pixels, so her face's place in the row takes up the rest: it stays on the same pixel.
        val shift = (width / 2f + l.card.x * density).roundToInt()
        val origin = width / 2f - shift
        val left = maxOf(0, shift)
        val right = maxOf(0, -shift)
        if (lp.width != width || lp.height != height || lp.gravity != Gravity.CENTER_HORIZONTAL || lp.leftMargin != left || lp.rightMargin != right) {
            lp.width = width
            lp.height = height
            lp.gravity = Gravity.CENTER_HORIZONTAL
            lp.leftMargin = left
            lp.rightMargin = right
            lp.topMargin = 0
            row.layoutParams = lp
        }
        corners(context, l.card.radius * density)
        // The call over other apps hangs just under the card at rest, and slides with it as it folds.
        FloatingWindows.pillWindow?.let { holder ->
            val at = IntArray(2).also { holder.getLocationOnScreen(it) }
            FloatingCall.followBar((at[1] + holder.paddingTop + l.card.h * density) / density + 6f, row.translationY.roundToInt())
        }
        // The rim: mine while my audio goes out, a wider faint stroke under it for the glow.
        val rim = ColorUtils.blendARGB(RIM, mine, look.rim)
        val thick = (rimPx(context) + (RIM_DP * density - rimPx(context)) * look.rim).roundToInt()
        FloatingBar.barFace?.setStroke(thick, rim)
        (glow?.background as? GradientDrawable)?.apply {
            cornerRadius = l.card.radius * density
            setStroke((GLOW_DP * density).roundToInt(), ColorUtils.setAlphaComponent(mine, (0.3f * 255 * look.rim).roundToInt()))
        }
        // x from the screen's middle, which is the card's: the same in Hebrew and English, whatever the card's width.
        fun put(v: View, cx: Float, cy: Float) {
            val w = v.layoutParams.width
            val h = v.layoutParams.height
            v.translationX = origin + cx * density - w / 2f
            v.translationY = cy * density - h / 2f
        }
        fun place(v: View?, r: MRect, alpha: Float, visible: Boolean = true) {
            v ?: return
            put(v, r.centreX, r.centreY)
            v.alpha = alpha * barShown
            v.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        }
        // The face bar's menu row: drawn as far as it is out ([MergedLayout.menu]), each from 60% of its size.
        val menuOpen = (goal ?: l).menu > 0.9f
        fun grown(v: View?, r: MRect) {
            v ?: return
            val s = r.w / (v.layoutParams.width / density).coerceAtLeast(1f)
            v.scaleX = s
            v.scaleY = s
        }
        place(FloatingBar.muteButton, l.silence, (1f - FloatingBar.hintsShown) * l.silence.alpha)
        grown(FloatingBar.muteButton, l.silence)
        FloatingBar.muteButton?.isClickable = menuOpen
        FloatingBar.chatButton?.let { c ->
            if (l.chatButton.w > 0f) {
                FloatingFace.chatIcon(context, c)
                place(c, l.chatButton, l.chatButton.alpha * l.menu, l.menu > 0f)
                grown(c, l.chatButton)
                c.isClickable = menuOpen
            } else c.visibility = View.INVISIBLE
        }
        FloatingFace.more?.let { v ->
            FloatingFace.standMore(context, v, true)
            place(v, l.more, l.more.alpha, l.more.alpha > 0f)
            v.isClickable = l.more.alpha > 0.9f
        }
        (FloatingBar.muteButton?.background as? GradientDrawable)?.setColor(ColorUtils.blendARGB(MUTE_FILL, MUTED_FILL, look.muted))
        place(FloatingBar.pushBox, l.face, 1f)
        faceBox?.let {
            val scale = l.face.w / MergedCard.FACE
            it.scaleX = scale
            it.scaleY = scale
        }
        face?.alpha = 1f - 0.5f * look.dim
        place(FloatingBar.hangButton, l.hang, (MergedCard.HANG_FAINT + (1f - MergedCard.HANG_FAINT) * look.hang) * l.menu, l.menu > 0f)
        FloatingBar.hangButton?.let {
            grown(it, l.hang)
            it.isClickable = goalLook.hang > 0f && menuOpen
        }
        FloatingBar.hangBadge?.let {
            (it.background as? GradientDrawable)?.setColor(HANG_RED)
            it.alpha = if (FloatingBar.hangSeveral) look.hang else 0f
        }
        place(FloatingBar.grabLine, l.handle, l.handle.alpha, l.handle.alpha > 0f)
        callViews.forEachIndexed { k, (_, v) ->
            val r = l.callFaces.getOrNull(k)
            if (r == null) {
                v.visibility = View.INVISIBLE
                return@forEachIndexed
            }
            place(v, r, r.alpha, r.alpha > 0f)
            grown(v, r)
        }
        // Over the videos the timer is drawn in their window, which is above this one.
        val over = overVideoText()
        place(timer, l.timer, l.timer.alpha, l.timer.alpha > 0f && over == null)
        FloatingRow.placeCardVideos(context, l, over)
        clipChat(context, l)
        if (FloatingBar.hintsOn) {
            FloatingBar.placeSide()
            FloatingBar.placeLock()
        }
    }

    /** The side target and its label over Silence's place, the label above it. */
    fun placeSide() {
        val l = layout ?: return
        val row = FloatingBar.pill ?: return
        val c = row.context
        val density = c.resources.displayMetrics.density
        val width = row.layoutParams.width
        val side = dp(c, BUTTON_DP)
        val cx = origin(l, width, density) + l.sideTarget.centreX * density
        val cy = l.sideTarget.centreY * density
        listOf(FloatingBar.micHint, FloatingBar.bellHint, FloatingBar.cameraOffHint).forEach {
            it?.translationX = cx - side / 2f
            it?.translationY = cy - side / 2f
        }
        val label = FloatingBar.sideLabel ?: return
        if (label.visibility != View.VISIBLE) return
        label.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        label.translationX = cx - label.measuredWidth / 2f
        // With a video above the row the label would be under its window: it goes below the target then.
        val video = goal?.let { it.videoHers.alpha > 0f || it.videoMine.alpha > 0f } == true
        label.translationY = if (video) cy + side / 2f + dp(c, 4) else cy - side / 2f - label.measuredHeight - dp(c, 9)
    }

    /** The lock under her face, in the card. */
    fun placeLock() {
        val l = layout ?: return
        val row = FloatingBar.pill ?: return
        val lock = FloatingBar.lockHint ?: return
        if (lock.parent !== row) return
        val c = row.context
        val density = c.resources.displayMetrics.density
        val size = dp(c, LOCK_DP)
        val lp = lock.layoutParams
        if (lp.width != size || lp.height != size) {
            lp.width = size
            lp.height = size
            lock.layoutParams = lp
        }
        val pad = dp(c, 7)
        lock.setPadding(pad, pad, pad, pad)
        lock.translationX = origin(l, row.layoutParams.width, density) + l.lock.centreX * density - size / 2f
        lock.translationY = l.lock.centreY * density - size / 2f
    }

    private fun showTimer(target: MergedLayout, since: Long, me: SideState) {
        val time = timer ?: return
        // Fading away it keeps what it said.
        if (target.timerKind == MergedTimer.NONE) return
        val from = since.takeIf { it > 0 }
            ?: FloatingBar.lockSince.takeIf { (me == SideState.HANDS_FREE || me == SideState.VIDEO) && it > 0 }
            ?: return
        val text = Elapsed.long(Elapsed.seconds(from, System.currentTimeMillis()))
        if (time.text.toString() != text) time.text = text
        FloatingRow.cardTimerText(text)
    }

    /** What TalkBack and the emulator read on the buttons the card shows. */
    private fun paintWords(context: Context) {
        FloatingBar.muteButton?.let {
            val words = context.getString(if (FloatingBar.chatMuted) R.string.talk_unsilence else R.string.talk_silence)
            if (it.contentDescription != words) it.contentDescription = words
            it.isSelected = FloatingBar.chatMuted
        }
        FloatingBar.hangButton?.let {
            if (it.contentDescription == null) it.contentDescription = context.getString(R.string.call_hang_up)
        }
    }

    /** Her picture, else the first letter of the chat's name on a neutral disc. */
    private fun paintFace(context: Context, chat: String?) {
        val photo = face ?: return
        chat ?: return
        val title = FloatingBar.title.ifEmpty { chat }
        val key = "$chat|$title"
        if (faceOf == key) return
        faceOf = key
        photo.setImageBitmap(FloatingBar.letterFace(context, title))
        if (Group.idOf(chat) != null) return
        val app = context.applicationContext as? TalkApp ?: return
        app.scope.launch {
            // Long enough for a cold start's contacts: the face is the button itself, not tried again.
            val id = kotlinx.coroutines.withTimeoutOrNull(10_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey(chat) } }?.get(chat) ?: return@launch
            val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, chat, id) }.getOrNull() ?: return@launch
            main.post { if (face === photo && faceOf == key) photo.setImageBitmap(bitmap.asAndroidBitmap()) }
        }
    }

    private fun greyFace(on: Boolean) {
        if (grey == on) return
        grey = on
        face?.colorFilter = if (on) android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) }) else null
    }
}

/**
 * Her face's one circle (FaceCircle), at the face's edge: grey dashes, nothing, her colour while she talks (glowing with
 * her voice while she holds Push), red while my push is urgent.
 */
internal class FaceCircleView(context: Context) : View(context) {
    private val density = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var circle = FaceCircle.DASHES
    private var color = PillRings.THEIRS_DEFAULT
    private var urgent = false
    private var level = 0f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun show(circle: FaceCircle, color: Int, urgent: Boolean, level: Float) {
        if (this.circle == circle && this.color == color && this.urgent == urgent && this.level == level) return
        this.circle = circle
        this.color = color
        this.urgent = urgent
        this.level = level
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (circle == FaceCircle.NONE && !urgent) return
        val cx = width / 2f
        val cy = height / 2f
        val stroke = 2.5f * density
        val r = minOf(cx, cy) - stroke / 2
        paint.strokeWidth = stroke
        paint.pathEffect = null
        val talking = circle == FaceCircle.TALKING_HELD || circle == FaceCircle.TALKING_HANDS_FREE
        paint.color = if (urgent) URGENT else if (talking) color else PushRingView.GREY
        if (!urgent && !talking) {
            val period = (2 * Math.PI * r / 16).toFloat()
            paint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(period * 0.55f, period * 0.45f), 0f)
        }
        if (!urgent && circle == FaceCircle.TALKING_HELD && level > 0f) {
            val glow = Paint(paint).apply {
                strokeWidth = stroke + 6f * density * level
                alpha = (110 * level).toInt()
            }
            canvas.drawCircle(cx, cy, r, glow)
        }
        canvas.drawCircle(cx, cy, r, paint)
    }
}
