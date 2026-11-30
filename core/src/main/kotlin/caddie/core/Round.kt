package caddie.core

import kotlinx.serialization.Serializable

/**
 * A marked shot: where it was hit from (null when marked without GPS), the club, when
 * (epoch ms), and whether the motion sensors marked it rather than the player.
 */
@Serializable
data class Shot(
    val at: LatLon? = null,
    val club: String? = null,
    val time: Long = 0,
    val auto: Boolean = false,
)

@Serializable
data class HoleScore(
    /** Full shots marked on the hole, in order. */
    val shots: List<Shot> = emptyList(),
    val putts: Int = 0,
    val penalties: Int = 0,
    /** Where the first putt was hit from, for putting stats. */
    val firstPuttAt: LatLon? = null,
    /** Tee shot finished on the fairway; null when not known (par 3s, or not tracked). */
    val fairway: Boolean? = null,
) {
    val strokes: Int get() = shots.size + putts + penalties

    /** Green in regulation: on the green in par minus two strokes or fewer. */
    fun gir(par: Int): Boolean? =
        if (par <= 0 || strokes == 0) null else putts > 0 && shots.size + penalties <= par - 2
}

/** Which kind of stroke was last added, so Undo takes back the right one. */
@Serializable
enum class StrokeKind { SHOT, PUTT, PENALTY }

@Serializable
data class Round(
    val course: Course,
    val hole: Int = 0,
    val scores: List<HoleScore> = List(maxOf(1, course.holes.size)) { HoleScore() },
    val history: List<Pair<Int, StrokeKind>> = emptyList(),
    val startedAt: Long = 0,
    val touchedAt: Long = 0,
    val active: Boolean = true,
) {
    val currentHole: Hole? get() = course.holes.getOrNull(hole)
    val score: HoleScore get() = scores[hole]
    val greensOnly: Boolean get() = course.holes.isEmpty()

    private fun update(f: (HoleScore) -> HoleScore) =
        copy(scores = scores.mapIndexed { i, s -> if (i == hole) f(s) else s })

    fun goTo(i: Int) = copy(hole = i.coerceIn(0, scores.size - 1))

    /**
     * Mark a shot from here. The second shot on a par 4 or 5 also tells us where the
     * tee shot finished, so the fairway is filled in from the map when it's known.
     */
    fun markShot(at: LatLon?, club: String? = null, time: Long = 0, auto: Boolean = false): Round {
        val h = currentHole
        return update { s ->
            val shots = s.shots + Shot(at, club, time, auto)
            var fw = s.fairway
            if (fw == null && shots.size == 2 && at != null && h != null && h.par >= 4 && h.fairways.isNotEmpty()) {
                fw = h.fairways.any { pointInPoly(at, it) }
            }
            s.copy(shots = shots, fairway = fw)
        }.copy(history = history + (hole to StrokeKind.SHOT))
    }

    fun addPutt(at: LatLon? = null) = update {
        it.copy(putts = it.putts + 1, firstPuttAt = if (it.putts == 0) at else it.firstPuttAt)
    }.copy(history = history + (hole to StrokeKind.PUTT))

    fun addPenalty() = update { it.copy(penalties = it.penalties + 1) }.copy(history = history + (hole to StrokeKind.PENALTY))

    /** Take back the last stroke added on the current hole. */
    fun undo(): Round {
        val i = history.indexOfLast { it.first == hole }
        if (i < 0) return this
        val kind = history[i].second
        return update { s ->
            when (kind) {
                StrokeKind.SHOT -> s.copy(shots = s.shots.dropLast(1), fairway = if (s.shots.size <= 2) null else s.fairway)
                StrokeKind.PUTT -> s.copy(putts = maxOf(0, s.putts - 1), firstPuttAt = if (s.putts <= 1) null else s.firstPuttAt)
                StrokeKind.PENALTY -> s.copy(penalties = maxOf(0, s.penalties - 1))
            }
        }.copy(history = history.filterIndexed { j, _ -> j != i })
    }

    fun setClubOfLastShot(club: String?) = update { s ->
        if (s.shots.isEmpty()) s else s.copy(shots = s.shots.dropLast(1) + s.shots.last().copy(club = club))
    }

    fun setFairway(hit: Boolean?) = update { it.copy(fairway = hit) }

    /**
     * Move on when the player has played this hole, walked away from its green and
     * is standing on the next tee.
     */
    fun autoAdvance(here: LatLon): Round {
        val holes = course.holes
        if (hole + 1 >= holes.size || score.strokes == 0) return this
        val nextTee = distance(here, holes[hole + 1].tee)
        val green = distance(here, holes[hole].green.target)
        return if (nextTee < 30 && green > 60) copy(hole = hole + 1) else this
    }
}

/** Distance from the last marked shot to here, and the length of the previous shot. */
data class ShotProgress(val sinceLast: Double?, val lastShot: Double?)

fun shotProgress(score: HoleScore, here: LatLon?): ShotProgress {
    val marks = score.shots.mapNotNull { it.at }
    val last = if (marks.size >= 2) distance(marks[marks.size - 2], marks.last()) else null
    val since = if (marks.isNotEmpty() && here != null) distance(marks.last(), here) else null
    return ShotProgress(since, last)
}

data class RoundStats(
    val strokes: Int,
    val par: Int,
    val putts: Int,
    val holesPlayed: Int,
    val fairwaysHit: Int,
    val fairwayChances: Int,
    val girs: Int,
    val girChances: Int,
) {
    val toPar: Int get() = strokes - par
}

fun roundStats(round: Round): RoundStats {
    var strokes = 0; var par = 0; var putts = 0; var played = 0
    var fw = 0; var fwN = 0; var gir = 0; var girN = 0
    round.scores.forEachIndexed { i, s ->
        if (s.strokes == 0) return@forEachIndexed
        val p = round.course.holes.getOrNull(i)?.par ?: 0
        played++; strokes += s.strokes; par += p; putts += s.putts
        s.fairway?.let { fwN++; if (it) fw++ }
        s.gir(p)?.let { girN++; if (it) gir++ }
    }
    return RoundStats(strokes, par, putts, played, fw, fwN, gir, girN)
}
