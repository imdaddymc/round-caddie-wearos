package caddie.mobile

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Wakes when the watch finishes a round, even if the phone app is closed. */
class RoundListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        RoundStore.init(this)
        val saved = events.mapNotNull { e -> if (e.type == DataEvent.TYPE_CHANGED) saveItem(e.dataItem) else null }
        // This runs on a background thread; log the new rounds before the service is let go.
        if (saved.isNotEmpty()) runBlocking { withTimeoutOrNull(20_000) { HealthLog.write(this@RoundListenerService, saved) } }
    }

    companion object {
        const val PATH = "/rounds"

        fun saveItem(item: DataItem): caddie.core.RoundRecord? {
            if (item.uri.path?.startsWith(PATH) != true) return null
            return DataMapItem.fromDataItem(item).dataMap.getString("json")?.let { RoundStore.save(it) }
        }
    }
}
