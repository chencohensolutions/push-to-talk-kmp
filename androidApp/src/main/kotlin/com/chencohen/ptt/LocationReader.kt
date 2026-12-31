package com.chencohen.ptt

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.util.Log
import com.chencohen.ptt.location.LocationRules
import com.chencohen.ptt.location.PlaceNeed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executor

/**
 * Reads where this phone is, only while the shared rules need it and as often as they say ([PlaceNeed]; docs/screens/location.md):
 * a location being sent, a live share of mine, someone's live share beside me. As Film live's reader (ui/film/FilmSite.kt)
 * it asks Android alone, and nothing when location isn't allowed; it never asks for it.
 *
 * While I share and stand still ([PlaceNeed.rest]) it is one place a minute at low power, and Android's significant-motion
 * sensor, which needs no permission and works with the screen off, says when I begin to move. It takes some steps or a
 * moment's ride for that, and then tells once. A phone without it is read each second all along.
 *
 * In the back, far from everyone who shares ([PlaceNeed.coarse]), it is one place a minute by Wi-Fi and cells, without GPS.
 */
class LocationReader private constructor(private val app: TalkApp) : LocationListener {
    private val manager = app.getSystemService(LocationManager::class.java)
    private val executor: Executor = app.mainExecutor
    private var everyMs = 0L
    private var needed = PlaceNeed()
    private var resting = false
    private var coarse = false
    private var provider: String? = null
    private val sensors = app.getSystemService(SensorManager::class.java)
    private val motion: Sensor? = sensors?.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)

    /** Tells once, on the main thread, and is off then. */
    private val moved = object : TriggerEventListener() {
        override fun onTrigger(event: TriggerEvent?) {
            app.scope.launch { runCatching { locationMoves(app) } }
        }
    }

    @SuppressLint("MissingPermission") // Asked just above each use.
    private fun follow(need: PlaceNeed) {
        needed = need
        val every = if (need.everyMs > 0 && allowed(app) && (!need.back || always())) need.everyMs else 0L
        val rest = need.rest && every > 0
        val rough = need.coarse && every > 0
        if (every == everyMs && rest == resting && rough == coarse) return
        coarse = rough
        if (rest != resting) watchMotion(rest)
        runCatching {
            if (every == 0L) {
                manager.removeUpdates(this)
                everyMs = 0
                provider = null
                return
            }
            // On a phone without the fused one, GPS would be GPS whatever quality is asked for.
            val from = (if (rough) listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            else listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)).first { manager.hasProvider(it) }
            // A request replaces the last one only at the same provider.
            if (provider != null && provider != from) manager.removeUpdates(this)
            provider = from
            // What the phone knows already: a place younger than two minutes may go at once.
            if (everyMs == 0L) manager.getLastKnownLocation(from)?.let(::onLocationChanged)
            // Asked again with the same listener, the new pace takes the old one's place.
            val request = LocationRequest.Builder(every).setQuality(if (rest || rough) LocationRequest.QUALITY_BALANCED_POWER_ACCURACY else LocationRequest.QUALITY_HIGH_ACCURACY)
                // Resting, one that another app asked for tells of a move sooner, for free.
                .apply { if (rest) setMinUpdateIntervalMillis(1_000) else if (rough) setMinUpdateIntervalMillis(LocationRules.NEAR_EVERY_MS) }
            manager.requestLocationUpdates(from, request.build(), executor, this)
            everyMs = every
        }.onFailure { Log.w("TalkLocation", "no place: ${it.message}") }
    }

    private fun watchMotion(on: Boolean) {
        resting = on
        val sensor = motion ?: return
        if (!on) sensors?.cancelTriggerSensor(moved, sensor)
        else if (sensors?.requestTriggerSensor(moved, sensor) != true) {
            // It can't tell when I move: no rest, then.
            Log.w("TalkLocation", "no motion sensor")
            app.scope.launch { runCatching { locationWakes(app, false) } }
        }
    }

    override fun onLocationChanged(location: Location) {
        app.scope.launch { runCatching { locationHere(app, location) } }
    }

    // Location turned off or on in Android's settings: the request stays, and goes on by itself.
    override fun onProviderDisabled(provider: String) = Unit

    override fun onProviderEnabled(provider: String) = Unit

    private fun always() = app.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

        /** The rough place is enough, when that is all that was allowed: the message says how exact it is. */
        fun allowed(context: Context) = PERMISSIONS.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

        private var only: LocationReader? = null

        /** Location was just allowed: what was needed already is read from now (main thread). */
        fun again() {
            only?.let { it.follow(it.needed) }
        }

        fun start(app: TalkApp) {
            val reader = LocationReader(app)
            only = reader
            app.scope.launch {
                if (reader.motion != null) runCatching { locationWakes(app, true) }
                locationState(app).map { it.need }.distinctUntilChanged().collect { need -> withContext(Dispatchers.Main) { reader.follow(need) } }
            }
        }
    }
}
