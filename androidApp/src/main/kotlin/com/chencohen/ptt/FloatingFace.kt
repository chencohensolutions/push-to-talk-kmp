package com.chencohen.ptt

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.chencohen.ptt.FloatingLook.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.asAndroidBitmap
import com.chencohen.ptt.talk.live.FaceBar

/**
 * The floating bar as one round face over other apps (FaceBar, mock B3; docs/screens/notifications.md, "The floating
 * bar as one round face"): on a side or the bottom, Push shows the chat's face and is only Push; "···" after it opens
 * the menu (Silence, Chat, Hang up, and Close past a hairline), which grows away from the face. The bar's views, gestures and window are
 * FloatingBar's: this is where they are put and what they show in that mode. Push's place on the screen is the bar's
 * anchor (FloatingWindows.barStart), so the face stays put as the menu comes and goes.
 *
 * While Push is held the slide target's slot grows before the face (Chat's place on the old bar), the face still put.
 * Not on the lock view, while a call rings, or docked at the top (FloatingMerged).
 */
internal object FloatingFace {
    /** The menu's state (shared rules). */
    val menu = FaceBar.Menu()

    /** The menu grows before the face (up, near the screen's bottom), decided as it opens. */
    var back = false

    /** The menu button (its half moon, FloatingMoon) and the corner badge on the face. */
    var more: FloatingMoon? = null
    var badge: ImageView? = null

    /**
     * Close, the menu's last item, and the hairline before it (2026-12-12, hen: "it is difficult to exit the floating
     * bar"; FaceBar.Item.CLOSE): it puts the bar away as a swipe off its edge did.
     */
    var close: ImageView? = null
    private var hairline: View? = null

    /**
     * How many of the chat's messages are unread, on the face's other top corner (2026-12-10, hen, option A of
     * floating-read: what the floating chat didn't reveal stays unread, and the face says so). Hidden at 0.
     */
    var unread: TextView? = null

    /** The face's bitmap is on Push for this chat and title. */
    private var faceOf: String? = null

    private const val ITEM = 48

    /** The face bar's width across its edge (px): the face's and the half moon's gap round it (FaceBar.Moon). */
    fun barAcross(context: Context): Int = Math.round(FaceBar.Moon.width(FloatingLook.PUSH_DP / 2f) * context.resources.displayMetrics.density)

    /** The face mode is on now (and not while Push is held there: then the bar is as before around Push). */
    fun on(): Boolean = FloatingWindows.lockHost == null && FloatingBar.ringing == null && !FloatingBar.mergedTop()

    /** The bar is laid out as the face: also while Push is held (the slide target's slot grows before the face). */
    fun shape(): Boolean = on()

    /**
     * While Push is held: the slide targets (FloatingBar's micHint, bellHint, cameraOffHint) in their slot before the
     * face, and its label beside them, on the same place on the screen however far the slot has grown.
     */
    fun placeSide(context: Context) {
        val upright = FloatingWindows.dock.edge.upright
        val bar = barAcross(context)
        val side = dp(context, ITEM)
        val at = px(context, along(context, FloatingBar.pillChat).slot)
        val across = (bar - side) / 2f
        val (x, y) = if (upright) across to at else at to across
        listOf(FloatingBar.micHint, FloatingBar.bellHint, FloatingBar.cameraOffHint).forEach { it?.translationX = x; it?.translationY = y }
        val label = FloatingBar.sideLabel ?: return
        if (label.visibility != View.VISIBLE) return
        label.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        // Its own width, not the bar's: wrapped in the 76 dp bar it was cut ("Hands-fre").
        if (label.layoutParams.width != label.measuredWidth) label.layoutParams = label.layoutParams.apply { width = label.measuredWidth }
        if (upright) {
            // Above the target, kept on the screen: flush with the bar's inside edge when wider than the bar.
            val w = label.measuredWidth
            label.translationX = when {
                w <= bar -> (bar - w) / 2f
                FloatingWindows.dock.edge == com.chencohen.ptt.talk.live.DockEdge.RIGHT -> (bar - w).toFloat()
                else -> 0f
            }
            label.translationY = y - label.measuredHeight - dp(context, 6)
        } else {
            label.translationX = x + side / 2f - label.measuredWidth / 2f
            label.translationY = y - label.measuredHeight - dp(context, 6)
        }
    }

    /** Its menu is kept here: as the round face, or on the merged card at the top (FloatingMerged draws it there). */
    fun menuHere(): Boolean = FloatingWindows.lockHost == null && FloatingBar.ringing == null

    /** Is the menu out now (an incoming voice, a call, a tap on "···")? */
    fun menuOut(now: Long = System.currentTimeMillis()): Boolean = menu.shown(now, FloatingBar.hangThere && FloatingBar.locked)


    /**
     * Along the bar now (dp; the shared FaceBar.along): the menu [m] out, the hold's slide target's slot as far as the
     * hold targets show (FloatingBar.hintsShown, only while Push is held).
     */
    private fun along(context: Context, m: Float): FaceBar.Along = FaceBar.along(
        m, back, if (FloatingBar.hintsOn || FloatingBar.hintsShown > 0f) FloatingBar.hintsShown else 0f,
        FloatingLook.PUSH_DP.toFloat(), ITEM.toFloat(),
    )

    private fun px(context: Context, v: Float): Float = v * context.resources.displayMetrics.density

    /** How far the held bar reaches before the face's centre (px; FaceBar.heldBefore): the window always holds it. */
    fun heldBefore(context: Context): Float = px(
        context,
        FaceBar.heldBefore(back, FloatingLook.PUSH_DP.toFloat(), ITEM.toFloat()),
    )

    /** The bar's length along its edge with the menu [m] out (0..1), in whole even pixels. */
    fun length(context: Context, m: Float): Int = (px(context, along(context, m).length) / 2).toInt() * 2

    /** Push's (the face's) centre from the bar's centre, along it (px): the window keeps it on its place. */
    fun pushFromCentre(context: Context, m: Float): Float = faceStart(context, along(context, m)) + dp(context, FloatingLook.PUSH_DP) / 2f - length(context, m) / 2f

    /** The face's start in the bar (px), a whole pixel: the window's place and the face's own agree to the pixel. */
    private fun faceStart(context: Context, a: FaceBar.Along): Float = Math.round(px(context, a.faceStart)).toFloat()

    /** "···" and the face's badge, added to the bar once it is made. */
    fun makeViews(context: Context, row: FrameLayout, push: FrameLayout) {
        more = FloatingMoon(context).apply {
            id = R.id.float_more
            contentDescription = context.getString(R.string.float_menu)
            visibility = View.INVISIBLE
            setOnClickListener { tapMore(context) }
        }
        val square = barAcross(context)
        row.addView(more, FrameLayout.LayoutParams(square, square, Gravity.LEFT or Gravity.TOP))
        badge = ImageView(context).apply {
            id = R.id.float_face_badge
            setPadding(dp(context, 5), dp(context, 5), dp(context, 5), dp(context, 5))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.INVISIBLE
        }
        push.addView(badge, FrameLayout.LayoutParams(dp(context, 24), dp(context, 24), Gravity.RIGHT or Gravity.TOP).apply {
            rightMargin = -dp(context, 2)
            topMargin = -dp(context, 2)
        })
        unread = TextView(context).apply {
            id = R.id.float_face_unread
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = dp(context, 20)
            setPadding(dp(context, 5), 0, dp(context, 5), 0)
            background = GradientDrawable().apply { cornerRadius = dp(context, 10).toFloat(); setColor(FloatingLook.PINK); setStroke(dp(context, 2), FloatingLook.BAR) }
            visibility = View.INVISIBLE
        }
        push.addView(unread, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, dp(context, 20), Gravity.LEFT or Gravity.TOP).apply {
            leftMargin = -dp(context, 2)
            topMargin = -dp(context, 2)
        })
        close = ImageView(context).apply {
            id = R.id.float_face_close
            setImageResource(R.drawable.ic_bubble_close)
            setColorFilter(Color.WHITE)
            val p = dp(context, 13)
            setPadding(p, p, p, p)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(FloatingLook.MUTE_FILL) }
            contentDescription = context.getString(R.string.float_close)
            visibility = View.INVISIBLE
            setOnClickListener {
                android.util.Log.i("TalkBubble", "closed from the menu")
                menu.tapElsewhere()
                drawnOut = false
                FloatingWindows.swipedAway(context, intoClose = true)
            }
        }
        row.addView(close, FrameLayout.LayoutParams(dp(context, ITEM), dp(context, ITEM), Gravity.LEFT or Gravity.TOP))
        hairline = View(context).apply {
            setBackgroundColor(0x2EFFFFFF)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.INVISIBLE
        }
        row.addView(hairline, FrameLayout.LayoutParams(dp(context, 22), Math.max(1, dp(context, 1)), Gravity.LEFT or Gravity.TOP))
        faceOf = null
        drawnOut = false
    }

    /**
     * The half moon's square: [size] px, the far end of the capsule round it, the face [horizontal]ly before it (at the
     * top's card) or above it (on an edge). The face's badge goes to the face's far side from it.
     */
    fun shapeMoon(context: Context, v: FloatingMoon, horizontal: Boolean, size: Int) {
        v.horizontal = horizontal
        val lp = v.layoutParams ?: return
        if (lp.width != size || lp.height != size) {
            lp.width = size
            lp.height = size
            v.layoutParams = lp
        }
        badge?.let { b ->
            val want = if (horizontal) Gravity.LEFT or Gravity.TOP else Gravity.RIGHT or Gravity.TOP
            val blp = b.layoutParams as? FrameLayout.LayoutParams ?: return
            if (blp.gravity != want) {
                blp.gravity = want
                blp.leftMargin = if (horizontal) -dp(context, 2) else 0
                blp.rightMargin = if (horizontal) 0 else -dp(context, 2)
                b.layoutParams = blp
            }
        }
        // The unread count on the other top corner.
        unread?.let { u ->
            val want = if (horizontal) Gravity.RIGHT or Gravity.TOP else Gravity.LEFT or Gravity.TOP
            val ulp = u.layoutParams as? FrameLayout.LayoutParams ?: return
            if (ulp.gravity != want) {
                ulp.gravity = want
                ulp.leftMargin = if (horizontal) 0 else -dp(context, 2)
                ulp.rightMargin = if (horizontal) -dp(context, 2) else 0
                u.layoutParams = ulp
            }
        }
    }

    fun forget() {
        close = null
        hairline = null
        more = null
        badge = null
        unread = null
        faceOf = null
    }

    fun tapMore(context: Context) {
        val out = menuOut()
        menu.tapMore(out, System.currentTimeMillis())
        if (!out) back = growsBack(context)
        drawnOut = menuOut()
        FloatingBar.morphPill()
    }

    /** A finger went down on the bar: a menu opened by hand waits its 5 s again (FaceBar.HAND_MS). */
    fun touched() = menu.touched(System.currentTimeMillis())

    /** A menu item was used, or a tap fell outside the bar: it folds. */
    fun fold() {
        if (!menuOut()) {
            menu.tapElsewhere()
            return
        }
        menu.tapElsewhere()
        drawnOut = menuOut()
        FloatingBar.morphPill()
    }

    /** Near the screen's bottom (or its end, at the bottom edge) the menu grows before the face. */
    private fun growsBack(context: Context): Boolean {
        val row = FloatingBar.pushBox ?: return false
        val at = IntArray(2).also { row.getLocationOnScreen(it) }
        val screen = context.getSystemService(android.view.WindowManager::class.java).currentWindowMetrics.bounds
        val density = context.resources.displayMetrics.density
        val upright = FloatingWindows.dock.edge.upright
        val face = (if (upright) at[1] + row.height / 2f else at[0] + row.width / 2f) / density
        val end = (if (upright) screen.height() else screen.width()) / density
        val edge = if (upright) FloatingWindows.dock.edge else com.chencohen.ptt.talk.live.DockEdge.RIGHT
        return FaceBar.grow(edge, face, end) == FaceBar.Grow.UP
    }

    /** The pulse: an incoming voice opens the menu (and 3 s after); its timer folds it. True when it changed. */
    // Out as last drawn: the 3 s after their voice end by the clock alone, so "now" against "just before" can't see it.
    private var drawnOut = false

    fun follow(context: Context, incoming: Boolean): Boolean {
        val now = System.currentTimeMillis()
        val was = drawnOut
        menu.voice(incoming, now)
        val out = menuOut(now)
        drawnOut = out
        if (out && !was) back = growsBack(context)
        if (out != was) android.util.Log.i("TalkBubble", "face menu ${if (out) "out" else "folded"} (their voice ${if (incoming) "on" else "off"})")
        return out != was
    }

    /** The chat's picture last loaded for the face, by its key ("chat|title"). */
    private var loaded: Pair<String, android.graphics.Bitmap>? = null

    /** The face on Push (the chat's picture or its letter), its ring's colour in a call, and its badge. */
    fun paint(context: Context) {
        val button = FloatingBar.button ?: return
        val badge = badge ?: return
        if (!on()) {
            badge.visibility = View.INVISIBLE
            unread?.visibility = View.INVISIBLE
            if (faceOf != null) {
                faceOf = null
                button.setImageResource(R.drawable.ic_bubble_mic)
                button.scaleType = ImageView.ScaleType.CENTER_INSIDE
                button.setPadding(dp(context, 15), dp(context, 15), dp(context, 15), dp(context, 15))
                button.clipToOutline = false
            }
            return
        }
        val chat = FloatingBar.chat ?: return
        val title = FloatingBar.title
        val key = "$chat|$title"
        // Push's own code may have put its microphone back (a press's end): the face again.
        if (button.drawable !is android.graphics.drawable.BitmapDrawable) faceOf = null
        if (faceOf != key) {
            faceOf = key
            button.setPadding(0, 0, 0, 0)
            button.scaleType = ImageView.ScaleType.CENTER_CROP
            button.clipToOutline = true
            button.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            // The picture already loaded goes straight back: Push's own icons (the sent tick, hands-free's) put it away
            // and its letter used to show for a few frames before the picture came again (2026-12-10, hen: "when
            // changing to handfree there is flickering on the background of the face").
            val kept = loaded?.takeIf { it.first == key }?.second
            button.setImageBitmap(kept ?: FloatingBar.letterFace(context, title))
            if (kept == null && com.chencohen.ptt.messaging.Group.idOf(chat) == null) {
                val app = context.applicationContext as? TalkApp
                app?.scope?.launch {
                    val id = kotlinx.coroutines.withTimeoutOrNull(1_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey(chat) } }?.get(chat) ?: return@launch
                    val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, chat, id) }.getOrNull()?.asAndroidBitmap() ?: return@launch
                    FloatingLook.main.post {
                        loaded = key to bitmap
                        if (FloatingBar.button === button && faceOf == key) button.setImageBitmap(bitmap)
                    }
                }
            }
        }
        val silenced = FloatingBar.chatMuted
        val live = FloatingBar.locked
        val look = FaceBar.look(
            handsFree = live, call = live, cantHear = false, silenced = silenced, menu = menuOut(), grow = FaceBar.Grow.DOWN, hangUp = FloatingBar.hangThere,
        )
        // The face's ring is Push's own disc round it: coral at rest, teal while I'm hands-free.
        if (live) (button.background as? GradientDrawable)?.setColor(TEAL)
        button.alpha = if (look.dim) 0.6f else 1f
        val (fill, icon) = when (look.badge) {
            FaceBar.Badge.MIC -> FloatingLook.PINK to R.drawable.ic_bubble_mic
            FaceBar.Badge.MIC_LIVE -> TEAL to R.drawable.ic_bubble_mic
            FaceBar.Badge.SILENCED -> AMBER to R.drawable.ic_bubble_bell_off
        }
        badge.setImageResource(icon)
        badge.setColorFilter(if (look.badge == FaceBar.Badge.SILENCED) 0xFF17201F.toInt() else Color.WHITE)
        badge.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(fill); setStroke(dp(context, 2), FloatingLook.BAR) }
        badge.visibility = View.VISIBLE
        val count = messagingState(context).value.unread[chat] ?: 0
        unread?.let { u ->
            val words = if (count > 99) "99+" else count.toString()
            if (u.text.toString() != words) u.text = words
            u.visibility = if (count > 0) View.VISIBLE else View.INVISIBLE
        }
    }

    /**
     * Puts the bar's views in the face mode ([FloatingBar.shapePill]'s [put] along the bar): the face, then "···" or
     * the menu (Silence, Chat, Hang up) after it, or before it when it grows back. [m]: how far the menu is out.
     */
    fun place(context: Context, m: Float, shown: Float, put: (View, Float, Int) -> Unit) {
        val a = along(context, m)
        val side = dp(context, ITEM).toFloat()
        val faceAt = faceStart(context, a)
        FloatingBar.pushBox?.let {
            put(it, faceAt, dp(context, FloatingLook.PUSH_DP))
            it.alpha = shown
            it.visibility = View.VISIBLE
        }
        FloatingBar.stopPill?.visibility = View.INVISIBLE
        FloatingBar.closeButton?.visibility = View.INVISIBLE
        FloatingBar.capsule?.visibility = View.INVISIBLE
        FloatingBar.faceViews.values.forEach { it.visibility = View.INVISIBLE }
        // From the face outward: Silence, Chat, Hang up, then Close past its hairline (FaceBar.Item's order).
        val items = listOf(FloatingBar.muteButton, FloatingBar.chatButton, FloatingBar.hangButton, close)
        items.forEachIndexed { i, v ->
            v ?: return@forEachIndexed
            put(v, px(context, a.items[i]), side.toInt())
            val faint = v === FloatingBar.hangButton && !FloatingBar.hangThere
            v.alpha = m * shown * (if (faint) 0.35f else 1f)
            v.scaleX = 0.6f + 0.4f * m
            v.scaleY = v.scaleX
            v.visibility = if (m > 0f) View.VISIBLE else View.INVISIBLE
            v.isClickable = m > 0.9f && !faint
        }
        hairline?.let { line ->
            // In the middle of Close's extra room, across the bar.
            val upright = FloatingWindows.dock.edge.upright
            val closeAt = a.items[FaceBar.Item.CLOSE.ordinal]
            val mid = if (back) closeAt + ITEM + (FaceBar.GAP_DP + FaceBar.CLOSE_GAP_DP) * m / 2f else closeAt - (FaceBar.GAP_DP + FaceBar.CLOSE_GAP_DP) * m / 2f
            val long = dp(context, 22)
            val thin = Math.max(1, dp(context, 1))
            val lp = line.layoutParams
            val (w, h) = if (upright) long to thin else thin to long
            if (lp.width != w || lp.height != h) { lp.width = w; lp.height = h; line.layoutParams = lp }
            put(line, px(context, mid) - thin / 2f, long)
            line.alpha = m * shown
            line.visibility = if (m > 0f) View.VISIBLE else View.INVISIBLE
        }
        FloatingBar.chatButton?.let { chatIcon(context, it) }
        FloatingBar.muteButton?.let { (it.background as? GradientDrawable)?.setColor(if (FloatingBar.chatMuted) AMBER else FloatingLook.MUTE_FILL) }
        more?.let {
            // The far end's square, its centre FaceBar.Moon.D_DP after the face's.
            val square = barAcross(context)
            shapeMoon(context, it, !FloatingWindows.dock.edge.upright, square)
            put(it, faceAt + dp(context, FloatingLook.PUSH_DP) / 2f + px(context, FaceBar.Moon.D_DP) - square / 2f, square)
            // Folded only: the open menu takes its place (2026-12-10, hen: "remove the menu button when expanded, it was
            // better before"); a tap outside folds the menu. Away while Push is held.
            it.alpha = (1f - m) * shown * (1f - FloatingBar.hintsShown)
            it.visibility = if (m < 1f) View.VISIBLE else View.INVISIBLE
            it.isClickable = m < 0.1f && FloatingBar.hintsShown < 0.1f
        }
    }

    /** Close and its hairline away (out of the face mode, or the merged card at the top). */
    fun hideClose() {
        close?.visibility = View.INVISIBLE
        close?.isClickable = false
        hairline?.visibility = View.INVISIBLE
    }

    /** In the face mode Chat shows the chat bubble (the face is on Push). */
    internal fun chatIcon(context: Context, v: ImageView) {
        if (v.tag == "icon") return
        v.tag = "icon"
        FloatingBar.chatFaceOf = null
        v.setImageResource(R.drawable.ic_bubble_chat)
        v.scaleType = ImageView.ScaleType.CENTER_INSIDE
        val p = dp(context, 12)
        v.setPadding(p, p, p, p)
    }

    /** Out of the face mode: "···" goes and Chat shows the face again (FloatingBar.showChatFace). */
    fun leave(context: Context) {
        more?.visibility = View.INVISIBLE
        hideClose()
        FloatingBar.chatButton?.let { if (it.tag == "icon") { it.tag = null; FloatingBar.showChatFace(context) } }
        paint(context)
    }

    private const val TEAL = 0xFF2FA79E.toInt()
    private const val AMBER = 0xFFF2B84B.toInt()

    // ---- Where the bar is, for finding a jump (debug builds only: one "TalkBubble: pose" line per change) ----------

    private var posed: String? = null

    /** The bar's window and the face (Push) on the screen, logged when either changed; [why] says what drew it. */
    fun trace(context: Context, why: String) {
        if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val holder = FloatingWindows.pillWindow ?: return
        val push = FloatingBar.pushBox ?: return
        val row = FloatingBar.pill ?: return
        val w = IntArray(2).also { holder.getLocationOnScreen(it) }
        val f = IntArray(2).also { push.getLocationOnScreen(it) }
        val r = IntArray(2).also { row.getLocationOnScreen(it) }
        val face = "${f[0] + push.width / 2},${f[1] + push.height / 2}"
        val line = "window ${w[0]},${w[1]} ${holder.width}x${holder.height} bar ${r[0]},${r[1]} ${row.width}x${row.height} " +
            "face $face ${push.width}x${push.height} scale ${FloatingBar.button?.scaleX} menu ${menuOut()} held ${FloatingBar.heldHere()} " +
            "dock ${FloatingWindows.dock.edge}"
        if (line == posed) return
        posed = line
        android.util.Log.d("TalkBubble", "pose ($why): $line")
    }
}
