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
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import com.chencohen.ptt.ui.live.at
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

/** The call's looks and its one clock are the app's (ui/live/CallMotion.kt), so the lab feels what the app does. */
typealias Look = com.chencohen.ptt.ui.live.CallLook
typealias LabMotion = com.chencohen.ptt.ui.live.CallMotion

fun labTargets(placed: CallCard.Placement, ending: CallCard.Ended?, @Suppress("UNUSED_PARAMETER") width: Float): Map<String, Look> =
    com.chencohen.ptt.ui.live.CallMotion.targets(placed, ending, LabState.ME)

const val SHELL = com.chencohen.ptt.ui.live.CallMotion.SHELL
const val BAR = com.chencohen.ptt.ui.live.CallMotion.BAR
const val CLOCK = com.chencohen.ptt.ui.live.CallMotion.CLOCK
const val MORE = com.chencohen.ptt.ui.live.CallMotion.MORE
const val ENDED = com.chencohen.ptt.ui.live.CallMotion.ENDED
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
internal fun CallLayer(
    state: LabState,
    motion: LabMotion,
    plan: CallCard.Plan,
    voices: Map<String, Float>,
    callSince: Long,
    moreCount: Int,
    fullT: Float,
    screen: CallCard.Screen,
    placed: CallCard.Placement,
    floating: com.chencohen.ptt.ui.live.FloatingPush?,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    onHangUp: () -> Unit,
    onEndedTap: () -> Unit,
    onToggleUi: () -> Unit,
    onSheet: () -> Unit,
) {
    val looks = motion.now()
    val me = state.person(LabState.ME)
    // Outside the app with the bar docked at the top the call is in the bar's one capsule (TopCapsule), not drawn here.
    if (com.chencohen.ptt.talk.live.FloatingView.BAR_SHOWN && state.screen == LabScreen.OUTSIDE && state.barDock == LabDock.TOP && fullT == 0f && !state.full) return
    // The app's own drawing (ui/live/CallItems.kt), fed by the lab's pretend people.
    Box(Modifier.fillMaxSize()) {
        com.chencohen.ptt.ui.live.CallItems(
            looks, fullT, callSince, plan.call, moreCount, shellEnabled = true, screen = screen,
            onShellTap = {
                when {
                    state.ending != null -> onEndedTap()
                    state.full -> onToggleUi()
                    // No bar outside the app: the call's tap opens the floating chat's drawer (FloatingView.callTap),
                    // my hands-free alone too; full screen is the call inside it.
                    state.noBar && plan.kind != CallCard.Kind.NONE -> state.drawer = LabState.ME
                    plan.call -> onOpen()
                }
            },
            onShellLongPress = { if (state.full) onSheet() },
            tag = "lab", earKept = state.earKept, onEar = { state.earKept = !state.earKept },
            bar = { look ->
                val video = me.way == CallCard.Way.VIDEO
                com.chencohen.ptt.ui.live.CallBar(
                    look, fullT, screen.landscape, state.callChatName, microphone = !state.muted, camera = video, onClose = onClose, onHangUp = onHangUp,
                    onMicrophone = { state.muted = !state.muted },
                    onCamera = { state.set(LabState.ME, if (video) CallCard.Way.VOICE else CallCard.Way.VIDEO) },
                    tag = "lab-full", ear = state.earKept.takeIf { me.way != CallCard.Way.OFF }, onEar = { state.earKept = !state.earKept },
                )
            },
        ) { user, look ->
            val p = state.person(user)
            val hue = hueOf(p)
            val voice = voices[p.user] ?: 0f
            com.chencohen.ptt.ui.live.CallPerson(
                user = p.user, mine = p.mine, name = p.name, look = look, ring = hue, level = voice,
                dragged = p.mine && state.mineDrag != null, muted = state.muted && p.mine, tag = "lab-person-${p.user}",
                face = { d -> LetterFace(p, hue, d) },
            ) { box -> PretendVideo(p, hue, voice, box) }
            // The band's names under the faces while the bar shows; a push-only person's lighter.
            if (fullT > 0.01f && placed.names && (p.user in placed.strip || look.ring > 0.5f)) {
                com.chencohen.ptt.ui.live.BandName(p.name, look, fullT * if (look.ring > 0.5f) 0.6f else 1f)
            }
            // My small window in full screen: dragged anywhere; a tap is a tap on the videos.
            val area = placed.area
            if (p.mine && placed.full && look.video > 0.5f && area != null) {
                com.chencohen.ptt.ui.live.SmallWindowTouch(
                    look, area, onTap = onToggleUi, drag = { state.mineDrag = it },
                    left = { x, y -> state.mineAt = CallCard.smallFraction(area, x, y); state.mineDrag = null },
                    onLongPress = onSheet, tag = "lab-small-window",
                )
            }
        }
        // No bar outside the app (FloatingPush): a tap on their pill or the chip opens the drawer, a swipe up puts the chip
        // away, Silence sits at the pill's end, and the chip carries the chat's unread count.
        if (floating != null) {
            val chipUser = floating.chip?.user
            looks.filterKeys { it.startsWith("p:") && it != ME_KEY }.forEach { (key, look) ->
                if (look.ring < 0.5f || look.video > 0.01f) return@forEach
                val user = key.removePrefix("p:")
                floating.chip?.takeIf { user == chipUser }?.let { com.chencohen.ptt.ui.live.ChipBadge(it, look) }
                Box(
                    Modifier.offset(look.x.dp, look.y.dp).size(look.w.coerceAtLeast(0f).dp, look.h.coerceAtLeast(0f).dp)
                        .testTag(if (user == chipUser) "lab-chip" else "lab-pill-tap-$user")
                        .pointerInput(user) { detectTapGestures { floating.onPill("lab") } }
                        .pointerInput(user) {
                            var dy = 0f
                            detectVerticalDragGestures(
                                onDragStart = { dy = 0f },
                                onDragEnd = { if (dy < -24.dp.toPx()) floating.onAway("lab", user == chipUser) },
                            ) { _, d: Float -> dy += d }
                        },
                )
                if (user == chipUser && floating.unread > 0) {
                    Text(
                        floating.unread.toString(), color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1,
                        fontSize = androidx.compose.ui.unit.TextUnit(10f, androidx.compose.ui.unit.TextUnitType.Sp),
                        modifier = Modifier.offset((look.x + look.w - 12f).dp, (look.y - 4f).dp)
                            .background(Color(0xFFE9504F), RoundedCornerShape(8.dp)).padding(horizontal = 4.dp).testTag("lab-chip-unread"),
                    )
                }
            }
            looks[com.chencohen.ptt.ui.live.FloatingPush.PUSH]?.takeIf { it.alpha > 0.001f }?.let { l ->
                val chip = floating.chip
                com.chencohen.ptt.ui.live.ChipPush("lab", l, floating, leaving = false, chip?.holding == true, chip?.takeIf { it.holding }?.since, 0.4f) {}
            }
            looks[com.chencohen.ptt.ui.live.FloatingPush.SILENCE]?.takeIf { it.alpha > 0.001f }?.let { l ->
                Box(Modifier.offset(l.x.dp, l.y.dp).size(l.w.dp, l.h.dp), contentAlignment = Alignment.Center) {
                    com.chencohen.ptt.ui.contacts.SilenceButton(l.w.dp, floating.silenced, "lab-pill-silence") { floating.onSilence("lab", !floating.silenced) }
                }
            }
        }
        if (state.full && state.fullSheet) FullSheet(state)
    }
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



/** The call page's own ground: the card's grey deepening into the call screen's dark. */
private val FullGround = Color(0xFF0E1312)



/** A pretend face: their first letter on their colour. */
@Composable
private fun LetterFace(p: LabPerson, hue: Color, d: Float) {
    Box(Modifier.size(d.coerceAtLeast(1f).dp).clip(CircleShape).background(hue), contentAlignment = Alignment.Center) {
        Text(
            p.name.first().toString(), color = Color.White, fontWeight = FontWeight.Bold,
            fontSize = androidx.compose.ui.unit.TextUnit(((d + 6f) * 0.42f).coerceAtLeast(8f), androidx.compose.ui.unit.TextUnitType.Sp),
            maxLines = 1,
        )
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






