package caddie.core

import kotlinx.serialization.Serializable

/**
 * Strokes gained, estimated against a tour-level baseline (expected strokes to hole out
 * from a distance and lie, after Mark Broadie's published tables, rounded). Positive
 * means better than the baseline; most amateurs lose strokes in every category, and the
 * trend over rounds is what matters.
 *
 * It is an estimate: watch GPS is good to a few metres, rough is anything off the
 * mapped fairways and bunkers, and putt lengths after the first aren't known.
 */
@Serializable
data class StrokesGained(
    val offTee: Double = 0.0,
    val approach: Double = 0.0,
    val aroundGreen: Double = 0.0,
    val putting: Double = 0.0,
    /** Holes where every stroke had a position, so the split is complete. */
    val holesCounted: Int = 0,
) {
    val total: Double get() = offTee + approach + aroundGreen + putting
    operator fun plus(o: StrokesGained) = StrokesGained(
        offTee + o.offTee, approach + o.approach, aroundGreen + o.aroundGreen, putting + o.putting, holesCounted + o.holesCounted,
    )
    fun per18(): StrokesGained {
        if (holesCounted == 0) return this
        val f = 18.0 / holesCounted
        return StrokesGained(offTee * f, approach * f, aroundGreen * f, putting * f, holesCounted)
    }
}

object Baseline {
    private const val YD = 0.9144
    private const val FT = 0.3048

    // Distance in yards (feet on the green) -> expected strokes to hole out.
    private val tee = table(100 to 2.92, 120 to 2.99, 140 to 2.97, 160 to 2.99, 180 to 3.05, 200 to 3.12, 220 to 3.17,
        240 to 3.25, 260 to 3.45, 280 to 3.65, 300 to 3.71, 320 to 3.79, 340 to 3.86, 360 to 3.92, 380 to 3.96,
        400 to 3.99, 420 to 4.02, 440 to 4.08, 460 to 4.17, 480 to 4.28, 500 to 4.41, 520 to 4.54, 540 to 4.65,
        560 to 4.74, 580 to 4.79, 600 to 4.82)
    private val fairway = table(0 to 1.0, 10 to 2.18, 20 to 2.40, 40 to 2.60, 60 to 2.70, 80 to 2.75, 100 to 2.80,
        120 to 2.85, 140 to 2.91, 160 to 2.98, 180 to 3.08, 200 to 3.19, 220 to 3.32, 240 to 3.45, 260 to 3.58,
        280 to 3.69, 300 to 3.78, 350 to 4.00, 400 to 4.20, 500 to 4.60, 600 to 4.90)
    private val rough = table(0 to 1.0, 10 to 2.34, 20 to 2.59, 40 to 2.78, 60 to 2.91, 80 to 2.96, 100 to 3.02,
        120 to 3.08, 140 to 3.15, 160 to 3.23, 180 to 3.31, 200 to 3.42, 220 to 3.53, 240 to 3.64, 260 to 3.74,
        280 to 3.83, 300 to 3.90, 400 to 4.30, 600 to 5.00)
    private val sand = table(0 to 1.0, 10 to 2.43, 20 to 2.53, 40 to 2.82, 60 to 3.15, 80 to 3.24, 100 to 3.23,
        120 to 3.21, 140 to 3.22, 160 to 3.28, 180 to 3.40, 200 to 3.55, 220 to 3.70, 240 to 3.84, 300 to 4.20)
    private val green = table(0 to 1.0, 2 to 1.01, 3 to 1.04, 4 to 1.13, 5 to 1.23, 6 to 1.34, 7 to 1.42, 8 to 1.50,
        9 to 1.56, 10 to 1.61, 15 to 1.78, 20 to 1.87, 30 to 1.98, 40 to 2.06, 50 to 2.14, 60 to 2.21, 90 to 2.40, 120 to 2.55)

    private fun table(vararg p: Pair<Int, Double>) = p.map { it.first.toDouble() to it.second }

    private fun lookup(t: List<Pair<Double, Double>>, x: Double): Double {
        if (x <= t.first().first) return t.first().second
        if (x >= t.last().first) return t.last().second
        val i = t.indexOfFirst { it.first >= x }
        val (x0, y0) = t[i - 1]; val (x1, y1) = t[i]
        return y0 + (y1 - y0) * (x - x0) / (x1 - x0)
    }

    /** Expected strokes to hole out from [metres] away on [lie]. */
    fun expected(lie: Lie, metres: Double): Double = when (lie) {
        Lie.TEE -> lookup(tee, metres / YD)
        Lie.FAIRWAY -> lookup(fairway, metres / YD)
        Lie.ROUGH -> lookup(rough, metres / YD)
        Lie.SAND -> lookup(sand, metres / YD)
        Lie.GREEN -> lookup(green, metres / FT)
    }
}

/** Around the green means within 30 yards, off the putting surface. */
private const val AROUND_GREEN_M = 27.4
/** First-putt length assumed when the putt wasn't GPS-marked. */
private const val DEFAULT_FIRST_PUTT_M = 6.0

fun strokesGained(h: HoleRecord): StrokesGained {
    val seq = h.sequence
    val shots = seq.filter { it.kind == StrokeKind.SHOT }
    if (shots.isEmpty() || shots.any { it.toHole == null || it.lie == null }) return StrokesGained()
    var sg = StrokesGained(holesCounted = 1)
    val firstPutt = seq.firstOrNull { it.kind == StrokeKind.PUTT }
    val puttStart = firstPutt?.let { Baseline.expected(Lie.GREEN, it.toHole ?: DEFAULT_FIRST_PUTT_M) }
    for ((idx, s) in seq.withIndex()) {
        if (s.kind != StrokeKind.SHOT) continue
        val start = Baseline.expected(s.lie!!, s.toHole!!)
        // Where this shot finished: the next full shot, else the first putt, else holed.
        val rest = seq.drop(idx + 1)
        val penalties = rest.takeWhile { it.kind == StrokeKind.PENALTY }.size
        val next = rest.firstOrNull { it.kind != StrokeKind.PENALTY }
        val end = when {
            next == null -> 0.0
            next.kind == StrokeKind.PUTT -> puttStart ?: 0.0
            else -> Baseline.expected(next.lie!!, next.toHole!!)
        }
        val gained = start - end - 1 - penalties
        sg = when {
            s.lie == Lie.TEE && h.par >= 4 -> sg.copy(offTee = sg.offTee + gained)
            s.toHole > AROUND_GREEN_M -> sg.copy(approach = sg.approach + gained)
            else -> sg.copy(aroundGreen = sg.aroundGreen + gained)
        }
    }
    if (puttStart != null) sg = sg.copy(putting = puttStart - h.putts)
    return sg
}

fun strokesGained(r: RoundRecord): StrokesGained = r.holes.fold(StrokesGained()) { a, h -> a + strokesGained(h) }
