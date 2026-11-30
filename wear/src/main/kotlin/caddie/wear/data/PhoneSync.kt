package caddie.wear.data

import android.content.Context
import android.util.Log
import caddie.core.RoundRecord
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.serialization.json.Json

/**
 * Sends finished rounds to the Round Caddie phone app over the Wear OS data layer.
 * A data item is kept by the system and delivered whenever the phone is next in reach,
 * so a round played with the phone in the car still arrives later. Each round is a few
 * kilobytes. Without the phone app installed, nothing happens.
 */
class PhoneSync(context: Context) {
    private val client = Wearable.getDataClient(context)
    private val json = Json { encodeDefaults = false }

    fun send(record: RoundRecord) {
        val req = PutDataMapRequest.create("$PATH/${record.id}").apply {
            dataMap.putString(KEY_JSON, json.encodeToString(RoundRecord.serializer(), record))
            dataMap.putLong(KEY_TIME, record.endedAt)
        }.asPutDataRequest().setUrgent()
        client.putDataItem(req)
            .addOnFailureListener { Log.w("PhoneSync", "could not queue round ${record.id}: $it") }
    }

    companion object {
        const val PATH = "/rounds"
        const val KEY_JSON = "json"
        const val KEY_TIME = "t"
    }
}
