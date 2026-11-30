package caddie.wear.data

import android.util.Log
import caddie.core.ElevPoint
import caddie.core.LatLon
import caddie.core.Wind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL

/**
 * Ground heights and current wind from Open-Meteo (free, no key, open data).
 * Heights come from a 90 m terrain model, so they are good for the rise or fall over a
 * shot, not for small bumps on a green.
 */
class OpenMeteo {
    private val json = Json { ignoreUnknownKeys = true }

    /** Heights for each point, in order, or null when the lookup fails. Fetched in batches of 100. */
    suspend fun elevations(points: List<LatLon>): List<ElevPoint>? = withContext(Dispatchers.IO) {
        try {
            points.chunked(100).flatMap { batch ->
                val lat = batch.joinToString(",") { "%.6f".format(java.util.Locale.ROOT, it.lat) }
                val lon = batch.joinToString(",") { "%.6f".format(java.util.Locale.ROOT, it.lon) }
                val body = get("https://api.open-meteo.com/v1/elevation?latitude=$lat&longitude=$lon") ?: return@withContext null
                val arr = json.parseToJsonElement(body).jsonObject["elevation"]!!.jsonArray
                batch.mapIndexed { i, p -> ElevPoint(p, arr[i].jsonPrimitive.double) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "elevation lookup failed: $e")
            null
        }
    }

    /** Wind now at the course, 10 m above ground, or null when the lookup fails. */
    suspend fun wind(lat: Double, lon: Double): Wind? = withContext(Dispatchers.IO) {
        try {
            val url = "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f".format(java.util.Locale.ROOT, lat, lon) +
                "&current=wind_speed_10m,wind_direction_10m&wind_speed_unit=ms"
            val body = get(url) ?: return@withContext null
            val cur = json.parseToJsonElement(body).jsonObject["current"]!!.jsonObject
            Wind(
                speedMs = cur["wind_speed_10m"]!!.jsonPrimitive.double,
                fromDeg = cur["wind_direction_10m"]!!.jsonPrimitive.double,
                time = System.currentTimeMillis(),
            )
        } catch (e: Exception) {
            Log.w(TAG, "wind lookup failed: $e")
            null
        }
    }

    private fun get(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "RoundCaddie-WearOS/1.0")
            if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            c.disconnect()
        }
    }

    private companion object { const val TAG = "OpenMeteo" }
}
