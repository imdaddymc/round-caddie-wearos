package caddie.wear.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.concurrent.futures.await
import androidx.core.content.ContextCompat
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseTrackedStatus
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import caddie.core.WorkoutSummary

/**
 * Tracks the round as a golf workout with the watch's Health Services: heart rate,
 * calories, steps and distance walked. GPS stays with the app's own location requests,
 * so the exercise doesn't run a second GPS. The phone app writes the summary to
 * Health Connect. If another app is already tracking a workout, this leaves it alone.
 */
class Workout(private val context: Context) {
    private val client = HealthServices.getClient(context).exerciseClient
    private var startedAt = 0L
    private var calories: Double? = null
    private var steps: Long? = null
    private var distance: Double? = null
    private var hrSum = 0.0
    private var hrCount = 0
    private var hrMax: Double? = null

    private val callback = object : ExerciseUpdateCallback {
        override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
            val m = update.latestMetrics
            m.getData(DataType.CALORIES_TOTAL)?.let { calories = it.total }
            m.getData(DataType.STEPS_TOTAL)?.let { steps = it.total }
            m.getData(DataType.DISTANCE_TOTAL)?.let { distance = it.total }
            m.getData(DataType.HEART_RATE_BPM).forEach { p ->
                val v = p.value
                if (v > 30 && v < 230) {
                    hrSum += v; hrCount++
                    hrMax = maxOf(hrMax ?: v, v)
                }
            }
        }
        override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) {}
        override fun onRegistered() {}
        override fun onRegistrationFailed(throwable: Throwable) { Log.w(TAG, "updates not registered: $throwable") }
        override fun onAvailabilityChanged(dataType: DataType<*, *>, availability: Availability) {}
    }

    /** Heart rate needs body sensors; steps and calories need activity recognition. */
    fun hasPermission(): Boolean =
        granted(Manifest.permission.BODY_SENSORS) || granted(Manifest.permission.ACTIVITY_RECOGNITION)

    private fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    /** Starts tracking, or picks up a workout this app started before it was restarted. */
    // ExerciseTrackedStatus constants are public API, but lint misreads their companion as
    // restricted (a known false positive in health-services-client 1.0).
    @SuppressLint("RestrictedApi")
    suspend fun start(roundStartedAt: Long) {
        if (!hasPermission()) return
        try {
            val info = client.getCurrentExerciseInfoAsync().await()
            when (info.exerciseTrackedStatus) {
                ExerciseTrackedStatus.OTHER_APP_IN_PROGRESS -> return
                ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS -> {
                    if (startedAt == 0L) startedAt = roundStartedAt
                    client.setUpdateCallback(callback)
                    return
                }
            }
            val caps = client.getCapabilitiesAsync().await()
            if (ExerciseType.GOLF !in caps.supportedExerciseTypes) return
            val supported = caps.getExerciseTypeCapabilities(ExerciseType.GOLF).supportedDataTypes
            val wanted = buildSet<DataType<*, *>> {
                if (granted(Manifest.permission.BODY_SENSORS)) add(DataType.HEART_RATE_BPM)
                if (granted(Manifest.permission.ACTIVITY_RECOGNITION)) {
                    add(DataType.CALORIES_TOTAL); add(DataType.STEPS_TOTAL); add(DataType.DISTANCE_TOTAL)
                }
            }.filter { it in supported }.toSet()
            if (wanted.isEmpty()) return
            reset()
            startedAt = roundStartedAt
            client.setUpdateCallback(callback)
            client.startExerciseAsync(
                ExerciseConfig.builder(ExerciseType.GOLF)
                    .setDataTypes(wanted)
                    .setIsAutoPauseAndResumeEnabled(false)
                    .setIsGpsEnabled(false)
                    .build()
            ).await()
        } catch (e: Exception) {
            Log.w(TAG, "workout not started: $e")
        }
    }

    /** Ends tracking and returns what it measured, or null if no workout ran. */
    // ExerciseTrackedStatus constants are public API, but lint misreads their companion as
    // restricted (a known false positive in health-services-client 1.0).
    @SuppressLint("RestrictedApi")
    suspend fun end(endedAt: Long): WorkoutSummary? {
        if (startedAt == 0L) return null
        try {
            val info = client.getCurrentExerciseInfoAsync().await()
            if (info.exerciseTrackedStatus == ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS) {
                client.endExerciseAsync().await()
            }
            client.clearUpdateCallbackAsync(callback).await()
        } catch (e: Exception) {
            Log.w(TAG, "workout not ended cleanly: $e")
        }
        val s = WorkoutSummary(
            activeMs = endedAt - startedAt,
            calories = calories,
            steps = steps,
            avgHeartRate = if (hrCount > 0) hrSum / hrCount else null,
            maxHeartRate = hrMax,
            distanceM = distance,
        )
        reset()
        return s
    }

    private fun reset() {
        startedAt = 0; calories = null; steps = null; distance = null
        hrSum = 0.0; hrCount = 0; hrMax = null
    }

    private companion object { const val TAG = "Workout" }
}
