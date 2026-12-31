package com.chencohen.ptt.ui.location

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.location.BannerFold
import com.chencohen.ptt.location.LocationBanner
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryType
import kotlinx.coroutines.launch

/** Its coming and going, and its folding: one move each. */
private const val MOVE_MS = 300

/** The writing row under the chat, which the keyboard's room leaves there. */
private val WRITING_ROW = 64.dp

/** How far the strip's shadow falls over the chat. */
private val SHADOW = 10.dp

/**
 * A strip of the real map under the chat's header while anyone there shares live (2026-12-31, hen: "show a banner when any
 * of the members is sharing and tap it will open the map to show all members on map", option C; docs/screens/location.md,
 * "The strip under the header"). Everyone on it moves live; a tap opens the map. Pulled up it folds to a line, pulled down
 * it is the strip again. Who is on it and when it folds are the shared logic's (LocationBanner, BannerFold).
 */
@Composable
internal fun LocationBannerStrip(
    /** The keyboard's height where its move goes, in px. */
    keyboard: () -> Int,
    /** A page lies over the chat (a message's, a picture's): no strip there. */
    hidden: Boolean,
) {
    val ui = LocalLocation.current ?: return
    val found by remember(ui) { derivedStateOf { LocationBanner.of(ui.chat, ui.state.value, ui.now) } }
    val banner = found.takeIf { !hidden }
    // Kept while it leaves.
    val last = remember(ui) { arrayOfNulls<LocationBanner>(1) }
    if (banner != null) last[0] = banner
    val shown = remember(ui) { Animatable(if (banner != null) 1f else 0f) }
    LaunchedEffect(ui, banner != null) { shown.animateTo(if (banner != null) 1f else 0f, tween(MOVE_MS)) }
    val gone by remember(ui) { derivedStateOf { shown.value == 0f } }
    val now = last[0]
    if (now == null || (banner == null && gone)) return

    val density = LocalDensity.current
    val window = rememberUpdatedState(LocalWindowInfo.current.containerSize.height)
    val keyboardNow = rememberUpdatedState(keyboard)
    var top by remember { mutableFloatStateOf(0f) }
    // Worked out for the strip at its whole height and the keyboard at its end: the same through their moves.
    val line by remember(ui, density) {
        derivedStateOf {
            val under = keyboardNow.value()
            val chat = with(density) { (window.value - top - under).toDp() } - BannerFold.STRIP.dp - WRITING_ROW
            BannerFold.line(ui.folded.value, keyboard = under > 0, chat = chat.value)
        }
    }
    // 1: the strip, 0: the line.
    val open = remember(ui) { Animatable(if (line) 0f else 1f) }
    LaunchedEffect(ui, line) { open.animateTo(if (line) 0f else 1f, tween(MOVE_MS)) }
    val scope = rememberCoroutineScope()
    val way = with(density) { (BannerFold.STRIP - BannerFold.LINE).dp.toPx() }
    val forced = line && !ui.folded.value
    val stripThere by remember(ui) { derivedStateOf { open.value > 0f } }
    val lineThere by remember(ui) { derivedStateOf { open.value < 1f } }
    val openMap = stringResource(R.string.location_open_map)
    val foldWords = stringResource(if (line) R.string.location_banner_unfold else R.string.location_banner_fold)
    val dark = LibraryColors.Background.luminance() <= 0.5f
    Box(
        Modifier.fillMaxWidth().onGloballyPositioned { top = it.positionInWindow().y }
            // A shadow under it, over the chat's top (2026-12-31, hen: "make a shadow below the map"): drawn before the clip, so outside it.
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(listOf(Color.Black.copy(alpha = (if (dark) 0.45f else 0.22f) * shown.value), Color.Transparent), startY = size.height, endY = size.height + SHADOW.toPx()),
                    topLeft = Offset(0f, size.height), size = Size(size.width, SHADOW.toPx()),
                )
            }
            .clipToBounds()
            // Read as it is laid out: a frame of its move builds nothing anew.
            .layout { measurable, constraints ->
                val high = ((BannerFold.LINE + (BannerFold.STRIP - BannerFold.LINE) * open.value) * shown.value).dp.roundToPx()
                val placed = measurable.measure(constraints.copy(minHeight = high, maxHeight = high))
                layout(placed.width, high) { placed.place(0, 0) }
            }
            .background(if (dark) Color(0xFF14312E) else Color(0xFFDCEDEA))
            .draggable(
                rememberDraggableState { by -> scope.launch { open.snapTo((open.value + by / way).coerceIn(0f, 1f)) } }, Orientation.Vertical,
                // Folded for the keyboard: it comes back with it.
                enabled = !forced,
                onDragStopped = { speed ->
                    val fold = BannerFold.folds(open.value, with(density) { speed.toDp() }.value)
                    if (fold != ui.folded.value) ui.fold(fold)
                    open.animateTo(if (fold) 0f else 1f, tween(MOVE_MS))
                },
            )
            .clickable(role = Role.Button, onClickLabel = openMap) { ui.openMap(null) }
            .semantics { if (!forced) customActions = listOf(CustomAccessibilityAction(foldWords) { ui.fold(!line); true }) }
            .testTag("location-banner"),
        contentAlignment = Alignment.TopStart,
    ) {
        if (stripThere) Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).graphicsLayer { alpha = open.value }) { Strip(now) }
        if (lineThere) Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).graphicsLayer { alpha = 1f - open.value }) { Line(now) }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp).background(LocationTeal.copy(alpha = 0.7f)))
    }
}

/** The map itself: a face for each who shares, a dot for me while I don't. */
@Composable
private fun Strip(banner: LocationBanner) {
    val density = LocalDensity.current
    val screen = LocalConfiguration.current.screenWidthDp.dp
    var width by remember(screen) { mutableStateOf(screen) }
    Box(Modifier.fillMaxWidth().height(BannerFold.STRIP.dp).onSizeChanged { width = with(density) { it.width.toDp() } }) {
        PlacesDrawing(
            markers = gliding(banner.markers), width = width, height = BannerFold.STRIP.dp, face = 30.dp,
            // Their faces' height, and the grip's.
            top = 46.dp, bottom = 8.dp, least = 200.0, whole = false, scale = false, margin = 6.dp, side = 30.dp, dot = true, live = true, later = true, creditUp = 5.dp,
        )
        val one = banner.sharers.singleOrNull()
        val who = when {
            one == null -> stringResource(R.string.location_banner_count, banner.sharers.size)
            one.isEmpty() -> stringResource(R.string.location_mine)
            else -> placeName(one)
        }
        Row(
            Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 9.dp).background(LibraryColors.Raised, LibraryShapes.Pill)
                .padding(start = 8.dp, end = 11.dp, top = 4.dp, bottom = 4.dp).testTag("location-banner-label"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(LibraryIcons.Pin, null, tint = liveInk, modifier = Modifier.size(14.dp))
            Text(
                who + " · " + stringResource(R.string.location_banner_map), color = LibraryColors.OnBackground, style = LibraryType.Tiny.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp),
            )
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(28.dp, 3.dp).background(LibraryColors.Muted.copy(alpha = 0.6f), LibraryShapes.Pill))
    }
}

/** Folded: whose faces, how many, the nearest to me, and the way to the map. */
@Composable
private fun Line(banner: LocationBanner) {
    Row(Modifier.fillMaxWidth().height(BannerFold.LINE.dp).padding(start = 12.dp, end = 10.dp).testTag("location-banner-line"), verticalAlignment = Alignment.CenterVertically) {
        val ground = LibraryColors.Background
        Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
            banner.sharers.take(3).forEach { user ->
                Box(Modifier.border(1.5.dp, ground, CircleShape).padding(1.5.dp)) { Avatar(user, 24.dp, if (user.isEmpty()) stringResource(R.string.location_me) else placeName(user)) }
            }
        }
        val one = banner.sharers.singleOrNull()
        val first = when {
            one == null -> stringResource(R.string.location_banner_count_line, banner.sharers.size)
            one.isEmpty() -> stringResource(R.string.location_mine_live)
            else -> stringResource(R.string.location_banner_live, placeName(one))
        }
        // Whose distance it is needs no name when only one shares.
        val near = banner.nearest?.let { (if (one == null) placeName(it.user) + " " else "") + distanceWords(it.away) }
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(first) }
                if (near != null) append(" · $near")
            },
            color = LibraryColors.OnBackground, style = LibraryType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        Text(stringResource(R.string.location_banner_map), color = liveInk, style = LibraryType.Caption.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
        Icon(LibraryIcons.ChevronRight, null, tint = liveInk, modifier = Modifier.size(16.dp))
    }
}
