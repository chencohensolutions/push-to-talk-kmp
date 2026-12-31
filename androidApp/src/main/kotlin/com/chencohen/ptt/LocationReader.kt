package com.chencohen.ptt

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.util.Log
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
 */
class LocationReader private constructor(private val app: TalkApp) : LocationListener {
    private val manager = app.getSystemService(LocationManager::class.java)
    private val executor: Executor = app.mainExecutor
    private var everyMs = 0L
    private var needed = PlaceNeed()

    @SuppressLint("MissingPermission") // Asked just above each use.
    private fun follow(need: PlaceNeed) {
        needed = need
        val every = if (need.everyMs > 0 && allowed(app) && (!need.back || always())) need.everyMs else 0L
        if (every == everyMs) return
        runCatching {
            if (every == 0L) {
                manager.removeUpdates(this)
                everyMs = 0
                return
            }
            val from = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).first { manager.hasProvider(it) }
            // What the phone knows already: a place younger than two minutes may go at once.
            if (everyMs == 0L) manager.getLastKnownLocation(from)?.let(::onLocationChanged)
            // Asked again with the same listener, the new pace takes the old one's place.
            manager.requestLocationUpdates(from, LocationRequest.Builder(every).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build(), executor, this)
            everyMs = every
        }.onFailure { Log.w("TalkLocation", "no place: ${it.message}") }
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
                locationState(app).map { it.need }.distinctUntilChanged().collect { need -> withContext(Dispatchers.Main) { reader.follow(need) } }
            }
        }
    }
}
