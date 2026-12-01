package caddie.wear.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Public OpenStreetMap query servers. Any one can be slow or refuse a client, so try
 * them in turn and start with whichever answered last time.
 */
class Overpass(context: Context) {
    private val prefs = context.getSharedPreferences("overpass", Context.MODE_PRIVATE)

    private val servers = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
    )

    /** The JSON response, or null when every server failed. */
    suspend fun query(q: String): String? = withContext(Dispatchers.IO) {
        val first = prefs.getInt("server", 0)
        for (n in servers.indices) {
            val which = (first + n) % servers.size
            try {
                val body = post(servers[which], q)
                if (body != null) {
                    prefs.edit().putInt("server", which).apply()
                    return@withContext body
                }
            } catch (e: Exception) {
                Log.w(TAG, "server $which failed: $e")
            }
        }
        null
    }

    private fun post(url: String, q: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            // Public map servers can take 20-40 s for a course, so be patient before moving on.
            c.connectTimeout = 15_000
            c.readTimeout = 50_000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.setRequestProperty("User-Agent", "RoundCaddie-WearOS/1.0")
            c.outputStream.use { it.write(("data=" + URLEncoder.encode(q, "UTF-8")).toByteArray()) }
            if (c.responseCode != 200) return null
            val text = c.inputStream.bufferedReader().use { it.readText() }
            return text.takeIf { it.trimStart().startsWith("{") }
        } finally {
            c.disconnect()
        }
    }

    private companion object { const val TAG = "Overpass" }
}
