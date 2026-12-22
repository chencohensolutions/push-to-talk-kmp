package com.chencohen.ptt

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import com.chencohen.ptt.FloatingBar.Shown
import com.chencohen.ptt.FloatingBar.app
import com.chencohen.ptt.FloatingBar.cardGoal
import com.chencohen.ptt.FloatingBar.cardOn
import com.chencohen.ptt.FloatingBar.heldHere
import com.chencohen.ptt.talk.live.BarCard
import com.chencohen.ptt.talk.live.CardLevels
import com.chencohen.ptt.talk.live.CardPlan
import com.chencohen.ptt.talk.live.CardSide
import com.chencohen.ptt.FloatingWindows.lockHost
import com.chencohen.ptt.FloatingWindows.onHost
import com.chencohen.ptt.FloatingWindows.cardCentreX
import com.chencohen.ptt.FloatingBar.cardWidthGoal
import com.chencohen.ptt.FloatingBar.chat
import com.chencohen.ptt.FloatingBar.endTalk
import com.chencohen.ptt.FloatingBar.faceView
import com.chencohen.ptt.FloatingBar.from
import com.chencohen.ptt.FloatingBar.goingLive
import com.chencohen.ptt.FloatingBar.intoChat
import com.chencohen.ptt.FloatingBar.letGoOfPress
import com.chencohen.ptt.FloatingBar.locked
import com.chencohen.ptt.FloatingBar.morphPill
import com.chencohen.ptt.FloatingBar.openChat
import com.chencohen.ptt.FloatingBar.pill
import com.chencohen.ptt.FloatingBar.runStarted
import com.chencohen.ptt.FloatingBar.sendingVideo
import com.chencohen.ptt.FloatingBar.sideVoice
import com.chencohen.ptt.FloatingBar.talkStarted
import com.chencohen.ptt.FloatingBar.talking
import com.chencohen.ptt.FloatingBar.title
import com.chencohen.ptt.FloatingBar.touch
import com.chencohen.ptt.FloatingBar.urgent
import com.chencohen.ptt.FloatingLook.BURST_HOLD_MS
import com.chencohen.ptt.FloatingLook.DASH_INK
import com.chencohen.ptt.FloatingLook.DASH_INK_LIGHT
import com.chencohen.ptt.FloatingLook.IN_PLACE_MS
import com.chencohen.ptt.FloatingLook.LETTER_INK
import com.chencohen.ptt.FloatingLook.ON_RAISED_DARK
import com.chencohen.ptt.FloatingLook.ON_RAISED_LIGHT
import com.chencohen.ptt.FloatingLook.OTHER_CHAT
import com.chencohen.ptt.FloatingLook.OTHER_CHAT_FADE
import com.chencohen.ptt.FloatingLook.RAISED_DARK
import com.chencohen.ptt.FloatingLook.RAISED_LIGHT
import com.chencohen.ptt.FloatingLook.TAG
import com.chencohen.ptt.FloatingLook.TEAL
import com.chencohen.ptt.FloatingLook.URGENT
import com.chencohen.ptt.FloatingLook.dp
import com.chencohen.ptt.FloatingLook.lightPage
import com.chencohen.ptt.FloatingLook.main
import com.chencohen.ptt.FloatingLook.statusBarHeight
import com.chencohen.ptt.FloatingLook.topHeight
import com.chencohen.ptt.FloatingLook.VIDEO_CLOCK_ROW_DP
import com.chencohen.ptt.FloatingLook.VIDEO_PILL_PAD_DP
import com.chencohen.ptt.FloatingLook.view
import com.chencohen.ptt.FloatingPills.FaceRing
import com.chencohen.ptt.FloatingPills.LiveCell
import com.chencohen.ptt.FloatingPills.VoicePill
import com.chencohen.ptt.FloatingWindows.barRest
import com.chencohen.ptt.FloatingWindows.burstOver
import com.chencohen.ptt.FloatingWindows.frontNow
import com.chencohen.ptt.FloatingWindows.burstLive
import com.chencohen.ptt.FloatingWindows.burstSince
import com.chencohen.ptt.FloatingWindows.burstVideo
import com.chencohen.ptt.FloatingWindows.cardTop
import com.chencohen.ptt.FloatingWindows.dismissNow
import com.chencohen.ptt.FloatingWindows.dock
import com.chencohen.ptt.FloatingWindows.floatScreen
import com.chencohen.ptt.FloatingWindows.floating
import com.chencohen.ptt.FloatingWindows.moving
import com.chencohen.ptt.FloatingWindows.pillWindow
import com.chencohen.ptt.FloatingWindows.pretending
import com.chencohen.ptt.FloatingWindows.readPlaces
import com.chencohen.ptt.FloatingWindows.savePlaces
import com.chencohen.ptt.FloatingWindows.videoPlace
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.talk.live.DockEdge
import com.chencohen.ptt.talk.live.FloatDock
import com.chencohen.ptt.talk.live.Height
import com.chencohen.ptt.talk.live.Lean
import com.chencohen.ptt.talk.live.ScreenRect
import com.chencohen.ptt.ui.contacts.LiveKind
import com.chencohen.ptt.ui.contacts.LiveNow
import com.chencohen.ptt.ui.contacts.LivePretend
import com.chencohen.ptt.talk.live.LiveCast
import com.chencohen.ptt.talk.live.LiveGlide
import com.chencohen.ptt.talk.live.LiveGroupLayout
import com.chencohen.ptt.talk.live.LiveItem
import com.chencohen.ptt.talk.live.VideoPill
import com.chencohen.ptt.talk.live.LiveLayout
import com.chencohen.ptt.talk.live.LiveMotion
import com.chencohen.ptt.talk.live.LivePerson
import com.chencohen.ptt.talk.live.LiveRect
import com.chencohen.ptt.talk.live.MRect
import com.chencohen.ptt.talk.live.MergedCard
import com.chencohen.ptt.talk.live.MergedLayout
import com.chencohen.ptt.talk.live.LiveSlot
import com.chencohen.ptt.ui.live.PillRings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The floating window's live row at the top (refactor step 5): their and my voice pills or video boxes, a group's
 * members, the other chats' pills, placed by LiveLayout and moved in one move by LiveMotion, in its own window that
 * follows where the videos rest.
 */
internal object FloatingRow {
    /**
     * The row's window on its way to where the videos rest ([anchorTop]): on the items' own curve, length and frames
     * (2026-11-29, hen: "fix animations"; it was 250 ms on another curve beside their 300 ms), so the window's move
     * and theirs are one move.
     */
    internal val topGlide = LiveGlide()
    /** The chat whose pill is the row's "theirs" now, or still going up. */
    internal var theirShownChat: String? = null

    // The live row at the top (its own window, as wide as the screen; what shows in it never moves or resizes it):
    // one cell for each side, a voice pill or a video box, placed by LiveLayout and moved by LiveMotion.
    internal var topWindow: FrameLayout? = null
    internal var topCard: FrameLayout? = null
    internal var theirCell: LiveCell? = null
    internal var myCell: LiveCell? = null
    internal val topMotion = LiveMotion()
    /** The cells' resting top in the window: just below the status bar. */
    internal var restTop = 0
    /** The language reads right to left: theirs rests at the right. Only the order; the geometry is left to right. */
    internal var topRtl = false
    /** Voice pills (2026-11-24, hen: "both voice pushing then side by side pills"): theirs and mine, each in its cell. */
    internal var theirPill: VoicePill? = null
    internal var myPill: VoicePill? = null
    internal var theirBox: FrameLayout? = null
    internal var theirTag: TextView? = null
    internal var theirFace: ImageView? = null
    internal var theirFaceOf: String? = null
    internal var videoSurface: android.view.Surface? = null
    /** Their video through the talk room, while its frames come (LiveTalkVideo): shown instead of the clip's. */
    internal var roomRenderer: io.livekit.android.renderer.TextureViewRenderer? = null
    internal var roomTrack: io.livekit.android.room.track.VideoTrack? = null
    internal var roomLive: com.chencohen.ptt.talk.LiveTalkVideo.Live? = null
    internal var myBox: FrameLayout? = null
    internal var mySurface: android.view.Surface? = null
    internal var myTag: TextView? = null
    internal var myFace: ImageView? = null

    // ---- The merged card's videos (FloatingMerged places them) ----------------------------------------------------

    /**
     * This window is the merged card's now: the bar docked at the top shows one chat's two sides here, whose cells are
     * the card's videos. A group, the floating chat's row and the bar under the floating chat keep the row's own.
     */
    internal fun cardRow(): Boolean = pillWindow != null && FloatingBar.mergedTop() && FloatingBar.chat != null && !groupRow() &&
        outside == null && !com.chencohen.ptt.FloatingWindows.sheetOpen

    internal fun videosInCard(): Boolean = cardRow() && topWindow?.isLaidOut == true

    /** The window is put on the card now (its cells, timer and place are FloatingMerged's). */
    internal var onCard = false

    /** [cell] is the card's: not the row's to place. */
    private fun cardOwns(cell: LiveCell?): Boolean = onCard && (cell === theirCell || cell === myCell)

    /** The card's timer over the videos: in this window, above them (the bar's window is under it). */
    private var overTimer: TextView? = null

    private fun enterCard(context: Context) {
        onCard = true
        topGlide.stop()
        followCard(context)
    }

    /** Off the card: the cells and the window back as the row's own. */
    private fun releaseCard(context: Context) {
        onCard = false
        theirCell?.leaveCard()
        myCell?.leaveCard()
        overTimer?.visibility = View.GONE
        topCrop = null
        touchable = null
        anchorTop(context, animate = false)
        Log.i(TAG, "videos: back in the row")
    }

    /**
     * The window where the card is: the card's middle and top are this window's, so its places are the card's own
     * numbers ([placeCardVideos]). It goes with the card as it slides, folds away or is dragged.
     */
    internal fun followCard(context: Context) {
        if (!onCard) return
        val params = topParams ?: return
        val row = FloatingBar.pill ?: return
        val holder = com.chencohen.ptt.FloatingWindows.pillWindow ?: return
        val screen = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds.width()
        val centre: Float
        val top: Float
        val lifted = com.chencohen.ptt.FloatingWindows.pillParams
        if (com.chencohen.ptt.FloatingWindows.moving && lifted != null) {
            centre = lifted.x + row.left + com.chencohen.ptt.FloatingMerged.faceInRow(context, row.width)
            top = (lifted.y + row.top).toFloat()
        } else {
            // The card is centred on the screen and rests at its window's padding: asked of the layout, not of the
            // window's place, which is behind for a frame after a resize.
            centre = screen / 2f + row.translationX
            top = holder.paddingTop + row.translationY
        }
        val x = kotlin.math.round(centre - screen / 2f - topOrigin[0]).toInt()
        val y = kotlin.math.round(top - topOrigin[1] - restTop).toInt()
        if (params.x == x && params.y == y) return
        params.x = x
        params.y = y
        topGlide.jump(x.toFloat(), y.toFloat())
        layoutTop()
    }

    /** Their picture's shape now, its turn, and whether the turn is a quarter. */
    private fun theirPicture(context: Context): Triple<Float, Int, Boolean> {
        val shown = com.chencohen.ptt.talk.AndroidTalkVideoOut.shown.value ?: lastShown
        lastShown = shown
        val rotation = shown?.rotation ?: 0
        val upright = com.chencohen.ptt.talk.VideoShape.upright(shown?.width ?: 0, shown?.height ?: 0, rotation, com.chencohen.ptt.talk.VideoShape.UPRIGHT)
        val talker = theirTalker(context)
        val said = talker?.let { com.chencohen.ptt.talk.LiveTalkVideo.shapes.value["${it.user}.${it.device}"] }?.let { it / 1000f }
        return Triple(roomLive?.aspect ?: said ?: pretendShape ?: upright, rotation, com.chencohen.ptt.talk.VideoShape.turned(rotation))
    }

    /** Their clip's picture, [w] by [h] in their box, turned as it was taken. */
    private fun sizeTheirPicture(box: FrameLayout, w: Int, h: Int, rotation: Int, turned: Boolean) {
        val v = box.findViewWithTag<View>("video") ?: return
        val (vw, vh) = if (turned) h to w else w to h
        val lp = v.layoutParams
        if (lp.width != vw || lp.height != vh) {
            lp.width = vw
            lp.height = vh
            v.layoutParams = lp
        }
        v.rotation = rotation.toFloat()
    }

    /**
     * The card's videos at [l]'s places, on the card's own frame ([FloatingMerged.shape]), and, with [timer], the
     * card's timer over them.
     */
    internal fun placeCardVideos(context: Context, l: MergedLayout, timer: CharSequence?) {
        if (!onCard) return
        followCard(context)
        val density = context.resources.displayMetrics.density
        val middle = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds.width() / 2f
        val boxW = (MergedCard.VIDEO_W * density).toInt()
        val boxH = (MergedCard.VIDEO_H * density).toInt()
        val fade = (FloatingBar.pill?.alpha ?: 1f) * com.chencohen.ptt.FloatingWindows.barShown
        fun put(cell: LiveCell?, r: MRect) {
            if (cell == null || !cardOwns(cell)) return
            cell.placeInCard(middle + r.x * density, restTop + r.y * density, r.w * density, r.h * density, r.radius * density, r.alpha * fade, boxW, boxH)
        }
        put(theirCell, l.videoHers)
        put(myCell, l.videoMine)
        // Their clip's picture fills the box, cut at its sides or ends; the room's own renderer does the same.
        if (l.videoHers.alpha > 0f) theirBox?.let { box ->
            val (shape, rotation, turned) = theirPicture(context)
            val w = maxOf(boxW.toFloat(), boxH * shape)
            sizeTheirPicture(box, kotlin.math.ceil(w).toInt(), kotlin.math.ceil(w / shape).toInt(), rotation, turned)
        }
        val stage = topCard ?: return
        if (timer == null) {
            overTimer?.visibility = View.GONE
            return
        }
        val clock = overTimer?.takeIf { it.parent === stage } ?: FloatingMerged.timerView(context).also {
            it.elevation = 8 * density
            stage.addView(it, FrameLayout.LayoutParams((MergedCard.TIMER_W * density).toInt(), (MergedCard.TIMER_H * density).toInt(), Gravity.LEFT or Gravity.TOP))
            overTimer = it
        }
        clock.translationX = middle + l.timer.x * density
        clock.translationY = restTop + l.timer.y * density
        clock.alpha = l.timer.alpha * fade
        cardTimerText(timer)
        clock.visibility = if (l.timer.alpha > 0f) View.VISIBLE else View.INVISIBLE
    }

    /** The timer over the videos counts. */
    internal fun cardTimerText(text: CharSequence) {
        overTimer?.let { if (it.text.toString() != text.toString()) it.text = text }
    }

    /**
     * The window on the card: as large as the videos (and their timer) are at both ends of the card's move, and taking
     * touches only on the videos shown where the move goes (a tap there is Full screen), and on other chats' pills.
     */
    internal fun cardWindow(context: Context) {
        val window = topWindow?.takeIf { it.isAttachedToWindow } ?: return
        if (!onCard) return
        val (from, to) = FloatingMerged.ends() ?: return
        val density = context.resources.displayMetrics.density
        val middle = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds.width() / 2f
        fun rect(r: MRect) = android.graphics.Rect(
            kotlin.math.floor(middle + r.x * density).toInt(), kotlin.math.floor(restTop + r.y * density).toInt(),
            kotlin.math.ceil(middle + r.right * density).toInt(), kotlin.math.ceil(restTop + r.bottom * density).toInt(),
        )
        val want = android.graphics.Region()
        val touch = android.graphics.Region()
        val video = listOf(from, to).any { it.videoHers.alpha > 0f || it.videoMine.alpha > 0f }
        for (l in listOf(from, to)) {
            listOf(l.videoHers, l.videoMine).filter { it.alpha > 0f }.forEach { want.union(rect(it)) }
            if (video && l.timer.alpha > 0f) want.union(rect(l.timer))
        }
        listOf(to.videoHers, to.videoMine).filter { it.alpha > 0f }.forEach { touch.union(rect(it)) }
        val shadow = dp(context, 24)
        for (r in topMotion.rects.values + topMotion.goals.values) {
            val pill = android.graphics.Rect(r.x.toInt(), (restTop + r.y).toInt(), (r.x + r.w).toInt() + 1, (restTop + r.bottom).toInt() + 1)
            touch.union(pill)
            want.union(android.graphics.Rect(pill).apply { inset(-shadow, -shadow) })
        }
        val crop = android.graphics.Rect(want.bounds)
        if (crop.isEmpty) crop.set(0, 0, 1, 1)
        if (topCrop != crop) {
            topCrop = crop
            layoutTop()
        }
        val inWindow = android.graphics.Region(touch).also { it.translate(-crop.left, -crop.top) }
        if (inWindow == touchable) return
        touchable = inWindow
        window.rootSurfaceControl?.setTouchableRegion(inWindow)
    }

    internal var topHiding = false
    private var pillsUnder = 0
    // Several talking at once in a group (2026-11-25, hen): in a group chat's row, a cell for each member live, by their
    // "user.device" (their pictures through the room, else their face; the clip path's one decoder can't show
    // several), placed with mine by LiveGroupLayout; LiveCast keeps the four who spoke last in view, the chip offers
    // the rest.
    internal val groupCells = LinkedHashMap<String, GroupCell>()
    internal var groupCast = LiveCast()
    internal var moreChip: TextView? = null
    /** Who the chip would bring into view. */
    internal var moreKey: String? = null
    internal var topTouch: TopTouch? = null
    /** Test builds only (TestBubble): the group chat whose pretended members (LivePretend.members) the row shows. */
    internal var pretendChat: String? = null

    /** Swiped up: the top box stays away until their next burst. */
    internal var topPutAway = false
    /** The last picture's shape and turn, kept when the burst ends (no sideways frame as it goes). */
    internal var lastShown: com.chencohen.ptt.talk.AndroidTalkVideoOut.Shown? = null
    /**
     * What a chat drawn elsewhere says is live (the floating chat, 2026-11-25, hen: "the video and pills should appear
     * from the top of the screen, not in the chat floating window"): shown in the row with the window's own.
     */
    internal var outside: LiveNow? = null
    internal var outsideChat: String? = null
    /** Test builds only (TestBubble): their picture's shape as if they had said it. */
    internal var pretendShape: Float? = null

    /**
     * The live row's bottom edge on the screen while it shows, else 0 (the floating chat keeps below it): a Compose
     * state, read there.
     */
    val topRoom = androidx.compose.runtime.mutableIntStateOf(0)

    /** Test builds only (TestBubble): [chat]'s pretended members (LivePretend.members) show in the row, or no more. */
    internal fun pretendMembers(context: Context, chat: String) = main.post {
        val app = context.applicationContext
        pretendChat = if (LivePretend.members.value.isEmpty()) null else chat
        if (pretendChat != null && lockHost == null && !Settings.canDrawOverlays(app)) return@post
        refreshTop(app)
    }

    /**
     * [chat], drawn elsewhere (the floating chat), says what is live in it ([now]; null or nothing live: no more): the
     * row at the top shows it, alone or with the window's own, without the bottom pill.
     */
    internal fun liveRow(context: Context, chat: String, now: LiveNow?) {
        val app = context.applicationContext
        val live = now?.takeIf { it.theirs != LiveKind.None || it.mine != LiveKind.None || it.chip }
        if (live == null && (outside == null || outsideChat != chat)) return
        if (live != null && !Settings.canDrawOverlays(app)) return
        // Their next burst: the row comes back even if it was put away.
        if (live != null && live.theirs != LiveKind.None && outside?.theirs.let { it == null || it == LiveKind.None }) topPutAway = false
        outside = live
        outsideChat = if (live != null) chat else null
        refreshTop(app)
    }

    /** My camera's first picture is there (a pretended row of mine on video has no camera: it counts as there). */
    internal fun cameraReady(): Boolean =
        com.chencohen.ptt.talkVideoCapture?.firstFrame?.value == true || (pretending && outside?.mine == LiveKind.Video)

    /**
     * My box may open ([myVideoReady], the chat's rule): its picture is there to be seen as it grows, so the video comes
     * in with the clock, in one move (2026-12-01, hen). Open, it stays open.
     */
    internal fun myPictureReady(): Boolean {
        if (myCell?.let { it.on && it.video } == true) return cameraReady()
        // A pretended row (test builds) has no camera and no room.
        if (pretending) return cameraReady()
        return myVideoReady(com.chencohen.ptt.talk.LiveTalkVideo.room != null, com.chencohen.ptt.talk.LiveTalkVideo.localPicture.value, cameraReady())
    }

    /** Test builds only: the row as if the floating chat said [now] is live in [chat]. */
    internal fun pretendRow(context: Context, chat: String, now: LiveNow) = main.post {
        pretending = true
        liveRow(context.applicationContext, chat, now)
    }

    /** A camera preview's TextureView: [surface] is told its Surface (null when it goes). */
    internal fun ownTexture(context: Context, surface: (android.view.Surface?) -> Unit) = android.view.TextureView(context).apply {
        surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
            private var mine: android.view.Surface? = null
            override fun onSurfaceTextureAvailable(texture: android.graphics.SurfaceTexture, width: Int, height: Int) {
                texture.setDefaultBufferSize(com.chencohen.ptt.talk.AndroidTalkVideoCapture.WIDTH, com.chencohen.ptt.talk.AndroidTalkVideoCapture.HEIGHT)
                mine = android.view.Surface(texture).also(surface)
                main.post { pickPreview() }
            }

            override fun onSurfaceTextureSizeChanged(texture: android.graphics.SurfaceTexture, width: Int, height: Int) {}
            override fun onSurfaceTextureDestroyed(texture: android.graphics.SurfaceTexture): Boolean {
                val gone = mine ?: return true
                mine = null
                surface(null)
                val capture = com.chencohen.ptt.talkVideoCapture ?: run { gone.release(); return true }
                capture.clearPreview(gone) {
                    gone.release()
                    texture.release()
                }
                return false
            }

            override fun onSurfaceTextureUpdated(texture: android.graphics.SurfaceTexture) {}
        }
    }

    /**
     * The camera draws into my box at the top while I send video; while the talk room reads the camera, my box shows
     * the room's own track instead (the camera has no separate preview output then).
     */
    internal fun pickPreview() {
        val local = com.chencohen.ptt.talk.LiveTalkVideo.local.value
        val box = myBox
        if ((sendingVideo || goingLive || outside?.mine == LiveKind.Video) && local != null && box != null) {
            if (myRoomTrack !== local) {
                dropMyRoomVideo()
                val r = io.livekit.android.renderer.TextureViewRenderer(box.context)
                if (com.chencohen.ptt.talk.LiveTalkVideo.initRenderer(r)) {
                    r.setScalingType(livekit.org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                    r.setMirror(true)
                    box.addView(r, 1, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                    local.addRenderer(r)
                    myRoomRenderer = r
                    myRoomTrack = local
                    thaw(box)
                }
            }
        } else if (myRoomTrack != null) {
            // The room let my camera go: my box keeps its last picture while it is still there.
            freezeMine()
            dropMyRoomVideo()
        }
        // My face until my camera's picture really comes through the room (2026-11-25: a black box while waiting for
        // the floor), as theirs has their face until their first picture.
        myFace?.visibility = if (local != null && !com.chencohen.ptt.talk.LiveTalkVideo.localPicture.value && box?.findViewWithTag<View>("frozen") == null) View.VISIBLE else View.GONE
        val capture = com.chencohen.ptt.talkVideoCapture ?: return
        val mine = mySurface ?: return
        if (sendingVideo || outside?.mine == LiveKind.Video) capture.setPreview(mine) else capture.clearPreview(mine) {}
    }

    internal var myRoomRenderer: io.livekit.android.renderer.TextureViewRenderer? = null
    internal var myRoomTrack: io.livekit.android.room.track.VideoTrack? = null

    internal fun dropMyRoomVideo() {
        val r = myRoomRenderer ?: return
        myRoomTrack?.removeRenderer(r)
        (r.parent as? android.view.ViewGroup)?.removeView(r)
        r.release()
        myRoomRenderer = null
        myRoomTrack = null
    }

    /**
     * The row's pills on the bar's card (BarCard; 2026-12-01, hen: "while I hold Push, nothing moves"). Docked at the top
     * (the pills' place at the top too) the voice pills go on a level above the buttons, or, while my Push is held, on one
     * under them (my face alone, under the side target, the lock under Push); docked at the bottom with the pills at the
     * bottom, the levels are above the buttons, which stay the lowest. The card's goals for [targets] (the row's resting
     * frames) are set and the bar's one move ([morphPill]) takes it there beside the row's own move; the frames come
     * back, my face put on the hold level at the bottom. Another dock, a video box beyond the card's own, the chip, nothing
     * live: no card.
     */
    internal fun cardFor(context: Context, targets: Map<String, LiveRect>): Map<String, LiveRect> {
        val side = FloatDock.card(dock, videoPlace)
        val pills = targets.filterKeys { !topMotion.leaving(it) }.values
        val held = heldHere()
        // Mine counts from the press, though the run isn't live yet: nothing that comes later moves the buttons.
        // My hands-free push counts too, though the shared view may not have it yet: the card doesn't fold at the lock.
        val live = floating.card != null || held || (FloatingBar.talking && FloatingBar.locked)
        // The merged card has her face and its own timer: the old card's levels are off.
        val on = side != CardSide.NONE && !FloatingBar.mergedTop() && pillWindow != null && !moving && topTouch?.dragging != true && live && pills.isNotEmpty() &&
            pills.all { it.video == 0f }
        if (on != cardOn) Log.i(TAG, "card: ${if (on) "on" else "off"} (dock ${dock.edge}, moving $moving, videos ${videoPlace.height}, pills ${pills.size}, held $held)")
        val before = FloatingBar.cardLevels
        cardOn = on
        val sizes = FloatingBar.barSizes(context)
        val levels = if (on) BarCard.levels(side, true, held, FloatingBar.cardAtDown) else CardLevels.NONE
        var out = targets
        var plan: CardPlan? = null
        if (on && side == CardSide.TOP) {
            val w = pills.maxOf { it.x + it.w } - pills.minOf { it.x }
            val h = pills.maxOf { it.bottom } - pills.minOf { it.y }
            plan = BarCard.plan(levels, w, h, 0f, sizes, held, FloatingBar.downAtDown)
            FloatingBar.cardAnchorX = plan.pillsLeft
            FloatingBar.cardAnchorY = plan.pillsTop
        } else if (on && side == CardSide.BOTTOM) {
            // Mine is on the hold level, over the side target, while it is held; the others' pills are the level above.
            val mine = targets[LiveLayout.MINE]?.takeIf { held && !topMotion.leaving(LiveLayout.MINE) }
            val others = pills.filter { mine == null || it !== mine }
            val ow = if (others.isEmpty()) 0f else others.maxOf { it.x + it.w } - others.minOf { it.x }
            val oh = if (others.isEmpty()) 0f else others.maxOf { it.bottom } - others.minOf { it.y }
            plan = BarCard.stack(ow, oh, 0f, mine?.w ?: 0f, mine?.h ?: 0f, sizes, mine != null)
            if (mine == null) {
                FloatingBar.cardAnchorX = plan.pillsLeft
                FloatingBar.cardAnchorY = plan.pillsTop
            } else {
                val mineLeft = sizes.chatCentre - mine.w / 2
                if (others.isEmpty()) {
                    FloatingBar.cardAnchorX = mineLeft
                    FloatingBar.cardAnchorY = plan.holdTop
                } else {
                    FloatingBar.cardAnchorX = minOf(mineLeft, plan.pillsLeft)
                    FloatingBar.cardAnchorY = plan.pillsTop
                    val moved = mine.copy(x = others.minOf { it.x } + (mineLeft - plan.pillsLeft), y = others.minOf { it.y } + (plan.holdTop - plan.pillsTop))
                    out = targets + (LiveLayout.MINE to moved)
                }
            }
        }
        FloatingBar.cardLevels = levels
        FloatingBar.cardPlan = plan
        FloatingBar.cardTuck = levels == CardLevels.PILLS_BELOW || before == CardLevels.PILLS_BELOW ||
            (side == CardSide.BOTTOM && (levels != CardLevels.NONE || before != CardLevels.NONE))
        val h = if (on && plan != null) plan.level else 0f
        val w = if (on && plan != null) plan.width else 0f
        val down = if (on && plan != null) plan.buttonsDown else 0f
        if (h == cardGoal && w == cardWidthGoal && down == FloatingBar.downGoal) return out
        cardGoal = h
        cardWidthGoal = w
        FloatingBar.downGoal = down
        morphPill()
        return out
    }

    /**
     * Where the row's window belongs ([topParams]' x and y) for items resting at [goals] (2026-11-27, hen: "make the
     * videos stay at the top in original position, not attached to the bar unless they are at the same place"):
     * [videoPlace], or beside the bar when that is the same place ([FloatDock.videosAt]). Null: nothing to place.
     */
    internal fun anchorGoal(context: Context, goals: Collection<LiveRect>): Pair<Int, Int>? {
        if (goals.isEmpty()) return null
        val minX = goals.minOf { it.x }
        val maxX = goals.maxOf { it.x + it.w }
        val minY = goals.minOf { it.y }
        var maxY = goals.maxOf { it.bottom }
        val at = windowAt()
        val left0 = at[0] + minX
        val top0 = at[1] + restTop + minY
        val (x, y) = FloatDock.videosAt(placeFor(goals.all { it.video == 0f }), maxX - minX, maxY - minY, floatScreen(context), pillWindow?.let { dock }, barRest(), dp(context, 8).toFloat())
        // On the card's levels: where its plan has them from the card's centre and top (the bar is centred on the screen).
        val cardAt = cardTop()
        val cardCentre = cardCentreX()
        if (cardOn && cardAt != null && cardCentre != null) {
            return (cardCentre + FloatingBar.cardAnchorX - left0).toInt() to (cardAt + FloatingBar.cardAnchorY - top0).toInt()
        }
        return (x - left0).toInt() to (y - top0).toInt()
    }

    /**
     * The videos to where they rest ([anchorGoal]). The row's window moves (its items keep their own places and moves
     * in it): it glides there in the items' own 300 ms and curve ([topGlide]), or is there at once ([animate] false:
     * nothing shows yet that could be seen moving).
     */
    internal fun anchorTop(context: Context, animate: Boolean = true) {
        topWindow?.takeIf { it.isLaidOut } ?: return
        val params = topParams ?: return
        // On the merged card the window is where the card is ([followCard]).
        if (topHiding || topTouch?.dragging == true || onCard) return
        val (toX, toY) = anchorGoal(context, topMotion.goals.filter { !topMotion.leaving(it.key) }.values) ?: return
        if (!animate) {
            topGlide.jump(toX.toFloat(), toY.toFloat())
            if (params.x != toX || params.y != toY) {
                params.x = toX
                params.y = toY
                layoutTop()
            }
            return
        }
        if (topGlide.to(toX.toFloat(), toY.toFloat())) frames()
    }

    /**
     * How far the items' resting top is below the screen's top edge, wherever the row's window is now or is going
     * ([toY]: its params' y at rest): what comes in or goes out through the top starts or ends that far up, above the
     * edge itself (2026-11-29, hen: pills and videos "enter from and leave through the very top edge of the screen").
     */
    internal fun topDrop(context: Context, toY: Int = topParams?.y ?: 0): Float =
        (restTop + windowAt()[1] + maxOf(topParams?.y ?: 0, toY, 0) + dp(context, 12)).toFloat()

    /**
     * The screen edge the videos rest at, which they come in and go out through (2026-11-27, hen: "if the video is
     * docked to any edge it should exit and enter from that edge"): the bottom when they rest there, a side when
     * dropped against it partway down, else the top (null: the row's own way, up through the top).
     */
    internal fun awayEdge(context: Context, window: IntArray): ((com.chencohen.ptt.talk.live.LiveRect) -> com.chencohen.ptt.talk.live.LiveRect)? {
        val params = topParams ?: return null
        val videoPlace = placeFor(listOfNotNull(theirCell, myCell).none { it.on && it.video })
        val screen = floatScreen(context)
        val left = (window[0] + params.x).toFloat()
        val top = (window[1] + params.y + restTop).toFloat()
        val pad = dp(context, 16).toFloat()
        return when {
            videoPlace.height == Height.BOTTOM -> { r -> r.copy(y = screen.h - top + pad) }
            videoPlace.height == Height.FREE && videoPlace.lean == Lean.LEFT -> { r -> r.copy(x = -left - r.w - pad) }
            videoPlace.height == Height.FREE && videoPlace.lean == Lean.RIGHT -> { r -> r.copy(x = screen.w - left + pad) }
            else -> null
        }
    }

    /**
     * Where the row rests: where the videos were left ([videoPlace]); with no bar (FloatingView.BAR_SHOWN off, hen's C of
     * docs/screens/mocks/floating-bar-rethink) voice pills and the chip alone ([voiceOnly]) rest at the top centre, so
     * a place left from the bar's days (the bottom) doesn't take them there.
     */
    private fun placeFor(voiceOnly: Boolean): com.chencohen.ptt.talk.live.VideoPlace =
        if (voiceOnly && !com.chencohen.ptt.talk.live.FloatingView.BAR_SHOWN) com.chencohen.ptt.talk.live.VideoPlace.DEFAULT else videoPlace

    /** The videos were let go here ([at]: their frame on the screen): they rest there from now on. */
    internal fun droppedVideos(context: Context, at: ScreenRect) {
        videoPlace = FloatDock.dropVideos(at, floatScreen(context))
        savePlaces(context)
        Log.i(TAG, "videos rest at ${videoPlace.lean.name.lowercase()}, ${videoPlace.height.name.lowercase()}")
        // Dropped where the card is (or was): the bar and the pills go there in one move, not the pills first.
        placeTop(context)
    }

    /** The videos' frame on the screen now (with what a drag added). */
    internal fun videosNow(): ScreenRect? {
        val params = topParams ?: return null
        val goals = topMotion.goals.filter { !topMotion.leaving(it.key) }.values
        if (goals.isEmpty()) return null
        val at = windowAt()
        val l = at[0] + params.x + goals.minOf { it.x }
        val t = at[1] + params.y + restTop + goals.minOf { it.y }
        return ScreenRect(l, t, at[0] + params.x + goals.maxOf { it.x + it.w }, at[1] + params.y + restTop + goals.maxOf { it.bottom })
    }

    /**
     * What comes into the top row is simply there in its place, not dropped in from the screen's edge, while its chat
     * left the app's screen less than [IN_PLACE_MS] ago (2026-11-27, hen: "when moving out to home screen the videos or
     * voices should stay put, not exit and enter"): the chat's live row became this one. Keyed by the chat (refactor
     * step 3: no call says so; [follow] sees the chat leave the front).
     */
    internal val frontLeftAt = HashMap<String, Long>()

    internal fun inPlace(): Boolean = rowChat()?.let { System.currentTimeMillis() - (frontLeftAt[it] ?: 0L) < IN_PLACE_MS } == true

    /**
     * Where an item handed over by the chat starts in the top row: where it was in the chat's row, in this window's
     * frames (2026-11-27, hen: "when leaving, the video should move to the new position without leaving the screen").
     */
    internal fun fromChat(window: IntArray): ((String, LiveRect) -> LiveRect?)? {
        if (!inPlace()) return null
        val params = topParams ?: return null
        val rows = com.chencohen.ptt.talk.live.LiveHandoff.chat.takeIf { it.isNotEmpty() } ?: return null
        val left = (window[0] + params.x).toFloat()
        val top = (window[1] + params.y + restTop).toFloat()
        return { key, t -> rows[key]?.let { s -> LiveRect(s.left - left, s.top - top, s.w, s.h, t.video, t.mark) } }
    }

    /** The top row's items where they are now on the screen. */
    internal fun topOnScreen(): Map<String, ScreenRect> {
        val params = topParams ?: return emptyMap()
        val at = windowAt()
        val left = (at[0] + params.x).toFloat()
        val top = (at[1] + params.y + restTop).toFloat()
        val row = topMotion.rects.filterKeys { !topMotion.leaving(it) }.mapValues { (_, r) -> ScreenRect(left + r.x, top + r.y, left + r.x + r.w, top + r.y + r.h) }
        val card = FloatingMerged.ends()?.second?.takeIf { onCard } ?: return row
        // The merged card's videos too: the chat takes them over from where they are.
        val density = topWindow?.resources?.displayMetrics?.density ?: return row
        val middle = (topFull?.width() ?: return row) / 2f
        return row + listOf(LiveLayout.THEIRS to card.videoHers, LiveLayout.MINE to card.videoMine).filter { it.second.alpha > 0f }.associate { (key, r) ->
            key to ScreenRect(left + middle + r.x * density, top + r.y * density, left + middle + r.right * density, top + r.bottom * density)
        }
    }

    /** The conversation the row is about, whose face and name theirs is, and since when each side is live. */
    internal fun rowChat(): String? = chat ?: outsideChat ?: pretendChat

    /** The row is a group chat's: everyone live in it shows (several at once), placed by LiveGroupLayout. */
    internal fun groupRow(): Boolean = rowChat()?.let { Group.idOf(it) != null } == true

    /** A member live in the row's group chat: [key] their "user.device", on video or voice, since when, hands-free. */
    internal data class GroupMember(val key: String, val user: String, val video: Boolean, val since: Long)

    /** Everyone live in the row's group chat now but me (Talk's talking; the test builds' pretended members too). */
    internal fun groupMembers(context: Context): List<GroupMember> {
        val chat = rowChat()?.takeIf { Group.idOf(it) != null } ?: return emptyList()
        // A muted member's pushes don't show (an urgent one does: ChatLive.talkers).
        val real = view(context).chat(chat).talkers.map { t -> GroupMember(t.identity, t.user, t.video, t.since) }
        val pretend = if (pretendChat == chat) LivePretend.members.value.map { GroupMember("${it.user}.1", it.user, it.video, it.since) } else emptyList()
        return real + pretend
    }
    internal fun rowFrom(): String = (if (burstLive) from else null) ?: outside?.theirUser?.takeIf { it.isNotEmpty() } ?: from ?: ""
    internal fun rowTitle(): String = if (chat != null) title else outside?.theirName ?: title
    internal fun theirSince(): Long = burstSince.takeIf { it > 0 } ?: outside?.theirSince?.takeIf { it > 0 } ?: System.currentTimeMillis()
    /** My run's start (the store's: kept through renewals and the switch to video), else what the bar drew from. */
    internal fun mySince(): Long = myRunSince() ?: runStarted.takeIf { it > 0 } ?: talkStarted.takeIf { talking && it > 0 } ?: outside?.mySince?.takeIf { it > 0 } ?: talkStarted

    internal fun myRunSince(): Long? {
        val c = app ?: return null
        val chat = chat ?: return null
        return messagingState(c).value.talk.runs[chat]?.since?.takeIf { it > 0 }
    }

    /** What [paintPills] last painted for: the settings, the chat, the theme, who is in the group's cells. */
    internal var paintedFor: List<Any?>? = null

    /**
     * Each voice pill's ring in its person's chat bubble colour (PillRings: mine my bubbles' in this chat, theirs the
     * chat's or a group member's own), and the pills in the theme's colours, as the chat's are. Worked out only when
     * the chat, the person, the settings or the theme changed, not on every frame.
     */
    internal fun paintPills(context: Context) {
        val chat = rowChat() ?: return
        val state = messagingState(context).value
        val settings = state.talkSettings
        val light = lightPage(context)
        val theirUser = rowFrom()
        val key = listOf(settings, chat, light, theirUser, groupCells.keys.toList())
        if (key == paintedFor) return
        paintedFor = key
        val me = com.chencohen.ptt.myUser(context)
        val members = PillRings.membersOf(state, chat)
        val mine = PillRings.ringOf(settings, chat, true, null, members, me, light)
        val theirs = PillRings.ringOf(settings, chat, false, theirUser.takeIf { it.isNotEmpty() }, members, me, light)
        // The letter circle as the chat's: my bubbles' fill, its ink (only the ring takes the person's colour).
        val letterFill = mine
        val letterInk = if (settings.colorsOf(chat).first < 0) LETTER_INK else com.chencohen.ptt.ui.style.inkOn(androidx.compose.ui.graphics.Color(mine)).toArgb()
        val raised = if (light) RAISED_LIGHT else RAISED_DARK
        val dash = if (light) DASH_INK_LIGHT else DASH_INK
        myPill?.ringColor = mine
        theirPill?.ringColor = theirs
        theirPill?.light = light
        theirCell?.edgeColor(theirs)
        listOfNotNull(myPill, theirPill).forEach { it.face.letterColors(letterFill, letterInk); it.face.ring.dashInk = dash }
        listOfNotNull(myCell, theirCell).forEach { it.raised = raised; it.dashInk = dash; it.timerInk(if (light) ON_RAISED_LIGHT else ON_RAISED_DARK) }
        groupCells.values.forEach { g ->
            // Another chat's pill (OTHER_CHAT): that chat's own colours.
            val other = g.member.key.removePrefix(OTHER_CHAT).takeIf { g.member.key.startsWith(OTHER_CHAT) }
            val ring = if (other != null) PillRings.ringOf(settings, other, false, other.takeIf { Group.idOf(it) == null } ?: g.member.user, PillRings.membersOf(state, other), me, light)
            else PillRings.ringOf(settings, chat, false, g.member.user, members, me, light)
            g.cell.pill.ringColor = ring
            g.cell.edgeColor(ring)
            g.cell.pill.face.letterColors(letterFill, letterInk)
            g.cell.pill.face.ring.dashInk = dash
            g.cell.raised = raised
            g.cell.dashInk = dash
        }
    }

    /**
     * Each of their faces' one ring as the shared model says (ChatLive.ringOf; 2026-11-30, hen): their colour, or the
     * same ring in grey dashes while they can't hear me. Mine is my colour, in the same grey dashes only while I hold
     * Push and the other end doesn't play it yet (ChatLive.heardMe; 2026-11-30, hen: only my face until heard). Cheap:
     * read on every tick.
     */
    internal fun paintRings(context: Context) {
        val chat = rowChat() ?: return
        val view = view(context)
        fun cant(c: String, user: String?) =
            !user.isNullOrEmpty() && view.chat(c).ringOf(user) == com.chencohen.ptt.talk.live.FaceRing.CANT_HEAR
        val theirs = cant(chat, rowFrom())
        val waiting = view.chat(chat).heardMe == com.chencohen.ptt.talk.live.HeardFace.WAITING
        // One to one: a badge on my face. A group: each who can't hear is a small face in a row below mine (UnheardRow).
        val group = com.chencohen.ptt.messaging.Group.idOf(chat) != null
        val unheardBy = view.chat(chat).unheardBy.toList()
        val unheard = unheardBy.isNotEmpty() && !group
        val row = if (group) unheardBy else emptyList()
        val resized = myPill?.unheard?.set(row) ?: false
        if (resized) {
            myPill?.forceLayout()
            topWindow?.context?.let { placeTop(it) }
        }
        myPill?.face?.ring?.cantHear = waiting
        myPill?.face?.ring?.unheard = unheard
        theirPill?.face?.ring?.cantHear = theirs
        groupCells.values.forEach { g ->
            val other = g.member.key.removePrefix(OTHER_CHAT).takeIf { g.member.key.startsWith(OTHER_CHAT) }
            g.cell.pill.face.ring.cantHear = cant(other ?: chat, g.member.user)
        }
    }

    /**
     * Theirs in the row's chat now (ChatLive.them): never mine, though my push is the newer (2026-11-29, hen: both
     * hands-free, only mine came over), and them rather than my other phone.
     */
    internal fun theirTalker(context: Context): com.chencohen.ptt.talk.live.LiveTalker? = rowChat()?.let { view(context).chat(it).them }

    /**
     * The other chats talking to me now, beside the row's own (2026-11-29, hen: the row shows every live chat's pills):
     * each one's newest talker, as a member of the row ([OTHER_CHAT] and the chat as its key), on voice.
     */
    internal fun otherChatsLive(context: Context): List<GroupMember> {
        val own = rowChat()
        // Never the chat the row's own pills are of, nor the one whose pill is still there from just before a switch
        // (2026-11-29, S25 log: the chosen chat showed twice, as "theirs" and as its own pill).
        val shownAsTheirs = theirShownChat
        val view = view(context)
        // Only what the floating view's row holds (nothing with the app in front), and never a chat the call draws.
        val floating = com.chencohen.ptt.FloatingWindows.floating.row.map { it.chat }
        return com.chencohen.ptt.talk.live.OtherChatPills.of(view.live.keys, own, shownAsTheirs, floating) {
            com.chencohen.ptt.talk.live.CallOfLive.onTop(FloatingCall.heardLive(view, it))
        }.mapNotNull { c ->
            view.chat(c).newest?.let { t -> GroupMember(OTHER_CHAT + c, t.user, false, t.since) }
        }
    }

    /** Their side is on video (the window's own burst, or the floating chat's). */
    internal fun theirVideoWanted(): Boolean = burstVideo || outside?.theirs == LiveKind.Video

    /**
     * What the row shows now: for each side nothing, a voice pill or a video box (side by side when both, with the
     * both-live chip under two boxes). Whatever changed, everything moves to its new place in one move ([placeTop]).
     */
    internal fun refreshTop(context: Context) {
        // The hands-free call over other apps draws its chat (FloatingCall): none of the row's own pills and boxes then.
        // Nor for a chat in a call, ever (2026-12-09, hen: the old row goes): only the call draws hands-free, and the
        // call-ended pill is the call's too (CallEnded).
        val callDrawn = FloatingCall.chat != null ||
            rowChat()?.let { com.chencohen.ptt.talk.live.CallOfLive.onTop(FloatingCall.heardLive(view(context), it)) } == true
        val out = outside.takeIf { !callDrawn }
        // Their video shows once its picture's shape is known: until then their pill stays, so the pill grows once,
        // straight to the right size (2026-11-25, hen: "the video size aspect ratio that comes in delay").
        val theirWasPill = theirCell?.let { it.on && !it.video } == true
        // A group's row shows every member live as their own cell (groupCells), not the window's one burst.
        val group = groupRow()
        val everyone = if (callDrawn) emptyList() else if (group && !topPutAway) groupMembers(context) else if (!topPutAway) otherChatsLive(context) else emptyList()
        // On the lock view their video is the full screen behind the window, and their voice the view's own middle, big
        // (2026-12-21, hen chose Fable's B of lock-screen-call; LockPushScreen): no pill or box of theirs in the row.
        // Only my camera's box stays there while I send video.
        val members = if (lockHost == null) everyone else emptyList()
        // On the lock view their pill stays until their picture is there to fill the screen: never black with nothing.
        // Her video held over the gap between her pushes, on the merged card: her cell stays, with its last picture.
        val theirHeld = FloatingMerged.holdsHerVideo && cardRow()
        val theirOn = !group && !callDrawn && (burstLive || theirHeld || (out != null && (out.theirs != LiveKind.None || out.chip))) && !topPutAway &&
            lockHost == null
        val theirsVideo = theirOn && lockHost == null && (theirHeld || (theirVideoWanted() && (theirPictureReady(context) || !theirWasPill)))
        // Mine stays a box from the lock to Stop, through the moment between a hands-free floor and its renewal.
        // Nothing waits for a floor (2026-11-27, hen: "remove this logic"; before: "only when the UI
        // says it's transmitting, then transmit"): no pill or box of mine until its turn comes.
        // A lock from the side target is voice: my pill, staying through its renewals, never a box.
        // Unless Mute's slide turned the camera on since.
        val voiceLock = locked && (urgent || sideVoice) && !sendingVideo
        // The box grows open only once the camera's first picture is there (2026-12-01, hen); until then my pill stays
        // (topTick asks again), and a camera that fails never grows it.
        val mineWanted = !callDrawn && ((sendingVideo || goingLive || (locked && !voiceLock)) || out?.mine == LiveKind.Video)
        val cameraFrame = myPictureReady()
        val mine = mineWanted && cameraFrame
        val myVoice = !mine && !topPutAway && !callDrawn && lockHost == null && ((talking || voiceLock || mineWanted) || out?.mine == LiveKind.Voice)
        main.removeCallbacks(hideSoon)
        val groupOn = members.isNotEmpty() || groupCells.values.any { it.cell.on }
        if (!theirOn && !mine && !myVoice && !groupOn) {
            // Nothing live: what shows goes up at once (2026-11-25, hen: "it should stop transmitting, slide up
            // immediately and then close the camera"); only the emptied window waits a moment before it goes, so the
            // next push doesn't have to bring it back.
            main.postDelayed(hideSoon, 900)
            if (topWindow == null) return
        } else if (!addTop(context)) return
        topHiding = false
        // Their box that goes: its last picture fades to black while it slides up, in the same move (2026-11-25, hen);
        // one that comes back shows anew.
        theirCell?.let { cell ->
            if (cell.on && cell.video && !theirOn) {
                freeze(theirBox, roomRenderer ?: theirBox?.findViewWithTag<View>("video") as? android.view.TextureView, theirTag)
                fadeToBlack(theirBox, theirTag)
            }
            if (!cell.on && theirOn) thaw(theirBox)
            cell.on = theirOn
            cell.video = theirsVideo
        }
        myCell?.let { cell ->
            if (cell.on && cell.video && !(mine || myVoice)) freezeMineUnlessLive()
            if (!cell.on && (mine || myVoice)) thaw(myBox)
            cell.on = mine || myVoice
            cell.video = mine
        }
        theirPill?.show(context, if (theirOn) rowFrom() else null, rowTitle())
        // Without the bar (2026-12-19, hen chose "C, no bar"): Silence at their voice pill's end, and the chip after
        // their voice (FloatChip), the frame shrinking to it in this same move.
        val chipNow = theirOn && out?.chip == true && out.theirs == LiveKind.None && !burstLive
        theirPill?.let { p ->
            val c = rowChat()
            p.chip = chipNow
            p.silenceShown = noBar() && theirOn && !theirsVideo && !chipNow
            p.sound = filmSound(context, c)
            p.silenceLit = c != null && view(context).chat(c).bar.silence == com.chencohen.ptt.talk.live.BarButtons.Silence.ON
            p.unreadCount = c?.let { messagingState(context).value.unread[it] } ?: 0
        }
        theirCell?.view?.id = if (chipNow) R.id.float_chip else R.id.float_pill_theirs
        // Whose pill "theirs" is now (kept while it goes up): no other-chat pill of the same chat beside it.
        theirShownChat = if (theirOn) rowChat() else theirShownChat.takeIf { theirCell?.let { it.on || topMotion.rects.containsKey(LiveLayout.THEIRS) } == true }
        myPill?.show(context, if (mine || myVoice) "" else null, rowTitle())
        // My push urgent: "You · Urgent" in red (2026-11-25, hen).
        val urgentNow = urgent || outside?.myUrgent == true
        myPill?.urgent = urgentNow
        myCell?.edgeColor(if (urgentNow) URGENT else myPill?.ringColor ?: PillRings.MINE_DEFAULT)
        // A group's members; else the other chats talking to me now, each its own pill beside this chat's (2026-11-29,
        // hen: the row shows every live chat), a little fainter than the chosen chat's.
        syncGroup(context, members)
        if (!group) groupCells.values.forEach { it.cell.fade = OTHER_CHAT_FADE }
        // Each ring in its person's bubble colour, the pills in the theme's own (the chat's look; 2026-11-29, hen).
        paintPills(context)
        paintRings(context)
        myCell?.edgeColor(if (urgentNow) URGENT else myPill?.ringColor ?: PillRings.MINE_DEFAULT)
        placeTop(context)
        pickPreview()
        main.removeCallbacks(topTick)
        main.post(topTick)
    }

    /** Their first picture is there (through the room or the clip), so their box may grow. */
    internal fun theirPictureReady(context: Context): Boolean {
        val talker = theirTalker(context)
        val room = talker?.let { com.chencohen.ptt.talk.LiveTalkVideo.arriving.value["${it.user}.${it.device}"] }
        // Not on the said shape: it is known before any picture, and the box grew over nothing (2026-12-01, hen).
        return room != null || pretendShape != null || com.chencohen.ptt.talk.AndroidTalkVideoOut.shown.value != null
    }

    /** The row goes once nothing has been live for a moment. */
    internal val hideSoon = Runnable { hideTop() }

    /** Both live: I send while their video plays, or while they wait for my floor. */
    internal fun bothLive(context: Context): Boolean {
        // Only while both sides' items show (2026-11-25, hen: "it says that we both are transmitting and I see only
        // myself": the other was only waiting for the floor).
        if (theirCell?.on != true || myCell?.on != true) return false
        // Both items show, so both are live (one to one, both can talk at once since 2026-11-25): voice or video,
        // the room can become the call.
        return chat != null
    }

    /**
     * Where the window's full frame sits on the screen with nothing added (no drag, no anchor, no crop): [topOrigin],
     * read once at the window's first layout and checked again only while nothing has moved the window for a moment
     * ([topTick]). Asked of the window each time, its place lagged a frame or two behind what had just been asked of
     * it (a crop, a step of its glide), and whatever was placed by that jumped (2026-11-29, hen: "fix animations").
     */
    internal fun windowAt(): IntArray = intArrayOf(topOrigin[0], topOrigin[1])

    internal var topOrigin = intArrayOf(0, 0)
    /** When the window's frame was last asked to change (uptime): its place on the screen is true a moment after. */
    internal var topLaidAt = 0L

    /**
     * Where everything in the row rests now (LiveLayout: side by side, centred on the screen, theirs at the language's
     * start side) and the ONE move there (LiveMotion; 2026-11-25, hen: "every combined animation in one move"): a new
     * item drops in from the screen's top edge into its own place while the other glides aside, one leaving goes back
     * up while the other glides to the centre, a pill grows into its box about its own centre. Counted in pixels from
     * the screen's left edge, whatever the language and wherever the system put the window.
     */
    internal fun placeTop(context: Context) {
        // Not on screen yet (just added): its first layout calls this again, so the first move is seen from its start.
        if (topWindow?.isLaidOut != true) return
        val theirs = theirCell ?: return
        val mine = myCell ?: return
        if (videosInCard()) enterCard(context) else if (onCard) releaseCard(context)
        val screen = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds.width().toFloat()
        val window = windowAt()
        val gap = dp(context, 6).toFloat()
        if (groupRow()) return placeGroup(context, mine, screen, window, gap)
        theirs.slides = false
        mine.slides = false
        // Their picture's shape: said with their key, else the first picture's; mine is the camera's, upright.
        val (theirShape, rotation, turned) = theirPicture(context)
        val myShape = com.chencohen.ptt.talk.AndroidTalkVideoCapture.HEIGHT.toFloat() / com.chencohen.ptt.talk.AndroidTalkVideoCapture.WIDTH
        fun shape(cell: LiveCell) = if (cell === theirs) theirShape else myShape
        // Reading order: theirs, then mine.
        // On the merged card the bar's chat has no pills here: her face is there, my rim says I send, and its videos
        // are the card's. Other chats' pills stay.
        val merged = pillWindow != null && FloatingBar.mergedTop() && FloatingBar.chat != null
        val cells = listOf(theirs, mine).filter { it.on && !(merged && (!it.video || cardRow())) }
        // A video is a pill round its picture (2026-12-01, hen).
        theirs.videoPill = true
        mine.videoPill = true
        val pad = dp(context, VIDEO_PILL_PAD_DP).toFloat()
        val clockRow = dp(context, VIDEO_CLOCK_ROW_DP).toFloat()
        val pills = cells.filter { !it.video }.associateWith { it.pillSize(screen.toInt()) }
        // 23.6% of the screen high, all shrunk together only if side by side they'd be wider than the screen
        // (2026-11-25, hen: testbot's box was cut at the edge).
        val h = LiveLayout.boxHeight(
            topHeight(context).toFloat(), cells.filter { it.video }.map { shape(it) }, pills.values.map { it.first.toFloat() },
            screen - dp(context, 40), gap, pad,
        )
        // Each box's inside at its full size, centred in its cell: the growing frame uncovers it.
        if (theirs.on && theirs.video && !cardOwns(theirs)) {
            val w = (h * theirShape).toInt()
            size(theirs.box, w, h.toInt())
            sizeTheirPicture(theirs.box, w, h.toInt(), rotation, turned)
        }
        if (mine.on && mine.video && !cardOwns(mine)) size(mine.box, (h * myShape).toInt(), h.toInt())
        fun boxItem(cell: LiveCell) = VideoPill.size(h * shape(cell), h, pad, clockRow).let { (w, ph) -> LiveItem(cell.key, w, ph, true) }
        val others = groupCells.values.filter { it.cell.on }.map { g ->
            // The other chats talking to me now (not a group's row): a voice pill each, after this chat's, in the same row
            // and the same move; they come and go with it.
            g.cell.slides = false
            g.cell.pillSize(screen.toInt()).let { (w, ph) -> LiveItem(g.cell.key, w.toFloat(), ph.toFloat(), false) }
        }
        val left = -window[0].toFloat()
        val items = cells.map { cell ->
            if (cell.video) boxItem(cell)
            else pills.getValue(cell).let { (w, ph) -> LiveItem(cell.key, w.toFloat(), ph.toFloat(), false) }
        } + others
        // The screen's own left edge and width, as the window sees them.
        val targets = LiveLayout.place(items, screen, gap, topRtl, left = left, guestMiddle = pad + h / 2)
        var placedTargets = cardFor(context, targets)
        // Under the merged card: other chats' pills rest 8 dp below it, at its height as its move ends.
        if (onCard) {
            val under = FloatingMerged.restHeight(context) + dp(context, 8)
            placedTargets = placedTargets.mapValues { (_, r) -> r.copy(y = r.y + under) }
            if (placedTargets.isNotEmpty() && under != pillsUnder) {
                pillsUnder = under
                Log.i(TAG, "row: ${placedTargets.size} other pills ${under} px under the card's top")
            }
        }
        val moved = moveTop(context, placedTargets, window)
        if (moved) Log.i(TAG, "row: " + targets.entries.joinToString { (k, r) -> "$k ${if (r.video > 0f) "video" else "voice"} x=${r.x.toInt()} w=${r.w.toInt()} h=${r.h.toInt()}" } + " (screen ${screen.toInt()}, window at ${window[0]},${window[1]}, ${if (topRtl) "right to left" else "left to right"})")
    }

    /**
     * The row's ONE move to [targets] (2026-11-25, hen: "every combined animation in one move"): the items in the
     * window (LiveMotion) and the window itself to where they rest ([anchorTop], [topGlide]), begun together and given
     * the same frames. With nothing in the row yet, the window is at its place first, so what comes in drops straight
     * into its own place. True: a move of the items began.
     */
    internal fun moveTop(context: Context, targets: Map<String, LiveRect>, window: IntArray): Boolean {
        val goal = anchorGoal(context, targets.values)
        val params = topParams
        if (goal != null && params != null && topMotion.rects.isEmpty() && !topHiding && topTouch?.dragging != true && !onCard) {
            topGlide.jump(goal.first.toFloat(), goal.second.toFloat())
            if (params.x != goal.first || params.y != goal.second) {
                params.x = goal.first
                params.y = goal.second
                layoutTop()
            }
        }
        // From above the screen's top edge, the shadow too.
        val moved = topMotion.target(
            targets, topDrop(context, goal?.second?.takeUnless { onCard } ?: params?.y ?: 0), dp(context, 16).toFloat(),
            // On the card's lower level the items come out of the buttons' edge and go back into it: tucked, from no height.
            inPlace = inPlace(),
            away = if (FloatingBar.cardTuck) { r -> r.copy(h = 0f) } else awayEdge(context, window), from = fromChat(window),
        )
        topRoom.intValue = if (targets.isEmpty()) 0 else window[1] + restTop + targets.values.maxOf { it.bottom }.toInt() + dp(context, 8)
        // The window's goal before its frame is asked for: the frame reaches the screen's top edge from wherever the
        // window is on the way ([topAbove]).
        anchorTop(context)
        showTop()
        touchTop()
        if (topMotion.running || topGlide.running) frames()
        return moved
    }

    /**
     * A group's row (2026-11-25, hen: several talking at once): the members live and mine, the four who spoke last in
     * view (LiveCast), the videos in one row of equal boxes, each picture cropped to fill, the voices' pills under them
     * (face only when the names don't fit), "+N talking · Name" under all; placed by LiveGroupLayout, moved in ONE move
     * by LiveMotion as the one-to-one row is.
     */
    internal fun placeGroup(context: Context, mine: LiveCell, screen: Float, window: IntArray, gap: Float) {
        val myShape = com.chencohen.ptt.talk.AndroidTalkVideoCapture.HEIGHT.toFloat() / com.chencohen.ptt.talk.AndroidTalkVideoCapture.WIDTH
        val cells = LinkedHashMap<String, LiveCell>()
        val since = HashMap<String, Long>()
        groupCells.forEach { (k, g) -> if (g.cell.on) { cells[k] = g.cell; since[k] = g.member.since } }
        if (mine.on) {
            cells[LiveLayout.MINE] = mine
            since[LiveLayout.MINE] = mySince()
        }
        val shown = groupCast.update(cells.keys.map { LivePerson(it, since.getValue(it)) })
        val hidden = groupCast.hidden
        val margin = dp(context, 12).toFloat()
        val width = screen - 2 * margin
        val pills = shown.filter { !cells.getValue(it).video }.associateWith { cells.getValue(it).pillSize(screen.toInt()) }
        val slots = shown.map { k ->
            val cell = cells.getValue(k)
            if (cell.video) LiveSlot(k, true) else pills.getValue(k).let { (w, h) -> LiveSlot(k, false, w.toFloat(), h.toFloat()) }
        }
        // "+2 talking · Dana": the newest of those not in view.
        val chip = moreChip
        moreKey = hidden.firstOrNull()?.key
        val chipSize = if (chip != null && moreKey != null) {
            val who = moreKey?.let { k -> if (k == LiveLayout.MINE) context.getString(R.string.talk_panel_you) else groupCells[k]?.member?.user } ?: ""
            val words = context.getString(R.string.talk_more_talking, hidden.size, android.text.BidiFormatter.getInstance().unicodeWrap(who))
            if (chip.text.toString() != words) chip.text = words
            chip.visibility = View.VISIBLE
            chip.measure(View.MeasureSpec.makeMeasureSpec(screen.toInt(), View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            chip.measuredWidth.toFloat() to chip.measuredHeight.toFloat()
        } else null
        val (bw, bh) = LiveGroupLayout.boxSize(slots.count { it.video }, topHeight(context).toFloat(), myShape, width, gap)
        // Each box's inside at the box's own size: the pictures fill it, cropped (equal widths whatever their shapes).
        for (k in shown) {
            val cell = cells.getValue(k)
            cell.slides = true
            if (cell.video) size(cell.box, bw.toInt(), bh.toInt())
        }
        val targets = LiveGroupLayout.place(slots, width, gap, topHeight(context).toFloat(), myShape, topRtl, left = -window[0].toFloat() + margin, chip = chipSize)
        val moved = moveTop(context, targets, window)
        if (moved) Log.i(TAG, "group row: " + targets.entries.joinToString { (k, r) -> "$k ${if (r.video > 0f) "video" else "voice"} x=${r.x.toInt()} y=${r.y.toInt()} w=${r.w.toInt()} h=${r.h.toInt()}" } + " (${hidden.size} more; ${if (topRtl) "right to left" else "left to right"})")
    }

    /** Each cell where the motion has it now, and the chip under them. */
    internal fun showTop() {
        val rects = topMotion.rects
        if (!cardOwns(theirCell)) theirCell?.place(rects[LiveLayout.THEIRS], restTop)
        if (!cardOwns(myCell)) myCell?.place(rects[LiveLayout.MINE], restTop)
        groupCells.forEach { (k, g) -> g.cell.place(rects[k], restTop) }
        moreChip?.let { chip ->
            val r = rects[LiveGroupLayout.MORE]
            if (r == null) {
                if (chip.visibility != View.GONE) chip.visibility = View.GONE
            } else {
                chip.translationX = r.x
                chip.translationY = restTop + r.y
                if (chip.visibility != View.VISIBLE) chip.visibility = View.VISIBLE
            }
        }
    }

    internal var topFrames = false

    /** A move's frames, in step with the display; the system's animation speed counts (Remove animations: at once). */
    internal val topFrame = object : android.view.Choreographer.FrameCallback {
        override fun doFrame(nanos: Long) {
            topFrames = false
            if (topWindow == null) return
            val now = nanos / 1_000_000
            val scale = android.animation.ValueAnimator.getDurationScale()
            topMotion.frame(now, scale)
            // The window's own step of the same move, on the same clock.
            if (topGlide.running) {
                topGlide.frame(now, scale)
                val params = topParams
                if (params != null && topTouch?.dragging != true) {
                    params.x = kotlin.math.round(topGlide.x).toInt()
                    params.y = kotlin.math.round(topGlide.y).toInt()
                    layoutTop()
                }
            }
            showTop()
            // `adb shell setprop log.tag.TalkBubble VERBOSE`: each frame of a move, to check it is one move.
            if (Log.isLoggable(TAG, Log.VERBOSE)) Log.v(TAG, "frame ${nanos / 1_000_000}: " + topMotion.rects.entries.joinToString { (k, r) -> "$k cx=%.1f top=%.1f w=%.1f h=%.1f".format(r.centreX, restTop + r.y, r.w, r.h) })
            if (topMotion.running || topGlide.running) frames() else settled()
        }
    }

    internal fun frames() {
        if (topFrames) return
        topFrames = true
        android.view.Choreographer.getInstance().postFrameCallback(topFrame)
    }

    /** A move ended: touches go only to what is there now, and a row asked to go, goes. */
    internal fun settled() {
        // Members gone and up out of the row: their cells go.
        groupCells.entries.removeAll { (k, g) ->
            val gone = !g.cell.on && k !in topMotion.rects
            if (gone) dropGroupCell(g)
            gone
        }
        touchTop()
        if (topHiding && topMotion.rects.isEmpty()) removeTop()
    }

    /**
     * Only the items take touches (where they are and where they are going, and the chip), and the window is only as
     * big as they need: the rest goes to the app beneath, which stays usable. Android drops a touch that reaches
     * another app through an overlay's frame, whatever region it takes touches in (2026-11-27, hen: "on floating
     * layout I can't touch anywhere the same height on the screen"), so the window is cut down to the items ([cropTop]).
     */
    internal fun touchTop() {
        val window = topWindow?.takeIf { it.isAttachedToWindow } ?: return
        if (onCard) return cardWindow(window.context)
        val region = android.graphics.Region()
        // Up to the screen's own top edge, which what comes in and goes out passes through; nothing shows above it.
        val edge = -topAbove()
        for (r in topMotion.rects.values + topMotion.goals.values) {
            region.union(android.graphics.Rect(r.x.toInt(), (restTop + r.y).toInt().coerceAtLeast(edge), (r.x + r.w).toInt() + 1, (restTop + r.bottom).toInt().coerceAtLeast(edge) + 1))
        }
        // The group's "+N talking" chip is one of the rects (LiveGroupLayout.MORE), so it takes touches already.
        val crop = cropTop(window.context, region)
        val inWindow = android.graphics.Region(region).also { it.translate(-crop.left, -crop.top) }
        // Only when it changed: setting it asks the window for a layout.
        if (inWindow == touchable) return
        touchable = inWindow
        window.rootSurfaceControl?.setTouchableRegion(inWindow)
    }

    /**
     * How far the screen's top edge is above the window's full frame, where the window is now or where it is going,
     * whichever is lower (0: the frame's top is at the edge, as it is with the videos in their place at the top).
     */
    internal fun topAbove(): Int = (windowAt()[1] + maxOf(topParams?.y ?: 0, kotlin.math.round(topGlide.toY).toInt())).coerceAtLeast(0)

    /**
     * The part of the row's full frame the window keeps: what [region] needs, with room for shadows. While items move
     * it only grows (their goals are in [region] from the move's start, so it holds the whole way); at rest it shrinks
     * to them, once. It reaches up to the screen's own top edge wherever the full frame is (above the frame's top when
     * the videos rest lower down), so what comes in or goes out through the top is cut by the screen's edge and by
     * nothing under it (2026-11-29, hen: pills and videos "enter from and leave through the very top edge").
     */
    internal fun cropTop(context: Context, region: android.graphics.Region): android.graphics.Rect {
        val full = topFull ?: return android.graphics.Rect()
        val pad = dp(context, 24)
        val want = android.graphics.Rect(region.bounds)
        if (want.isEmpty) want.set(0, 0, 1, 1) else want.inset(-pad, -pad)
        val bounds = android.graphics.Rect(full).also { it.top = -topAbove() }
        if (!want.intersect(bounds)) want.set(0, 0, 1, 1)
        val now = topCrop
        val next = when {
            // Nothing showed (the window just added, or emptied and waiting to go): only what is wanted now.
            now == null || (now.width() <= 1 && now.height() <= 1) -> want
            topMotion.running || topGlide.running || topTouch?.dragging == true -> android.graphics.Rect(now).also { it.union(want) }
            // At rest: down to the items, unless that only saves a little.
            now.contains(want) && now.width() - want.width() < pad / 3 && now.height() - want.height() < pad / 3 -> now
            // A new frame is always a new size too: Android then puts the window in its new place together with the
            // first picture drawn for it ([layoutTop]). Only moved, the window could be there a frame before the items
            // were shifted in it.
            want.width() != now.width() || want.height() != now.height() -> want
            else -> android.graphics.Rect(now).also { it.union(want) }
        }
        if (next != now) {
            topCrop = next
            layoutTop()
        }
        return next
    }

    /**
     * The row's window where [topParams] puts its full frame, cut to [topCrop] ([topShift] keeps the items in place).
     * The window's new frame and the items' shift in it show in the same frame: the window never plays Android's own
     * move animation ([addTop], setCanPlayMoveAnimation), and a window like that, given a new size, is put in its new
     * place by Android together with the first picture drawn at that size, which is the one with the new shift.
     */
    internal fun layoutTop() {
        val window = topWindow ?: return
        val params = topParams ?: return
        val real = topReal ?: return
        val full = topFull ?: return
        val crop = topCrop ?: full
        topShift?.let {
            it.translationX = -crop.left.toFloat()
            it.translationY = -crop.top.toFloat()
        }
        val x = params.x + crop.left
        val y = params.y + crop.top
        if (real.x == x && real.y == y && real.width == crop.width() && real.height == crop.height()) return
        real.x = x
        real.y = y
        real.width = crop.width()
        real.height = crop.height()
        topLaidAt = android.os.SystemClock.uptimeMillis()
        runCatching { window.context.getSystemService(WindowManager::class.java).updateViewLayout(window, real) }
    }

    /**
     * Where the system really keeps the window, looked at only while nothing has asked it to move for a moment (its
     * place lags behind what was just asked of it): if that isn't where [topOrigin] has it, the row is placed by the
     * true one from now on.
     */
    internal fun checkOrigin(window: View): Boolean {
        val real = topReal ?: return false
        if (topMotion.running || topGlide.running || topTouch?.dragging == true || !window.isAttachedToWindow) return false
        if (android.os.SystemClock.uptimeMillis() - topLaidAt < 600) return false
        val at = IntArray(2).also { window.getLocationOnScreen(it) }
        val x = at[0] - real.x
        val y = at[1] - real.y
        if (x == topOrigin[0] && y == topOrigin[1]) return false
        Log.i(TAG, "top row: the window's own place is $x,$y, not ${topOrigin[0]},${topOrigin[1]}")
        topOrigin = intArrayOf(x, y)
        return true
    }

    internal var topReal: WindowManager.LayoutParams? = null
    internal var topShift: FrameLayout? = null
    internal var topFull: android.graphics.Rect? = null
    internal var topCrop: android.graphics.Rect? = null

    internal var touchable: android.graphics.Region? = null

    internal var topParams: WindowManager.LayoutParams? = null

    internal fun size(v: View, w: Int, h: Int) {
        val lp = v.layoutParams
        if (lp.width != w || lp.height != h) {
            lp.width = w
            lp.height = h
            v.layoutParams = lp
        }
    }

    /** While I film with the phone's own speaker: [chat]'s pushes are heard (true) or silent; null: I don't. */
    private fun filmSound(context: Context, chat: String?): Boolean? =
        messagingState(context).value.talk.let { if (it.filmQuiet && chat != null) chat in it.filmHeard else null }

    /** [tag] says [name], or, while I film ([sound]), whether they are heard: "Tap to hear" beside the crossed speaker. */
    private fun soundOn(tag: TextView, sound: Boolean?, name: String) {
        val words = if (sound == false) tag.context.getString(R.string.film_tap_to_hear) else name
        if (tag.text.toString() != words) tag.text = words
        if (tag.getTag(R.id.float_film_sound) == sound) return
        tag.setTag(R.id.float_film_sound, sound)
        val icon = sound?.let { tag.context.getDrawable(if (it) R.drawable.ic_sound_on else R.drawable.ic_sound_off) }
        icon?.setBounds(0, 0, dp(tag.context, 16), dp(tag.context, 16))
        tag.compoundDrawablePadding = dp(tag.context, 5)
        tag.setCompoundDrawablesRelative(icon, null, null, null)
    }

    /** The tags' time, the pictures' sources and shape, while the row shows. */
    internal val topTick = object : Runnable {
        override fun run() {
            val window = topWindow ?: return
            if (topHiding) return
            // Someone's "can hear" changed while they show: their ring follows; the card's clock ticks.
            paintRings(window.context)
            // Who only, at the box's top centre, no time (2026-11-25, hen).
            // No name tag and no red dot on a one-to-one video (2026-12-01, hen); a group's boxes keep theirs.
            val tagShown = if (groupRow()) View.VISIBLE else View.GONE
            // While I film, theirs says whether they are heard ([tapRow]).
            val sound = filmSound(window.context, rowChat())
            theirTag?.visibility = if (sound != null) View.VISIBLE else tagShown
            myTag?.visibility = tagShown
            theirTag?.let { soundOn(it, sound, android.text.BidiFormatter.getInstance().unicodeWrap(rowTitle())) }
            for (g in groupCells.values) soundOn(g.tag, filmSound(window.context, g.member.key.takeIf { it.startsWith(OTHER_CHAT) }?.removePrefix(OTHER_CHAT) ?: rowChat()), g.name)
            theirPill?.sound = sound
            useRoomVideo(window.context)
            showTheirFace(window.context)
            useGroupVideo(window.context)
            // Who is live in the group changed (Talk's talking): the row follows.
            if (groupRow() && groupMembers(window.context).map { it.key to it.video } != groupCells.filterValues { it.cell.on && it.goneAt == 0L }.map { (k, g) -> k to g.cell.video }) refreshTop(window.context)
            // The other chats talking to me changed (one started or stopped): the row follows.
            // As sets: their order isn't a change (it had refreshed the row every 250 ms, its pills flipping).
            else if (!groupRow() && otherChatsLive(window.context).map { it.key }.toSet() != groupCells.filterValues { it.cell.on && it.goneAt == 0L }.keys) refreshTop(window.context)
            // My camera's first picture came while my pill waited for it: now the pill grows into the box.
            if (myCell?.let { it.on && !it.video } == true && !topPutAway && myPictureReady() &&
                (sendingVideo || goingLive || (locked && !(urgent || sideVoice)) || outside?.mine == LiveKind.Video)
            ) refreshTop(window.context)
            // Their picture's shape came while their pill waited for it: now the pill grows into the box.
            if (theirVideoWanted() && theirCell?.let { it.on && !it.video } == true && theirPictureReady(window.context)) refreshTop(window.context)
            pickPreview()
            myTag?.text = "● " + window.context.getString(R.string.talk_panel_you)
            checkOrigin(window)
            // A pill's words got wider, their picture's shape changed: everything to its place again.
            placeTop(window.context)
            main.postDelayed(this, 250)
        }
    }

    /** My push's connecting look, and the video pills' push times. */
    internal val topPulse = object : Runnable {
        override fun run() {
            if (topWindow == null) return
            // My push still connecting (its room isn't ready; 2026-11-27, hen: shown in the pill, without words, nothing
            // spinning): my pill and its frame in still grey dashes until the push is live.
            val connecting = topWindow?.context?.let { c -> messagingState(c).value.talk.own?.takeIf { it.chat == chat }?.connecting } == true
            myPill?.connecting = connecting
            myCell?.connecting(connecting)
            // A video pill's own time: since its push began.
            theirCell?.tickVideoTimer(theirSince())
            myCell?.tickVideoTimer(mySince())
            main.postDelayed(this, 60)
        }
    }

    /** Their face in their box until its first picture comes (room or clip), then gone. */
    internal fun showTheirFace(context: Context) {
        val faceView = theirFace ?: return
        val picture = roomLive != null || com.chencohen.ptt.talk.AndroidTalkVideoOut.shown.value != null
        faceView.visibility = if (picture) View.GONE else View.VISIBLE
        val who = rowFrom().takeIf { it.isNotEmpty() } ?: return
        if (picture || theirFaceOf == who) return
        theirFaceOf = who
        Log.i(TAG, "their face until the first picture ($who)")
        val app = context.applicationContext as? TalkApp ?: return
        app.scope.launch {
            // In a process just woken the faces' list may not be published yet: waited for a moment, then the picture
            // is read directly.
            val id = kotlinx.coroutines.withTimeoutOrNull(1_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey(who) } }?.get(who) ?: "-"
            val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, who, id) }.getOrNull() ?: run { Log.i(TAG, "no face for $who"); return@launch }
            main.post { if (theirFace === faceView) faceView.setImageBitmap(bitmap.asAndroidBitmap()) }
        }
    }

    /** Their video through the talk room while its frames come, else the clip's (never both). */
    internal fun useRoomVideo(context: Context) {
        val box = theirBox ?: return
        val talker = theirTalker(context)
        val live = talker?.let { com.chencohen.ptt.talk.LiveTalkVideo.arriving.value["${it.user}.${it.device}"] }?.takeIf { theirVideoWanted() }
        roomLive = live
        if (live != null && roomTrack !== live.track) {
            dropRoomVideo()
            val r = io.livekit.android.renderer.TextureViewRenderer(context)
            if (!com.chencohen.ptt.talk.LiveTalkVideo.initRenderer(r)) return
            r.setScalingType(livekit.org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FILL)
            box.addView(r, 1, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            live.track.addRenderer(r)
            roomRenderer = r
            roomTrack = live.track
            box.findViewWithTag<View>("video")?.visibility = View.INVISIBLE
            thaw(box)
        } else if (live == null && roomTrack != null) {
            // Their track went (the burst ended): its last picture stays while their box is still there.
            freeze(box, roomRenderer, theirTag)
            dropRoomVideo()
            box.findViewWithTag<View>("video")?.visibility = View.VISIBLE
        }
    }

    /**
     * [box] keeps the picture [from] shows now, over whatever its video views turn to (2026-11-25, hen: "when stopping
     * video the camera turns black and then slides up"): put just under [above], the box's tag.
     */
    internal fun freeze(box: FrameLayout?, from: android.view.TextureView?, above: View?) {
        box ?: return
        if (box.findViewWithTag<View>("frozen") != null) return
        val picture = runCatching { from?.takeIf { it.isAvailable && it.width > 0 && it.height > 0 }?.bitmap }.getOrNull() ?: return
        val still = ImageView(box.context).apply {
            tag = "frozen"
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(picture)
        }
        val at = above?.let { box.indexOfChild(it) }?.takeIf { it >= 0 } ?: box.childCount
        box.addView(still, at, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    /** My box keeps its last picture: the room's while it read the camera, else the camera's own preview. */
    internal fun freezeMine() = freeze(myBox, myRoomRenderer ?: myBox?.getChildAt(0) as? android.view.TextureView, myFace ?: myTag)

    /** My box keeps its last picture only when nothing live feeds it (the room's track goes on reading the camera). */
    internal fun freezeMineUnlessLive() {
        if (myRoomTrack == null) freezeMine()
    }

    /** [box]'s picture fades to black over the slide's length, under [above] (the tag); thaw takes it away. */
    internal fun fadeToBlack(box: FrameLayout?, above: View?) {
        box ?: return
        if (box.findViewWithTag<View>("fade") != null) return
        val black = View(box.context).apply {
            tag = "fade"
            setBackgroundColor(android.graphics.Color.BLACK)
            alpha = 0f
        }
        val at = above?.let { box.indexOfChild(it) }?.takeIf { it >= 0 } ?: box.childCount
        box.addView(black, at, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        black.animate().alpha(1f).setDuration(300).start()
    }

    /** [box] shows its live picture again. */
    internal fun thaw(box: FrameLayout?) {
        box?.findViewWithTag<View>("frozen")?.let { box.removeView(it) }
        box?.findViewWithTag<View>("fade")?.let { box.removeView(it) }
    }

    internal fun dropRoomVideo() {
        val r = roomRenderer ?: return
        roomTrack?.removeRenderer(r)
        (r.parent as? android.view.ViewGroup)?.removeView(r)
        r.release()
        roomRenderer = null
        roomTrack = null
    }

    /** The row's window, once (true: it is there). Nothing shows in it until [placeTop] brings the items in. */
    // Left, not start: the cells are placed by their left edge whatever the language (LiveLayout).
    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    internal fun addTop(context: Context): Boolean {
        if (topWindow != null) return true
        // New cells: painted afresh (paintPills).
        paintedFor = null
        readPlaces(context)
        val wm = context.getSystemService(WindowManager::class.java)
        fun dp(v: Int) = dp(context, v)
        val bars = wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout())
        // An overlay window may be told no insets (2026-11-25, hen: the box sat over the status bar): the status bar's
        // own height then.
        val statusTop = maxOf(bars.top, statusBarHeight(context))
        // Just under the status bar (2026-11-24, hen: "enter from the edge of the screen and start just below the
        // notification bar").
        restTop = statusTop + dp(2)
        // The language's order (theirs at its start side: the right in Hebrew, the left in English), decided here once
        // and said outright to everything below; no view in the row takes its direction from where it happens to sit.
        val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        topRtl = rtl
        val inside = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        fun tag() = TextView(context).apply {
            textDirection = View.TEXT_DIRECTION_LOCALE
            setTextColor(Color.WHITE)
            textSize = 12f
            maxLines = 1
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0x80000000.toInt()) }
        }
        fun tagAt() = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) }
        // Their video, drawn in step with the voice (AndroidTalkVideoOut); the same decoder moves to the chat on a tap.
        val theirs = FrameLayout(context).apply {
            layoutDirection = inside
            addView(
                android.view.TextureView(context).apply {
                    tag = "video"
                    surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(texture: android.graphics.SurfaceTexture, width: Int, height: Int) {
                            // On the lock view their video is the full screen behind: this box never takes it.
                            if (lockHost != null) return
                            videoSurface = android.view.Surface(texture).also { com.chencohen.ptt.talk.AndroidTalkVideoOut.attach(it) }
                        }

                        override fun onSurfaceTextureSizeChanged(texture: android.graphics.SurfaceTexture, width: Int, height: Int) {}
                        override fun onSurfaceTextureDestroyed(texture: android.graphics.SurfaceTexture): Boolean {
                            videoSurface?.let { com.chencohen.ptt.talk.AndroidTalkVideoOut.detach(it); it.release() }
                            videoSurface = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(texture: android.graphics.SurfaceTexture) {}
                    }
                },
                FrameLayout.LayoutParams(dp(120), dp(160), Gravity.CENTER),
            )
            // Their face, large, until the first picture (2026-11-25, hen: the box is never black).
            theirFace = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            addView(theirFace, FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER))
            theirTag = tag()
            addView(theirTag, tagAt())
        }
        // Mine while I send video: "● You · LIVE 0:03".
        val mine = FrameLayout(context).apply {
            layoutDirection = inside
            addView(ownTexture(context) { s -> mySurface = s }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            // My face, large, until my camera's picture comes (never a black box).
            myFace = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER; visibility = View.GONE; setBackgroundColor(Color.BLACK) }
            addView(myFace, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply { setMargins(0, dp(40), 0, dp(40)) })
            myTag = tag()
            addView(myTag, tagAt())
        }
        val theirVoice = VoicePill(context, mine = false, rtl = rtl)
        val myVoice = VoicePill(context, mine = true, rtl = rtl)
        // One cell a side: a voice pill that grows into a video box and back (teal theirs, coral mine).
        val theirItem = LiveCell(context, LiveLayout.THEIRS, PillRings.THEIRS_DEFAULT, theirVoice, theirs).also { it.tag = theirTag }
        val myItem = LiveCell(context, LiveLayout.MINE, PillRings.MINE_DEFAULT, myVoice, mine).also { it.tag = myTag }
        // The stage: as large as the window, its children put by their left edge and top (never start or end).
        val stage = FrameLayout(context).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            clipChildren = false
            clipToPadding = false
            addView(theirItem.view, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
            addView(myItem.view, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
        }
        // A group's "+2 talking · Dana" (2026-11-25, hen): a tap brings Dana into view in the quietest one's place.
        val more = TextView(context).apply {
            visibility = View.GONE
            textDirection = View.TEXT_DIRECTION_LOCALE
            setTextColor(Color.WHITE)
            textSize = 13f
            maxLines = 1
            elevation = 6 * resources.displayMetrics.density
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xF2191D1C.toInt()) }
            setOnClickListener {
                val key = moreKey ?: return@setOnClickListener
                groupCast.choose(key, System.currentTimeMillis())
                placeTop(context)
            }
        }
        stage.addView(more, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))
        // The row as wide as the screen in [shift], which the window shows only the part of that holds the items
        // ([cropTop]).
        val fullHeight = restTop + statusTop + topHeight(context) + dp(176)
        val shift = FrameLayout(context).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            clipChildren = false
            addView(stage, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        val holder = FrameLayout(context).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            clipChildren = false
            addView(shift, FrameLayout.LayoutParams(wm.currentWindowMetrics.bounds.width(), fullHeight, Gravity.TOP or Gravity.LEFT))
        }
        val params = WindowManager.LayoutParams(
            // As wide as the screen and tall enough for the tallest row, once: nothing that shows in it moves or
            // resizes the window (2026-11-25, hen: "symmetrical, in one move"; a window resizing each frame nudged the
            // items). Only the items take touches ([touchTop]).
            WindowManager.LayoutParams.MATCH_PARENT,
            // A group's: the boxes' row, the pills' and the chip under them.
            fullHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).onHost().apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = 0
            y = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            fitInsetsTypes = 0
            // The window's frame follows the items ([cropTop]) and where the videos rest ([anchorTop]). Android slides
            // a window whose place changed (its own "move animation", some 250 ms on its own curve), while the items
            // in it are already shifted for the new frame: at every change what showed jumped by the change and slid
            // back, and the window's edge, still on its way, cut what was coming in or going out along a straight line
            // (2026-11-29, hen's recording: the pill drifting in from the side, jumping 41 px as it settled and again
            // as it left, cut flat under the status bar; the same in QuickReplyWindow, 2026-11-26). Never: its moves
            // are the row's own. Without that animation Android also puts a resized window in its new place together
            // with the first picture drawn for it ([layoutTop]).
            setCanPlayMoveAnimation(false)
            title = "Talk video"
        }
        val touch = TopTouch(context, wm, holder, params)
        topTouch = touch
        theirItem.view.setOnTouchListener(touch)
        myItem.view.setOnTouchListener(touch)
        val real = WindowManager.LayoutParams().apply { copyFrom(params) }
        try {
            wm.addView(holder, real)
        } catch (e: Exception) {
            Log.w(TAG, "can't show the top row", e)
            return false
        }
        topParams = params
        topReal = real
        topShift = shift
        topFull = android.graphics.Rect(0, 0, wm.currentWindowMetrics.bounds.width(), fullHeight)
        topCrop = null
        topOrigin = intArrayOf(0, 0)
        topGlide.jump(0f, 0f)
        topWindow = holder
        topCard = stage
        theirCell = theirItem
        myCell = myItem
        theirPill = theirVoice
        myPill = myVoice
        theirBox = theirs
        myBox = mine
        moreChip = more
        topHiding = false
        // Wherever the system put the window (the S25 drew it at the screen's very top, under the status bar;
        // 2026-11-25), the items rest just below the status bar and are centred on the screen: at the window's first
        // layout, with its full frame where it was asked for and nothing moved or cut yet, where it really is is
        // taken into the places ([topOrigin]). Only then: later its place lags behind what was just asked of it
        // ([windowAt]; [checkOrigin] looks again while it rests).
        var first = true
        holder.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            if (topWindow !== holder || !first) return@addOnLayoutChangeListener
            first = false
            val at = IntArray(2).also { holder.getLocationOnScreen(it) }
            topOrigin = intArrayOf(at[0] - real.x, at[1] - real.y)
            val low = statusTop + dp(2) - (topOrigin[1] + restTop)
            if (low > 0) restTop += low
            Log.i(TAG, "top row: window at ${topOrigin[0]},${topOrigin[1]}, ${right - left} wide, rests at ${topOrigin[1] + restTop}, status bar $statusTop, ${if (rtl) "right to left" else "left to right"}")
            holder.post { if (topWindow === holder && !topHiding) placeTop(context) }
        }
        main.removeCallbacks(topPulse)
        main.post(topPulse)
        // My own face, for my box while it waits for my camera's picture.
        (context.applicationContext as? TalkApp)?.let { app ->
            app.scope.launch {
                val id = kotlinx.coroutines.withTimeoutOrNull(1_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey("") } }?.get("") ?: "-"
                val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, "", id) }.getOrNull() ?: return@launch
                main.post { if (topWindow === holder) myFace?.setImageBitmap(bitmap.asAndroidBitmap()) }
            }
        }
        return true
    }

    /**
     * Drag moves the videos, and where they are let go they stay ([droppedVideos]: the top, the bottom, or where they
     * were, beside the bar when that is its place; 2026-11-27, hen: "make the video also to be dragged"); a swipe up at
     * the top puts them away (until their next burst); a tap opens the chat.
     */
    internal class TopTouch(val context: Context, val wm: WindowManager, val window: View, val params: WindowManager.LayoutParams) : View.OnTouchListener {
        private var x0 = 0f
        private var y0 = 0f
        private var px = 0
        private var py = 0
        private var moved = false
        private var t0 = 0L
        private var atTop = false
        /** A drag is moving the window now: nothing else moves it meanwhile. */
        var dragging = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            // On the lock view the pills only show: no way into the chat, nothing moved.
            lockHost?.let {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) it.touched()
                return true
            }
            val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
            // On the merged card the videos are the card's: nothing is dragged; a tap on one is Full screen.
            if (onCard) {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        x0 = e.rawX
                        y0 = e.rawY
                        moved = false
                    }
                    MotionEvent.ACTION_MOVE -> if (kotlin.math.hypot(e.rawX - x0, e.rawY - y0) > slop) moved = true
                    MotionEvent.ACTION_UP -> if (!moved) {
                        when {
                            cardOwns(theirCell) && v === theirCell?.view || cardOwns(myCell) && v === myCell?.view -> FloatingBar.openFull(context)
                            else -> rowChat()?.let { intoChat(context, it) }
                        }
                    }
                }
                return true
            }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x0 = e.rawX
                    y0 = e.rawY
                    topGlide.stop()
                    px = params.x
                    py = params.y
                    moved = false
                    t0 = System.currentTimeMillis()
                    atTop = (videosNow()?.top ?: 0f) < floatScreen(context).topInset + dp(context, 40)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - x0
                    val dy = e.rawY - y0
                    if (!moved && kotlin.math.hypot(dx, dy) > slop) {
                        moved = true
                        dragging = true
                        // The pills leave the card: it closes at once, the buttons where the bar alone has them.
                        FloatingBar.closeCardNow()
                    }
                    if (moved) {
                        params.x = px + dx.toInt()
                        params.y = py + dy.toInt()
                        // Let go, it glides on from here.
                        topGlide.jump(params.x.toFloat(), params.y.toFloat())
                        layoutTop()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dy = e.rawY - y0
                    val fast = System.currentTimeMillis() - t0 < 400
                    dragging = false
                    val now = videosNow()
                    when {
                        !moved -> if (e.actionMasked == MotionEvent.ACTION_UP) tapRow(context, v, e)
                        // Flicked up from the top, or dragged up past the screen's top: put away.
                        (atTop && fast && dy < -dp(context, 40)) || (now != null && now.top < floatScreen(context).topInset - dp(context, 24)) -> {
                            topPutAway = true
                            hideTop()
                            // Without the bar the store hears of it: the chip goes, or their pills until their next voice.
                            if (noBar()) {
                                if (FloatingWindows.floating.chip != null && FloatingWindows.floating.row.isEmpty()) FloatingWindows.store.chipAway()
                                else FloatingWindows.store.swipedAway()
                                (context.applicationContext as? TalkApp)?.let { FloatingWindows.refloat(it) }
                            }
                        }
                        now != null -> droppedVideos(context, now)
                    }
                }
            }
            return true
        }
    }

    /**
     * The floating window shows no bar now (FloatingView.BAR_SHOWN; the lock view keeps its own): the row's pills are
     * the way in, a tap opening the floating chat's drawer.
     */
    internal fun noBar(): Boolean = !com.chencohen.ptt.talk.live.FloatingView.BAR_SHOWN && lockHost == null && chat == null

    /**
     * A tap on the row ([v], at [e]). With the bar, into the chat, as ever. Without it (2026-12-19, hen chose "C, no
     * bar"): Silence on their pill turns the chat's 5-minute mute on or off (BarButtons.Silence); anywhere else on a
     * pill or the chip, the floating chat's drawer opens for that chat (another chat's pill: that chat), whatever the
     * Floating chat setting: the tap is my own ask (QuickReplyWindow.ask).
     */
    internal fun tapRow(context: Context, v: View, e: MotionEvent) {
        if (!noBar()) {
            rowChat()?.let { intoChat(context, it) }
            return
        }
        val other = groupCells.values.firstOrNull { it.cell.view === v }?.member?.key
            ?.takeIf { it.startsWith(OTHER_CHAT) }?.removePrefix(OTHER_CHAT)
        val c = other ?: rowChat() ?: return
        // While I film they are silent, and a tap anywhere on them turns their sound on, or off again (2026-12-22, hen:
        // "Silent, tap to hear"); the chat would come up over the camera.
        val talk = messagingState(context).value.talk
        if (talk.filmQuiet) {
            Log.i(TAG, if (c in talk.filmHeard) "silent again while filming: $c" else "heard while filming: $c")
            com.chencohen.ptt.hearWhileFilming(context, c, c !in talk.filmHeard)
            return
        }
        if (other == null && v === theirCell?.view && theirPill?.silenceHit(e.rawX, e.rawY) == true) {
            val on = view(context).chat(c).bar.silence != com.chencohen.ptt.talk.live.BarButtons.Silence.ON
            Log.i(TAG, if (on) "silence from their pill: $c" else "unsilence from their pill: $c")
            com.chencohen.ptt.silence(context, c, on)
            return
        }
        Log.i(TAG, "the drawer from the row: $c")
        QuickReplyWindow.ask(context, c, from = frameOf(context, c, v))
    }

    /**
     * Where the tapped pill or chip ([v]) is on the screen (dp, left to right), for the drawer to grow out of it and
     * shrink back into it (DrawerMorph); the row stays over the drawer meanwhile.
     */
    private fun frameOf(context: Context, chat: String, v: View): FloatingCall.Rest? {
        if (!v.isShown || v.width == 0) return null
        val at = IntArray(2)
        v.getLocationOnScreen(at)
        val d = context.resources.displayMetrics.density
        val frame = com.chencohen.ptt.talk.live.LiveRect(at[0] / d, at[1] / d, v.width / d, v.height / d, 0f)
        return FloatingCall.Rest(chat, emptyMap(), rtl = false, originY = 0, frame = frame)
    }

    /** The row still shows [chat]'s pill or chip (the drawer shrinks back into it). */
    internal fun pillShows(chat: String): Boolean =
        theirShownChat == chat && theirCell?.let { it.on && it.view.isShown } == true

    /** A group member's cell: their pill or box, their face until a picture comes through the room, their name. */
    internal class GroupCell(val cell: LiveCell, val face: ImageView, val tag: TextView, var member: GroupMember) {
        var name = ""
        var renderer: io.livekit.android.renderer.TextureViewRenderer? = null
        var track: io.livekit.android.room.track.VideoTrack? = null
        /** When their push ended (0: live): kept [BURST_HOLD_MS], so voice turning into video is one cell that grows. */
        var goneAt = 0L
    }

    internal var groupHoldApp: Context? = null

    /** A member's push ended a moment ago and no other of theirs followed: now their cell goes. */
    internal val groupHold = Runnable { groupHoldApp?.let { refreshTop(it) } }

    /** The group's cells as [members] are now: new ones made, gone ones held a moment, then let go (up and out). */
    internal fun syncGroup(context: Context, members: List<GroupMember>) {
        val stage = topCard ?: return
        val now = System.currentTimeMillis()
        val keys = members.map { it.key }.toSet()
        for (m in members) {
            val g = groupCells[m.key] ?: addGroupCell(context, stage, m).also { groupCells[m.key] = it }
            if (!g.cell.on) thaw(g.cell.box)
            g.member = m
            g.goneAt = 0L
            g.cell.on = true
            g.cell.video = m.video
            g.cell.pill.show(context, m.user, m.user)
            val name = android.text.BidiFormatter.getInstance().unicodeWrap(m.user)
            g.name = name
            soundOn(g.tag, filmSound(context, m.key.takeIf { it.startsWith(OTHER_CHAT) }?.removePrefix(OTHER_CHAT) ?: rowChat()), name)
        }
        for ((k, g) in groupCells) {
            if (k in keys || !g.cell.on) continue
            if (g.goneAt == 0L) {
                g.goneAt = now
                groupHoldApp = context.applicationContext
                main.removeCallbacks(groupHold)
                main.postDelayed(groupHold, BURST_HOLD_MS)
            } else if (now - g.goneAt >= BURST_HOLD_MS - 50) {
                // Up and out, its picture fading to black in the same move (as theirs one to one).
                if (g.cell.video) {
                    freeze(g.cell.box, g.renderer, g.tag)
                    fadeToBlack(g.cell.box, g.tag)
                }
                g.cell.on = false
            }
        }
    }

    /** A member's cell, in the row's stage (not in view until placed). */
    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    internal fun addGroupCell(context: Context, stage: FrameLayout, m: GroupMember): GroupCell {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val face = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val tag = TextView(context).apply {
            textDirection = View.TEXT_DIRECTION_LOCALE
            setTextColor(Color.WHITE)
            textSize = 12f
            maxLines = 1
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0x80000000.toInt()) }
        }
        val box = FrameLayout(context).apply {
            layoutDirection = if (topRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setBackgroundColor(Color.BLACK)
            // Their face, large, until a picture comes through the room (never a black box); their letter until the face
            // is read, or if they have none.
            addView(TextView(context).apply {
                setTag("letter")
                text = com.chencohen.ptt.messaging.FaceLetter.of(m.user).orEmpty()
                setTextColor(Color.WHITE)
                textSize = 28f
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF) }
            }, FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER))
            addView(face, FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER))
            addView(tag, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) })
        }
        val cell = LiveCell(context, m.key, PillRings.THEIRS_DEFAULT, VoicePill(context, mine = false, rtl = topRtl), box).also { it.tag = tag }
        // Under the chip, so the chip stays on top.
        stage.addView(cell.view, (stage.indexOfChild(moreChip).takeIf { it >= 0 } ?: stage.childCount), FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.LEFT))
        topTouch?.let { cell.view.setOnTouchListener(it) }
        val g = GroupCell(cell, face, tag, m)
        (context.applicationContext as? TalkApp)?.let { app ->
            app.scope.launch {
                val id = kotlinx.coroutines.withTimeoutOrNull(1_000) { com.chencohen.ptt.ui.face.Faces.ids(app).first { it.containsKey(m.user) } }?.get(m.user) ?: "-"
                val bitmap = runCatching { com.chencohen.ptt.ui.face.Faces.load(app, m.user, id) }.getOrNull() ?: return@launch
                main.post {
                    face.setImageBitmap(bitmap.asAndroidBitmap())
                    box.findViewWithTag<View>("letter")?.visibility = View.GONE
                }
            }
        }
        return g
    }

    /** Each member's picture through the room while it comes (their face until then, and after). */
    internal fun useGroupVideo(context: Context) {
        val arriving = com.chencohen.ptt.talk.LiveTalkVideo.arriving.value
        for ((k, g) in groupCells) {
            val live = arriving[k]?.takeIf { g.cell.on }
            if (live != null && g.track !== live.track) {
                dropGroupVideo(g)
                val r = io.livekit.android.renderer.TextureViewRenderer(context)
                if (!com.chencohen.ptt.talk.LiveTalkVideo.initRenderer(r)) continue
                r.setScalingType(livekit.org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                g.cell.box.addView(r, 1, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                live.track.addRenderer(r)
                g.renderer = r
                g.track = live.track
                thaw(g.cell.box)
            } else if (live == null && g.track != null) {
                freeze(g.cell.box, g.renderer, g.tag)
                dropGroupVideo(g)
            }
            g.face.visibility = if (g.renderer != null) View.GONE else View.VISIBLE
            g.cell.box.findViewWithTag<View>("letter")?.let { if (g.renderer != null || g.face.drawable != null) it.visibility = View.GONE else it.visibility = View.VISIBLE }
        }
    }

    internal fun dropGroupVideo(g: GroupCell) {
        val r = g.renderer ?: return
        runCatching { g.track?.removeRenderer(r) }
        (r.parent as? android.view.ViewGroup)?.removeView(r)
        r.release()
        g.renderer = null
        g.track = null
    }

    internal fun dropGroupCell(g: GroupCell) {
        dropGroupVideo(g)
        (g.cell.view.parent as? android.view.ViewGroup)?.removeView(g.cell.view)
    }

    /** Every item goes back up through the screen's top edge, in one move; then the window goes. */
    internal fun hideTop() {
        val window = topWindow ?: return
        if (topHiding) return
        topHiding = true
        main.removeCallbacks(topTick)
        theirCell?.on = false
        myCell?.on = false
        groupCells.values.forEach { it.cell.on = false }
        topRoom.intValue = 0
        // The window stays where it is on the screen while they go.
        topGlide.stop()
        topMotion.target(emptyMap(), topDrop(window.context))
        if (topMotion.running) frames() else removeTop()
    }

    internal fun removeTop() {
        val window = topWindow ?: return
        topWindow = null
        onCard = false
        overTimer = null
        pillsUnder = 0
        main.removeCallbacks(topTick)
        main.removeCallbacks(topPulse)
        topMotion.clear()
        topGlide.jump(0f, 0f)
        touchable = null
        topRoom.intValue = 0
        videoSurface?.let { com.chencohen.ptt.talk.AndroidTalkVideoOut.detach(it) }
        videoSurface = null
        dropRoomVideo()
        dropMyRoomVideo()
        roomLive = null
        topCard = null
        topParams = null
        topReal = null
        topShift = null
        topFull = null
        topCrop = null
        theirCell = null
        myCell = null
        theirBox = null
        theirTag = null
        theirFace = null
        theirFaceOf = null
        myBox = null
        myTag = null
        myFace = null
        theirPill = null
        myPill = null
        groupCells.values.forEach { dropGroupCell(it) }
        groupCells.clear()
        groupCast = LiveCast()
        moreChip = null
        moreKey = null
        topTouch = null
        topHiding = false
        runCatching { window.context.getSystemService(WindowManager::class.java).removeView(window) }
    }
}
