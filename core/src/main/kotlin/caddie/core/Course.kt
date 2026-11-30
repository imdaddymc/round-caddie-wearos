package caddie.core

import kotlinx.serialization.Serializable

@Serializable
data class Green(
    val center: LatLon,
    val pin: LatLon? = null,
    val poly: List<LatLon>? = null,
) {
    val target: LatLon get() = pin ?: center
}

@Serializable
enum class HazardKind { BUNKER, WATER }

@Serializable
data class Hazard(val kind: HazardKind, val poly: List<LatLon>)

@Serializable
data class Hole(
    val ref: Int,
    val par: Int,
    val tee: LatLon,
    val green: Green,
    /** The mapped line of play, tee first. */
    val line: List<LatLon>,
    val fairways: List<List<LatLon>> = emptyList(),
    val hazards: List<Hazard> = emptyList(),
)

/** A course from the nearby search, before its holes are loaded. */
@Serializable
data class CourseSummary(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val dist: Double = 0.0,
) {
    val center get() = LatLon(lat, lon)
}

/**
 * A loaded club. One outline can hold several courses (an 18 and a 9, North and
 * South), each a loop of holes. [greens] is every green, for "Nearest green" mode.
 */
@Serializable
data class Course(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val loops: List<List<Hole>>,
    val loopNames: List<String>? = null,
    val greens: List<Green>,
    /** Ground heights along the holes, for plays-like distances. Empty until fetched. */
    val elevation: List<ElevPoint> = emptyList(),
) {
    val holes: List<Hole> get() = loops.firstOrNull() ?: emptyList()

    fun loopName(i: Int): String = loopNames?.getOrNull(i) ?: "Course ${'A' + i}"

    /** The same club narrowed to one loop, named after it when there are several. */
    fun withLoop(i: Int): Course =
        if (loops.size < 2) this
        else copy(name = "$name ${loopName(i)}", loops = listOf(loops[i]), loopNames = null)
}

fun nearestGreenOf(greens: List<Green>, here: LatLon): Green? =
    greens.minByOrNull { distance(here, it.target) }

/** The loop to play: the one with the tee nearest to where the player stands. */
fun pickLoop(loops: List<List<Hole>>, here: LatLon?): Int {
    if (loops.size < 2 || here == null) return 0
    var best = 0; var bd = Double.MAX_VALUE
    loops.forEachIndexed { li, loop ->
        loop.forEach { h ->
            val d = distance(here, h.tee)
            if (d < bd) { bd = d; best = li }
        }
    }
    return best
}
