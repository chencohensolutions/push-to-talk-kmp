package com.chencohen.ptt.uilab

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.talk.live.CallCard
import com.chencohen.ptt.talk.live.LiveRect
import com.chencohen.ptt.ui.contacts.HangUpDisc
import com.chencohen.ptt.ui.contacts.pillGrey
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.chatHue
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * How one thing of the call looks at one moment: its frame (dp, from the screen's top left), corners, how seen it is,
 * how much a video ([video]), a tile in a card ([mark]) and a push-only pill with its ring ([ring]).
 */
data class Look(
    val x: Float, val y: Float, val w: Float, val h: Float,
    val corner: Float = 0f, val alpha: Float = 1f, val video: Float = 0f, val mark: Float = 0f, val ring: Float = 0f,
) {
    fun rect() = LiveRect(x, y, w, h, video, mark)

    companion object {
        fun of(r: LiveRect, corner: Float, alpha: Float = 1f, ring: Float = 0f, mark: Float = r.mark) =
            Look(r.x, r.y, r.w, r.h, corner, alpha, r.video, mark, ring)

        fun lerp(a: Look, b: Look, t: Float): Look {
            fun l(x: Float, y: Float) = x + (y - x) * t
            return Look(l(a.x, b.x), l(a.y, b.y), l(a.w, b.w), l(a.h, b.h), l(a.corner, b.corner), l(a.alpha, b.alpha), l(a.video, b.video), l(a.mark, b.mark), l(a.ring, b.ring))
        }
    }
}

/** Coming or going where nothing was: smaller round its centre, unseen. */
private fun Look.away(): Look = copy(x = x + w * 0.2f, y = y + h * 0.2f, w = w * 0.6f, h = h * 0.6f, corner = corner * 0.6f, alpha = 0f)

/**
 * The call's one clock (docs/screens/style.md "Placed by number, not by a row"): every item has a frame worked out by
 * CallCard and they all move to their new frames together, from wherever they are, in one move (300 ms,
 * FastOutSlowIn; x4 in slow motion). An item that comes grows from its frame's centre, one that goes shrinks into it.
 */
class LabMotion {
    var from by mutableStateOf<Map<String, Look>>(emptyMap())
    var to by mutableStateOf<Map<String, Look>>(emptyMap())
    val t = Animatable(1f)

    fun now(): Map<String, Look> {
        val p = t.value
        return (from.keys + to.keys).associateWith { k ->
            val a = from[k]
            val b = to[k]
            when {
                a != null && b != null -> Look.lerp(a, b, p)
                else -> (a ?: b)!!
            }
        }
    }

    /** [key] held at [look] (a finger drags it): no move, whatever the clock. */
    fun pin(key: String, look: Look) {
        if (from[key] == look && to[key] == look) return
        from = from + (key to look)
        to = to + (key to look)
    }

    suspend fun go(target: Map<String, Look>, ms: Int) {
        val current = now()
        val keys = current.keys + target.keys
        from = keys.associateWith { current[it] ?: target.getValue(it).away() }
        to = keys.associateWith { target[it] ?: current.getValue(it).let { c -> if (c.alpha == 0f) c else c.away() } }
        t.snapTo(0f)
        t.animateTo(1f, tween(ms, easing = FastOutSlowInEasing))
        from = target
        to = target
    }
}

/** The frames CallCard gives (or the call-ended pill's), as the items' looks. */
fun labTargets(placed: CallCard.Placement, ending: CallCard.Ended?, width: Float): Map<String, Look> {
    val out = LinkedHashMap<String, Look>()
    if (ending != null) {
        out[SHELL] = Look.of(ending.shell, ending.shell.h / 2)
        out[ME_KEY] = Look.of(ending.face, ending.face.w / 2)
        ending.gone.forEach { (u, r) -> out["p:$u"] = Look.of(r, if (r.mark == 0f) r.w / 2 else CallCard.TILE_CORNER, alpha = 0f) }
        out[CLOCK] = Look.of(ending.mark, 0f, alpha = 0f)
        out[ENDED] = Look.of(ending.mark, ending.mark.w / 2)
    } else {
        placed.shell?.let { out[SHELL] = Look.of(it, placed.corner, mark = if (placed.full) 1f else 0f) }
        placed.bar?.let { out[BAR] = Look.of(it, 0f) }
        placed.tiles.forEach { (u, r) ->
            val corner = when {
                r.mark == 0f -> r.w / 2
                // Full screen: videos edge to edge, square; my small window round.
                placed.full && u != LabState.ME -> 0f
                else -> CallCard.TILE_CORNER
            }
            out["p:$u"] = Look.of(r, corner)
        }
        placed.more?.let { out[MORE] = Look.of(it, if (it.mark == 0f) it.w / 2 else CallCard.TILE_CORNER) }
        placed.clock?.let { out[CLOCK] = Look.of(it, it.h / 2, mark = if (placed.clockAt == CallCard.Clock.CARD) 1f else 0f) }
    }
    placed.pushers.forEach { (u, r) -> out["p:$u"] = Look.of(r, r.w / 2, ring = 1f) }
    return out
}

const val SHELL = "shell"
const val BAR = "bar"
const val CLOCK = "clock"
const val MORE = "more"
const val ENDED = "ended"
const val ME_KEY = "p:${LabState.ME}"

/** A person's colour: their chat hue in this theme, mine my bubbles'. */
@Composable
fun hueOf(p: LabPerson): Color =
    if (p.mine) LibraryColors.Mine else chatHue(p.hue, LibraryColors.Background.luminance() > 0.5f) ?: LibraryColors.Accent

/** Pretend voices: each live person's level wanders gently, with pauses, as if they talked. */
@Composable
fun rememberVoices(state: LabState): Map<String, Float> {
    val levels = remember { mutableStateMapOf<String, Float>() }
    LaunchedEffect(Unit) {
        val talking = HashMap<String, Int>()
        while (true) {
            state.people.forEach { p ->
                val live = p.way != CallCard.Way.OFF && !(p.mine && state.muted)
                val left = talking[p.user] ?: 0
                val level = when {
                    !live -> 0f
                    p.way == CallCard.Way.PUSH -> 0.35f + Random.nextFloat() * 0.65f
                    left > 0 -> 0.25f + Random.nextFloat() * 0.75f
                    else -> 0f
                }
                talking[p.user] = if (left > 0) left - 1 else if (Random.nextFloat() < 0.08f) 8 + Random.nextInt(20) else 0
                levels[p.user] = level
            }
            delay(140)
        }
    }
    return levels
}

/**
 * The call over every screen: its items at the frames [motion] gives them now. A tap on the pill or card grows it into
 * full screen ([onOpen]); there a tap on the videos hides or shows the bar ([onToggleUi]), a long press opens the lab's
 * sheet ([onSheet]), my small window is dragged where I want it, and the bar's chevron shrinks it back ([onClose]).
 */
@Composable
fun CallLayer(
    state: LabState,
    motion: LabMotion,
    plan: CallCard.Plan,
    voices: Map<String, Float>,
    callSince: Long,
    moreCount: Int,
    fullT: Float,
    screen: CallCard.Screen,
    placed: CallCard.Placement,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    onHangUp: () -> Unit,
    onEndedTap: () -> Unit,
    onToggleUi: () -> Unit,
    onSheet: () -> Unit,
) {
    val looks = motion.now()
    val strip = placed.strip
    // People drawn biggest first, so a whole-area video never hides the band's faces or the small window; the bar
    // over them, the time in the bar.
    val order = listOf(SHELL) + looks.keys.filter { it.startsWith("p:") && looks.getValue(it).ring < 0.5f }.sortedByDescending { looks.getValue(it).let { l -> l.w * l.h } } +
        looks.keys.filter { it.startsWith("p:") && looks.getValue(it).ring >= 0.5f } + listOf(MORE, BAR, CLOCK, ENDED)
    Box(Modifier.fillMaxSize()) {
        for (key in order.distinct()) {
            val look = looks[key] ?: continue
            if (look.alpha <= 0.001f) continue
            when {
                key == SHELL -> Shell(look, fullT, onTap = {
                    when {
                        state.ending != null -> onEndedTap()
                        state.full -> onToggleUi()
                        plan.call -> onOpen()
                    }
                }, onLongPress = { if (state.full) onSheet() })
                key == MORE -> More(look, moreCount)
                key == BAR -> FullBar(state, look, fullT, screen, onClose, onHangUp)
                key == CLOCK -> ClockItem(look, callSince, fullT, plan.call)
                key == ENDED -> EndedMark(look)
                key.startsWith("p:") -> {
                    val p = state.person(key.removePrefix("p:"))
                    val dragged = p.mine && state.mineDrag != null
                    PersonItem(p, look, voices[p.user] ?: 0f, state.muted && p.mine, hueOf(p), lifted = dragged)
                    // The band's names under the faces while the bar shows; a push-only person's lighter.
                    if (fullT > 0.01f && placed.names && (p.user in strip || look.ring > 0.5f)) StripName(p, look, fullT * if (look.ring > 0.5f) 0.6f else 1f)
                    // My small window in full screen: dragged anywhere; a tap is a tap on the videos.
                    if (p.mine && placed.full && look.video > 0.5f && placed.area != null) SmallWindowTouch(state, look, placed.area!!, onToggleUi, onSheet)
                }
            }
        }
        if (state.full && state.fullSheet) FullSheet(state)
    }
}

/** Drags my small window: it follows the finger, and is left where it is let go (kept inside [area]). */
@Composable
private fun SmallWindowTouch(state: LabState, look: Look, area: com.chencohen.ptt.talk.live.LiveRect, onTap: () -> Unit, onLongPress: () -> Unit) {
    val latest = androidx.compose.runtime.rememberUpdatedState(look)
    val areaNow = androidx.compose.runtime.rememberUpdatedState(area)
    Box(
        Modifier.at(look).testTag("lab-small-window")
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onTap() }, onLongPress = { onLongPress() })
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { state.mineDrag = latest.value.x to latest.value.y },
                    onDragEnd = {
                        state.mineDrag?.let { (x, y) -> state.mineAt = CallCard.smallFraction(areaNow.value, x, y) }
                        state.mineDrag = null
                    },
                    onDragCancel = { state.mineDrag = null },
                ) { change, drag ->
                    change.consume()
                    val a = areaNow.value
                    state.mineDrag = state.mineDrag?.let { (x, y) ->
                        (x + drag.x / density).coerceIn(a.x + CallCard.SMALL_INSET, a.x + a.w - CallCard.SMALL_INSET - CallCard.SMALL_W) to
                            (y + drag.y / density).coerceIn(a.y + CallCard.SMALL_INSET, a.y + a.h - CallCard.SMALL_INSET - CallCard.SMALL_H)
                    }
                }
            },
    )
}

/** The lab's controls over full screen (a long press): presets and each person's way, without leaving it. */
@Composable
private fun BoxScope.FullSheet(state: LabState) {
    Box(Modifier.matchParentSize().background(Color(0x66000000)).clickable(remember { MutableInteractionSource() }, null) { state.fullSheet = false })
    Box(
        Modifier.align(Alignment.BottomCenter).widthIn(max = 520.dp).fillMaxWidth().heightIn(max = 420.dp)
            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).background(LibraryColors.Raised)
            .clickable(remember { MutableInteractionSource() }, null) {}
            .verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(12.dp).testTag("lab-full-sheet"),
    ) { LabControls(state) }
}

private fun Modifier.at(l: Look): Modifier = this.offset(l.x.dp, l.y.dp).size(l.w.dp.coerceAtLeast(0.dp), l.h.dp.coerceAtLeast(0.dp))

/** The call page's own ground: the card's grey deepening into the call screen's dark. */
private val FullGround = Color(0xFF0E1312)

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Shell(look: Look, fullT: Float, onTap: () -> Unit, onLongPress: () -> Unit) {
    val shape = RoundedCornerShape(look.corner.dp)
    val grey = pillGrey()
    Box(
        Modifier.at(look).graphicsLayer { alpha = look.alpha }
            .shadow((6f * (1f - look.mark)).dp, shape)
            .clip(shape)
            .background(lerp(grey, FullGround, look.mark))
            .testTag("lab-call-shell")
            .combinedClickable(remember { MutableInteractionSource() }, indication = null, onLongClick = onLongPress, onClick = onTap),
    ) {
        if (fullT > 0f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = fullT }.background(Brush.radialGradient(listOf(Color(0xFF1D2B29), FullGround))))
        }
    }
}

@Composable
private fun PersonItem(p: LabPerson, look: Look, level: Float, muted: Boolean, hue: Color, lifted: Boolean = false) {
    val lift by animateFloatAsState(if (lifted) 1f else 0f, tween(150), label = "lift")
    val voice by animateFloatAsState(level, tween(if (level > 0f) 90 else 220), label = "voice ${p.user}")
    val shape = RoundedCornerShape(look.corner.dp)
    val tileGround = if (LibraryColors.Background.luminance() > 0.5f) Color(0xFFDCDAE0) else Color(0xFF30353A)
    val face = CallCard.faceSize(look.rect())
    Box(
        Modifier.at(look).graphicsLayer { alpha = look.alpha; scaleX = 1f + 0.04f * lift; scaleY = scaleX }.testTag("lab-person-${p.user}")
            .then(if (look.ring > 0f) Modifier.shadow((6f * look.ring).dp, shape) else Modifier)
            // My small window in full screen floats over the others' video.
            .then(if (p.mine && look.video > 0.5f && look.corner > 1f && look.mark > 0.5f) Modifier.shadow((6f + 10f * lift).dp, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        // A push-only pill: the pill's grey round the face, its ring in their colour.
        if (look.ring > 0f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = look.ring }.clip(shape).background(pillGrey()).drawBehind {
                drawCircle(hue, radius = size.minDimension / 2 - 2.dp.toPx(), style = Stroke(2.5.dp.toPx()))
            })
        }
        // A tile's ground in the card.
        if (look.mark > 0f) Box(Modifier.fillMaxSize().clip(shape).graphicsLayer { alpha = look.mark }.background(tileGround))
        val faceDp = (face - 10f * look.ring).coerceAtLeast(0f)
        Box(
            Modifier.size(faceDp.dp).drawBehind {
                // The glow with the voice, in their colour (the chat's live faces' feel).
                val r = size.minDimension / 2
                val glow = 7.dp.toPx() * voice
                var g = glow
                while (g > 0.5.dp.toPx()) {
                    drawCircle(hue.copy(alpha = 0.35f * voice * (1 - g / (glow + 0.01f))), radius = r + g, style = Stroke(2.dp.toPx()))
                    g -= 1.5.dp.toPx()
                }
                drawCircle(hue.copy(alpha = 0.55f + 0.45f * voice), radius = r - 1.dp.toPx(), style = Stroke((1.5f + 2f * voice).dp.toPx()))
            }.padding(3.dp).clip(CircleShape).background(hue),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                p.name.first().toString(), color = Color.White, fontWeight = FontWeight.Bold,
                fontSize = androidx.compose.ui.unit.TextUnit((faceDp * 0.42f).coerceAtLeast(8f), androidx.compose.ui.unit.TextUnitType.Sp),
                maxLines = 1,
            )
        }
        // The pretend camera.
        if (look.video > 0f) PretendVideo(p, hue, voice, Modifier.fillMaxSize().clip(shape).graphicsLayer { alpha = look.video })
        if (look.mark > 0.05f && look.h > 60f) {
            Text(
                p.name, color = Color.White, style = LibraryType.Tiny, maxLines = 1,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 5.dp).graphicsLayer { alpha = look.mark }
                    .background(Color(0x66000000), RoundedCornerShape(6.dp)).padding(horizontal = 4.dp),
            )
        }
        if (muted && look.mark > 0.05f) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(5.dp).size(18.dp).background(Color(0x99000000), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(LibraryIcons.MicOff, null, tint = Color.White, modifier = Modifier.size(12.dp)) }
        }
    }
}

/**
 * A calm pretend video: their colour in a slow gradient, a soft silhouette swaying a little, brighter as they talk.
 */
@Composable
private fun PretendVideo(p: LabPerson, hue: Color, voice: Float, modifier: Modifier) {
    val drift = rememberInfiniteTransition(label = "video ${p.user}")
    val phase by drift.animateFloat(0f, 1f, infiniteRepeatable(tween(5200 + p.hue * 700, easing = LinearEasing), RepeatMode.Restart), label = "drift")
    Canvas(modifier) {
        val a = (phase * 2 * PI).toFloat()
        val deep = lerp(hue, Color.Black, 0.55f)
        drawRect(
            Brush.linearGradient(
                listOf(lerp(hue, Color.White, 0.18f), deep),
                start = Offset(size.width * (0.2f + 0.2f * sin(a)), 0f), end = Offset(size.width * 0.8f, size.height),
            ),
        )
        val cx = size.width / 2 + sin(a) * size.width * 0.05f
        val head = size.minDimension * 0.2f
        val ink = Color.White.copy(alpha = 0.22f + 0.1f * voice)
        drawCircle(ink, radius = head, center = Offset(cx, size.height * 0.42f + sin(a * 2) * 2f))
        drawOval(ink, topLeft = Offset(cx - head * 1.9f, size.height * 0.42f + head * 1.25f), size = Size(head * 3.8f, head * 3f))
    }
}

@Composable
private fun More(look: Look, count: Int) {
    Box(
        Modifier.at(look).graphicsLayer { alpha = look.alpha }.clip(RoundedCornerShape(look.corner.dp))
            .background(if (LibraryColors.Background.luminance() > 0.5f) Color(0xFFDCDAE0) else Color(0xFF30353A)).testTag("lab-more"),
        contentAlignment = Alignment.Center,
    ) { Text("+${count.coerceAtLeast(1)}", color = LibraryColors.OnBackground, style = LibraryType.Small, fontWeight = FontWeight.Bold) }
}

/** The call time: a handset and m:ss beside the faces, or a chip on the card's edge ([Look.mark]). */
@Composable
private fun ClockItem(look: Look, since: Long, fullT: Float, call: Boolean) {
    val time = com.chencohen.ptt.ui.talk.ticking(since)
    val chip = look.mark
    // On the call screen's dark ground the time is white.
    val ink = lerp(lerp(LibraryColors.OnBackground, Color(0xFF06201E), chip), Color.White, fullT)
    Box(
        Modifier.at(look).graphicsLayer { alpha = look.alpha }.testTag("lab-clock")
            .background(LibraryColors.Accent.copy(alpha = chip), RoundedCornerShape(look.corner.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            // The handset is the call's: in the pill it comes as far as the frame has widened for it (one move); on
            // the card's chip it fades in with the join.
            val joined by animateFloatAsState(if (call) 1f else 0f, tween(300), label = "handset")
            val solo = CallCard.PILL_CLOCK_W - CallCard.HANDSET_W - 4f
            val handset = if (chip > 0.5f || fullT > 0.5f) joined else ((look.w - solo) / CallCard.HANDSET_W).coerceIn(0f, 1f)
            if (handset > 0.01f) {
                Icon(
                    LibraryIcons.Call, null, tint = lerp(LibraryColors.Accent, Color(0xFF06201E), chip),
                    modifier = Modifier.size((12f * handset).dp).graphicsLayer { alpha = handset },
                )
            }
            Text(
                time, color = ink, maxLines = 1,
                style = LibraryType.Tiny.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
            )
        }
    }
}

/** The call-ended pill's crossed microphone, where the time was (CallEnded). */
@Composable
private fun EndedMark(look: Look) {
    Box(
        Modifier.at(look).graphicsLayer { alpha = look.alpha }.background(LibraryColors.Muted, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(LibraryIcons.MicOff, null, tint = Color.White, modifier = Modifier.size((look.w * 0.65f).dp)) }
}

/**
 * Full screen's one solid bar (2026-12-08, hen: "the ui is a bar, not floating"): along the bottom in portrait, upright
 * on the right in landscape; the chevron, the chat's name (portrait), Mute, Camera and Hang up. The time is its own
 * item placed in it (ClockItem). It slides out past its edge when the UI is hidden, on the call's clock.
 */
@Composable
private fun FullBar(state: LabState, look: Look, t: Float, screen: CallCard.Screen, onClose: () -> Unit, onHangUp: () -> Unit) {
    val land = screen.landscape
    val me = state.person(LabState.ME)
    val video = me.way == CallCard.Way.VIDEO
    val buttons: @Composable () -> Unit = {
        RoundButton(if (state.muted) LibraryIcons.MicOff else LibraryIcons.Mic, "Mute", "lab-full-mute", state.muted) { state.muted = !state.muted }
        RoundButton(if (video) LibraryIcons.Video else LibraryIcons.VideoOff, "Camera", "lab-full-camera", !video) {
            state.set(LabState.ME, if (video) CallCard.Way.VOICE else CallCard.Way.VIDEO)
        }
        HangUpDisc(48.dp, "lab-full-hangup", "Hang up", null, onHangUp)
    }
    val chevron: @Composable () -> Unit = {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).testTag("lab-full-close").clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) { Icon(LibraryIcons.ChevronDown, "Shrink", tint = Color.White) }
    }
    Box(
        Modifier.at(look).graphicsLayer { alpha = t * look.alpha }.background(Color(0xFF151A19)).testTag("lab-full-bar")
            .drawBehind {
                val line = Color.White.copy(alpha = 0.08f)
                if (land) drawLine(line, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx())
                else drawLine(line, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
            }
            .clickable(remember { MutableInteractionSource() }, null) {},
    ) {
        if (land) {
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
                    Text(
                        state.callChatName, color = Color.White, style = LibraryType.RowTitle, maxLines = 1,
                        modifier = Modifier.padding(top = 12.dp, start = 2.dp),
                    )
                }
                buttons()
            }
        }
    }
}

@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tag: String, off: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(if (off) Color.White else Color(0x1FFFFFFF)).testTag(tag).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, label, tint = if (off) Color(0xFF17201F) else Color.White) }
    }
}

/** A name under its circle in the full screen's voice strip. */
@Composable
private fun StripName(p: LabPerson, look: Look, alpha: Float) {
    Text(
        p.name, color = Color.White, style = LibraryType.Tiny, maxLines = 1,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.offset((look.x - 12f).dp, (look.y + look.h + 2f).dp).size((look.w + 24f).dp, 16.dp).graphicsLayer { this.alpha = alpha },
    )
}
