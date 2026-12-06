package caddie.core

import kotlinx.serialization.Serializable
import kotlin.math.abs

val CLUBS = listOf("Dr", "3W", "5W", "Hy", "4i", "5i", "6i", "7i", "8i", "9i", "PW", "GW", "SW", "LW")

/** One measured shot: the club and how far the ball went, in metres. */
@Serializable
data class ClubShot(val club: String, val metres: Double)

/**
 * Measured shots from a hole: a shot with a club and GPS spot, followed by
 * another GPS-marked shot, gives that club's distance. Very short ones (chips,
 * duffs, mis-marks) are left out.
 */
fun measuredShots(score: HoleScore): List<ClubShot> {
    val out = ArrayList<ClubShot>()
    for (i in 0 until score.shots.size - 1) {
        val a = score.shots[i]; val b = score.shots[i + 1]
        val club = a.club ?: continue
        val from = a.at ?: continue
        val to = b.at ?: continue
        val m = distance(from, to)
        if (m >= 20 && m <= 400) out.add(ClubShot(club, m))
    }
    return out
}

fun measuredShots(round: Round): List<ClubShot> = round.scores.flatMap { measuredShots(it) }

data class ClubAverage(val club: String, val average: Double, val count: Int, val longest: Double)

/**
 * Average distance per club. The shortest and longest fifth of each club's
 * shots are dropped once there are enough, so one topped or wind-aided shot
 * doesn't skew it.
 */
fun clubAverages(shots: List<ClubShot>): List<ClubAverage> =
    shots.groupBy { it.club }.map { (club, list) ->
        val sorted = list.map { it.metres }.sorted()
        val trim = if (sorted.size >= 5) sorted.size / 5 else 0
        val kept = sorted.subList(trim, sorted.size - trim)
        ClubAverage(club, kept.average(), list.size, sorted.last())
    }.sortedBy { CLUBS.indexOf(it.club).let { i -> if (i < 0) 99 else i } }

/** The club whose average is nearest the distance, from clubs with at least [minShots] shots. */
fun suggestClub(metres: Double, averages: List<ClubAverage>, minShots: Int = 2): ClubAverage? =
    averages.filter { it.count >= minShots }.minByOrNull { abs(it.average - metres) }
