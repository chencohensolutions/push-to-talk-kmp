package com.chencohen.ptt.ui.live

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.talk.live.ChipItem
import com.chencohen.ptt.talk.live.FloatChip
import com.chencohen.ptt.talk.live.MuteGesture
import com.chencohen.ptt.talk.live.PillPush
import com.chencohen.ptt.talk.live.PushGesture
import com.chencohen.ptt.talk.live.PushHalves
import com.chencohen.ptt.ui.contacts.StopSending
import com.chencohen.ptt.ui.contacts.TwoHalves
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.talk.pushGesture
import kotlinx.coroutines.delay

// Their pill for the 10 s after their voice ended, over other apps (2026-12-22, hen:
// docs/screens/mocks/pill-reply, then B of pill-push for its Push; the shared FloatChip, PillPush).

private val light: Boolean @Composable get() = LibraryColors.Background.luminance() > 0.5f

/** Fading without a layer of its own, which would cut the badge square where it is past the face's edge. */
private fun Modifier.fade(a: Float): Modifier = graphicsLayer { alpha = a; compositingStrategy = CompositingStrategy.ModulateAlpha }

/** The ended pill's ring, still and whole: a grey that is nobody's bubble colour, and never teal. */
@Composable
internal fun chipTrack(): Color = if (light) Color(0xFFC4C8C6) else Color(0xFF4A5250)

/**
 * The badge at their face's lower right once they stopped: ■ (they stopped), or a moment ✓ (my answer went). Nothing
 * shows how long the pill still stays (2026-12-22, hen: "i don't want the countdown Indication").
 */
@Composable
internal fun ChipBadge(chip: ChipItem, look: CallLook) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(chip) {
        now = System.currentTimeMillis()
        while (chip.sentShown(now)) {
            delay((chip.repliedAt + FloatChip.SENT_MS - now).coerceAtLeast(1L))
            now = System.currentTimeMillis()
        }
    }
    val sent = chip.sentShown(now)
    Box(Modifier.at(look).fade(look.alpha).testTag(if (sent) "call-chip-sent" else "call-chip-stopped")) {
        Box(
            Modifier.align(AbsoluteAlignment.BottomRight).absoluteOffset(4.dp, 4.dp).size(18.dp)
                .background(if (light) Color.White else Color(0xFF14181A), CircleShape).padding(1.5.dp)
                .background(if (sent) LibraryColors.Inverse else Color(0xFF5B6361), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (sent) Icon(LibraryIcons.Check, null, tint = Color.White, modifier = Modifier.size(11.dp))
            else Box(Modifier.size(6.dp).background(Color.White, RoundedCornerShape(1.dp)))
        }
    }
}

/** The room round the capsule for its shadow and glow while it fades (dp). */
private const val FADE_ROOM_DP = 24f

/** How the capsule is drawn for the finger now: how near and on which half it is, and where Push's circle goes (dp). */
private data class PillDrag(
    val leftNear: Float = 0f, val rightNear: Float = 0f, val leftOn: Boolean = false, val rightOn: Boolean = false,
    val travel: Float = 0f, val sliding: Boolean = false, val urgent: Boolean = false,
)

/**
 * Push beside their pill once they stopped (2026-12-22, hen chose B of docs/screens/mocks/pill-push): the chat's own Push
 * with its camera and lock halves (TwoHalves; the shared PushHalves, PushGesture, MuteGesture), smaller. Held it talks to
 * them, let go it sends, a tap sends nothing; let go on a half, hands-free voice or video goes on from here
 * ([FloatingPush.run]): the teal microphone, a tap stops, the camera half switches my camera. [holding]: a finger holds
 * it, [since]: since when my answer goes out (null: not yet), its time under Push; [voice] my voice's level, its glow.
 */
@Composable
internal fun ChipPush(chat: String, look: CallLook, floating: FloatingPush, leaving: Boolean, holding: Boolean, since: Long?, voice: Float, onHolding: (Boolean) -> Unit) {
    val at by rememberUpdatedState(floating)
    val tellHolding by rememberUpdatedState(onHolding)
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val gesture = remember { PushGesture(PushHalves.PUSH) }
    val mute = remember { PushHalves.mute() }
    val dx = remember { floatArrayOf(0f) }
    var drag by remember { mutableStateOf(PillDrag()) }
    var travelPx by remember { mutableFloatStateOf(0f) }
    // Leaving ([leaving]), it stays as it was: no coral Push flashing up as my stopped hands-free goes.
    val was = remember { arrayOf<Pair<Boolean, MuteGesture.Target?>>(floating.run to floating.mute) }
    if (!leaving) was[0] = floating.run to floating.mute
    val (run, mutes) = was[0]
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    fun cameraAllowed() = context.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
    fun drawn() {
        val held = gesture.phase == PushGesture.Phase.HELD
        val muting = mute.held && mute.target != null
        if (!held && !muting) { dx[0] = 0f; drag = PillDrag(); return }
        val leftOn = if (held) gesture.onLock else mute.onTarget
        val rightOn = held && gesture.onTarget
        drag = PillDrag(
            leftNear = PushHalves.near(if (held) gesture.lift else (-dx[0]).coerceAtLeast(0f), leftOn),
            rightNear = if (held) PushHalves.near(gesture.side, rightOn) else 0f,
            leftOn = leftOn, rightOn = rightOn,
            travel = PushHalves.travel(dx[0], PushHalves.centre(PillPush.PUSH_DP), left = true, right = held, docked = leftOn || rightOn),
            sliding = true, urgent = held && gesture.urgent,
        )
    }
    fun follow(steps: List<PushGesture.Step>) {
        for (step in steps) when (step) {
            PushGesture.Step.Down -> { tellHolding(true); at.onHold(chat, true, false) }
            PushGesture.Step.Target, PushGesture.Step.LockTarget -> haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            PushGesture.Step.Leave -> haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            is PushGesture.Step.Warm -> at.onWarm(chat, step.on)
            PushGesture.Step.AskCamera -> {
                gesture.reset()
                tellHolding(false)
                at.onHold(chat, false, true)
                at.onAskCamera(chat)
            }
            is PushGesture.Step.Lock -> { tellHolding(false); at.onLock(chat, step.kind) }
            is PushGesture.Step.Up -> { tellHolding(false); at.onHold(chat, false, !step.tap) }
            // Only on a floating bar's edge.
            is PushGesture.Step.Swipe, is PushGesture.Step.SwipeEnd -> Unit
        }
        drawn()
    }
    fun followMute(steps: List<MuteGesture.Step>) {
        for (step in steps) when (step) {
            MuteGesture.Step.Stop -> at.onStop(chat)
            MuteGesture.Step.Light -> haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            MuteGesture.Step.Leave -> haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            is MuteGesture.Step.Camera -> at.onCamera(chat, step.on)
            is MuteGesture.Step.Warm -> at.onWarm(chat, step.on)
            MuteGesture.Step.AskCamera -> { mute.reset(); at.onWarm(chat, false); at.onAskCamera(chat) }
        }
        drawn()
    }
    LaunchedEffect(floating.cantHear) { follow(gesture.hearing(floating.cantHear)) }
    LaunchedEffect(floating.mute) { followMute(mute.offers(floating.mute)) }
    // The screen goes off under the finger: a held press is let go, never hands-free; a slide changes nothing.
    if (holding || drag.sliding) DisposableEffect(Unit) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, i: android.content.Intent) {
                follow(gesture.lost())
                followMute(mute.lost())
            }
        }
        context.registerReceiver(receiver, android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF))
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    val glow by animateFloatAsState(if (holding) 0.35f + 0.65f * voice.coerceIn(0f, 1f) else 0f, tween(120), label = "answer glow")
    val label = stringResource(R.string.talk_button)
    // The finger is read on Push's own still place; only what is drawn travels with it (as the chat's Push).
    val moving = Modifier.graphicsLayer { translationX = travelPx }
    val push: @Composable () -> Unit = {
        key(run) {
            if (run) Box(
                Modifier.size(PillPush.PUSH_DP.dp).pushGesture(
                    onDown = { _ -> followMute(mute.down(at.mute, cameraAllowed())) },
                    onMove = { x, y, _ -> mute.camera(cameraAllowed()); dx[0] = x; followMute(mute.move(x, y)) },
                    onUp = { _ -> followMute(mute.up()) },
                    onCancel = { _ -> followMute(mute.cancel()) },
                ),
            ) { StopSending(PillPush.PUSH_DP.dp, { at.onStop(chat) }, moving) }
            else {
                val red = if (drag.urgent) LibraryColors.Error else CORAL
                Box(
                    Modifier.size(PillPush.PUSH_DP.dp).testTag("call-chip-push")
                        .semantics { contentDescription = label; role = Role.Button }
                        .pushGesture(
                            onDown = { t -> follow(gesture.down(t, at.cantHear, cameraAllowed())) },
                            onMove = { x, y, t -> gesture.camera(cameraAllowed()); dx[0] = x; follow(gesture.move(x, y, t)) },
                            onUp = { t -> follow(gesture.up(t)) },
                            onCancel = { t -> follow(gesture.cancel(t)) },
                        ),
                ) {
                    Box(
                        Modifier.fillMaxSize().then(moving).drawBehind {
                            if (glow > 0f) drawCircle(red.copy(alpha = 0.4f), radius = size.minDimension / 2 + 6.dp.toPx() * glow)
                        }.shadow(6.dp, CircleShape).background(red, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(if (drag.urgent) LibraryIcons.Bell else LibraryIcons.Mic, null, tint = Color.White, modifier = Modifier.size((PillPush.PUSH_DP * 0.42f).dp)) }
                }
            }
        }
    }
    Box(
        // Faded as one picture, with room round it: cut to the capsule its shadow and glow end in a straight edge, and
        // faded piece by piece (ModulateAlpha) the shadow stays behind as a smudge.
        Modifier.at(look).wrapContentSize(Alignment.Center, unbounded = true)
            .size((PillPush.WIDTH_DP + 2 * FADE_ROOM_DP).dp, (PillPush.PUSH_DP + 2 * FADE_ROOM_DP).dp)
            .graphicsLayer {
                alpha = look.alpha
                val k = look.w / PillPush.WIDTH_DP
                scaleX = k
                scaleY = k
            },
        contentAlignment = Alignment.Center,
    ) {
        // The camera is on the left and the lock on the right in either language.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.wrapContentSize(Alignment.Center, unbounded = true)) {
                TwoHalves(
                    PillPush.PUSH_DP.dp, PushHalves.of(run, mutes, silenced = false, cantHear = floating.cantHear),
                    drag.leftNear, drag.rightNear, drag.leftOn, drag.rightOn, drag.travel, drag.sliding,
                    moved = { travelPx = it },
                    push = push,
                    camera = { on -> if (on && !cameraAllowed()) at.onAskCamera(chat) else at.onCamera(chat, on) },
                    // The pill is at the screen's top: no room over it. From the capsule's outer end back over
                    // the screen, clear of its edge.
                    hintUnder = if (rtl) Alignment.BottomStart else Alignment.BottomEnd,
                )
            }
        }
    }
    if (holding && since != null && since > 0L) {
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(since) { while (true) { now = System.currentTimeMillis(); delay(250) } }
        Box(
            Modifier.offset(look.x.dp, (look.y + look.h + 5f).dp).size(look.w.dp, 20.dp)
                .wrapContentSize(Alignment.Center, unbounded = true),
        ) {
            Text(
                com.chencohen.ptt.util.Elapsed.clock(((now - since) / 1000).coerceAtLeast(0L)), color = Color.White, style = LibraryType.Small,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
                modifier = Modifier.background(CORAL, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 1.dp).testTag("call-chip-time"),
            )
        }
    }
}

private val CORAL = Color(0xFFE9504F)
