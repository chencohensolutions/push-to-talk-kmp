package com.chencohen.ptt.ui.location

import android.hardware.GeomagneticField
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.chencohen.ptt.Heading
import com.chencohen.ptt.R
import com.chencohen.ptt.location.Geo
import com.chencohen.ptt.location.MapTurn
import com.chencohen.ptt.location.Place
import com.chencohen.ptt.ui.style.LibraryColors
import kotlin.math.roundToInt

// Which way the phone points, for the live map: the map turned with it, and the arrow to someone (docs/screens/location.md, "The map").

/** How far magnetic north is off true north at [here]; it moves by a hair over a chat's distances, so it is worked out once for a tenth of a degree. */
@Composable
private fun northOff(here: Place?): Float = remember(here?.let { (it.latitude * 10).roundToInt() to (it.longitude * 10).roundToInt() }) {
    here?.let { GeomagneticField(it.latitude.toFloat(), it.longitude.toFloat(), 0f, System.currentTimeMillis()).declination } ?: 0f
}

/**
 * Which way the phone points, in degrees from true north; null while not known. Listened to only while this is on screen.
 * [here]: how far magnetic north is off there.
 */
@Composable
internal fun phoneHeading(here: Place?): Float? {
    val view = LocalView.current
    var magnetic by remember { mutableFloatStateOf(Float.NaN) }
    LifecycleStartEffect(view) {
        // In steps of two degrees: a phone lying still doesn't draw all the time.
        val heading = Heading(view) { magnetic = (it / 2).roundToInt() * 2f }
        heading.start(SensorManager.SENSOR_DELAY_UI)
        onStopOrDispose {
            heading.stop()
            magnetic = Float.NaN
        }
    }
    if (magnetic.isNaN()) return null
    return Geo.turn((magnetic + northOff(here)).toDouble()).toFloat()
}

/**
 * What is up on the live map, in degrees from true north: with [on] where the phone points ([MapTurn]), listened to only
 * while the map is on screen; else north, which it goes back to in one move.
 */
@Composable
internal fun rememberMapTurn(on: Boolean, here: Place?): State<Float> {
    val view = LocalView.current
    val turn = remember { mutableFloatStateOf(0f) }
    val off by rememberUpdatedState(northOff(here))
    if (on) LifecycleStartEffect(view) {
        val soft = MapTurn(turn.floatValue)
        // Often, as each word of it is a step of the map's move; in a still hand the map stands and nothing is drawn.
        val heading = Heading(view) { turn.floatValue = soft.take(Geo.turn((it + off).toDouble()).toFloat(), SystemClock.elapsedRealtime()) }
        heading.start(SensorManager.SENSOR_DELAY_GAME)
        onStopOrDispose { heading.stop() }
    }
    LaunchedEffect(on) {
        if (on || turn.floatValue == 0f) return@LaunchedEffect
        val from = turn.floatValue
        animate(from, from + MapTurn.way(from, 0f), animationSpec = tween(300)) { now, _ -> turn.floatValue = Geo.turn(now.toDouble()).toFloat() }
        turn.floatValue = 0f
    }
    return turn
}

/** How far the arrow to someone at [bearing] is from straight up: by the map's own [turn] while it turns with the phone, else (null) by the phone's heading, or north up without a compass. */
@Composable
internal fun wayOnScreen(bearing: Float, here: Place?, turn: State<Float>?): Float =
    if (turn != null) bearing - turn.value else turning(bearing - (phoneHeading(here) ?: 0f))

/** The live map turns with the phone, or north is up. Its needle always points north on the map. */
@Composable
internal fun CompassButton(on: Boolean, turn: State<Float>, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val words = stringResource(if (on) R.string.location_map_north else R.string.location_map_turn)
    val north = if (on) liveInk else LibraryColors.OnBackground
    val south = LibraryColors.Muted.copy(alpha = 0.45f)
    Box(
        modifier.size(48.dp).shadow(4.dp, CircleShape).background(LibraryColors.Raised, CircleShape).clip(CircleShape)
            .background(if (on) liveInk.copy(alpha = 0.16f) else LibraryColors.Raised)
            .clickable(role = Role.Button, onClickLabel = words, onClick = onClick).semantics { contentDescription = words }.testTag("location-map-compass"),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(26.dp)) {
            val w = size.width
            val h = size.height
            fun half(tip: Float) = Path().apply {
                moveTo(w / 2, tip)
                lineTo(w * 0.7f, h / 2)
                lineTo(w * 0.3f, h / 2)
                close()
            }
            rotate(-turn.value) {
                drawPath(half(0f), north)
                drawPath(half(h), south)
            }
        }
    }
}
