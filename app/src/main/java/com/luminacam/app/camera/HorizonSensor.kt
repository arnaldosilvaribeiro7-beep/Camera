package com.luminacam.app.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.atan2

class HorizonSensor(context: Context) {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var smoothedRoll = 0f
    private var listener: SensorEventListener? = null

    fun start(onRollChanged: (rollDegrees: Float) -> Unit) {
        val sensor = accelerometer ?: return
        stop()

        val eventListener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val ax = event.values[0]
                val ay = event.values[1]
                // Portrait phone roll angle relative to vertical upright (0 degrees = perfectly level)
                val rawRoll = Math.toDegrees(atan2(ax.toDouble(), ay.toDouble())).toFloat()
                // Normalize so small tilts around upright portrait are near 0
                val clampedRoll = rawRoll.coerceIn(-45f, 45f)
                smoothedRoll += (clampedRoll - smoothedRoll) * 0.22f
                onRollChanged(smoothedRoll)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        listener = eventListener
        sensorManager.registerListener(eventListener, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        listener?.let { sensorManager.unregisterListener(it) }
        listener = null
    }
}
