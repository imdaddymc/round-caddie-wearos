package caddie.wear.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import caddie.core.LatLon
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class Fix(val at: LatLon, val accuracy: Int, val time: Long)

/**
 * GPS fixes from the fused provider. It uses the watch's own GPS when it has one, and
 * the paired phone's otherwise, so the app works on watches without GPS too.
 */
class LocationSource(context: Context) {
    private val client = LocationServices.getFusedLocationProviderClient(context)

    /**
     * [intervalMs] is how often to ask for a fix: about a second while the player is
     * looking at the watch, a few seconds when it is dimmed or in the background.
     */
    @SuppressLint("MissingPermission") // Callers check the permission first.
    fun fixes(intervalMs: Long): Flow<Fix> = callbackFlow {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs / 2)
            .setMinUpdateDistanceMeters(0f)
            .setWaitForAccurateLocation(false)
            .build()
        val cb = object : LocationCallback() {
            override fun onLocationResult(r: LocationResult) {
                r.lastLocation?.let {
                    trySend(Fix(LatLon(it.latitude, it.longitude), it.accuracy.toInt(), it.time))
                }
            }
        }
        client.requestLocationUpdates(request, cb, Looper.getMainLooper())
            .addOnFailureListener { close(it) }
        awaitClose { client.removeLocationUpdates(cb) }
    }
}
