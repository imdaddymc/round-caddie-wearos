package caddie.wear.data

import android.content.Context
import android.util.Log
import caddie.core.ClubShot
import caddie.core.Course
import caddie.core.Round
import caddie.core.Units
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Small JSON files in app storage: cached courses, the round in play, and club history. */
class Storage(context: Context) {
    private val dir = context.filesDir
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    private fun <T> read(name: String, s: KSerializer<T>): T? = try {
        File(dir, name).takeIf { it.exists() }?.readText()?.let { json.decodeFromString(s, it) }
    } catch (e: Exception) {
        Log.w("Storage", "could not read $name: $e")
        null
    }

    private fun <T> write(name: String, s: KSerializer<T>, v: T) {
        try {
            // Write then rename, so a flat battery mid-write can't corrupt the round.
            val tmp = File(dir, "$name.tmp")
            tmp.writeText(json.encodeToString(s, v))
            tmp.renameTo(File(dir, name))
        } catch (e: Exception) {
            Log.w("Storage", "could not write $name: $e")
        }
    }

    private fun courseFile(id: String) = "course_" + id.replace('/', '_') + ".json"

    fun course(id: String): Course? = read(courseFile(id), Course.serializer())
    fun saveCourse(c: Course) = write(courseFile(c.id), Course.serializer(), c)

    fun round(): Round? = read("round.json", Round.serializer())
    fun saveRound(r: Round) = write("round.json", Round.serializer(), r)

    private val shotList = ListSerializer(ClubShot.serializer())

    /** Every measured club shot from finished rounds, newest last, capped so averages stay current. */
    fun clubShots(): List<ClubShot> = read("clubs.json", shotList) ?: emptyList()
    fun addClubShots(new: List<ClubShot>) {
        if (new.isEmpty()) return
        write("clubs.json", shotList, (clubShots() + new).takeLast(MAX_CLUB_SHOTS))
    }

    private companion object { const val MAX_CLUB_SHOTS = 600 }
}

class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var units: Units
        get() = if (p.getString("units", "yd") == "m") Units.METRES else Units.YARDS
        set(v) = p.edit().putString("units", if (v == Units.METRES) "m" else "yd").apply()

    var autoAdvance: Boolean
        get() = p.getBoolean("autoAdvance", true)
        set(v) = p.edit().putBoolean("autoAdvance", v).apply()

    var trackClubs: Boolean
        get() = p.getBoolean("trackClubs", true)
        set(v) = p.edit().putBoolean("trackClubs", v).apply()

    var playsLike: Boolean
        get() = p.getBoolean("playsLike", true)
        set(v) = p.edit().putBoolean("playsLike", v).apply()

    var autoShots: Boolean
        get() = p.getBoolean("autoShots", true)
        set(v) = p.edit().putBoolean("autoShots", v).apply()

    var trackWorkout: Boolean
        get() = p.getBoolean("trackWorkout", true)
        set(v) = p.edit().putBoolean("trackWorkout", v).apply()

    var seenTips: Boolean
        get() = p.getBoolean("seenTips", false)
        set(v) = p.edit().putBoolean("seenTips", v).apply()
}
