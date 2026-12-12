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
    onClose: () -> Unit = {},
) {
    val spec = tween<Float>(ms, easing = FastOutSlowInEasing)
    val open by animateFloatAsState(if (look.menu) 1f else 0f, spec, label = "face bar menu")
    val shape = RoundedCornerShape(percent = 50)
    val items: @Composable (Boolean) -> Unit = { reversed ->
        // At the top the row keeps its three; on an edge Close ends the menu, past a hairline (2026-12-12).
        val all = if (look.grow == FaceBar.Grow.ROW) FaceBar.TOP_ITEMS else FaceBar.Item.entries
        val list = all.let { if (reversed) it.reversed() else it }
        for (item in list) {
            if (item == FaceBar.Item.CLOSE) CloseHairline(open, look.grow == FaceBar.Grow.ROW)
            MenuItem(item, look, open, onSilence, onChat, onHangUp, onClose)
        }
    }
    val faceView: @Composable () -> Unit = { Face(look, face, faceGesture, ms, badgeLeft = look.grow == FaceBar.Grow.ROW) }
    // The half moon only while folded: the open menu takes its place (2026-12-10, hen: "remove the menu button when
    // expanded"). Its far end is the capsule's, D after the face's centre (FaceBar.Moon).
    val more: @Composable () -> Unit = { MoonAfterFace(1f - open, onMore, horizontal = false) }
    // Not clipped: the face's badge may stand over the round end's edge, as the app's does.
    Box(modifier.shadow(12.dp, shape, clip = false).background(FaceBarColors.Capsule, shape).testTag("face-bar")) {
        when (look.grow) {
            FaceBar.Grow.ROW -> Column(
                Modifier.padding(FaceBar.Moon.G_DP.dp),
                // The face keeps its place: the row grows down and toward the end.
                horizontalAlignment = Alignment.Start,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    faceView()
                    MoonAfterFace(1f - open, onMore, horizontal = true)
                }
                if (open > 0.01f) {
                    Row(
                        Modifier.padding(top = (FaceBar.GAP_DP * open).dp).size(width = (FaceBar.TOP_ITEMS.size * (FaceBar.ITEM_DP + FaceBar.GAP_DP)).dp, height = ((FaceBar.ITEM_DP) * open).dp),
                        horizontalArrangement = Arrangement.spacedBy(FaceBar.GAP_DP.dp, Alignment.CenterHorizontally),
                    ) { items(false) }
                }
            }
            FaceBar.Grow.DOWN -> Column(
                Modifier.padding(FaceBar.Moon.G_DP.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy((FaceBar.GAP_DP * open).dp),
            ) {
                faceView()
                if (open > 0.01f) items(false)
                if (open < 0.99f) more()
            }
            FaceBar.Grow.UP -> Column(
                Modifier.padding(FaceBar.Moon.G_DP.dp),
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
private fun Face(look: FaceBar.Look, face: @Composable () -> Unit, gesture: Modifier, ms: Int, d: Float = FaceBar.FACE_DP, badgeLeft: Boolean = false) {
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
            // On the face's far side from the half moon, never over it.
            Modifier.align(if (badgeLeft) Alignment.TopStart else Alignment.TopEnd).offset(if (badgeLeft) (-3).dp else 3.dp, (-3).dp).size(24.dp).background(FaceBarColors.Capsule, CircleShape).padding(2.dp)
                .background(fill, CircleShape).testTag("face-bar-badge-${look.badge.name.lowercase()}"),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = ink, modifier = Modifier.size(13.dp)) }
    }
}

/**
 * The half moon after the face (FaceBar.Moon): a box [FaceBar.Moon.D_DP] long after the face, the moon drawn round the
 * capsule's far end beyond it. It fades as the menu takes its place. Its touch is the box: the face's circle stays Push.
 */
@Composable
private fun MoonAfterFace(shown: Float, onMore: () -> Unit, horizontal: Boolean) {
    if (shown <= 0.01f) return
    val r = FaceBar.FACE_DP / 2
    val along = FaceBar.Moon.D_DP
    Box(
        (if (horizontal) Modifier.size(along.dp, FaceBar.FACE_DP.dp) else Modifier.size(FaceBar.FACE_DP.dp, along.dp))
            .graphicsLayer { alpha = shown }
            .drawBehind {
                // The face's centre is r before the box; the far end's D after the face's.
                val face = if (horizontal) Offset(-r.dp.toPx(), size.height / 2) else Offset(size.width / 2, -r.dp.toPx())
                drawMoon(face, horizontal, r.dp.toPx())
            }
            .clickable(role = Role.Button, onClickLabel = "Menu", onClick = onMore)
            .semantics { contentDescription = "Menu" }
            .testTag("face-bar-more"),
    )
}

/**
 * Draws the half moon (FaceBar.Moon) for a face of outer radius [r] px centred at [face]: its outer edge the circle of
 * r round the far end's centre (D after the face's along the axis, [horizontal] or down), its inner edge the face's
 * circle of r + g, its tips rounded, three dots on its middle arc.
 */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMoon(face: Offset, horizontal: Boolean, r: Float) {
    val g = FaceBar.Moon.G_DP.dp.toPx()
    val tip = FaceBar.Moon.TIP_DP.dp.toPx()
    val d = FaceBar.Moon.D_DP.dp.toPx()
    val far = if (horizontal) Offset(face.x + d, face.y) else Offset(face.x, face.y + d)
    val outer = androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(far, r - tip)) }
    val inner = androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(face, r + g + tip)) }
    val moon = androidx.compose.ui.graphics.Path().apply { op(outer, inner, androidx.compose.ui.graphics.PathOperation.Difference) }
    // Drawn smaller by the tip's radius and stroked round by it: the same outline with its tips rounded.
    drawPath(moon, FaceBarColors.Button)
    drawPath(moon, FaceBarColors.Button, style = Stroke(2 * tip, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    val at = FaceBar.Moon.dotsFromFace(r / density).dp.toPx()
    for (k in -1..1) {
        val a = Math.toRadians((k * FaceBar.Moon.DOT_DEG).toDouble())
        val (dx, dy) = if (horizontal) Math.cos(a) to Math.sin(a) else Math.sin(a) to Math.cos(a)
        drawCircle(FaceBarColors.OnButton, FaceBar.Moon.DOT_DP.dp.toPx() / 2, Offset(face.x + (at * dx).toFloat(), face.y + (at * dy).toFloat()))
    }
}

@Composable
private fun MenuItem(item: FaceBar.Item, look: FaceBar.Look, open: Float, onSilence: () -> Unit, onChat: () -> Unit, onHangUp: () -> Unit, onClose: () -> Unit = {}) {
    val silenced = look.badge == FaceBar.Badge.SILENCED
    val (icon: ImageVector, label: String, tag: String) = when (item) {
        FaceBar.Item.SILENCE -> Triple(LibraryIcons.BellOff, if (silenced) "Sound on" else "Silence", "face-bar-silence")
        FaceBar.Item.CHAT -> Triple(LibraryIcons.Chat, "Chat", "face-bar-chat")
        FaceBar.Item.HANG_UP -> Triple(LibraryIcons.Call, "Hang up", "face-bar-hangup")
        FaceBar.Item.CLOSE -> Triple(LibraryIcons.Close, "Close", "face-bar-close")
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
                    FaceBar.Item.CLOSE -> onClose()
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

/** The hairline before Close: the menu's extra [FaceBar.CLOSE_GAP_DP] (less the column's own gap), a short line in it. */
@Composable
private fun CloseHairline(open: Float, row: Boolean) {
    val long = (FaceBar.CLOSE_GAP_DP * open).dp - (FaceBar.GAP_DP * open).dp
    val size = if (row) Modifier.size(width = long.coerceAtLeast(0.dp), height = 22.dp) else Modifier.size(width = 22.dp, height = long.coerceAtLeast(0.dp))
    Box(size.graphicsLayer { alpha = open }, contentAlignment = Alignment.Center) {
        Box(if (row) Modifier.size(1.dp, 22.dp).background(FaceBarColors.OnButton.copy(alpha = 0.18f)) else Modifier.size(22.dp, 1.dp).background(FaceBarColors.OnButton.copy(alpha = 0.18f)))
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
        // The half moon in the capsule's far end (FaceBar.Moon): the square round the far end's centre, the moon's
        // inner circle D before it. Its touch is the square less that circle (Push's beyond it).
        Box(
            Modifier.at(l.more).graphicsLayer { alpha = l.more.alpha }
                .drawBehind {
                    val r = size.height / 2 - FaceBar.Moon.G_DP.dp.toPx()
                    drawMoon(Offset(size.width / 2 - FaceBar.Moon.D_DP.dp.toPx(), size.height / 2), true, r)
                }
                .clickable(role = Role.Button, onClickLabel = "Menu", onClick = onMore)
                .semantics { contentDescription = "Menu" }
                .testTag("face-bar-more"),
        )
    }
    for ((item, r) in listOf(FaceBar.Item.SILENCE to l.silence, FaceBar.Item.CHAT to l.chatButton, FaceBar.Item.HANG_UP to l.hang)) {
        Box(Modifier.at(r), contentAlignment = Alignment.Center) { MenuItem(item, look, l.menu, onSilence, onChat, onHangUp) }
    }
}
