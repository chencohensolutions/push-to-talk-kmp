package com.chencohen.ptt.uilab

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.talk.live.CallCard.Way
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons

/** How far a held Push slides to its targets, as the real gesture's (PushGesture: 72 dp). */
private const val TARGET_DP = 72f

/** My pretend voice level, for the live button's breathing ring (rememberVoices). */
val LocalLabVoice = androidx.compose.runtime.compositionLocalOf { 0f }

/**
 * The pretend Push, the chat's and the floating bar's, as the real one behaves (talk.md, PushGesture):
 * - held: my push (voice), let go: it ends;
 * - held and slid sideways onto the teal microphone ([TARGET_DP] toward the start), let go: hands-free voice;
 *   slid up onto the camera: hands-free video;
 * - while I'm hands-free it is the calm teal live button (2026-12-08, hen chose "Teal microphone that stops": "I don't
 *   like the stop red button, it is alarming"): a white microphone, a soft ring breathing with my voice; a tap takes
 *   me out of hands-free (I leave the call, it goes on for the others while two are still hands-free; the time runs
 *   on), and it cross-fades back to Push. No red but Hang up, the separate button that ends the call.
 */
@Composable
fun LabPushButton(state: LabState, size: Dp, tag: String) {
    val me = state.person(LabState.ME)
    val free = me.way == Way.VOICE || me.way == Way.VIDEO
    val held = me.way == Way.PUSH
    val drag = state.pushDrag
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        // The slide targets while Push is held.
        val shown by animateFloatAsState(if (held && drag != null) 1f else 0f, tween(200), label = "targets")
        if (shown > 0.01f) {
            val side = (drag?.let { -it.first / TARGET_DP } ?: 0f).coerceIn(0f, 1f)
            val up = (drag?.let { -it.second / TARGET_DP } ?: 0f).coerceIn(0f, 1f)
            Target(LibraryIcons.Mic, Modifier.offset(x = (-TARGET_DP).dp), shown, side >= 1f)
            Target(LibraryIcons.Video, Modifier.offset(y = (-TARGET_DP).dp), shown, up >= 1f)
        }
        // Push and the live button are one button: colour and icon cross-fade in 300 ms.
        val fill by androidx.compose.animation.animateColorAsState(if (free) LibraryColors.Accent else LibraryColors.Inverse, tween(300), label = "push colour")
        val live by animateFloatAsState(if (free) 1f else 0f, tween(300), label = "live")
        val voice by animateFloatAsState(if (free) LocalLabVoice.current else 0f, tween(180), label = "my voice")
        if (live > 0.01f) {
            // The soft ring that breathes with my voice.
            Box(
                Modifier.size(size).graphicsLayer { val k = 1.06f + 0.18f * voice; scaleX = k; scaleY = k; alpha = live * (0.25f + 0.35f * voice) }
                    .background(LibraryColors.Accent, CircleShape),
            )
        }
        Box(
            Modifier.size(size).shadow(if (held) 10.dp else 4.dp, CircleShape).clip(CircleShape)
                .background(fill).testTag(tag)
                .labPush(state),
            contentAlignment = Alignment.Center,
        ) {
            Icon(LibraryIcons.Mic, if (free) "Stop sending" else "Push", tint = Color.White, modifier = Modifier.size(size * 0.45f))
        }
    }
}

@Composable
private fun Target(icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, shown: Float, on: Boolean) {
    Box(
        modifier.size(44.dp).graphicsLayer { alpha = shown; scaleX = 0.7f + 0.3f * shown; scaleY = scaleX }
            .shadow(4.dp, CircleShape).clip(CircleShape).background(if (on) LibraryColors.Accent else LibraryColors.Raised),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (on) Color.White else LibraryColors.Accent, modifier = Modifier.size(22.dp)) }
}

/** Push's gesture in the lab (hold to talk, slide to hands-free or video; a tap stops my hands-free): for any face. */
fun Modifier.labPush(state: LabState): Modifier = composed {
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        // The face's own touch: the bar's long press to move leaves it to Push (labMove).
                        state.faceDownAt = down.uptimeMillis
                        val way = state.person(LabState.ME).way
                        if (way == Way.VOICE || way == Way.VIDEO) {
                            if (waitForUpOrCancellation() != null) state.set(LabState.ME, Way.OFF)
                            return@awaitEachGesture
                        }
                        if (way != Way.OFF) return@awaitEachGesture
                        state.set(LabState.ME, Way.PUSH)
                        var dx = 0f
                        var dy = 0f
                        state.pushDrag = 0f to 0f
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            dx = (change.position.x - down.position.x) / density
                            dy = (change.position.y - down.position.y) / density
                            state.pushDrag = dx to dy
                            if (!change.pressed) break
                        }
                        state.pushDrag = null
                        state.set(
                            LabState.ME,
                            when {
                                dy <= -TARGET_DP -> Way.VIDEO
                                dx <= -TARGET_DP -> Way.VOICE
                                else -> Way.OFF
                            },
                        )
                    }
                }
}
