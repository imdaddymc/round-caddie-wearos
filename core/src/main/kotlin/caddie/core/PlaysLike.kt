package caddie.core

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlinx.serialization.Serializable

/** Ground height at a point, in metres above sea level. */
@Serializable
data class ElevPoint(val at: LatLon, val m: Double)

/** Wind at the course: speed in m/s and the compass direction it blows FROM, in degrees. */
@Serializable
data class Wind(val speedMs: Double, val fromDeg: Double, val time: Long = 0)

/**
 * How long a shot plays once height and wind are taken into account, in metres.
 * [elevation] and [wind] are the parts added (positive) or taken off (negative).
 */
data class PlaysLike(val metres: Double, val elevation: Double, val wind: Double, val headwindMs: Double)

/** Compass bearing from a to b, degrees clockwise from north. */
fun bearing(a: LatLon, b: LatLon): Double {
    val v = project(a, b)
    return (atan2(v.x, v.y) * 180 / PI + 360) % 360
}

/**
 * Plays-like distance with the usual rules of thumb golfers and rangefinders use:
 * - Height: uphill adds the rise (a metre up plays a metre longer); downhill takes off
 *   80% of the drop, because the ball lands steeper and runs less.
 * - Wind: a headwind adds about 1% per mph (2.2% per m/s); a tailwind takes off about
 *   half that (1.1% per m/s). Only the part of the wind along the shot counts.
 */
fun playsLike(distance: Double, rise: Double?, wind: Wind?, shotBearing: Double): PlaysLike {
    val elev = when {
        rise == null -> 0.0
        rise >= 0 -> rise
        else -> rise * 0.8
    }
    var windPart = 0.0
    var head = 0.0
    if (wind != null && wind.speedMs > 0.3) {
        // Wind blowing FROM straight ahead is a headwind.
        head = wind.speedMs * cos((wind.fromDeg - shotBearing) * PI / 180)
        val base = distance + elev
        windPart = if (head >= 0) base * 0.022 * head else base * 0.011 * head
    }
    return PlaysLike(distance + elev + windPart, elev, windPart, head)
}

/**
 * Ground height at a point from nearby sampled heights, weighted by inverse distance
 * squared. Uses the closest few samples within [maxM]; null when none are close enough.
 */
fun elevationAt(p: LatLon, samples: List<ElevPoint>, maxM: Double = 150.0, k: Int = 4): Double? {
    val near = samples.map { it to distance(p, it.at) }.filter { it.second <= maxM }.sortedBy { it.second }.take(k)
    if (near.isEmpty()) return null
    near.firstOrNull { it.second < 1 }?.let { return it.first.m }
    var wSum = 0.0; var v = 0.0
    for ((s, d) in near) { val w = 1 / (d * d); wSum += w; v += w * s.m }
    return v / wSum
}

/** Points to sample heights at for a hole: tee, green and every [stepM] along the line of play. */
fun elevationSamplePoints(hole: Hole, stepM: Double = 40.0): List<LatLon> {
    val out = ArrayList<LatLon>()
    out.add(hole.tee)
    for (i in 1 until hole.line.size) {
        val a = hole.line[i - 1]; val b = hole.line[i]
        val d = distance(a, b)
        val n = (d / stepM).toInt()
        for (j in 1..n) {
            val t = j * stepM / d
            out.add(LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t))
        }
    }
    out.add(hole.green.target)
    return out
}
