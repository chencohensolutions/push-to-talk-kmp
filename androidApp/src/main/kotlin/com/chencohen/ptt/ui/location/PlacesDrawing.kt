package com.chencohen.ptt.ui.location

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.location.FacesBeside
import com.chencohen.ptt.location.FlagOver
import com.chencohen.ptt.location.HowFar
import com.chencohen.ptt.location.MapBox
import com.chencohen.ptt.location.MapEdge
import com.chencohen.ptt.location.MapMarker
import com.chencohen.ptt.location.PathPart
import com.chencohen.ptt.location.Place
import com.chencohen.ptt.location.PlacesMap
import com.chencohen.ptt.location.TrailPoint
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import kotlin.math.roundToInt

/** The room over a map's card for the streets' credit: whatever else stands there (the scale, Fit everyone) is above it. */
internal val CREDIT_ROOM = 20.dp

/** A trail's and an accuracy circle's teal, which stands on both themes' paper. */
private val TRAIL = Color(0xFF2BB3A3)

/**
 * Places drawn by the phone alone (sharedLogic location/PlacesMap): north up or [turn]ed, a light grid, each one's face at their
 * place with the circle they may be in and the way they went, over the streets (StreetMaps.kt) or, without them, a grid.
 * The same drawing in a bubble and on the full map ([whole]: the whole way fits too, not only the faces).
 */
@Composable
internal fun PlacesDrawing(
    markers: List<MapMarker>,
    width: Dp,
    height: Dp,
    face: Dp,
    /** What covers the drawing there; the faces' own height counts in [top]. */
    top: Dp,
    bottom: Dp,
    /** Never closer than this many metres across. */
    least: Double,
    whole: Boolean,
    scale: Boolean,
    modifier: Modifier = Modifier,
    margin: Dp = 14.dp,
    /** A dotted line between these two. */
    between: Pair<Place, Place>? = null,
    /** Whole paths, each in its colour, with where it began and where it ended. */
    paths: List<DrawnPath> = emptyList(),
    /** What is kept in view, whatever the faces do; null: the faces. */
    fit: List<Place>? = null,
    /** The room at the left and the right, when it isn't [margin]. */
    side: Dp = margin,
    /** What is up, in degrees from north; faces and words stay upright. Not given: north. */
    turn: State<Float>? = null,
    /** Which way the phone points is seen from my dot: straight up, as the map turns with it. */
    beam: Boolean = false,
    /** It can be dragged and pinched, and whoever is outside then has their face at the edge. */
    hand: MapHand? = null,
    /** A face was tapped, on the map or at its edge. Not given: one at the edge is brought into view, and the others take no touch. */
    onFace: ((user: String) -> Unit)? = null,
    /** Each one's own colour, for their edge face and their whole path; null: live's, or grey. */
    colorOf: (user: String) -> Color? = { null },
    /** Who talks now ("" me): a teal ring and a small microphone. */
    talking: Set<String> = emptySet(),
    /** Faces that would lie on one another stand beside each other. */
    beside: Boolean = false,
    /** What it shows is known; until then no streets are asked for. */
    ready: Boolean = true,
    /** The streets under it move with it; else they are a picture, for a chat's list. */
    live: Boolean = false,
    /** Where their credit stands, from the bottom and from the end; a tap on it does [openCredit]. */
    creditUp: Dp = 4.dp,
    creditIn: Dp = 6.dp,
    openCredit: (() -> Unit)? = null,
    /** Where a meeting's flag stands. */
    flag: TrailPoint? = null,
    flagSize: Dp = 40.dp,
    /** The map held for a moment: the ground under the finger; a tap elsewhere is null. Not given: holding does nothing. */
    onHold: ((TrailPoint?) -> Unit)? = null,
    /** What was held, with Meet here over it. */
    held: TrailPoint? = null,
    meetHere: (TrailPoint) -> Unit = {},
) {
    val density = LocalDensity.current
    val dark = LibraryColors.Background.luminance() <= 0.5f
    val paper = if (dark) Color(0xFF1A2321) else Color(0xFFE9EEEB)
    val grid = if (dark) Color(0xFF263230) else Color(0xFFD6DFDB)
    val ring = if (dark) Color(0xFFF2FBF5) else Color.White
    val words = LibraryColors.Muted
    val lineInk = LibraryColors.OnBackground.copy(alpha = 0.55f)
    val mine = LibraryColors.MineLine
    val me = stringResource(R.string.location_me)
    val everyone = stringResource(R.string.location_map_fit)
    val centre = stringResource(R.string.location_face_follow)
    val turned = turn?.value ?: 0f
    val fitted = remember(fit ?: markers, width, height, top, bottom, least, whole, margin, side, density, turned) {
        with(density) {
            val places = fit ?: markers.map { it.place } + if (whole) markers.flatMap { m -> m.trail.map { Place(it.latitude, it.longitude) } } else emptyList()
            PlacesMap(places, width.toPx(), height.toPx(), margin.toPx(), top.toPx(), bottom.toPx(), least, side.toPx(), turn = turned)
        }
    }
    val sight = hand?.shown(fitted, markers)
    if (hand != null) SideEffect { hand.drew(fitted, markers, sight) }
    val map = remember(fitted, sight) { if (sight == null) fitted else fitted.looking(sight) }
    // Followed, everyone is inside: only a hand puts someone out.
    val edges = if (sight == null) emptyList() else with(density) {
        val reach = EDGE_REACH + 6.dp
        val bar = top - face - 14.dp
        MapEdge.of(
            markers.map { it.user to map.at(it.place) },
            // Someone whose face would be half under the title is out, too.
            seen = MapBox(0f, (bar + (face + 14.dp) / 2).toPx(), width.toPx(), (height - bottom + 24.dp + CREDIT_ROOM).toPx()),
            // Over the card, the scale and Fit everyone.
            edge = MapBox(reach.toPx(), (bar + reach).toPx(), (width - reach).toPx(), (height - bottom - 60.dp).toPx()),
            apart = 48.dp.toPx(),
        )
    }
    val outside = edges.mapTo(HashSet()) { it.user }
    // The lines are made once for a view, not for each moment played.
    val lines = remember(map, paths) { paths.map { PathLine(map, it) } }
    val mapNow by rememberUpdatedState(map)
    val holdNow by rememberUpdatedState(onHold)
    val measurer = rememberTextMeasurer()
    val length = distanceWords(HowFar.of(map.round.toDouble()))
    Box(modifier.width(width).height(height).clipToBounds().then(if (hand != null) Modifier.mapHand(hand) else Modifier)
        // Within the hand's own: a drag takes the touch from it, and once held no drag begins.
        .then(if (onHold == null) Modifier else Modifier.pointerInput(Unit) {
            detectTapGestures(onLongPress = { at -> holdNow?.invoke(mapNow.ground(at.x, at.y)) }, onTap = { holdNow?.invoke(null) })
        }), contentAlignment = AbsoluteAlignment.TopLeft) {
        Canvas(Modifier.size(width, height)) {
            drawRect(paper)
            rotate(-map.turn, Offset(map.pivot.x, map.pivot.y)) {
                map.columns.forEach { x -> drawLine(grid, Offset(x, map.grid.top), Offset(x, map.grid.bottom), 1.dp.toPx()) }
                map.rows.forEach { y -> drawLine(grid, Offset(map.grid.left, y), Offset(map.grid.right, y), 1.dp.toPx()) }
            }
        }
        // The streets cover the grid wherever they have come.
        val streets = streetsOn() && ready
        if (streets && live) LiveStreets(map, dark, Modifier.size(width, height))
        var credited by remember { mutableStateOf(false) }
        if (streets && !live) PicturedStreets(map, width, height, dark, Modifier.size(width, height), shown = { credited = true })
        Canvas(Modifier.size(width, height)) {
            // Whole paths, then the ways to a meeting, then where everyone may be.
            markers.forEach { m -> if (m.trail.isNotEmpty()) drawTrail(map, m, if (m.whole) colorOf(m.user) ?: TRAIL else if (m.live) TRAIL else words) }
            lines.forEach { drawPathLine(it) }
            markers.forEach { m ->
                val at = map.at(m.place).let { Offset(it.x, it.y) }
                // To scale at any zoom, and seen around the pin's point also when it is a few metres.
                val r = map.ring(m.place, 9.dp.toPx())
                val ink = if (m.live) TRAIL else words
                if (r > 0f) {
                    drawCircle(ink.copy(alpha = 0.16f), r, at)
                    drawCircle(ink.copy(alpha = 0.45f), r, at, style = Stroke(1.dp.toPx()))
                }
            }
            if (beam) markers.firstOrNull { it.dot }?.let { m -> drawBeam(map.at(m.place).let { Offset(it.x, it.y) }, mine) }
            between?.let { (a, b) ->
                drawLine(
                    lineInk, map.at(a).let { Offset(it.x, it.y) }, map.at(b).let { Offset(it.x, it.y) }, 2.dp.toPx(), StrokeCap.Round,
                    PathEffect.dashPathEffect(floatArrayOf(1f, 7.dp.toPx())),
                )
            }
            if (scale) {
                // How long that is on the ground, over what covers the bottom.
                val y = size.height - bottom.toPx() - 14.dp.toPx()
                val x = 18.dp.toPx()
                val end = x + map.length(map.round.toDouble())
                val tick = 5.dp.toPx()
                drawLine(words, Offset(x, y), Offset(end, y), 2.dp.toPx())
                drawLine(words, Offset(x, y - tick), Offset(x, y), 2.dp.toPx())
                drawLine(words, Offset(end, y - tick), Offset(end, y), 2.dp.toPx())
                val text = measurer.measure(length, LibraryType.Tiny.copy(color = words))
                drawText(text, topLeft = Offset(x + 3.dp.toPx(), y - tick - text.size.height))
            }
        }
        val stand = remember(map, markers, beside, face, density) {
            val points = markers.map { map.at(it.place) }
            if (beside) with(density) { FacesBeside.of(points, (face + 6.dp).toPx(), 0f, width.toPx()) } else points.map { it.x }
        }
        // A face on the meeting's point has the flag over it, on a pole that goes down behind the faces to the point.
        val flagUp = if (flag == null) 0f else remember(map, markers, stand, outside, flag, flagSize, face, density) {
            val faces = markers.mapIndexedNotNull { i, m ->
                if (m.user in outside || m.dot) null else PlacesMap.Point(stand[i], map.at(m.place).y)
            }
            with(density) { FlagOver.up(map.at(flag.latitude, flag.longitude), faces, (face + 6.dp).toPx(), (face + 14.dp).toPx(), flagSize.toPx(), (flagSize * FLAG_SHAPE).toPx()) }
        }
        if (flag != null && flagUp > 0f) Canvas(Modifier.size(width, height)) {
            val foot = map.at(flag.latitude, flag.longitude).let { Offset(it.x, it.y) }
            drawLine(Color.White, foot, Offset(foot.x, foot.y - flagUp), 6.dp.toPx(), StrokeCap.Round)
            drawLine(FLAG_RED, foot, Offset(foot.x, foot.y - flagUp), 3.dp.toPx(), StrokeCap.Round)
        }
        markers.forEachIndexed { i, m ->
            if (m.user !in outside && m.dot) key(m.user, "dot") {
                val point = map.at(m.place)
                Box(
                    Modifier.absoluteOffset { IntOffset((point.x - 24.dp.toPx()).roundToInt(), (point.y - 24.dp.toPx()).roundToInt()) }.size(48.dp)
                        .then(
                            if (onFace == null) Modifier
                            else Modifier.testTag("location-face-me").clip(CircleShape).clickable(role = Role.Button, onClickLabel = if (hand?.following == m.user) everyone else centre) { onFace(m.user) },
                        )
                        .drawBehind {
                            drawCircle(if (hand?.following == m.user || m.user in talking) LocationTeal else Color.White, 10.dp.toPx())
                            drawCircle(mine, 7.dp.toPx())
                        }.semantics { contentDescription = me },
                )
            } else if (m.user !in outside) key(m.user) {
                val w = face + 6.dp
                val h = face + 14.dp
                val point = map.at(m.place)
                Box(
                    // Its point stands on the place.
                    Modifier.absoluteOffset { IntOffset((stand[i] - w.toPx() / 2).roundToInt(), (point.y - h.toPx()).roundToInt()) }
                        .size(w, h).then(if (m.live) Modifier else Modifier.alpha(0.85f))
                        .then(
                            if (onFace == null) Modifier
                            else Modifier.testTag("location-face-${m.user.ifEmpty { "me" }}").clickable(role = Role.Button, onClickLabel = if (hand?.following == m.user) everyone else centre) { onFace(m.user) },
                        )
                        .drawBehind {
                            if (m.user in talking) drawCircle(LocationTeal.copy(alpha = 0.35f), size.width / 2 + 5.dp.toPx(), Offset(size.width / 2, size.width / 2))
                            pin(if (hand?.following == m.user || m.user in talking) LocationTeal else ring)
                        },
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(Modifier.padding(top = 3.dp)) { Avatar(m.user, face, if (m.user.isEmpty()) stringResource(R.string.location_me) else placeName(m.user)) }
                    if (m.user in talking) TalkingMark(m.user, Modifier.align(AbsoluteAlignment.TopRight).absoluteOffset(3.dp, face - 12.dp))
                }
            }
        }
        if (flag != null) MeetFlag(flagSize, Modifier.testTag("location-meet-point").onGround(map, flag, flagSize, flagSize * FLAG_SHAPE, up = with(density) { flagUp.toDp() }))
        edges.forEach { edge ->
            key("edge", edge.user) {
                val there = markers.first { it.user == edge.user }
                EdgeFaceMark(edge, if (edge.user in talking) LocationTeal else colorOf(edge.user) ?: if (there.live) LocationTeal else words, edge.user in talking) {
                    if (onFace != null) onFace(edge.user) else hand?.bring(there.place, markers.filter { it.user !in outside }.map { it.place })
                }
            }
        }
        if (held != null) {
            MeetFlag(flagSize, Modifier.alpha(0.6f).onGround(map, held, flagSize, flagSize * FLAG_SHAPE))
            MeetHereButton(Modifier.onGround(map, held, MEET_HERE_WIDTH, 48.dp, up = flagSize * FLAG_SHAPE + 4.dp)) { meetHere(held) }
        }
        // Over everything drawn here: it must always be seen.
        if (streets && (live || credited)) StreetCredit(Modifier.align(Alignment.BottomEnd).padding(end = creditIn, bottom = creditUp), openCredit)
    }
}

/** Stands with the middle of its bottom on [place], [up] over it: [width] and [height] are its size. */
private fun Modifier.onGround(map: PlacesMap, place: TrailPoint, width: Dp, height: Dp, up: Dp = 0.dp): Modifier = absoluteOffset {
    val at = map.at(place.latitude, place.longitude)
    IntOffset((at.x - width.toPx() / 2).roundToInt(), (at.y - (height + up).toPx()).roundToInt())
}.size(width, height)

/** Ahead of the phone, which is up: a light that fades away from [at]. */
private fun DrawScope.drawBeam(at: Offset, color: Color) {
    val reach = 44.dp.toPx()
    drawArc(
        Brush.radialGradient(listOf(color.copy(alpha = 0.55f), color.copy(alpha = 0f)), at, reach),
        startAngle = -90f - 28f, sweepAngle = 56f, useCenter = true, topLeft = Offset(at.x - reach, at.y - reach), size = Size(reach * 2, reach * 2),
    )
}

/** The way someone went to where they are: their whole path a line with a ring where it began, else dotted. A dot stands on its anchor, so none moves when more of the way comes before it. */
private fun DrawScope.drawTrail(map: PlacesMap, marker: MapMarker, color: Color) {
    val path = Path()
    var before = 0f
    var x = 0f
    var y = 0f
    marker.trail.forEachIndexed { i, p ->
        val at = map.at(p.latitude, p.longitude)
        if (i == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
        if (i in 1..marker.anchor) before += kotlin.math.hypot(at.x - x, at.y - y)
        x = at.x
        y = at.y
    }
    map.at(marker.place).let { path.lineTo(it.x, it.y) }
    if (marker.whole) {
        drawPath(path, color, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val start = map.at(marker.trail.first().latitude, marker.trail.first().longitude).let { Offset(it.x, it.y) }
        drawCircle(Color.White, 6.dp.toPx(), start)
        drawCircle(color, 6.dp.toPx(), start, style = Stroke(3.dp.toPx()))
        return
    }
    val step = 1f + 8.dp.toPx()
    drawPath(path, color, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, step - 1f), step - before % step)))
}

/** Someone's path to draw. */
internal class DrawnPath(val parts: List<PathPart>, val color: Color, val width: Dp = 4.dp, /** Where it began and ended is marked. */ val ends: Boolean = true)

/** [path] on [map]: what is known in one line, what isn't in another. */
private class PathLine(map: PlacesMap, path: DrawnPath) {
    val color = path.color
    val width = path.width
    val known = Path()
    val gaps = Path()
    val start = path.parts.takeIf { path.ends }?.firstOrNull()?.points?.firstOrNull()?.let { p -> map.at(p.latitude, p.longitude).let { Offset(it.x, it.y) } }
    val end = path.parts.takeIf { path.ends }?.lastOrNull()?.points?.lastOrNull()?.let { p -> map.at(p.latitude, p.longitude).let { Offset(it.x, it.y) } }

    init {
        for (part in path.parts) {
            val line = if (part.gap) gaps else known
            part.points.forEachIndexed { i, p -> map.at(p.latitude, p.longitude).let { if (i == 0) line.moveTo(it.x, it.y) else line.lineTo(it.x, it.y) } }
        }
    }
}

/** A path: whole where it was followed, dashed where nothing came; a ring where it began, a dot where it ended. */
private fun DrawScope.drawPathLine(line: PathLine) {
    drawPath(line.known, line.color, style = Stroke(line.width.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(line.gaps, line.color.copy(alpha = 0.7f), style = Stroke(line.width.toPx() - 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 6.dp.toPx()))))
    line.start?.let {
        drawCircle(Color.White, 6.dp.toPx(), it)
        drawCircle(line.color, 6.dp.toPx(), it, style = Stroke(3.dp.toPx()))
    }
    line.end?.let {
        drawCircle(Color.White, 7.dp.toPx(), it)
        drawCircle(line.color, 5.dp.toPx(), it)
    }
}

/** A ring for the face, and the point under it. */
private fun DrawScope.pin(color: Color) {
    val r = size.width / 2
    val point = Path().apply {
        moveTo(r - 7.dp.toPx(), size.width - 4.dp.toPx())
        lineTo(r + 7.dp.toPx(), size.width - 4.dp.toPx())
        lineTo(r, size.height)
        close()
    }
    drawPath(point, color)
    drawCircle(color, r, Offset(r, r))
}
