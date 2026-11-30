package caddie.core

import kotlinx.serialization.Serializable

/** Where a stroke was played from. */
@Serializable
enum class Lie { TEE, FAIRWAY, ROUGH, SAND, GREEN }

/**
 * One stroke in a finished round. Full shots carry where they started (distance to
 * the hole and lie) when GPS knew; [length] is how far the ball went, when the next
 * stroke was GPS-marked too. Penalties have no position.
 */
@Serializable
data class StrokeRecord(
    val kind: StrokeKind,
    val toHole: Double? = null,
    val lie: Lie? = null,
    val club: String? = null,
    val length: Double? = null,
    val auto: Boolean = false,
)

@Serializable
data class HoleRecord(
    val ref: Int,
    val par: Int,
    val strokes: Int,
    val putts: Int,
    val penalties: Int,
    val fairway: Boolean? = null,
    val gir: Boolean? = null,
    /** Strokes in the order played. Putts after the first carry no distance. */
    val sequence: List<StrokeRecord> = emptyList(),
)

/**
 * A finished round, small enough to send from the watch to the phone (a few kB for 18
 * holes): no map geometry, just what the stats need. Workout fields are filled in
 * when the round was also tracked as a workout.
 */
@Serializable
data class RoundRecord(
    val id: String,
    val course: String,
    val startedAt: Long,
    val endedAt: Long,
    val holes: List<HoleRecord>,
    val workout: WorkoutSummary? = null,
) {
    val strokes: Int get() = holes.sumOf { it.strokes }
    val par: Int get() = holes.filter { it.strokes > 0 }.sumOf { it.par }
    val holesPlayed: Int get() = holes.count { it.strokes > 0 }
}

/** Heart rate, calories and steps from the watch's workout tracking, when it ran. */
@Serializable
data class WorkoutSummary(
    val activeMs: Long,
    val calories: Double? = null,
    val steps: Long? = null,
    val avgHeartRate: Double? = null,
    val maxHeartRate: Double? = null,
    val distanceM: Double? = null,
)

/** The lie at a point on a hole, from its map: green, bunker, fairway, or rough. */
fun lieAt(hole: Hole, p: LatLon): Lie = when {
    hole.green.poly?.let { pointInPoly(p, it) } == true -> Lie.GREEN
    hole.hazards.any { it.kind == HazardKind.BUNKER && pointInPoly(p, it.poly) } -> Lie.SAND
    hole.fairways.any { pointInPoly(p, it) } -> Lie.FAIRWAY
    else -> Lie.ROUGH
}

/** Builds the record of a finished round from what the watch kept. */
fun recordOf(round: Round, endedAt: Long, workout: WorkoutSummary? = null): RoundRecord {
    val holes = round.scores.mapIndexedNotNull { i, s ->
        val h = round.course.holes.getOrNull(i)
        if (s.strokes == 0) return@mapIndexedNotNull null
        val par = h?.par ?: 0
        val seq = ArrayList<StrokeRecord>()
        if (h != null) {
            // Rebuild the order of strokes on this hole from the round's history.
            val kinds = round.history.filter { it.first == i }.map { it.second }
            var shot = 0; var putt = 0
            for (k in kinds) {
                when (k) {
                    StrokeKind.SHOT -> {
                        val sh = s.shots.getOrNull(shot) ?: continue
                        val next = s.shots.getOrNull(shot + 1)?.at ?: if (shot == s.shots.size - 1) s.firstPuttAt else null
                        seq.add(StrokeRecord(
                            kind = k,
                            toHole = sh.at?.let { distance(it, h.green.target) },
                            lie = sh.at?.let { if (shot == 0) Lie.TEE else lieAt(h, it) },
                            club = sh.club,
                            length = if (sh.at != null && next != null) distance(sh.at, next) else null,
                            auto = sh.auto,
                        ))
                        shot++
                    }
                    StrokeKind.PUTT -> {
                        seq.add(StrokeRecord(k, toHole = if (putt == 0) s.firstPuttAt?.let { distance(it, h.green.target) } else null, lie = Lie.GREEN))
                        putt++
                    }
                    StrokeKind.PENALTY -> seq.add(StrokeRecord(k))
                }
            }
        }
        HoleRecord(h?.ref ?: 0, par, s.strokes, s.putts, s.penalties, s.fairway, s.gir(par), seq)
    }
    return RoundRecord("r${round.startedAt}", round.course.name, round.startedAt, endedAt, holes, workout)
}
