package caddie.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.math.cos

/** OpenStreetMap (Overpass API) queries and parsing for golf courses. */
object Osm {

    fun coursesQuery(lat: Double, lon: Double, radius: Int = 15000): String {
        val a = "(around:$radius,$lat,$lon)"
        return "[out:json][timeout:25];(way[\"leisure\"=\"golf_course\"]$a;" +
            "relation[\"leisure\"=\"golf_course\"]$a;);out center tags;"
    }

    fun parseCourses(json: String, here: LatLon, max: Int = 12): List<CourseSummary> =
        elements(json).mapNotNull { e ->
            val c = e.obj("center")
            val lat = c?.num("lat") ?: e.num("lat") ?: return@mapNotNull null
            val lon = c?.num("lon") ?: e.num("lon") ?: return@mapNotNull null
            val t = e.tags()
            CourseSummary(
                id = "${e.str("type")}/${e.long("id")}",
                name = t["name"] ?: t["name:en"] ?: "Golf course",
                lat = lat, lon = lon,
                dist = distance(here, LatLon(lat, lon)),
            )
        }.sortedBy { it.dist }.take(max)

    /**
     * Holes come from inside the course outline only, because neighbouring courses reuse
     * hole numbers. Greens, pins, bunkers, water and fairways are anything near those holes.
     * [loose] is the fallback for a sloppy outline: holes within 1.2 km of the middle that
     * are not inside another course's outline.
     */
    fun courseFeaturesQuery(course: CourseSummary, loose: Boolean): String {
        val holes = if (loose) {
            val around = "(around:1200,${course.lat},${course.lon})"
            "way[\"golf\"=\"hole\"]$around->.all;" +
                "(way[\"leisure\"=\"golf_course\"]$around;rel[\"leisure\"=\"golf_course\"]$around;)->.oc;" +
                ".oc map_to_area->.oa;way[\"golf\"=\"hole\"](area.oa)->.taken;(.all; - .taken;)->.h;"
        } else {
            val (type, id) = course.id.split("/")
            val sel = (if (type == "relation") "rel" else "way") + "($id)"
            "$sel->.c;.c map_to_area->.a;way[\"golf\"=\"hole\"](area.a)->.h;"
        }
        return "[out:json][timeout:40];$holes" + featuresAround(".h")
    }

    /** Greens and hazards within 1.5 km of a point, for "Nearest green" mode. */
    fun greensNearQuery(lat: Double, lon: Double): String =
        "[out:json][timeout:25];(way[\"golf\"=\"green\"](around:1500,$lat,$lon);" +
            "node[\"golf\"=\"pin\"](around:1500,$lat,$lon););out geom;"

    private fun featuresAround(set: String) =
        "(way[\"golf\"=\"green\"](around$set:150);node[\"golf\"=\"pin\"](around$set:150);" +
            "way[\"golf\"=\"bunker\"](around$set:60);way[\"golf\"=\"fairway\"](around$set:40);" +
            "way[\"golf\"~\"^(water_hazard|lateral_water_hazard)$\"](around$set:60);" +
            "way[\"natural\"=\"water\"](around$set:60);)->.g;($set;.g;);out geom;"

    /** Parsed course: holes grouped into loops, plus every green. */
    data class Parsed(val loops: List<List<Hole>>, val loopNames: List<String>?, val greens: List<Green>)

    fun parseCourse(json: String): Parsed {
        val greens = ArrayList<MutableGreen>()
        val pins = ArrayList<LatLon>()
        val holeWays = ArrayList<Pair<Map<String, String>, List<LatLon>>>()
        val hazards = ArrayList<Hazard>()
        val fairways = ArrayList<List<LatLon>>()
        for (e in elements(json)) {
            val t = e.tags()
            val type = e.str("type")
            if (type == "node" && t["golf"] == "pin") {
                pins.add(LatLon(e.num("lat") ?: continue, e.num("lon") ?: continue))
                continue
            }
            if (type != "way") continue
            val geom = geom(e)
            when {
                t["golf"] == "hole" -> if (geom.size >= 2) holeWays.add(t to geom)
                t["golf"] == "green" -> ring(geom)?.let { greens.add(MutableGreen(it, centroid(it))) }
                t["golf"] == "bunker" -> ring(geom)?.let { hazards.add(Hazard(HazardKind.BUNKER, it)) }
                t["golf"] == "fairway" -> ring(geom)?.let { fairways.add(it) }
                t["golf"] == "water_hazard" || t["golf"] == "lateral_water_hazard" || t["natural"] == "water" ->
                    ring(geom)?.let { hazards.add(Hazard(HazardKind.WATER, it)) }
            }
        }
        for (p in pins) greens.firstOrNull { pointInPoly(p, it.poly) }?.pin = p

        fun nearestGreen(pt: LatLon, maxM: Double): MutableGreen? {
            var best: MutableGreen? = null; var bd = maxM
            for (g in greens) {
                val d = if (pointInPoly(pt, g.poly)) 0.0 else distance(pt, g.center)
                if (d < bd) { bd = d; best = g }
            }
            return best
        }

        val all = ArrayList<RawHole>()
        for ((tags, raw) in holeWays) {
            val n = holeNumber(tags)
            if (n !in 1..36) continue
            var line = raw
            val gFirst = nearestGreen(line.first(), 80.0)
            var gLast = nearestGreen(line.last(), 80.0)
            // Mappers usually draw tee -> green, but not always.
            val dFirst = gFirst?.let { distance(line.first(), it.center) } ?: 1e9
            val dLast = gLast?.let { distance(line.last(), it.center) } ?: 1e9
            if (dFirst < dLast) { line = line.reversed(); gLast = gFirst }
            val green = gLast?.toGreen() ?: Green(center = line.last())
            all.add(RawHole(n, tags["par"]?.toIntOrNull() ?: 0, line, green, courseKey(tags)))
        }

        // Holes that say which course they belong to are grouped by it; the rest are
        // chained by position.
        val groups = LinkedHashMap<String, MutableList<RawHole>>()
        for (h in all) groups.getOrPut(h.course) { ArrayList() }.add(h)
        val loops = ArrayList<List<RawHole>>(); val keys = ArrayList<String>()
        for ((k, hs) in groups) for (l in splitLoops(hs)) { loops.add(l); keys.add(k) }
        var idx = loops.indices.sortedByDescending { loops[it].size }
        if (idx.isNotEmpty()) idx = idx.filter { loops[it].size > 1 || loops[idx[0]].size == 1 }
        val chosen = idx.map { loops[it] }
        val chosenKeys = idx.map { keys[it] }

        // Each hazard and fairway goes to the hole whose line of play is nearest.
        val flat = chosen.flatten()
        val hazardsBy = HashMap<RawHole, MutableList<Hazard>>()
        val fairwaysBy = HashMap<RawHole, MutableList<List<LatLon>>>()
        fun nearestHole(poly: List<LatLon>, maxM: Double): RawHole? {
            val c = centroid(poly)
            return flat.minByOrNull { distanceToLine(c, it.line) }?.takeIf { distanceToLine(c, it.line) <= maxM }
        }
        for (hz in hazards) nearestHole(hz.poly, 80.0)?.let { hazardsBy.getOrPut(it) { ArrayList() }.add(hz) }
        for (fw in fairways) nearestHole(fw, 60.0)?.let { fairwaysBy.getOrPut(it) { ArrayList() }.add(fw) }

        val outLoops = chosen.map { loop ->
            loop.map { h ->
                Hole(h.ref, h.par, h.line.first(), h.green, h.line,
                    fairwaysBy[h] ?: emptyList(), hazardsBy[h] ?: emptyList())
            }
        }
        return Parsed(outLoops, namesFor(outLoops, chosenKeys), greens.map { it.toGreen() })
    }

    // ---- helpers ----

    private class MutableGreen(val poly: List<LatLon>, val center: LatLon, var pin: LatLon? = null) {
        fun toGreen() = Green(center, pin, poly)
    }

    private class RawHole(val ref: Int, val par: Int, val line: List<LatLon>, val green: Green, val course: String)

    private val json = Json { ignoreUnknownKeys = true }

    private fun elements(text: String): List<JsonObject> =
        (json.parseToJsonElement(text).jsonObject["elements"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject } ?: emptyList()

    private fun JsonObject.obj(k: String) = this[k] as? JsonObject
    private fun JsonObject.num(k: String): Double? = (this[k])?.let { runCatching { it.jsonPrimitive.double }.getOrNull() }
    private fun JsonObject.long(k: String): Long? = (this[k])?.let { runCatching { it.jsonPrimitive.long }.getOrNull() }
    private fun JsonObject.str(k: String): String? = (this[k])?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
    private fun JsonObject.tags(): Map<String, String> =
        obj("tags")?.mapValues { (_, v: JsonElement) -> runCatching { v.jsonPrimitive.content }.getOrDefault("") } ?: emptyMap()

    private fun geom(e: JsonObject): List<LatLon> =
        (e["geometry"] as? JsonArray)?.mapNotNull {
            val o = it as? JsonObject ?: return@mapNotNull null
            LatLon(o.num("lat") ?: return@mapNotNull null, o.num("lon") ?: return@mapNotNull null)
        } ?: emptyList()

    /** A closed way as a ring without the repeated last point, or null if too small. */
    private fun ring(g: List<LatLon>): List<LatLon>? {
        val r = if (g.size > 2 && g.first() == g.last()) g.dropLast(1) else g
        return r.takeIf { it.size > 2 }
    }

    /** "7", "Black - 7", "Stadium 7", "B7" all give 7. */
    internal fun holeNumber(t: Map<String, String>): Int {
        t["ref"]?.trim()?.let { r -> leadingInt(r)?.let { if (it >= 1) return it } }
        val m = Regex("(\\d+)\\s*$")
        return (m.find(t["ref"] ?: "") ?: m.find(t["name"] ?: ""))?.groupValues?.get(1)?.toInt() ?: -1
    }

    private fun leadingInt(s: String): Int? = Regex("^\\d+").find(s)?.value?.toIntOrNull()

    /** Which course of a club a hole belongs to, when the map says so. */
    internal fun courseKey(t: Map<String, String>): String {
        var k = t["golf:course:name"] ?: t["golf:course"] ?: ""
        if (k.isEmpty()) {
            val ref = t["ref"] ?: ""
            // Only text that ends in the hole number ("Stadium 1", "Black - 7") names a course;
            // a hole's own name ("Outward Bound" at Whistling Straits) does not.
            val endsInNumber = Regex("\\D\\s*\\d+\\s*$")
            val name = t["name"] ?: ""
            val src = if (endsInNumber.containsMatchIn(ref)) ref else if (endsInNumber.containsMatchIn(name)) name else ""
            k = src.replace(Regex("\\d+\\s*$"), "")
                .replace(Regex("\\bhole\\b", RegexOption.IGNORE_CASE), "")
                .replace(Regex("[\\s\\-#:,.]+$"), "").trim()
        }
        k = k.replace(Regex("\\s+course$", RegexOption.IGNORE_CASE), "").trim()
        return if (Regex("^[A-Za-z]").containsMatchIn(k) && k.length <= 24) k else ""
    }

    /**
     * Chain holes into loops by walking from each green to the nearest unused tee of
     * the next hole number. One outline can hold several courses reusing hole numbers.
     */
    private fun splitLoops(holes: List<RawHole>): List<List<RawHole>> {
        val byRef = holes.groupBy { it.ref }.toSortedMap()
        val chains = ArrayList<MutableList<RawHole>>()
        for ((_, cands) in byRef) {
            data class P(val ci: Int, val hi: Int, val d: Double)
            val pairs = ArrayList<P>()
            chains.forEachIndexed { ci, c ->
                val last = c.last()
                cands.forEachIndexed { hi, h -> pairs.add(P(ci, hi, distance(last.green.target, h.line.first()))) }
            }
            pairs.sortBy { it.d }
            val usedC = HashSet<Int>(); val usedH = HashSet<Int>()
            for (p in pairs) {
                if (p.ci in usedC || p.hi in usedH || p.d > 1500) continue
                usedC.add(p.ci); usedH.add(p.hi)
                chains[p.ci].add(cands[p.hi])
            }
            cands.forEachIndexed { hi, h -> if (hi !in usedH) chains.add(mutableListOf(h)) }
        }
        chains.sortByDescending { it.size }
        return chains.filter { it.size > 1 || chains[0].size == 1 }
    }

    private fun namesFor(loops: List<List<Hole>>, keys: List<String>): List<String>? {
        if (loops.size < 2) return null
        val counts = keys.groupingBy { it }.eachCount()
        if (keys.all { it.isNotEmpty() && counts[it] == 1 }) return keys
        val compass = compassNames(loops)
        val names = loops.indices.map { i -> keys[i].takeIf { it.isNotEmpty() && counts[it] == 1 } ?: compass[i] }
        val used = names.groupingBy { it }.eachCount()
        return names.mapIndexed { i, n -> if ((used[n] ?: 0) > 1) "Course ${'A' + i}" else n }
    }

    /** Name each loop by where it lies from the club's middle: North, South, East or West. */
    private fun compassNames(loops: List<List<Hole>>): List<String> {
        val mids = loops.map { loop ->
            val pts = loop.flatMap { listOf(it.tee, it.green.center) }
            LatLon(pts.sumOf { it.lat } / pts.size, pts.sumOf { it.lon } / pts.size)
        }
        val all = LatLon(mids.sumOf { it.lat } / mids.size, mids.sumOf { it.lon } / mids.size)
        val names = mids.map { m ->
            val dy = (m.lat - all.lat) * 111195
            val dx = (m.lon - all.lon) * 111195 * cos(Math.toRadians(all.lat))
            when {
                kotlin.math.abs(dx) < 60 && kotlin.math.abs(dy) < 60 -> null
                kotlin.math.abs(dy) >= kotlin.math.abs(dx) -> if (dy > 0) "North" else "South"
                else -> if (dx > 0) "East" else "West"
            }
        }
        val unique = names.all { it != null } && names.toSet().size == names.size
        return loops.indices.map { if (unique) names[it]!! else "Course ${'A' + it}" }
    }

    /** A loaded course, ready to play. */
    fun toCourse(summary: CourseSummary, parsed: Parsed) = Course(
        id = summary.id, name = summary.name, lat = summary.lat, lon = summary.lon,
        loops = parsed.loops, loopNames = parsed.loopNames, greens = parsed.greens,
    )
}
