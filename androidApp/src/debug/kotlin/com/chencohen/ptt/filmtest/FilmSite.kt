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
import java.util.concurrent.Executor

/**
 * Where the phone is, for the original film and the photos: followed only while the camera is open, because a film's place
 * has to be known before its first picture is written. Without the permission, or before a place is found, there is none.
 */
class FilmSite(private val context: Context, private val executor: Executor) : LocationListener {
    private val manager = context.getSystemService(LocationManager::class.java)
    private var following = false
    private var last: Location? = null

    /** The place, unless it is too old to be true still. */
    val now: Location? get() = last?.takeIf { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < FRESH_NS }

    @SuppressLint("MissingPermission") // Asked just above each use.
    fun follow() {
        if (following || !allowed(context)) return
        runCatching {
            val from = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).first { manager.hasProvider(it) }
            manager.getLastKnownLocation(from)?.let(::onLocationChanged)
            manager.requestLocationUpdates(from, LocationRequest.Builder(EVERY_MS).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build(), executor, this)
            following = true
        }.onFailure { Log.w("FilmTest", "no place: ${it.message}") }
    }

    fun leave() {
        if (following) manager.removeUpdates(this)
        following = false
    }

    override fun onLocationChanged(location: Location) {
        last = location
    }

    companion object {
        private const val EVERY_MS = 10_000L
        private const val FRESH_NS = 5 * 60 * 1_000_000_000L

        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

        /** The rough place is enough. */
        fun allowed(context: Context) = PERMISSIONS.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }
}
