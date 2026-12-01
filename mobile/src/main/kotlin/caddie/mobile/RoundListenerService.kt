package caddie.mobile

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService

/** Wakes when the watch finishes a round, even if the phone app is closed. */
class RoundListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        RoundStore.init(this)
        events.forEach { e ->
            if (e.type == DataEvent.TYPE_CHANGED) saveItem(e.dataItem)
        }
    }

    companion object {
        const val PATH = "/rounds"

        fun saveItem(item: DataItem) {
            if (item.uri.path?.startsWith(PATH) != true) return
            DataMapItem.fromDataItem(item).dataMap.getString("json")?.let(RoundStore::save)
        }
    }
}
