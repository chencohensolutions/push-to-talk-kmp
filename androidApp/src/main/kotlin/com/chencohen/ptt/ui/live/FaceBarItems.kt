package com.chencohen.ptt.ui.live

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chencohen.ptt.talk.live.FaceBar
import com.chencohen.ptt.ui.style.LibraryIcons

/** The floating bar's own colours (mock B3): its capsule, its buttons, Hang up's, the badges'. */
object FaceBarColors {
    val Capsule = Color(0xFF1B2422)
    val Button = Color(0xFF2A3432)
    val OnButton = Color(0xFFDFE6E4)
    val Hang = Color(0xFF3A1F1F)
    val OnHang = Color(0xFFFF8A80)
    val Coral = Color(0xFFE9504F)
    val Teal = Color(0xFF2FA79E)
    val Quiet = Color(0xFF5A6563)
    val Amber = Color(0xFFF2B84B)
    val OnAmber = Color(0xFF17201F)
}

/**
 * The floating bar as one round face (FaceBar; docs/screens/notifications.md, "The floating bar"): the face is Push
 * ([faceGesture] carries Push's own gesture, [faceTap] what a short tap does), "···" under it (beside it at the top)
 * opens the menu (Silence, Chat, Hang up), which grows away from the face so the face never moves. Drawn alike by the
 * UI lab and the floating window. [ms]: the one move's length (300, or slowed by the lab).
 */
@Composable
fun FaceBarCapsule(
    look: FaceBar.Look,
    face: @Composable () -> Unit,
    faceGesture: Modifier,
    onMore: () -> Unit,
    onSilence: () -> Unit,
    onChat: () -> Unit,
    onHangUp: () -> Unit,
    ms: Int = 300,
    modifier: Modifier = Modifier,
) {
    val spec = tween<Float>(ms, easing = FastOutSlowInEasing)
    val open by animateFloatAsState(if (look.menu) 1f else 0f, spec, label = "face bar menu")
    val shape = RoundedCornerShape(40.dp)
    val items: @Composable (Boolean) -> Unit = { reversed ->
        val list = FaceBar.Item.entries.let { if (reversed) it.reversed() else it }
        for (item in list) {
            MenuItem(item, look, open, onSilence, onChat, onHangUp)
        }
    }
    val faceView: @Composable () -> Unit = { Face(look, face, faceGesture, ms) }
    // "···" only while folded: the open menu takes its place (2026-12-10, hen: "remove the menu button when expanded").
    val more: @Composable () -> Unit = { More(1f - open, onMore) }
    Box(modifier.shadow(12.dp, shape).clip(shape).background(FaceBarColors.Capsule).testTag("face-bar")) {
        when (look.grow) {
            FaceBar.Grow.ROW -> Column(
                Modifier.padding(FaceBar.PAD_DP.dp),
                // The face keeps its place: the row grows down and toward the end.
                horizontalAlignment = Alignment.Start,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FaceBar.GAP_DP.dp)) {
                    faceView()
                    More(1f, onMore)
                }
                if (open > 0.01f) {
                    Row(
                        Modifier.padding(top = (FaceBar.GAP_DP * open).dp).size(width = (FaceBar.MENU_DP).dp, height = ((FaceBar.ITEM_DP) * open).dp),
                        horizontalArrangement = Arrangement.spacedBy(FaceBar.GAP_DP.dp, Alignment.CenterHorizontally),
                    ) { items(false) }
                }
            }
            FaceBar.Grow.DOWN -> Column(
                Modifier.padding(FaceBar.PAD_DP.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy((FaceBar.GAP_DP * open).dp),
            ) {
                faceView()
                if (open > 0.01f) items(false)
                if (open < 0.99f) more()
            }
            FaceBar.Grow.UP -> Column(
                Modifier.padding(FaceBar.PAD_DP.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy((FaceBar.GAP_DP * open).dp),
            ) {
                if (open > 0.01f) items(true)
                faceView()
                if (open < 0.99f) more()
            }
        }
    }
}

/** The face: Push. Its ring (coral, teal in a call, grey dashed when nobody can hear) and its corner badge. */
@Composable
private fun Face(look: FaceBar.Look, face: @Composable () -> Unit, gesture: Modifier, ms: Int, d: Float = FaceBar.FACE_DP) {
    val ring by animateColorAsState(
        when (look.ring) {
            FaceBar.Ring.REST -> FaceBarColors.Coral
            FaceBar.Ring.CALL -> FaceBarColors.Teal
            FaceBar.Ring.QUIET -> FaceBarColors.Quiet
        },
        tween(ms), label = "face ring",
    )
    val dim by animateFloatAsState(if (look.dim) 0.6f else 1f, tween(ms), label = "face dim")
    val dashed = look.ring == FaceBar.Ring.QUIET && !look.dim
    Box(Modifier.size(d.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(d.dp).drawBehind {
                val w = 3.dp.toPx()
                drawCircle(
                    if (look.dim) FaceBarColors.Quiet else ring, radius = size.minDimension / 2 - w / 2, center = Offset(size.width / 2, size.height / 2),
                    style = Stroke(w, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null),
                )
            },
        )
        Box(
            Modifier.size((d - 8).dp).graphicsLayer { alpha = dim }.clip(CircleShape).then(gesture).testTag("face-bar-face"),
            contentAlignment = Alignment.Center,
        ) { face() }
        val (fill, icon, ink) = when (look.badge) {
            FaceBar.Badge.MIC -> Triple(if (look.ring == FaceBar.Ring.QUIET) FaceBarColors.Quiet else FaceBarColors.Coral, LibraryIcons.Mic, Color.White)
            FaceBar.Badge.MIC_LIVE -> Triple(FaceBarColors.Teal, LibraryIcons.Mic, Color.White)
            FaceBar.Badge.SILENCED -> Triple(FaceBarColors.Amber, LibraryIcons.BellOff, FaceBarColors.OnAmber)
        }
        Box(
            Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).size(24.dp).background(FaceBarColors.Capsule, CircleShape).padding(2.dp)
                .background(fill, CircleShape).testTag("face-bar-badge-${look.badge.name.lowercase()}"),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = ink, modifier = Modifier.size(13.dp)) }
    }
}

/** "···": opens the menu, and fades as the menu takes its place. */
@Composable
private fun More(shown: Float, onMore: () -> Unit) {
    Box(
        Modifier.graphicsLayer { alpha = shown }.size(FaceBar.MORE_W_DP.dp, FaceBar.MORE_H_DP.dp).clip(RoundedCornerShape(11.dp))
            .background(FaceBarColors.Button)
            .clickable(role = Role.Button, onClickLabel = "Menu", onClick = onMore)
            .semantics { contentDescription = "Menu" }
            .testTag("face-bar-more"),
        contentAlignment = Alignment.Center,
    ) { Text("···", color = FaceBarColors.OnButton, fontSize = 15.sp, letterSpacing = 1.sp) }
}

@Composable
private fun MenuItem(item: FaceBar.Item, look: FaceBar.Look, open: Float, onSilence: () -> Unit, onChat: () -> Unit, onHangUp: () -> Unit) {
    val silenced = look.badge == FaceBar.Badge.SILENCED
    val (icon: ImageVector, label: String, tag: String) = when (item) {
        FaceBar.Item.SILENCE -> Triple(LibraryIcons.BellOff, if (silenced) "Sound on" else "Silence", "face-bar-silence")
        FaceBar.Item.CHAT -> Triple(LibraryIcons.Chat, "Chat", "face-bar-chat")
        FaceBar.Item.HANG_UP -> Triple(LibraryIcons.Call, "Hang up", "face-bar-hangup")
    }
    val hang = item == FaceBar.Item.HANG_UP
    val faint = hang && !look.hangUp
    val fill = when {
        hang -> FaceBarColors.Hang
        item == FaceBar.Item.SILENCE && silenced -> FaceBarColors.Amber
        else -> FaceBarColors.Button
    }
    val ink = when {
        hang -> FaceBarColors.OnHang
        item == FaceBar.Item.SILENCE && silenced -> FaceBarColors.OnAmber
        else -> FaceBarColors.OnButton
    }
    Box(
        Modifier.size((FaceBar.ITEM_DP * open).dp).graphicsLayer { alpha = open * if (faint) 0.35f else 1f }.clip(CircleShape).background(fill)
            .clickable(enabled = open > 0.9f && !faint, role = Role.Button, onClickLabel = label) {
                when (item) {
                    FaceBar.Item.SILENCE -> onSilence()
                    FaceBar.Item.CHAT -> onChat()
                    FaceBar.Item.HANG_UP -> onHangUp()
                }
            }
            .semantics { contentDescription = label }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        if (hang) androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.chencohen.ptt.R.drawable.ic_call_end), null, Modifier.size(22.dp))
        else Icon(icon, null, tint = ink, modifier = Modifier.size(21.dp))
    }
}

/**
 * Docked at the top (mock B3 "At the top", 2026-12-10, hen: "isn't it supposed to be merged?"): one capsule holding
 * the call and the bar, placed by the shared MergedCard (face bar mode): her face (Push) on the screen's middle, the
 * call's other faces ([calls], each its face and ring colour) and its [time] after it, "⋮" last; the menu a row under
 * her face; the videos ([hers], [mine]) above. The capsule hugs what it holds and grows round a face that never moves,
 * in one [ms] move. [middle] and [top] (dp) are the screen's middle and the capsule's top.
 */
@Composable
fun FaceBarMergedTop(
    target: com.chencohen.ptt.talk.live.MergedLayout,
    middle: Float,
    top: Float,
    look: FaceBar.Look,
    face: @Composable () -> Unit,
    faceGesture: Modifier,
    calls: List<Pair<Color, @Composable () -> Unit>>,
    time: String?,
    hers: @Composable () -> Unit,
    mine: @Composable () -> Unit,
    onMore: () -> Unit,
    onSilence: () -> Unit,
    onChat: () -> Unit,
    onHangUp: () -> Unit,
    ms: Int = 300,
    tag: String = "face-bar-top",
    lift: Pair<Float, Float>? = null,
    cardGesture: Modifier = Modifier,
) {
    val f = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(1f) }
    val ends = androidx.compose.runtime.remember { arrayOf(target, target) }
    androidx.compose.runtime.LaunchedEffect(target) {
        if (ends[1] == target) return@LaunchedEffect
        ends[0] = com.chencohen.ptt.talk.live.MergedLayout.between(ends[0], ends[1], f.value)
        ends[1] = target
        f.snapTo(0f)
        f.animateTo(1f, tween(ms, easing = FastOutSlowInEasing))
    }
    val l = com.chencohen.ptt.talk.live.MergedLayout.between(ends[0], ends[1], f.value)
    val lx = lift?.first ?: 0f
    val ly = lift?.second ?: 0f
    fun Modifier.at(r: com.chencohen.ptt.talk.live.MRect): Modifier = this.offset((middle + lx + r.x).dp, (top + ly + r.y).dp).size(r.w.dp, r.h.dp)
    val card = RoundedCornerShape(l.card.radius.dp)
    Box(Modifier.at(l.card).shadow(12.dp, card).clip(card).background(FaceBarColors.Capsule).then(cardGesture).testTag(tag))
    for ((r, content) in listOf(l.videoHers to hers, l.videoMine to mine)) {
        if (r.alpha <= 0f) continue
        Box(Modifier.at(r).graphicsLayer { alpha = r.alpha }.clip(RoundedCornerShape(r.radius.dp))) { content() }
    }
    Box(Modifier.at(l.face), contentAlignment = Alignment.Center) { Face(look, face, faceGesture, ms, d = l.face.w) }
    l.callFaces.forEachIndexed { k, r ->
        val (ring, content) = calls.getOrNull(k) ?: return@forEachIndexed
        Box(
            Modifier.at(r).graphicsLayer { alpha = r.alpha }.background(ring, CircleShape).padding(2.dp).clip(CircleShape).testTag("face-bar-call-face-$k"),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
    if (time != null && l.timer.alpha > 0f) {
        Box(
            Modifier.at(l.timer).graphicsLayer { alpha = l.timer.alpha }.background(Color(0xB8000000), RoundedCornerShape(11.dp)).testTag("face-bar-time"),
            contentAlignment = Alignment.Center,
        ) { Text(time, color = Color.White, fontSize = 13.sp) }
    }
    if (l.more.alpha > 0f) {
        Box(
            Modifier.at(l.more).graphicsLayer { alpha = l.more.alpha }.clip(RoundedCornerShape(11.dp)).background(FaceBarColors.Button)
                .clickable(role = Role.Button, onClickLabel = "Menu", onClick = onMore)
                .semantics { contentDescription = "Menu" }
                .testTag("face-bar-more"),
            contentAlignment = Alignment.Center,
        ) { Text("⋮", color = FaceBarColors.OnButton, fontSize = 17.sp) }
    }
    for ((item, r) in listOf(FaceBar.Item.SILENCE to l.silence, FaceBar.Item.CHAT to l.chatButton, FaceBar.Item.HANG_UP to l.hang)) {
        Box(Modifier.at(r), contentAlignment = Alignment.Center) { MenuItem(item, look, l.menu, onSilence, onChat, onHangUp) }
    }
}
