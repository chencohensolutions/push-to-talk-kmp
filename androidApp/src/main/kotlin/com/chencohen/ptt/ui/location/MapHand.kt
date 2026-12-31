package com.chencohen.ptt.ui.location

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.genderedString
import com.chencohen.ptt.location.EdgeFace
import com.chencohen.ptt.location.MapFollow
import com.chencohen.ptt.location.MapMarker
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
 * left, until Fit everyone, from when it follows them all again. A tap on a face keeps that one in the middle until then
 * ([tap]). Where that is, is the shared logic's (PlacesMap, MapFollow).
 */
internal class MapHand(private val scope: CoroutineScope) {
    /** What a hand left it at, or its scale while someone is followed; null: everyone is kept in view. */
    private var sight by mutableStateOf<MapSight?>(null)

    /** Who is kept in the middle ("" me); null: nobody. */
    var following by mutableStateOf<String?>(null)
        private set

    /** The one followed is in the middle: from then on the map goes with them. */
    private var there by mutableStateOf(false)

    /** On its way back to everyone: the button has gone. */
    private var fitting by mutableStateOf(false)

    val loose: Boolean get() = sight != null && !fitting

    /** As it was drawn last: with everyone in view, who was on it, and what it showed instead. */
    private var fitted: PlacesMap? = null
    private var markers: List<MapMarker> = emptyList()
    private var last: MapSight? = null
    private var move: Job? = null

    /** How far a finger dragged while someone is followed ([MapFollow.letsGo]). */
    private var dragged = 0f

    fun drew(fitted: PlacesMap, markers: List<MapMarker>, sight: MapSight?) {
        this.fitted = fitted
        this.markers = markers
        last = sight
    }

    /** What the map shows of [fitted] with [markers] on it; null: everyone. */
    fun shown(fitted: PlacesMap, markers: List<MapMarker>): MapSight? {
        val sight = sight ?: return null
        if (following == null || !there) return sight
        // Gone from the map this moment: it stays, until it is told ([lost]).
        return markers.firstOrNull { it.user == following }?.let { fitted.looking(sight).centring(it.place) } ?: last ?: sight
    }

    fun hold(at: Offset, pan: Offset, zoom: Float, slop: Float) {
        val map = now() ?: return
        if (following != null) {
            // Two fingers zoom round whom it follows.
            if (zoom != 1f) {
                dragged = 0f
                move?.cancel()
                there = true
                val middle = markers.firstOrNull { it.user == following }?.let { map.at(it.place) } ?: return
                sight = map.held(middle.x, middle.y, 0f, 0f, zoom)
                return
            }
            dragged += pan.getDistance()
            if (!MapFollow.letsGo(dragged, slop)) return
            following = null
        }
        move?.cancel()
        fitting = false
        sight = map.held(at.x, at.y, pan.x, pan.y, zoom)
    }

    /** [user]'s face or row was tapped: into the middle and followed there, or, being there already, everyone again. */
    fun tap(user: String) {
        if (markers.none { it.user == user }) return
        val next = MapFollow.tapped(following, user) ?: return fit()
        val from = now() ?: return
        dragged = 0f
        fitting = false
        move({ markers.firstOrNull { it.user == next }?.let { from.centring(it.place) } }, before = { following = next; there = false }) { there = true }
    }

    /** [user] into the middle, unless they are. */
    fun follow(user: String) {
        if (following != user) tap(user)
    }

    /** The one followed is no more on the map: everyone again. */
    fun lost(users: Set<String>) {
        if (following != null && following !in users) fit()
    }

    /** Everyone in view again, in one move, and followed from then on. */
    fun fit() {
        if (!loose) return
        fitting = true
        move({ fitted?.sight }, before = { following = null }) {
            sight = null
            fitting = false
        }
    }

    /** [place] into view, with [others] who are in it. */
    fun bring(place: Place, others: List<Place>) {
        val to = now()?.including(place, others) ?: return
        fitting = false
        move({ to }, before = { following = null }) {}
    }

    private fun now(): PlacesMap? = fitted?.let { map -> shown(map, markers)?.let(map::looking) ?: map }

    /** [to] is asked for all the way: whoever is followed moves meanwhile. */
    private fun move(to: () -> MapSight?, before: () -> Unit, done: () -> Unit) {
        val from = now()?.sight ?: return
        move?.cancel()
        // From where it is, also when that was with someone.
        sight = from
        before()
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

/** Someone's whole path as a small sign in their [color]: a winding line while it is drawn, dots while it isn't. */
@Composable
internal fun PathMark(color: Color, on: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.14f, h * 0.84f)
            cubicTo(w * 0.95f, h * 0.84f, w * 0.05f, h * 0.18f, w * 0.86f, h * 0.18f)
        }
        val effect = if (on) null else PathEffect.dashPathEffect(floatArrayOf(1f, 5.dp.toPx()))
        drawPath(path, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = effect))
    }
}

/** Dragged with a finger, zoomed with two. */
internal fun Modifier.mapHand(hand: MapHand): Modifier =
    pointerInput(hand) { detectTransformGestures { at, pan, zoom, _ -> hand.hold(at, pan, zoom, slop = 12.dp.toPx()) } }

/** Everyone in view again; there only while a hand has moved the map, or it follows one. */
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

/** A small microphone on the face of whoever talks now. */
@Composable
internal fun TalkingMark(user: String, modifier: Modifier) {
    val words = if (user.isEmpty()) stringResource(R.string.talk_live) else genderedString(R.string.talk_someone, user, placeName(user))
    Box(modifier.size(18.dp).background(Color.White, CircleShape).padding(1.5.dp).background(LocationTeal, CircleShape).testTag("location-talking-${user.ifEmpty { "me" }}"), contentAlignment = Alignment.Center) {
        Icon(LibraryIcons.Mic, words, tint = Color.White, modifier = Modifier.size(11.dp))
    }
}

/** From an edge face's middle to the tip of its arrow. */
internal val EDGE_REACH = 28.dp

/** Someone outside the map: their face at its edge in a ring of [color], an arrow on it towards them. A tap brings them in. */
@Composable
internal fun EdgeFaceMark(face: EdgeFace, color: Color, talking: Boolean = false, show: () -> Unit) {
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
    ) {
        Avatar(face.user, 30.dp, if (face.user.isEmpty()) stringResource(R.string.location_me) else placeName(face.user))
        if (talking) TalkingMark(face.user, Modifier.align(AbsoluteAlignment.BottomRight).padding(4.dp))
    }
}
