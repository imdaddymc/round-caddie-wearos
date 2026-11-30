package caddie.core

import kotlin.math.sqrt

/**
 * Spots full golf swings in the watch's motion sensors.
 *
 * A full swing whips the lead wrist round at well over 700 degrees a second and loads
 * it with several g around impact. Walking, waving and putting come nowhere near both
 * at once. A swing is reported when the gyroscope and accelerometer both peak past
 * their thresholds within [windowNs] of each other. After a swing it waits
 * [refractoryNs] so the follow-through isn't counted again.
 *
 * Pure logic with no Android types, so it can be tested with recorded or synthetic data.
 */
class SwingDetector(
    private val gyroMinRadS: Double = 12.0,
    private val accelMinG: Double = 3.5,
    private val windowNs: Long = 300_000_000,
    private val refractoryNs: Long = 3_000_000_000,
) {
    private var gyroPeakAt = Long.MIN_VALUE / 2
    private var accelPeakAt = Long.MIN_VALUE / 2
    private var lastSwingAt = Long.MIN_VALUE / 2

    /** Angular speed sample in rad/s. Returns the swing time when this sample completes one. */
    fun onGyro(tNs: Long, x: Float, y: Float, z: Float): Long? {
        if (mag(x, y, z) >= gyroMinRadS) gyroPeakAt = tNs
        return check(tNs)
    }

    /** Acceleration sample in m/s² (gravity included). Returns the swing time when this sample completes one. */
    fun onAccel(tNs: Long, x: Float, y: Float, z: Float): Long? {
        if (mag(x, y, z) >= accelMinG * G) accelPeakAt = tNs
        return check(tNs)
    }

    private fun check(now: Long): Long? {
        val both = kotlin.math.abs(gyroPeakAt - accelPeakAt) <= windowNs &&
            now - gyroPeakAt <= windowNs && now - accelPeakAt <= windowNs
        if (!both || now - lastSwingAt < refractoryNs) return null
        lastSwingAt = now
        return minOf(gyroPeakAt, accelPeakAt)
    }

    private fun mag(x: Float, y: Float, z: Float) = sqrt((x * x + y * y + z * z).toDouble())

    private companion object { const val G = 9.80665 }
}

/**
 * Whether a detected swing should become a marked shot. Swings on or right next to
 * the green are skipped (putts and practice strokes), and a swing from the same spot
 * as the last automatic shot within a minute is a practice swing before the real one,
 * so it doesn't add a second stroke.
 */
fun acceptSwing(round: Round, here: LatLon?, nowMs: Long): Boolean {
    if (here == null || !round.active) return false
    val hole = round.currentHole
    if (hole != null) {
        val g = hole.green
        val onGreen = g.poly?.let { pointInPoly(here, it) } ?: false
        if (onGreen || distance(here, g.target) < 12) return false
    }
    val last = round.score.shots.lastOrNull() ?: return true
    val near = last.at?.let { distance(it, here) < 10 } ?: false
    return !(near && nowMs - last.time < 60_000)
}
