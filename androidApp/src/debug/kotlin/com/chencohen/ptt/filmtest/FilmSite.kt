package com.chencohen.ptt.filmtest

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.SystemClock
import android.util.Log
import com.chencohen.ptt.film.FilmPlace
import java.util.concurrent.Executor

/**
 * Where the phone is, for both films and the photos: followed only while the camera is open, because a film's place
 * has to be known before its first picture is written. While filming it is asked each second, as the films keep how it
 * changes; otherwise each ten. Without the permission, or before a place is found, there is none. [onPlace] is called on [executor].
 */
class FilmSite(private val context: Context, private val executor: Executor, private val onPlace: (FilmPlace) -> Unit) : LocationListener {
    private val manager = context.getSystemService(LocationManager::class.java)
    private var everyMs = 0L
    private var last: Location? = null

    /** The place, unless it is too old to be true still. */
    val now: Location? get() = last?.takeIf { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < FRESH_NS }

    @SuppressLint("MissingPermission") // Asked just above each use.
    fun follow(filming: Boolean = false) {
        val every = if (filming) FILMING_MS else WAITING_MS
        if (everyMs == every || !allowed(context)) return
        runCatching {
            val from = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).first { manager.hasProvider(it) }
            if (everyMs == 0L) manager.getLastKnownLocation(from)?.let(::onLocationChanged)
            // Asked again with the same listener, the new pace takes the old one's place.
            manager.requestLocationUpdates(from, LocationRequest.Builder(every).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build(), executor, this)
            everyMs = every
        }.onFailure { Log.w("FilmTest", "no place: ${it.message}") }
    }

    fun leave() {
        if (everyMs != 0L) manager.removeUpdates(this)
        everyMs = 0
        last = null
    }

    override fun onLocationChanged(location: Location) {
        last = location
        now?.let { onPlace(place(it)) }
    }

    companion object {
        private const val WAITING_MS = 10_000L
        private const val FILMING_MS = 1_000L
        private const val FRESH_NS = 5 * 60 * 1_000_000_000L

        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

        /** The rough place is enough. */
        fun allowed(context: Context) = PERMISSIONS.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

        fun place(from: Location) = FilmPlace(
            from.latitude, from.longitude, from.time,
            if (from.hasAltitude()) from.altitude else null,
            if (from.hasSpeed()) from.speed else null, if (from.hasBearing()) from.bearing else null, if (from.hasAccuracy()) from.accuracy else null,
        )
    }
}
