package caddie.mobile

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import caddie.core.RoundRecord
import java.time.Instant
import java.time.ZoneId

/**
 * Writes each synced round to Health Connect as a golf session, with calories, steps
 * and distance walked when the watch measured them. Records carry the round's id, so
 * writing a round again updates it instead of adding a duplicate.
 */
object HealthLog {
    val permissions = setOf(
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(TotalCaloriesBurnedRecord::class),
        HealthPermission.getWritePermission(StepsRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class),
    )

    fun available(context: Context) =
        HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    suspend fun granted(context: Context): Set<String> =
        if (!available(context)) emptySet()
        else HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()

    /** Logs [rounds] that were tracked as workouts. Returns how many were written. */
    suspend fun write(context: Context, rounds: List<RoundRecord>): Int {
        val ok = granted(context)
        if (HealthPermission.getWritePermission(ExerciseSessionRecord::class) !in ok) return 0
        val client = HealthConnectClient.getOrCreate(context)
        var n = 0
        for (r in rounds) {
            val w = r.workout ?: continue
            if (r.endedAt <= r.startedAt) continue
            val start = Instant.ofEpochMilli(r.startedAt)
            val end = Instant.ofEpochMilli(r.endedAt)
            val zone = ZoneId.systemDefault().rules
            val so = zone.getOffset(start); val eo = zone.getOffset(end)
            fun meta(kind: String) = Metadata(clientRecordId = "${r.id}-$kind", clientRecordVersion = r.endedAt)
            val records = mutableListOf<Record>(
                ExerciseSessionRecord(
                    startTime = start, startZoneOffset = so, endTime = end, endZoneOffset = eo,
                    exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_GOLF,
                    title = "Golf · ${r.course}",
                    notes = "${r.strokes} strokes over ${r.holesPlayed} holes",
                    metadata = meta("session"),
                )
            )
            if (HealthPermission.getWritePermission(TotalCaloriesBurnedRecord::class) in ok) w.calories?.takeIf { it > 0 }?.let {
                records += TotalCaloriesBurnedRecord(start, so, end, eo, Energy.kilocalories(it), meta("kcal"))
            }
            if (HealthPermission.getWritePermission(StepsRecord::class) in ok) w.steps?.takeIf { it > 0 }?.let {
                records += StepsRecord(start, so, end, eo, it, meta("steps"))
            }
            if (HealthPermission.getWritePermission(DistanceRecord::class) in ok) w.distanceM?.takeIf { it > 0 }?.let {
                records += DistanceRecord(start, so, end, eo, Length.meters(it), meta("dist"))
            }
            try {
                client.insertRecords(records)
                n++
            } catch (e: Exception) {
                Log.w("HealthLog", "could not log ${r.id}: $e")
            }
        }
        return n
    }
}
