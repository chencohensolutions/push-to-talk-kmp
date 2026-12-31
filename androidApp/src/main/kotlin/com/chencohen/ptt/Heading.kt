package com.chencohen.ptt

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.View
import com.chencohen.ptt.location.Compass

/**
 * Which way the phone points, from Android's rotation sensor: degrees from magnetic north of what is ahead of the screen,
 * however the phone is held and whichever way its screen is turned ([Compass]). Main thread; it runs from [start] to [stop].
 */
internal class Heading(private val view: View, private val told: (magnetic: Float) -> Unit) : SensorEventListener {
    private val sensors = view.context.getSystemService(SensorManager::class.java)
    private val matrix = FloatArray(9)

    /** [pace]: SensorManager's SENSOR_DELAY_*. */
    fun start(pace: Int) {
        val sensor = sensorOf(sensors) ?: return
        sensors?.registerListener(this, sensor, pace)
    }

    fun stop() {
        sensors?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(matrix, event.values)
        told(Compass.heading(matrix, view.display?.rotation ?: 0))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        /** The one from all the phone's sensors, else the one from its magnet and accelerometer alone; null: this phone has no compass. */
        private fun sensorOf(sensors: SensorManager?): Sensor? =
            sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: sensors?.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)

        fun known(context: Context): Boolean = sensorOf(context.getSystemService(SensorManager::class.java)) != null
    }
}
