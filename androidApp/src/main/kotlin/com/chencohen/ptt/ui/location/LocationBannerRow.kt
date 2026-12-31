package com.chencohen.ptt.ui.location

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.location.BannerFit
import com.chencohen.ptt.location.LocationBanner
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.contacts.LocalMemberHues
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryType

/** A face with its ring, how far the next one stands, and what a button's words have beside them (its pill's own room and the gap before it). */
private val FACE = 32.dp
private val STEP = 22.dp
private val BESIDE_WORDS = 30.dp
private val SIDE = 12.dp

/**
 * The row under the chat's header while anyone there shares live (2026-12-31, hen: "remove the strip, show only banner
 * with open map and stop sharing or start sharing. and all the faces that share"; docs/screens/location.md, "The banner
 * under the header"). A tap beside its buttons opens the map, too. Who is on it, its button and what gives way when it is
 * narrow are the shared logic's (LocationBanner, BannerFit).
 */
@Composable
internal fun LocationBannerRow(
    /** A page lies over the chat (a message's, a picture's): no banner there. */
    hidden: Boolean,
) {
    val ui = LocalLocation.current ?: return
    val found by remember(ui) { derivedStateOf { LocationBanner.of(ui.chat, ui.state.value, ui.now, ui.writable.value) } }
    val banner = found.takeIf { !hidden }
    // Kept while it leaves.
    val last = remember(ui) { arrayOfNulls<LocationBanner>(1) }
    if (banner != null) last[0] = banner
    AnimatedVisibility(
        banner != null, enter = fadeIn(tween(300)) + expandVertically(tween(300), expandFrom = Alignment.Top),
        exit = fadeOut(tween(300)) + shrinkVertically(tween(300), shrinkTowards = Alignment.Top),
    ) { last[0]?.let { Banner(ui, it) } }
}

@Composable
private fun Banner(ui: LocationUi, banner: LocationBanner) {
    val dark = LibraryColors.Background.luminance() <= 0.5f
    val bold = LibraryType.Caption.copy(fontWeight = FontWeight.SemiBold)
    val openWords = stringResource(R.string.location_open_map)
    val action = when (banner.button) {
        LocationBanner.Button.STOP -> stringResource(R.string.location_banner_stop)
        LocationBanner.Button.START, LocationBanner.Button.STARTING -> stringResource(R.string.location_banner_start)
        LocationBanner.Button.NONE -> null
    }
    val near = banner.nearest
    val one = banner.sharers.singleOrNull()
    val line = when {
        near != null -> placeName(near.user) + " · " + distanceWords(near.away)
        one == null -> stringResource(R.string.location_banner_count, banner.sharers.size)
        one.isEmpty() -> stringResource(R.string.location_mine_live)
        else -> placeName(one)
    }
    val colors = colorsOf(banner.sharers, LocalMemberHues.current)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(if (dark) Color(0xFF14312E) else Color(0xFFDCEDEA))
            .clickable(role = Role.Button, onClickLabel = openWords) { ui.openMap(null) }.testTag("location-banner"),
    ) {
        val fit = remember(maxWidth, banner.sharers.size, line, openWords, action, density, bold) {
            with(density) {
                fun wide(text: String) = measurer.measure(text, bold, maxLines = 1).size.width.toFloat()
                BannerFit.of(
                    width = (maxWidth - SIDE * 2).toPx(), count = banner.sharers.size, face = FACE.toPx(), step = STEP.toPx(),
                    plus = wide("+" + banner.sharers.size) + 6.dp.toPx(), line = wide(line) + 9.dp.toPx(),
                    open = wide(openWords) + BESIDE_WORDS.toPx(), icon = 48.dp.toPx(), action = action?.let { wide(it) + BESIDE_WORDS.toPx() } ?: 0f,
                )
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = SIDE), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.testTag("location-banner-faces"), horizontalArrangement = Arrangement.spacedBy(STEP - FACE), verticalAlignment = Alignment.CenterVertically) {
                banner.faces(fit.faces).forEach { user ->
                    Box(Modifier.size(FACE).background(LibraryColors.Background, CircleShape).border(2.dp, colors[user] ?: LocationTeal, CircleShape), contentAlignment = Alignment.Center) {
                        Avatar(user, 26.dp, if (user.isEmpty()) stringResource(R.string.location_me) else placeName(user))
                    }
                }
            }
            if (fit.more > 0) Text("+" + fit.more, color = LibraryColors.OnBackground, style = bold, maxLines = 1, modifier = Modifier.padding(start = 4.dp).testTag("location-banner-more"))
            Box(Modifier.weight(1f)) {
                if (fit.line) Text(line, color = LibraryColors.OnBackground, style = bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).testTag("location-banner-line"))
            }
            if (fit.words) BannerButton(openWords, "location-banner-map", liveInk, null, onClick = { ui.openMap(null) })
            else Box(Modifier.testTag("location-banner-map").size(48.dp).clip(CircleShape).clickable(role = Role.Button) { ui.openMap(null) }, contentAlignment = Alignment.Center) {
                Icon(LibraryIcons.Map, openWords, tint = liveInk, modifier = Modifier.size(22.dp))
            }
            if (action != null) {
                if (banner.button == LocationBanner.Button.STOP) BannerButton(action, "location-banner-stop", Color.White, STOP_RED, onClick = ui.stop)
                else BannerButton(action, "location-banner-start", Color.White, LocationTeal, enabled = banner.button == LocationBanner.Button.START, onClick = ui.join)
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp).background(LocationTeal.copy(alpha = 0.7f)))
    }
}

/** One of its buttons: a pill of [color], or (null) an outline; the touch is taller than the pill. */
@Composable
private fun BannerButton(text: String, tag: String, ink: Color, color: Color?, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.testTag(tag).clip(LibraryShapes.Pill).clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(start = 6.dp).alpha(if (enabled) 1f else 0.5f),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, color = ink, style = LibraryType.Caption.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(min = 40.dp).then(if (color != null) Modifier.background(color, LibraryShapes.Pill) else Modifier.border(1.dp, ink.copy(alpha = 0.6f), LibraryShapes.Pill)).padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
