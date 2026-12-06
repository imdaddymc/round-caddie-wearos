package caddie.wear.glance

import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import caddie.core.Units

/** The round at a glance, for the tile and the watch-face complication. Distances are already in [units]. */
data class Glance(
    val hole: Int,
    val par: Int,
    val units: Units,
    val front: Int?,
    val center: Int?,
    val back: Int?,
)

/**
 * Tells the tile and complication to refresh. GPS fixes arrive every second, but the
 * watch face only needs a new number now and then, so this pushes when the hole
 * changes or the round starts or ends, and otherwise at most every [minGapMs] when
 * the distance has moved. That keeps the cost to a few small updates a minute.
 */
class GlanceUpdates(private val context: Context, private val minGapMs: Long = 15_000) {
    private var last: Glance? = null
    private var lastAt = 0L
    private var sentAny = false

    fun push(g: Glance?) {
        val now = SystemClock.elapsedRealtime()
        val prev = last
        val urgent = !sentAny || (g == null) != (prev == null) || g?.hole != prev?.hole || g?.units != prev?.units
        if (!urgent && (g == prev || now - lastAt < minGapMs)) return
        last = g; lastAt = now; sentAny = true
        try {
            TileService.getUpdater(context).requestUpdate(CaddieTileService::class.java)
            ComplicationDataSourceUpdateRequester
                .create(context, ComponentName(context, DistanceComplicationService::class.java))
                .requestUpdateAll()
        } catch (e: Exception) {
            // A watch without tiles or complications support: nothing to refresh.
        }
    }
}
