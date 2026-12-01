package caddie.mobile

import android.content.Context
import android.util.Log
import caddie.core.RoundRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File

/** Finished rounds from the watch, one small JSON file each, newest first. */
object RoundStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private lateinit var dir: File
    private val _rounds = MutableStateFlow<List<RoundRecord>>(emptyList())
    val rounds: StateFlow<List<RoundRecord>> = _rounds.asStateFlow()

    fun init(context: Context) {
        if (::dir.isInitialized) return
        dir = File(context.filesDir, "rounds").apply { mkdirs() }
        _rounds.value = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
            .mapNotNull { f -> decode(f.readText(), f.name) }
            .sortedByDescending { it.startedAt }
    }

    private fun decode(text: String, what: String): RoundRecord? = try {
        json.decodeFromString(RoundRecord.serializer(), text)
    } catch (e: Exception) {
        Log.w("RoundStore", "skipping $what: $e")
        null
    }

    private fun fileOf(id: String) = File(dir, id.filter { it.isLetterOrDigit() || it == '_' } + ".json")

    /** Saves a round sent by the watch. The same round arriving twice replaces itself. */
    @Synchronized
    fun save(text: String): RoundRecord? {
        val r = decode(text, "incoming round") ?: return null
        val tmp = File(dir, "${r.id}.tmp")
        tmp.writeText(text)
        tmp.renameTo(fileOf(r.id))
        _rounds.value = (_rounds.value.filter { it.id != r.id } + r).sortedByDescending { it.startedAt }
        return r
    }

    @Synchronized
    fun delete(id: String) {
        fileOf(id).delete()
        _rounds.value = _rounds.value.filter { it.id != id }
    }
}
