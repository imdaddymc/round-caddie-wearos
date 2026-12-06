package caddie.wear.data

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import caddie.core.SwingDetector

/**
 * Listens to the accelerometer and gyroscope during a round and reports full swings.
 *
 * Samples at 100 Hz but lets the sensor hub batch them for up to a second, so the
 * watch's main processor wakes about once a second rather than a hundred times. That
 * keeps the battery cost small on everyday watches. A swing is reported up to a
 * second late, which is fine: the GPS spot is still the one the shot was hit from.
 */
class ShotSensor(context: Context, private val onSwing: () -> Unit) : SensorEventListener {
    private val sm = context.getSystemService(SensorManager::class.java)
    private val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyro = sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private var detector = SwingDetector()
    private var running = false

    /** False on a watch without both sensors; the setting is then hidden. */
    val available: Boolean get() = accel != null && gyro != null

    fun start() {
        if (running || !available) return
        detector = SwingDetector()
        sm!!.registerListener(this, accel, SAMPLING_US, MAX_LATENCY_US)
        sm.registerListener(this, gyro, SAMPLING_US, MAX_LATENCY_US)
        running = true
    }

    fun stop() {
        if (!running) return
        sm?.unregisterListener(this)
        running = false
    }

    override fun onSensorChanged(e: SensorEvent) {
        val v = e.values
        val hit = when (e.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> detector.onGyro(e.timestamp, v[0], v[1], v[2])
            Sensor.TYPE_ACCELEROMETER -> detector.onAccel(e.timestamp, v[0], v[1], v[2])
            else -> null
        }
        if (hit != null) onSwing()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private companion object {
        const val SAMPLING_US = 10_000        // 100 Hz
        const val MAX_LATENCY_US = 1_000_000  // batch up to 1 s
    }
}
