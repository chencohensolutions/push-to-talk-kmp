package com.chencohen.ptt.ui.live

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chencohen.ptt.R
import com.chencohen.ptt.talk.live.CallCard
import com.chencohen.ptt.talk.live.CallEnded
import com.chencohen.ptt.talk.live.CallHold
import com.chencohen.ptt.talk.live.CallOfLive
import com.chencohen.ptt.talk.live.ChatLive
import com.chencohen.ptt.talk.live.FullScreen
import com.chencohen.ptt.talk.live.LiveRect
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.contacts.HangUpDisc
import com.chencohen.ptt.ui.contacts.bubbleRings
import com.chencohen.ptt.ui.contacts.pillGrey
import com.chencohen.ptt.ui.contacts.voiceLevel
import com.chencohen.ptt.ui.contacts.youLabel
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType

/**
 * Where the hands-free call sits on the screen showing now, and the room it takes there (2026-12-09, hen: the lab's
 * call in the app; docs/screens/calls.md, "The call at the top"). Each screen with a header tells its header's bottom
 * ([chatLine] the open chat's, [homeLine] the Talk home screen's: dp from the window's top); the call says how far it
 * hangs under it ([room]), and the screen's list starts that much lower.
 */
internal object CallTopRoom {
    var chatLine by mutableStateOf<Float?>(null)
    var homeLine by mutableStateOf<Float?>(null)

    /** The chat whose call (or held push) the call at the top draws now: its chat's own live row draws nothing. */
    var chat by mutableStateOf<String?>(null)

    /** How far the call hangs under the header now (dp, 0 when none), for the screen's content to start under it. */
    var room by mutableStateOf(0f)

    /** Where my small window was left in full screen (CallCard.smallFraction), kept while the app runs. */
    var mineAt by mutableStateOf<Pair<Float, Float>?>(null)
}

/**
 * The hands-free call at the top of every screen of the app, and the full call screen it grows into (2026-12-09, hen:
 * "build this up for the real app"): [live]'s people placed by CallCard (CallOfLive), each a face, a video tile or a
 * push-only pill, moved in one 300 ms move (CallMotion), under the header at [line] (dp). A tap on the pill or card
 * opens full screen ([onOpen]), if it is a call. [full]: grown to the whole screen, one solid bar (the chevron
 * [onClose], the name and time, Mute and Camera ([setOpen]), Hang up [onHangUp]), a tap on the videos hiding or showing
 * the bar, my video the small window dragged anywhere.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CallTop(
    chat: String,
    live: ChatLive,
    title: String,
    nameOf: (String) -> String,
    line: Float,
    full: Boolean,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    onHangUp: () -> Unit,
    setOpen: (microphone: Boolean, camera: Boolean) -> Unit,
    /**
     * Drawn in the floating window over other apps (FloatingCall), not in the app: no room is made under it, the
     * system bars stay as they are, and where it rests now and goes next is said ([inWindow], dp on the screen), for
     * the window to take only that much of the screen.
     */
    inWindow: ((left: Float, top: Float, right: Float, bottom: Float) -> Unit)? = null,
) {
    // Their renewals' gaps held (CallHold), so the call doesn't shrink and grow back between two bursts.
    val hold = remember(chat) { CallHold() }
    var holdTick by remember(chat) { androidx.compose.runtime.mutableIntStateOf(0) }
    val people = CallOfLive.people(live)
    @Suppress("UNUSED_EXPRESSION") holdTick
    // (Hung up by them, or by me: "" is mine.)
    val held = hold.people(people, System.currentTimeMillis()) { u -> live.hungUp?.takeIf { it.by == u || it.by.isEmpty() }?.at }
    val plan = CallCard.plan(held)
    // Looked at again once what is held would be let go.
    LaunchedEffect(held.size != people.size, holdTick) { if (held.size != people.size) { kotlinx.coroutines.delay(CallHold.HOLD_MS + 100); holdTick++ } }
    // The call's time; kept through the moment its end clears it (no 0:00 flash before the call-ended pill).
    val sinceKept = remember(chat) { longArrayOf(0L) }
    val since = CallOfLive.since(live)?.also { sinceKept[0] = it } ?: sinceKept[0].takeIf { it > 0L && held.isNotEmpty() } ?: System.currentTimeMillis()
    // They ended the call I was in (CallEnded; 2026-12-09, hen: the call-ended pill on the new pill, every screen): the
    // call narrows to my face with a crossed microphone where the time was, the others leaving sideways, then it leaves
    // up past the top after CallEnded.SHOW_MS or at a tap.
    val end = CallEnded.drawn(live, System.currentTimeMillis())
    // Its time counts from when it is first drawn here (CallEnded.LATE_MS: the end can reach the screen late).
    val endSeen = remember(chat, end?.at) { System.currentTimeMillis() }
    var endTapped by remember(chat, end?.at) { androidx.compose.runtime.mutableLongStateOf(0L) }
    val awayAt = end?.let { e -> endTapped.takeIf { it > 0L } ?: minOf(endSeen + CallEnded.SHOW_MS, e.at + CallEnded.SHOW_MS + CallEnded.LATE_MS) }
    var endTick by remember(chat) { androidx.compose.runtime.mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") endTick
    LaunchedEffect(awayAt) {
        val at = awayAt ?: return@LaunchedEffect
        kotlinx.coroutines.delay((at - System.currentTimeMillis()).coerceAtLeast(0L))
        endTick++
        kotlinx.coroutines.delay(CallEnded.LEAVE_MS + 50)
        endTick++
    }
    val endNow = System.currentTimeMillis()
    val endAway = awayAt != null && endNow >= awayAt
    // Left up: nothing of it any more.
    val endGone = awayAt != null && endNow >= awayAt + CallEnded.LEAVE_MS
    // Where the call last was with me in it: where its ended pill starts.
    val lastWithMe = remember(chat) { arrayOfNulls<CallCard.Placement>(1) }
    var ui by remember(chat) { mutableStateOf(true) }
    LaunchedEffect(full) { if (full) ui = true }
    var dragAt by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    val motion = remember { CallMotion() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding().value
        val bottom = if (full) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().value else 0f
        val screen = CallCard.Screen(maxWidth.value, maxHeight.value, top, line, rtl, bottom)
        val placed = CallCard.place(plan, screen, full, ui, CallTopRoom.mineAt, allowAlone = true)
        if (end == null && CallOfLive.ME in placed.tiles) lastWithMe[0] = placed
        val ending = end?.takeIf { !endGone }?.let { lastWithMe[0] }?.let { CallCard.ended(it, CallOfLive.ME, screen) }?.let { if (endAway) it.away() else it }
        val target = CallMotion.targets(placed, ending, CallOfLive.ME)
        LaunchedEffect(target) { motion.go(target, 300) }
        dragAt?.let { (x, y) -> motion.pin(CallMotion.person(CallOfLive.ME), CallLook(x, y, CallCard.SMALL_W, CallCard.SMALL_H, CallCard.TILE_CORNER, 1f, 1f, 1f)) }
        val fullT by animateFloatAsState(if (placed.full) 1f else 0f, tween(300, easing = FastOutSlowInEasing), label = "full")
        // The room the call takes under the header, for the screen under it (none in full screen).
        val room = if (ending != null) (if (endAway) 0f else ending.shell.bottom - line + 8f)
            else if (placed.full) 0f else listOfNotNull(placed.shell, *placed.pushers.values.toTypedArray()).maxOfOrNull { it.bottom }?.let { it - line + 8f } ?: 0f
        val roomNow by animateFloatAsState(room.coerceAtLeast(0f), tween(300, easing = FastOutSlowInEasing), label = "room")
        if (inWindow == null) {
            SideEffect { CallTopRoom.room = roomNow }
            DisposableEffect(Unit) { onDispose { CallTopRoom.room = 0f } }
            FullWindow(full)
        } else {
            // What the window must hold: the call where it rests now and where it goes, a margin for the shadow.
            val all = if (ending != null) listOf(ending.shell, ending.copy().away().shell)
                else listOfNotNull(placed.shell, placed.more, *placed.pushers.values.toTypedArray())
            if (all.isNotEmpty()) SideEffect {
                inWindow(all.minOf { it.x } - 12f, all.minOf { it.y } - 12f, all.maxOf { it.x + it.w } + 12f, all.maxOf { it.bottom } + 12f)
            }
        }

        val looks = motion.now()
        val order = listOf(CallMotion.SHELL) +
            looks.keys.filter { it.startsWith("p:") && looks.getValue(it).ring < 0.5f }.sortedByDescending { looks.getValue(it).let { l -> l.w * l.h } } +
            looks.keys.filter { it.startsWith("p:") && looks.getValue(it).ring >= 0.5f } + listOf(CallMotion.MORE, CallMotion.BAR, CallMotion.CLOCK, CallMotion.ENDED)
        val rings = bubbleRings()
        val arriving by com.chencohen.ptt.talk.LiveTalkVideo.arriving.collectAsStateWithLifecycle()
        val local by com.chencohen.ptt.talk.LiveTalkVideo.local.collectAsStateWithLifecycle()
        val mic by voiceLevel(true)
        val heard by voiceLevel(false)
        val me = youLabel(live.mine?.urgent == true)
        for (key in order.distinct()) {
            val look = looks[key] ?: continue
            if (look.alpha <= 0.001f) continue
            when {
                key == CallMotion.SHELL -> CallShell(look, fullT, plan.call || ending != null, onTap = {
                    when {
                        ending != null -> if (endTapped == 0L) endTapped = System.currentTimeMillis()
                        full -> ui = !ui
                        plan.call -> onOpen()
                    }
                })
                key == CallMotion.ENDED -> EndedMark(look)
                key == CallMotion.MORE -> CallMore(look, placed.moreCount)
                key == CallMotion.BAR -> CallBar(look, fullT, screen.landscape, title, live, onClose, onHangUp, setOpen)
                key == CallMotion.CLOCK -> CallClock(look, since, fullT, plan.call)
                key.startsWith("p:") -> {
                    val user = key.removePrefix("p:")
                    val mine = user == CallOfLive.ME
                    val identity = live.talkers.lastOrNull { it.user == user }?.identity
                    val theirs = identity?.let { arriving[it] }
                    CallPerson(
                        user = user, mine = mine, name = if (mine) me else nameOf(user), look = look,
                        ring = rings(mine, user.takeIf { !mine }), level = if (mine) mic else if (look.ring > 0.5f || live.talkers.size <= 1) heard else heard * 0.6f,
                        dragged = mine && dragAt != null,
                    ) { box ->
                        if (mine) {
                            val track = local
                            if (track != null) com.chencohen.ptt.ui.talk.LocalRoomVideo(track, box)
                            else com.chencohen.ptt.ui.talk.PushVideoPreview(box, cover = true)
                        } else if (theirs != null) com.chencohen.ptt.ui.talk.RoomVideoView(theirs, box)
                    }
                    if (fullT > 0.01f && placed.names && (user in placed.strip || look.ring > 0.5f)) BandName(if (mine) me else nameOf(user), look, fullT * if (look.ring > 0.5f) 0.6f else 1f)
                    if (mine && placed.full && look.video > 0.5f && placed.area != null) {
                        SmallWindowTouch(look, placed.area!!, onTap = { ui = !ui }, drag = { dragAt = it }, left = { x, y ->
                            CallTopRoom.mineAt = CallCard.smallFraction(placed.area!!, x, y)
                            dragAt = null
                        })
                    }
                }
            }
        }
        // Nobody to show in full screen (my run alone, muted): the chat's face in the middle, as the call screen did.
        if (placed.full && placed.tiles.isEmpty()) {
            val area = placed.area
            if (area != null) {
                Box(Modifier.at(CallLook.of(area, 0f)), contentAlignment = Alignment.Center) { Avatar(chat, 120.dp, title) }
            }
        }
    }
}

/** Full screen is the whole phone: the system bars hidden (a swipe shows them a moment) and any rotation. */
@Composable
private fun FullWindow(full: Boolean) {
    val activity = androidx.activity.compose.LocalActivity.current ?: return
    DisposableEffect(full) {
        val bars = androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (full) {
            bars.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
        onDispose {
            if (full) {
                bars.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
}

/**
 * One layer for an item of the call: its fade, its shadow ([elevation] dp) in its own [shape] and its clip, together,
 * so the shadow follows the shape as it moves and is never cut by a fading layer around it.
 */
internal fun Modifier.callLayer(alpha: Float, elevation: Float, shape: androidx.compose.ui.graphics.Shape, clip: Boolean = false, scale: Float = 1f): Modifier =
    graphicsLayer {
        this.alpha = alpha
        scaleX = scale
        scaleY = scale
        shadowElevation = elevation.coerceAtLeast(0f) * density
        this.shape = shape
        this.clip = clip
    }

/** The call screen's own ground: the card's grey deepening into it. */
private val FullGround = Color(0xFF0E1312)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CallShell(look: CallLook, fullT: Float, call: Boolean, onTap: () -> Unit) {
    val shape = RoundedCornerShape(look.corner.dp)
    val grey = pillGrey()
    Box(
        // Its shadow is the same layer's, in its own rounded shape at every frame: a shadow of a layer under a fading
        // layer was cut to that layer's rectangle while it faded (2026-12-09, hen: "the shadow seems rectangle").
        Modifier.at(look).callLayer(look.alpha, 6f * (1f - look.mark), shape, clip = true)
            .background(lerp(grey, FullGround, look.mark))
            .testTag("call-top")
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = call || fullT > 0.5f, onClick = onTap),
    ) {
        if (fullT > 0f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = fullT }.background(Brush.radialGradient(listOf(Color(0xFF1D2B29), FullGround))))
        }
    }
}

/**
 * One person in the call: their face in its ring (glowing with the voice), on a tile's ground in the card, their
 * [video] over it while their camera is on (as far as [CallLook.video]), their name on a tile; a push-only pill: the
 * pill's grey round the face, its ring in their colour.
 */
@Composable
private fun CallPerson(
    user: String, mine: Boolean, name: String, look: CallLook, ring: Color, level: Float, dragged: Boolean,
    video: @Composable (Modifier) -> Unit,
) {
    val lift by animateFloatAsState(if (dragged) 1f else 0f, tween(150), label = "lift")
    val voice by animateFloatAsState(level.coerceIn(0f, 1f), tween(if (level > 0f) 90 else 220), label = "voice")
    val shape = RoundedCornerShape(look.corner.dp)
    val tileGround = if (LibraryColors.Background.luminance() > 0.5f) Color(0xFFDCDAE0) else Color(0xFF30353A)
    val face = CallCard.faceSize(look.rect())
    Box(
        // Its shadow is the same layer's, in its own rounded shape at every frame: a shadow of a layer under a fading
        // layer was cut to that layer's rectangle while it faded (2026-12-09, hen: "the shadow seems rectangle").
        // My small window in full screen floats over the others' video.
        Modifier.at(look).callLayer(
            look.alpha, if (mine && look.video > 0.5f && look.corner > 1f && look.mark > 0.5f && look.w < 200f) 6f + 10f * lift else 6f * look.ring,
            shape, scale = 1f + 0.04f * lift,
        )
            .testTag("call-person-${user.ifEmpty { "me" }}")
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        if (look.ring > 0f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = look.ring }.clip(shape).background(pillGrey()).drawBehind {
                drawCircle(ring, radius = size.minDimension / 2 - 2.dp.toPx(), style = Stroke(2.5.dp.toPx()))
            })
        }
        if (look.mark > 0f) Box(Modifier.fillMaxSize().clip(shape).graphicsLayer { alpha = look.mark }.background(tileGround))
        val faceDp = (face - 10f * look.ring).coerceAtLeast(0f)
        Box(
            Modifier.size(faceDp.dp).drawBehind {
                val r = size.minDimension / 2
                val glow = 7.dp.toPx() * voice
                var g = glow
                while (g > 0.5.dp.toPx()) {
                    drawCircle(ring.copy(alpha = 0.35f * voice * (1 - g / (glow + 0.01f))), radius = r + g, style = Stroke(2.dp.toPx()))
                    g -= 1.5.dp.toPx()
                }
                drawCircle(ring.copy(alpha = 0.55f + 0.45f * voice), radius = r - 1.dp.toPx(), style = Stroke((1.5f + 2f * voice).dp.toPx()))
            }.padding(3.dp),
            contentAlignment = Alignment.Center,
        ) { Avatar(user, (faceDp - 6f).coerceAtLeast(1f).dp, name) }
        if (look.video > 0.01f) Box(Modifier.fillMaxSize().clip(shape).graphicsLayer { alpha = look.video }) { video(Modifier.fillMaxSize()) }
        if (look.mark > 0.05f && look.h > 60f) {
            Text(
                name, color = Color.White, style = LibraryType.Tiny, maxLines = 1,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 5.dp).graphicsLayer { alpha = look.mark }
                    .background(Color(0x66000000), RoundedCornerShape(6.dp)).padding(horizontal = 4.dp),
            )
        }
    }
}

/** The call-ended pill's crossed microphone, where the time was (CallEnded). */
@Composable
private fun EndedMark(look: CallLook) {
    Box(
        Modifier.at(look).graphicsLayer { alpha = look.alpha }.background(LibraryColors.Muted, CircleShape).testTag("call-ended"),
        contentAlignment = Alignment.Center,
    ) { Icon(LibraryIcons.MicOff, null, tint = Color.White, modifier = Modifier.size((look.w * 0.65f).dp)) }
}

/** A name under its face in full screen's band. */
@Composable
private fun BandName(name: String, look: CallLook, alpha: Float) {
    Text(
        name, color = Color.White.copy(alpha = 0.85f), style = LibraryType.Tiny, maxLines = 1,
        modifier = Modifier.at(CallLook(look.x - 12f, look.y + look.h + 2f, look.w + 24f, CallCard.STRIP_NAME)).graphicsLayer { this.alpha = alpha * look.alpha },
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

@Composable
private fun CallMore(look: CallLook, count: Int) {
    Box(
        Modifier.at(look).graphicsLayer { alpha = look.alpha }.clip(RoundedCornerShape(look.corner.dp))
            .background(if (LibraryColors.Background.luminance() > 0.5f) Color(0xFFDCDAE0) else Color(0xFF30353A)).testTag("call-more"),
        contentAlignment = Alignment.Center,
    ) { Text("+${count.coerceAtLeast(1)}", color = LibraryColors.OnBackground, style = LibraryType.Small, fontWeight = FontWeight.Bold) }
}

/** The call time: a handset and m:ss beside the faces, a chip on the card's edge ([CallLook.mark]), white in full screen. */
@Composable
private fun CallClock(look: CallLook, since: Long, fullT: Float, call: Boolean) {
    val time = com.chencohen.ptt.ui.talk.ticking(since)
    val chip = look.mark
    val ink = lerp(lerp(LibraryColors.OnBackground, LibraryColors.OnLiveChip, chip), Color.White, fullT)
    Box(
        Modifier.at(look).graphicsLayer { alpha = look.alpha }.testTag("call-time")
            .background(LibraryColors.LiveChip.copy(alpha = chip), RoundedCornerShape(look.corner.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            val joined by animateFloatAsState(if (call) 1f else 0f, tween(300), label = "handset")
            val solo = CallCard.PILL_CLOCK_W - CallCard.HANDSET_W - 4f
            val handset = if (chip > 0.5f || fullT > 0.5f) joined else ((look.w - solo) / CallCard.HANDSET_W).coerceIn(0f, 1f)
            if (handset > 0.01f) {
                Icon(
                    LibraryIcons.Call, null, tint = lerp(LibraryColors.Accent, LibraryColors.OnLiveChip, chip),
                    modifier = Modifier.size((12f * handset).dp).graphicsLayer { alpha = handset },
                )
            }
            Text(time, color = ink, maxLines = 1, style = LibraryType.Tiny.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"))
        }
    }
}

/**
 * Full screen's one solid bar (2026-12-08, hen: "the ui is a bar, not floating"): along the bottom in portrait, upright
 * on the right in landscape; the chevron, the chat's name (portrait), Mute, Camera and Hang up (red, the only red). The
 * time is its own item placed in it (CallClock). It slides out past its edge when the bar is hidden.
 */
@Composable
private fun CallBar(
    look: CallLook, t: Float, landscape: Boolean, title: String, live: ChatLive,
    onClose: () -> Unit, onHangUp: () -> Unit, setOpen: (Boolean, Boolean) -> Unit,
) {
    val microphone = FullScreen.microphone(live)
    val camera = FullScreen.camera(live)
    val buttons: @Composable () -> Unit = {
        BarButton(
            if (microphone) LibraryIcons.Mic else LibraryIcons.MicOff,
            stringResource(if (microphone) R.string.call_mute else R.string.call_unmute), "call-full-mute", !microphone,
        ) { com.chencohen.ptt.calls.MicCamera.microphone(!microphone, camera).let { setOpen(it.mic, it.camera) } }
        BarButton(
            if (camera) LibraryIcons.Video else LibraryIcons.VideoOff,
            stringResource(if (camera) R.string.call_camera_off else R.string.call_camera_on), "call-full-camera", !camera,
        ) { com.chencohen.ptt.calls.MicCamera.camera(!camera).let { setOpen(it.mic, it.camera) } }
        HangUpDisc(48.dp, "call-full-hangup", stringResource(R.string.call_hang_up), null, onHangUp)
    }
    val chevron: @Composable () -> Unit = {
        val words = stringResource(R.string.talk_minimize)
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).testTag("call-full-close").clickable(onClick = onClose)
                .semantics { contentDescription = words },
            contentAlignment = Alignment.Center,
        ) { Icon(LibraryIcons.ChevronDown, null, tint = Color.White) }
    }
    Box(
        Modifier.at(look).graphicsLayer { alpha = t * look.alpha }.background(Color(0xFF151A19)).testTag("call-full-bar")
            .drawBehind {
                val edge = Color.White.copy(alpha = 0.08f)
                if (landscape) drawLine(edge, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx())
                else drawLine(edge, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
            }
            .clickable(remember { MutableInteractionSource() }, null) {},
    ) {
        if (landscape) {
            Column(
                Modifier.fillMaxSize().padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                chevron()
                Spacer(Modifier.weight(1f))
                buttons()
            }
        } else {
            Row(
                Modifier.fillMaxWidth().height(CallCard.BAR.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                chevron()
                // The name over the time (the time is the clock item, placed under it).
                Box(Modifier.weight(1f).height(CallCard.BAR.dp)) {
                    Text(title, color = Color.White, style = LibraryType.RowTitle, maxLines = 1, modifier = Modifier.padding(top = 12.dp, start = 2.dp))
                }
                buttons()
            }
        }
    }
}

@Composable
private fun BarButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tag: String, off: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(if (off) Color.White else Color(0x1FFFFFFF)).testTag(tag).clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (off) Color(0xFF151A19) else Color.White) }
}

/** Drags my small window: it follows the finger, and is left where it is let go (kept inside [area]). */
@Composable
private fun SmallWindowTouch(look: CallLook, area: LiveRect, onTap: () -> Unit, drag: (Pair<Float, Float>?) -> Unit, left: (Float, Float) -> Unit) {
    val latest = rememberUpdatedState(look)
    val areaNow = rememberUpdatedState(area)
    val at = remember { floatArrayOf(0f, 0f) }
    Box(
        Modifier.at(look).testTag("call-full-mine")
            .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }) }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { at[0] = latest.value.x; at[1] = latest.value.y; drag(at[0] to at[1]) },
                    onDragEnd = { left(at[0], at[1]) },
                    onDragCancel = { left(at[0], at[1]) },
                ) { change, d ->
                    change.consume()
                    val a = areaNow.value
                    at[0] = (at[0] + d.x / density).coerceIn(a.x + CallCard.SMALL_INSET, a.x + a.w - CallCard.SMALL_INSET - CallCard.SMALL_W)
                    at[1] = (at[1] + d.y / density).coerceIn(a.y + CallCard.SMALL_INSET, a.y + a.h - CallCard.SMALL_INSET - CallCard.SMALL_H)
                    drag(at[0] to at[1])
                }
            },
    )
}

/**
 * The call in the floating chat over other apps (2026-12-09, hen: every screen on the new call pill): its drawer draws
 * [chat]'s call itself, the same pill or card as at the top of
 * the app, centred under their own header at [line] (dp from the top of this box), floating over the messages (no
 * room made, no band). Sized by CallCard for this box's width; kept through a renewal's gap and for its call-ended
 * pill as the app keeps it (CallChatKeep). A tap opens full screen in the app ([onOpen]).
 */
@Composable
internal fun CallInChat(chat: String, live: ChatLive, title: String, nameOf: (String) -> String, line: Float, onOpen: () -> Unit) {
    val keep = remember(chat) { com.chencohen.ptt.talk.live.CallChatKeep() }
    var tick by remember(chat) { androidx.compose.runtime.mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") tick
    val now = System.currentTimeMillis()
    val drawn = keep.at(
        chat.takeIf { CallOfLive.onTop(live) }, now,
        theirs = { com.chencohen.ptt.talk.live.CallChatKeep.theirs(live) },
        keepable = { !com.chencohen.ptt.talk.live.CallChatKeep.over(live, now) },
    )
    // Looked at again once a gap's hold, or the call-ended pill, would be over.
    val end = CallEnded.drawn(live, now)
    LaunchedEffect(keep.holding, end?.at) {
        val wait = end?.let { it.at + CallEnded.SHOW_MS + CallEnded.LATE_MS + CallEnded.LEAVE_MS + 50 - System.currentTimeMillis() }
            ?: if (keep.holding) CallHold.HOLD_MS + 50 else return@LaunchedEffect
        kotlinx.coroutines.delay(wait.coerceAtLeast(0L))
        tick++
    }
    if (drawn == null) return
    // Placed as on a phone-tall screen of the chat's width: the floating chat is short, and CallCard would read it as
    // a landscape screen. The window shows what falls in it.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tall = maxOf(maxHeight.value, androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.toFloat())
        Box(
            Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(maxWidth, tall.dp),
        ) {
            CallTop(
                chat = chat, live = live, title = title, nameOf = nameOf, line = line, full = false,
                onOpen = onOpen, onClose = {}, onHangUp = {}, setOpen = { _, _ -> },
                // No room made under it, the system bars left as they are.
                inWindow = { _, _, _, _ -> },
            )
        }
    }
}
