package com.chencohen.ptt

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * The phone's proximity sensor, listened to once for everyone here who asks (2026-12-31): the lock view (MainActivity:
 * in a pocket Push does nothing) and a hands-free call listened to at the ear ([EarWatch]). It runs only while someone
 * watches. Main thread.
 */
internal object Proximity : SensorEventListener {
    private val watchers = LinkedHashMap<Any, (Boolean) -> Unit>()

    /** Covered now; null: the sensor hasn't said since the first one began to watch. */
    private var near: Boolean? = null

    /** [told] hears whether the sensor is covered, now if it is known and at every change, until [unwatch]. */
    fun watch(context: Context, who: Any, told: (Boolean) -> Unit) {
        val first = watchers.isEmpty()
        watchers[who] = told
        near?.let(told)
        if (!first) return
        val sensors = context.getSystemService(SensorManager::class.java) ?: return
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_PROXIMITY) ?: return
        sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    }

    fun unwatch(context: Context, who: Any) {
        if (watchers.remove(who) == null || watchers.isNotEmpty()) return
        context.getSystemService(SensorManager::class.java)?.unregisterListener(this)
        near = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val range = event.sensor.maximumRange
        val now = event.values.firstOrNull()?.let { it < range && it < 5f } == true
        if (now == near) return
        near = now
        watchers.values.toList().forEach { it(now) }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
