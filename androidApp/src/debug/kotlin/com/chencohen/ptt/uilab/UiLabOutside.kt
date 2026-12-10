package com.chencohen.ptt.uilab

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chencohen.ptt.talk.live.CallCard
import com.chencohen.ptt.talk.live.FaceBar
import com.chencohen.ptt.ui.live.FaceBarCapsule
import com.chencohen.ptt.talk.live.CallCard.Way
import com.chencohen.ptt.ui.contacts.HangUpDisc
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType

/**
 * Outside the app (2026-12-08, hen: "show also how floating window outside the app"): a pretend phone home screen, and
 * over it Talk's floating window as the real one places it: the same call at the top centre just under the status bar
 * (CallLayer, with its screen's line there), and the floating bar (talk.md "The floating bar": solid #191D1C, Chat at
 * its start, Push at its end; Hang up beside while I'm in the call) on its dock, the bottom edge by default
 * (FloatDock's DEFAULT) or upright on the side.
 */
@Composable
fun PretendOutside(state: LabState, plan: CallCard.Plan, hangUp: (() -> Unit)?) {
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2B4C7E), Color(0xFF6A3E7C), Color(0xFFC2795B)))),
    ) {
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        // The launcher: a clock, a grid of apps, a dock.
        Column(Modifier.fillMaxSize().padding(top = top + 96.dp, start = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("23:45", color = Color.White, fontSize = 56.sp, fontWeight = FontWeight.Light)
            Text("Tuesday, 8 December", color = Color.White.copy(alpha = 0.85f), style = LibraryType.Body)
            Spacer(Modifier.height(40.dp))
            val apps = listOf("Maps" to 0xFF3B8E5A, "Photos" to 0xFFD9534F, "Mail" to 0xFF2F6FD6, "Music" to 0xFFE08A1E,
                "Notes" to 0xFFE9C46A, "Clock" to 0xFF444A55, "Files" to 0xFF5B7BD5, "Camera" to 0xFF6D6D6D)
            apps.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    row.forEach { (name, c) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(Color(c)), contentAlignment = Alignment.Center) {
                                Text(name.first().toString(), color = Color.White, style = LibraryType.PageTitle)
                            }
                            Text(name, color = Color.White, style = LibraryType.Tiny, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
        FloatingBar(state, plan, hangUp, maxWidth.value, maxHeight.value, top.value)
    }
}

/**
 * The floating bar as one round face (FaceBar, mock B3): the chat's face is Push, "···" opens Silence, Chat and Hang
 * up. On the side it rests mid-height on the end edge, at the bottom over the navigation bar, at the top in the centre;
 * there, with a call on, it is a row under the call (Push's face, Silence, Chat, Hang up), as one capsule with it.
 */
@Composable
private fun FloatingBar(state: LabState, plan: CallCard.Plan, hangUp: (() -> Unit)?, w: Float, h: Float, statusBar: Float) {
    val ms = if (state.slow) 1200 else 300
    val me = state.person(LabState.ME)
    val mineFree = me.way == Way.VOICE || me.way == Way.VIDEO
    val now = System.currentTimeMillis()
    @Suppress("UNUSED_VARIABLE") val tick = state.menuTick
    // A voice coming in: someone else in the chat holding Push (a call's voices keep it out as the call).
    val incoming = state.chatPeople.any { !it.mine && it.way == Way.PUSH }
    androidx.compose.runtime.LaunchedEffect(incoming) {
        state.faceMenu.voice(incoming, System.currentTimeMillis())
        state.menuTick++
    }
    val call = plan.call
    val menuOut = state.faceMenu.shown(now, call)
    androidx.compose.runtime.LaunchedEffect(state.menuTick, incoming, call) {
        val wait = state.faceMenu.nextLook(System.currentTimeMillis()) ?: return@LaunchedEffect
        kotlinx.coroutines.delay(wait)
        state.menuTick++
    }
    val edge = when (state.barDock) {
        LabDock.SIDE -> com.chencohen.ptt.talk.live.DockEdge.RIGHT
        LabDock.BOTTOM -> com.chencohen.ptt.talk.live.DockEdge.BOTTOM
        LabDock.TOP -> com.chencohen.ptt.talk.live.DockEdge.TOP
    }
    // The face's own place on the screen (its centre): it stays there whatever the menu does.
    val shell = state.lastPlaced?.shell
    // At the top, whatever the call draws there (a call, a push's pill, someone alone hands-free): the bar is the row
    // under it, one capsule with it; nothing drawn there: the face and "···" alone in the top centre.
    val placed = state.lastPlaced
    val drawn = listOfNotNull(shell, placed?.clock) + placed?.pushers?.values.orEmpty()
    val atTopUnderCall = edge == com.chencohen.ptt.talk.live.DockEdge.TOP && drawn.isNotEmpty()
    val faceX = when (edge) {
        com.chencohen.ptt.talk.live.DockEdge.RIGHT -> w - 6f - FaceBar.PAD_DP - FaceBar.FACE_DP / 2
        else -> w / 2
    }
    val faceY = when (edge) {
        com.chencohen.ptt.talk.live.DockEdge.RIGHT -> h * 0.45f
        com.chencohen.ptt.talk.live.DockEdge.BOTTOM -> h - 24f - FaceBar.MORE_H_DP - FaceBar.GAP_DP - FaceBar.PAD_DP - FaceBar.FACE_DP / 2
        else -> statusBar + 4f + FaceBar.PAD_DP + FaceBar.FACE_DP / 2
    }
    val grow = FaceBar.grow(edge, faceY, h)
    val look = FaceBar.look(
        handsFree = mineFree, call = call && mineFree, cantHear = false, silenced = state.silenced,
        menu = menuOut, grow = grow, hangUp = hangUp != null,
    )
    val chatFace: @Composable () -> Unit = {
        val dana = state.person("dana")
        Box(Modifier.fillMaxSize().background(if (state.group) Color(0xFF3A6EA5) else hueOf(dana)), contentAlignment = Alignment.Center) {
            Text(if (state.group) "F" else "D", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
    }
    val faceGesture = Modifier.labPush(state)
    val more: () -> Unit = { state.faceMenu.tapMore(state.faceMenu.shown(System.currentTimeMillis(), call)); state.menuTick++; Unit }
    val silence: () -> Unit = { state.silenced = !state.silenced; state.faceMenu.tapElsewhere(); state.menuTick++; Unit }
    val chat: () -> Unit = { state.faceMenu.tapElsewhere(); state.menuTick++; state.screen = LabScreen.CALL_CHAT; Unit }
    val hang: () -> Unit = { hangUp?.invoke(); state.faceMenu.tapElsewhere(); state.menuTick++; Unit }
    // A tap anywhere else folds the menu.
    if (menuOut && !call) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { state.faceMenu.tapElsewhere(); state.menuTick++ } })
    }
    if (atTopUnderCall) {
        // Under the call's pill or card: one row, Push's face first, as one capsule with the call.
        // Under the call and its time chip where it hangs below the card.
        val y = drawn.maxOf { it.y + it.h } + 6f
        Box(Modifier.fillMaxWidth().offset(y = y.dp), contentAlignment = Alignment.TopCenter) {
            FaceBarRow(look, chatFace, faceGesture, silence, chat, hang, ms, Modifier)
        }
        return
    }
    val spec = tween<Float>(ms, easing = FastOutSlowInEasing)
    val open by animateFloatAsState(if (menuOut) 1f else 0f, spec, label = "menu")
    // The capsule's top left: the face fixed, the capsule growing away from it.
    val left = faceX - FaceBar.PAD_DP - FaceBar.FACE_DP / 2
    val topY = when (grow) {
        FaceBar.Grow.UP -> faceY - FaceBar.PAD_DP - FaceBar.FACE_DP / 2 - FaceBar.MENU_DP * open
        else -> faceY - FaceBar.PAD_DP - FaceBar.FACE_DP / 2
    }
    // At the top the folded capsule (face and "···") is centred; opened, its row grows down and to the end.
    val x = if (grow == FaceBar.Grow.ROW) (w - (FaceBar.PAD_DP * 2 + FaceBar.FACE_DP + FaceBar.GAP_DP + FaceBar.MORE_W_DP)) / 2 else left
    FaceBarCapsule(look, chatFace, faceGesture, more, silence, chat, hang, ms, Modifier.offset(x.dp, topY.dp).testTag("lab-floating-bar"))
}

/** At the top with a call: Push's face and the menu in one row under the call. */
@Composable
private fun FaceBarRow(
    look: FaceBar.Look, face: @Composable () -> Unit, gesture: Modifier, silence: () -> Unit, chat: () -> Unit, hang: () -> Unit, ms: Int, modifier: Modifier,
) {
    com.chencohen.ptt.ui.live.FaceBarUnderCall(look, face, gesture, silence, chat, hang, ms, modifier.testTag("lab-floating-bar"))
}
