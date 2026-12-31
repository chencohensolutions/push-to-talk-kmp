package com.chencohen.ptt.ui.location

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.location.EdgeFace
import com.chencohen.ptt.location.MapSight
import com.chencohen.ptt.location.Place
import com.chencohen.ptt.location.PlacesMap
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryIcons
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * A map moved by hand (2026-12-31, hen; docs/screens/location.md, "The map"): dragged and pinched it stays where it was
 * left, until Fit everyone, from when it follows them all again. Where that is, is the shared logic's (PlacesMap).
 */
internal class MapHand(private val scope: CoroutineScope) {
    /** What a hand left it at; null: everyone is kept in view. */
    var sight by mutableStateOf<MapSight?>(null)
        private set

    /** On its way back to everyone: the button has gone. */
    private var fitting by mutableStateOf(false)

    val loose: Boolean get() = sight != null && !fitting

    /** The map with everyone in view, as it was drawn last. */
    var fitted: PlacesMap? = null
    private var move: Job? = null

    fun hold(at: Offset, pan: Offset, zoom: Float) {
        val map = now() ?: return
        move?.cancel()
        fitting = false
        sight = map.held(at.x, at.y, pan.x, pan.y, zoom)
    }

    /** Everyone in view again, in one move, and followed from then on. */
    fun fit() {
        if (!loose) return
        fitting = true
        move({ fitted?.sight }) {
            sight = null
            fitting = false
        }
    }

    /** [place] into view, with [others] who are in it. */
    fun bring(place: Place, others: List<Place>) {
        val to = now()?.including(place, others) ?: return
        fitting = false
        move({ to }) {}
    }

    private fun now(): PlacesMap? = fitted?.let { map -> sight?.let(map::looking) ?: map }

    /** [to] is asked for all the way: whoever is followed moves meanwhile. */
    private fun move(to: () -> MapSight?, done: () -> Unit) {
        val from = now()?.sight ?: return
        move?.cancel()
        move = scope.launch {
            animate(0f, 1f, animationSpec = tween(300)) { t, _ -> to()?.let { sight = MapSight.between(from, it, t) } }
            done()
        }
    }
}

@Composable
internal fun rememberMapHand(key: Any?): MapHand {
    val scope = rememberCoroutineScope()
    return remember(key) { MapHand(scope) }
}

/** Dragged with a finger, zoomed with two. */
internal fun Modifier.mapHand(hand: MapHand): Modifier =
    pointerInput(hand) { detectTransformGestures { at, pan, zoom, _ -> hand.hold(at, pan, zoom) } }

/** Everyone in view again; there only while a hand has moved the map. */
@Composable
internal fun FitEveryone(hand: MapHand, modifier: Modifier = Modifier) {
    AnimatedVisibility(hand.loose, modifier, enter = scaleIn(tween(220)) + fadeIn(tween(220)), exit = scaleOut(tween(220)) + fadeOut(tween(220))) {
        val words = stringResource(R.string.location_map_fit)
        Box(
            Modifier.size(48.dp).shadow(4.dp, CircleShape).background(LibraryColors.Raised, CircleShape).clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = words) { hand.fit() }.testTag("location-map-fit"),
            contentAlignment = Alignment.Center,
        ) { Icon(LibraryIcons.Expand, words, tint = LibraryColors.OnBackground) }
    }
}

/** From an edge face's middle to the tip of its arrow. */
internal val EDGE_REACH = 28.dp

/** Someone outside the map: their face at its edge in a ring of [color], an arrow on it towards them. A tap brings them in. */
@Composable
internal fun EdgeFaceMark(face: EdgeFace, color: Color, show: () -> Unit) {
    val words = stringResource(R.string.location_edge_show)
    Box(
        Modifier.absoluteOffset { IntOffset((face.x - EDGE_REACH.toPx()).roundToInt(), (face.y - EDGE_REACH.toPx()).roundToInt()) }
            .size(EDGE_REACH * 2).clip(CircleShape).clickable(role = Role.Button, onClickLabel = words, onClick = show)
            .testTag("location-edge-${face.user.ifEmpty { "me" }}")
            .drawBehind {
                val middle = Offset(size.width / 2, size.height / 2)
                rotate(face.angle, middle) {
                    val arrow = Path().apply {
                        moveTo(middle.x, 0f)
                        lineTo(middle.x + 8.dp.toPx(), 11.dp.toPx())
                        lineTo(middle.x - 8.dp.toPx(), 11.dp.toPx())
                        close()
                    }
                    drawPath(arrow, color)
                }
                drawCircle(color, 18.dp.toPx(), middle)
            },
        contentAlignment = Alignment.Center,
    ) { Avatar(face.user, 30.dp, if (face.user.isEmpty()) stringResource(R.string.location_me) else placeName(face.user)) }
}
