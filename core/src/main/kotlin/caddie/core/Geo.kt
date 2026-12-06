package caddie.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.Serializable

const val EARTH_R = 6371000.0
const val M_TO_YD = 1.0936133

@Serializable
data class LatLon(val lat: Double, val lon: Double)

/** Flat x/y metres around an origin. Good to well under 1% over a golf hole. */
data class Xy(val x: Double, val y: Double)

private fun rad(d: Double) = d * PI / 180.0

/** Great-circle distance in metres. */
fun distance(a: LatLon, b: LatLon): Double {
    val dLat = rad(b.lat - a.lat)
    val dLon = rad(b.lon - a.lon)
    val s = sin(dLat / 2) * sin(dLat / 2) +
        cos(rad(a.lat)) * cos(rad(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * EARTH_R * asin(min(1.0, sqrt(s)))
}

fun project(origin: LatLon, p: LatLon) = Xy(
    x = rad(p.lon - origin.lon) * EARTH_R * cos(rad(origin.lat)),
    y = rad(p.lat - origin.lat) * EARTH_R,
)

fun unproject(origin: LatLon, p: Xy) = LatLon(
    lat = origin.lat + (p.y / EARTH_R) * 180 / PI,
    lon = origin.lon + (p.x / (EARTH_R * cos(rad(origin.lat)))) * 180 / PI,
)

/** Area-weighted centroid of a closed ring. */
fun centroid(poly: List<LatLon>): LatLon {
    if (poly.size < 3) return poly.first()
    val o = poly[0]
    var a = 0.0; var cx = 0.0; var cy = 0.0
    for (i in poly.indices) {
        val p = project(o, poly[i]); val q = project(o, poly[(i + 1) % poly.size])
        val f = p.x * q.y - q.x * p.y
        a += f; cx += (p.x + q.x) * f; cy += (p.y + q.y) * f
    }
    if (abs(a) < 1e-6) {
        return LatLon(poly.sumOf { it.lat } / poly.size, poly.sumOf { it.lon } / poly.size)
    }
    a *= 0.5
    return unproject(o, Xy(cx / (6 * a), cy / (6 * a)))
}

fun pointInPoly(pt: LatLon, poly: List<LatLon>): Boolean {
    val o = poly[0]; val p = project(o, pt)
    var inside = false
    var j = poly.size - 1
    for (i in poly.indices) {
        val a = project(o, poly[i]); val b = project(o, poly[j])
        if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
        j = i
    }
    return inside
}

fun lineLength(line: List<LatLon>): Double =
    (1 until line.size).sumOf { distance(line[it - 1], line[it]) }

/** Shortest distance in metres from a point to a polyline. */
fun distanceToLine(pt: LatLon, line: List<LatLon>): Double {
    if (line.size == 1) return distance(pt, line[0])
    var best = Double.MAX_VALUE
    for (i in 1 until line.size) {
        val a = project(pt, line[i - 1]); val b = project(pt, line[i])
        val ex = b.x - a.x; val ey = b.y - a.y
        val len2 = ex * ex + ey * ey
        val t = if (len2 < 1e-9) 0.0 else ((-a.x) * ex + (-a.y) * ey) / len2
        val tc = t.coerceIn(0.0, 1.0)
        val px = a.x + tc * ex; val py = a.y + tc * ey
        best = min(best, sqrt(px * px + py * py))
    }
    return best
}

/** Distances in metres; null where unknown. */
data class GreenDistances(val front: Double?, val center: Double?, val back: Double?)

/**
 * Front, centre and back of the green along the line from the player to the
 * target point. Front/back are null without a polygon.
 */
fun greenDistances(player: LatLon, green: Green): GreenDistances {
    val target = green.target
    val d = distance(player, target)
    val poly = green.poly
    if (poly == null || poly.size < 3 || d < 1) return GreenDistances(null, d, null)
    val ts = rayHits(player, target, poly)
    if (ts.size < 2) return GreenDistances(null, d, null)
    val lo = ts.min(); val hi = ts.max()
    if (hi <= 0) return GreenDistances(null, d, null)
    return GreenDistances(maxOf(0.0, lo), d, hi)
}

/** Distances t along the ray player -> toward where it crosses each polygon edge. */
internal fun rayHits(player: LatLon, toward: LatLon, poly: List<LatLon>): List<Double> {
    val c = project(player, toward)
    val len = sqrt(c.x * c.x + c.y * c.y)
    if (len < 1e-6) return emptyList()
    val ux = c.x / len; val uy = c.y / len
    val ts = ArrayList<Double>()
    for (i in poly.indices) {
        val a = project(player, poly[i]); val b = project(player, poly[(i + 1) % poly.size])
        val ex = b.x - a.x; val ey = b.y - a.y
        val den = ux * (-ey) - uy * (-ex)
        if (abs(den) < 1e-9) continue
        val t = (a.x * (-ey) - a.y * (-ex)) / den
        val s = (ux * a.y - uy * a.x) / den
        if (s in 0.0..1.0) ts.add(t)
    }
    return ts
}

enum class Units { YARDS, METRES }

/** Rounded whole yards or metres, or null. */
fun convert(m: Double?, units: Units): Int? =
    m?.let { (if (units == Units.METRES) it else it * M_TO_YD).roundToInt() }
