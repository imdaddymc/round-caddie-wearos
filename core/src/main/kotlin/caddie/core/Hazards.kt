package caddie.core

import kotlin.math.abs
import kotlin.math.sqrt

enum class Side { LEFT, CENTER, RIGHT }

/** A hazard on the way to the green: [reach] to its near edge, [carry] to clear it, in metres. */
data class HazardDistance(
    val kind: HazardKind,
    val side: Side,
    val reach: Double,
    val carry: Double,
)

/**
 * Bunkers and water between the player and the green, measured along the line
 * of play. A hazard counts when part of it is within [corridor] metres either
 * side of the line and it is not wholly behind the player or past the green.
 */
fun hazardsAhead(
    player: LatLon,
    target: LatLon,
    hazards: List<Hazard>,
    corridor: Double = 30.0,
): List<HazardDistance> {
    val c = project(player, target)
    val len = sqrt(c.x * c.x + c.y * c.y)
    if (len < 5) return emptyList()
    val ux = c.x / len; val uy = c.y / len
    val out = ArrayList<HazardDistance>()
    for (h in hazards) {
        if (h.poly.size < 3) continue
        var minAlong = Double.MAX_VALUE; var maxAlong = -Double.MAX_VALUE
        var minLat = Double.MAX_VALUE; var sumCross = 0.0
        for (p in h.poly) {
            val v = project(player, p)
            val along = v.x * ux + v.y * uy
            val cross = ux * v.y - uy * v.x      // > 0 means left of the line
            minAlong = minOf(minAlong, along); maxAlong = maxOf(maxAlong, along)
            minLat = minOf(minLat, abs(cross))
            sumCross += cross
        }
        val crosses = rayHits(player, target, h.poly).any { it > 0 }
        if (!crosses && minLat > corridor) continue
        if (maxAlong <= 0 || minAlong > len + 15) continue
        val avg = sumCross / h.poly.size
        val side = when {
            crosses -> Side.CENTER
            avg > 0 -> Side.LEFT
            else -> Side.RIGHT
        }
        out.add(HazardDistance(h.kind, side, maxOf(0.0, minAlong), maxAlong))
    }
    return out.sortedBy { it.reach }
}

/** For a tapped layup spot on the map: how far it is from the player, and from it to the green. */
data class TargetDistances(val toTarget: Double, val targetToGreen: Double)

fun targetDistances(player: LatLon, target: LatLon, green: Green) =
    TargetDistances(distance(player, target), distance(target, green.target))
