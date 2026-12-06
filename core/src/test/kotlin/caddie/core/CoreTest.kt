package caddie.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Synthetic course around a point in London; pt(x, y) is x metres east, y metres north.
private const val LAT0 = 51.5
private const val LON0 = -0.1
private val M_LAT = 1 / 111195.0
private val M_LON = 1 / (111195.0 * cos(LAT0 * Math.PI / 180))
private fun pt(x: Double, y: Double) = LatLon(LAT0 + y * M_LAT, LON0 + x * M_LON)
private fun pt(x: Int, y: Int) = pt(x.toDouble(), y.toDouble())
private fun rect(x0: Int, y0: Int, x1: Int, y1: Int) = listOf(pt(x0, y0), pt(x1, y0), pt(x1, y1), pt(x0, y1))

private fun near(a: Double?, b: Double, tol: Double = 0.5) {
    assertNotNull(a)
    assertTrue(abs(a - b) < tol, "expected $b, got $a")
}

/** Overpass-style JSON for test features. */
private fun way(tags: Map<String, String>, pts: List<LatLon>, closed: Boolean = false): String {
    val g = (if (closed) pts + pts.first() else pts).joinToString(",") { "{\"lat\":${it.lat},\"lon\":${it.lon}}" }
    val t = tags.entries.joinToString(",") { "\"${it.key}\":\"${it.value}\"" }
    return "{\"type\":\"way\",\"id\":1,\"tags\":{$t},\"geometry\":[$g]}"
}
private fun node(tags: Map<String, String>, p: LatLon): String {
    val t = tags.entries.joinToString(",") { "\"${it.key}\":\"${it.value}\"" }
    return "{\"type\":\"node\",\"id\":2,\"lat\":${p.lat},\"lon\":${p.lon},\"tags\":{$t}}"
}
private fun osm(vararg els: String) = "{\"elements\":[${els.joinToString(",")}]}"
private fun green(cx: Int, cy: Int, r: Int = 8) = way(mapOf("golf" to "green"), rect(cx - r, cy - r, cx + r, cy + r), true)
private fun hole(ref: String, tx: Int, ty: Int, gx: Int, gy: Int, extra: Map<String, String> = emptyMap()) =
    listOf(way(mapOf("golf" to "hole", "ref" to ref, "par" to "4") + extra, listOf(pt(tx, ty), pt(gx, gy))), green(gx, gy))

class GeometryTest {
    private val poly = rect(-10, 135, 10, 165)  // 20 x 30 m green, centre 150 m north

    @Test fun frontCenterBack() {
        val d = greenDistances(pt(0, 0), Green(centroid(poly), null, poly))
        near(d.front, 135.0); near(d.center, 150.0); near(d.back, 165.0)
    }

    @Test fun noPolygonGivesCentreOnly() {
        val d = greenDistances(pt(0, 0), Green(pt(0, 150)))
        near(d.center, 150.0); assertNull(d.front); assertNull(d.back)
    }

    @Test fun pointInPolygon() {
        assertTrue(pointInPoly(pt(0, 150), poly))
        assertFalse(pointInPoly(pt(0, 100), poly))
    }

    @Test fun projectRoundTrip() {
        val o = pt(0, 0); val p = pt(123, -45)
        assertTrue(distance(unproject(o, project(o, p)), p) < 0.01)
    }

    @Test fun lineDistance() {
        near(distanceToLine(pt(20, 50), listOf(pt(0, 0), pt(0, 100))), 20.0)
        near(distanceToLine(pt(0, 130), listOf(pt(0, 0), pt(0, 100))), 30.0)
    }

    @Test fun units() {
        assertEquals(164, convert(150.0, Units.YARDS))
        assertEquals(150, convert(150.0, Units.METRES))
        assertNull(convert(null, Units.YARDS))
    }
}

class OsmTest {
    @Test fun holeDrawnGreenToTeeIsFlippedAndPinAttached() {
        val poly = rect(-10, 135, 10, 165)
        val json = osm(
            way(mapOf("golf" to "green"), poly, true),
            way(mapOf("golf" to "hole", "ref" to "1", "par" to "4"), listOf(pt(0, 150), pt(0, -200))),
            node(mapOf("golf" to "pin"), pt(3, 155)),
        )
        val c = Osm.parseCourse(json)
        assertEquals(1, c.loops[0].size)
        val h = c.loops[0][0]
        assertTrue(distance(h.tee, pt(0, -200)) < 1, "tee end")
        assertNotNull(h.green.pin)
        assertEquals(4, h.par)
    }

    @Test fun twoCoursesInOneOutlineSplitIntoLoops() {
        val json = osm(*(hole("1", 0, 0, 0, 300) + hole("2", 20, 310, 20, 600) +
            hole("1", 1000, 0, 1000, 300) + hole("2", 1020, 310, 1020, 600)).toTypedArray())
        val p = Osm.parseCourse(json)
        assertEquals(2, p.loops.size)
        p.loops.forEach { l ->
            assertEquals(2, l.size)
            assertTrue(abs(l[0].tee.lon - l[1].tee.lon) < 0.001, "loop mixes courses")
        }
        val pick = pickLoop(p.loops, pt(1000, -10))
        assertTrue(abs(p.loops[pick][0].tee.lon - pt(1000, 0).lon) < 1e-9)
        assertEquals(setOf("East", "West"), p.loopNames!!.toSet())
    }

    @Test fun courseNamesFromMapTags() {
        val black = mapOf("golf:course:name" to "Black")
        val red = mapOf("golf:course:name" to "Red")
        val json = osm(*(hole("Black - 1", 0, 0, 0, 300, black) + hole("Black - 2", 30, 300, 30, 600, black) +
            // Red's first tee sits right next to Black's first green: chaining alone would mix them.
            hole("Red - 1", 10, 310, 300, 310, red) + hole("Red - 2", 300, 320, 600, 320, red)).toTypedArray())
        val p = Osm.parseCourse(json)
        assertEquals(2, p.loops.size)
        assertEquals(listOf("Black", "Red"), p.loopNames!!.sorted())
        p.loops.forEach { l -> assertEquals(listOf(1, 2), l.map { it.ref }) }
    }

    @Test fun holeNumbers() {
        assertEquals(7, Osm.holeNumber(mapOf("ref" to "7")))
        assertEquals(7, Osm.holeNumber(mapOf("ref" to "Black - 7")))
        assertEquals(7, Osm.holeNumber(mapOf("name" to "Stadium 7")))
        // A hole's own name is not a course name (Whistling Straits names every hole).
        assertEquals("", Osm.courseKey(mapOf("ref" to "3", "name" to "O'Man")))
        assertEquals("Stadium", Osm.courseKey(mapOf("ref" to "7", "name" to "Stadium 7")))
        assertEquals(12, Osm.holeNumber(mapOf("ref" to "B12")))
    }

    @Test fun hazardsAndFairwaysGoToTheirHole() {
        val json = osm(*(hole("1", 0, 0, 0, 300) + hole("2", 200, 0, 200, 300)).toTypedArray(),
            way(mapOf("golf" to "bunker"), rect(10, 200, 25, 215), true),
            way(mapOf("natural" to "water"), rect(170, 100, 190, 140), true),
            way(mapOf("golf" to "fairway"), rect(-15, 60, 15, 260), true))
        val p = Osm.parseCourse(json)
        val (h1, h2) = p.loops[0]
        assertEquals(listOf(HazardKind.BUNKER), h1.hazards.map { it.kind })
        assertEquals(listOf(HazardKind.WATER), h2.hazards.map { it.kind })
        assertEquals(1, h1.fairways.size); assertEquals(0, h2.fairways.size)
    }

    @Test fun courseList() {
        val json = "{\"elements\":[" +
            "{\"type\":\"way\",\"id\":5,\"center\":{\"lat\":${pt(0, 5000).lat},\"lon\":${pt(0, 5000).lon}},\"tags\":{\"name\":\"Far\"}}," +
            "{\"type\":\"relation\",\"id\":6,\"center\":{\"lat\":${pt(0, 900).lat},\"lon\":${pt(0, 900).lon}},\"tags\":{\"name\":\"Near\"}}]}"
        val list = Osm.parseCourses(json, pt(0, 0))
        assertEquals(listOf("Near", "Far"), list.map { it.name })
        assertEquals("relation/6", list[0].id)
    }
}

class HazardTest {
    private val player = pt(0, 0)
    private val target = pt(0, 300)

    @Test fun bunkerAcrossTheLine() {
        val h = hazardsAhead(player, target, listOf(Hazard(HazardKind.BUNKER, rect(-10, 200, 10, 220))))
        assertEquals(1, h.size)
        assertEquals(Side.CENTER, h[0].side)
        near(h[0].reach, 200.0); near(h[0].carry, 220.0)
    }

    @Test fun waterOnTheRight() {
        val h = hazardsAhead(player, target, listOf(Hazard(HazardKind.WATER, rect(20, 150, 50, 190))))
        assertEquals(Side.RIGHT, h.single().side)
        near(h.single().reach, 150.0); near(h.single().carry, 190.0)
    }

    @Test fun farAwayOrBehindIsIgnored() {
        val h = hazardsAhead(player, target, listOf(
            Hazard(HazardKind.BUNKER, rect(-120, 150, -100, 170)),   // 100 m left
            Hazard(HazardKind.BUNKER, rect(-10, -60, 10, -40)),      // behind
        ))
        assertTrue(h.isEmpty())
    }

    @Test fun layupTarget() {
        val t = targetDistances(player, pt(0, 200), Green(pt(0, 300)))
        near(t.toTarget, 200.0); near(t.targetToGreen, 100.0)
    }
}

class RoundTest {
    private val fairway = rect(-15, 150, 15, 280)
    private val holes = listOf(
        Hole(1, 4, pt(0, 0), Green(pt(0, 380)), listOf(pt(0, 0), pt(0, 380)), listOf(fairway)),
        Hole(2, 3, pt(80, 400), Green(pt(80, 560)), listOf(pt(80, 400), pt(80, 560))),
    )
    private val course = Course("way/1", "Test", LAT0, LON0, listOf(holes), null, emptyList())

    @Test fun strokesPuttsUndoAndFairway() {
        var r = Round(course)
        r = r.markShot(pt(0, 0), "Dr").markShot(pt(2, 230), "7i")
        assertEquals(true, r.score.fairway)
        r = r.addPutt().addPutt()
        assertEquals(4, r.score.strokes)
        assertEquals(true, r.score.gir(4))
        r = r.undo()
        assertEquals(1, r.score.putts)
        r = r.undo().undo()
        assertEquals(1, r.score.shots.size)
        assertNull(r.score.fairway)
    }

    @Test fun missedFairway() {
        val r = Round(course).markShot(pt(0, 0)).markShot(pt(40, 230))
        assertEquals(false, r.score.fairway)
    }

    @Test fun autoAdvanceOnNextTee() {
        var r = Round(course)
        assertEquals(0, r.autoAdvance(pt(80, 405)).hole, "no strokes yet")
        r = r.markShot(pt(0, 0)).addPutt()
        assertEquals(1, r.autoAdvance(pt(80, 405)).hole)
        assertEquals(0, r.autoAdvance(pt(0, 370)).hole, "still by the green")
    }

    @Test fun statsAndProgress() {
        var r = Round(course).markShot(pt(0, 0)).markShot(pt(0, 250)).addPutt().addPutt()
        r = r.goTo(1).markShot(pt(40, 400)).addPenalty().markShot(pt(40, 500)).addPutt()
        val s = roundStats(r)
        assertEquals(8, s.strokes); assertEquals(7, s.par); assertEquals(1, s.toPar)
        assertEquals(1, s.girs); assertEquals(2, s.girChances)
        val p = shotProgress(r.score, pt(40, 530))
        near(p.lastShot, 100.0); near(p.sinceLast, 30.0)
    }
}

class ClubTest {
    @Test fun averagesAndSuggestion() {
        val shots = listOf(ClubShot("7i", 140.0), ClubShot("7i", 150.0), ClubShot("7i", 145.0),
            ClubShot("Dr", 230.0), ClubShot("Dr", 240.0), ClubShot("PW", 100.0))
        val avg = clubAverages(shots)
        assertEquals(listOf("Dr", "7i", "PW"), avg.map { it.club })
        near(avg[1].average, 145.0)
        assertEquals("7i", suggestClub(150.0, avg)?.club)
        assertEquals("Dr", suggestClub(250.0, avg)?.club)
        assertNull(suggestClub(100.0, avg.filter { it.club == "PW" }), "one shot isn't enough")
    }

    @Test fun measuredFromRound() {
        val s = HoleScore(listOf(Shot(pt(0, 0), "Dr"), Shot(pt(0, 220), "8i"), Shot(pt(0, 232), "LW")))
        assertEquals(listOf(ClubShot("Dr", distance(pt(0, 0), pt(0, 220)))), measuredShots(s))
    }
}

class SwingTest {
    private val ms = 1_000_000L

    /** Feeds 100 Hz samples: gyro and accel magnitudes as functions of time in ms. */
    private fun run(d: SwingDetector, totalMs: Int, gyro: (Int) -> Double, accel: (Int) -> Double): List<Long> {
        val out = ArrayList<Long>()
        for (t in 0 until totalMs step 10) {
            d.onGyro(t * ms, gyro(t).toFloat(), 0f, 0f)?.let { out.add(it) }
            d.onAccel(t * ms, 0f, 0f, accel(t).toFloat())?.let { out.add(it) }
        }
        return out
    }

    private fun bump(t: Int, at: Int, width: Int, peak: Double, base: Double) =
        if (kotlin.math.abs(t - at) <= width) peak else base

    @Test fun fullSwingIsDetectedOnce() {
        val hits = run(SwingDetector(), 4000,
            gyro = { bump(it, 1000, 120, 20.0, 1.0) },          // ~1150 deg/s around impact
            accel = { bump(it, 1040, 40, 60.0, 9.8) })          // ~6 g at impact
        assertEquals(1, hits.size)
        assertTrue(hits[0] in 880 * ms..1100 * ms)
    }

    @Test fun walkingAndPuttingAreIgnored() {
        assertTrue(run(SwingDetector(), 10000, gyro = { 2.5 + (it % 500) / 250.0 }, accel = { 9.8 + (it % 400) / 100.0 }).isEmpty())
        assertTrue(run(SwingDetector(), 4000, gyro = { bump(it, 1000, 300, 4.0, 0.5) }, accel = { bump(it, 1000, 30, 14.0, 9.8) }).isEmpty())
    }

    @Test fun fastTurnWithoutImpactIsIgnored() {
        assertTrue(run(SwingDetector(), 4000, gyro = { bump(it, 1000, 120, 20.0, 1.0) }, accel = { 11.0 }).isEmpty())
    }

    @Test fun twoSwingsFarApartBothCount() {
        val hits = run(SwingDetector(), 10000,
            gyro = { bump(it, 1000, 120, 20.0, 1.0).coerceAtLeast(bump(it, 7000, 120, 20.0, 1.0)) },
            accel = { bump(it, 1040, 40, 60.0, 9.8).coerceAtLeast(bump(it, 7040, 40, 60.0, 9.8)) })
        assertEquals(2, hits.size)
    }
}

class AcceptSwingTest {
    private val hole = Hole(1, 4, pt(0, 0), Green(pt(0, 380), null, rect(-12, 365, 12, 395)), listOf(pt(0, 0), pt(0, 380)))
    private val round = Round(Course("way/1", "Test", LAT0, LON0, listOf(listOf(hole)), null, emptyList()))

    @Test fun teeShotAccepted() = assertTrue(acceptSwing(round, pt(0, 0), 1000))

    @Test fun onTheGreenIgnored() = assertFalse(acceptSwing(round, pt(3, 378), 1000))

    @Test fun practiceSwingThenRealSwingIsOneShot() {
        val r = round.markShot(pt(0, 0), time = 1000, auto = true)
        assertFalse(acceptSwing(r, pt(2, 1), 20_000))
        assertTrue(acceptSwing(r, pt(2, 1), 90_000), "a minute later it's a new shot")
        assertTrue(acceptSwing(r, pt(0, 220), 30_000), "next shot down the fairway")
    }
}

class PlaysLikeTest {
    @Test fun uphillAddsDownhillTakesOffLess() {
        near(playsLike(150.0, 10.0, null, 0.0).metres, 160.0)
        near(playsLike(150.0, -10.0, null, 0.0).metres, 142.0)
        near(playsLike(150.0, null, null, 0.0).metres, 150.0)
    }

    @Test fun headTailAndCrossWind() {
        // 5 m/s from the north, shot heading north: straight into it.
        near(playsLike(150.0, 0.0, Wind(5.0, 0.0), 0.0).metres, 150 * (1 + 0.022 * 5), 0.01)
        // Same wind, shot heading south: straight downwind.
        near(playsLike(150.0, 0.0, Wind(5.0, 0.0), 180.0).metres, 150 * (1 - 0.011 * 5), 0.01)
        // Shot heading east: all crosswind.
        near(playsLike(150.0, 0.0, Wind(5.0, 0.0), 90.0).metres, 150.0, 0.01)
    }

    @Test fun bearings() {
        near(bearing(pt(0, 0), pt(0, 100)), 0.0, 0.01)
        near(bearing(pt(0, 0), pt(100, 0)), 90.0, 0.01)
        near(bearing(pt(0, 0), pt(-100, 0)), 270.0, 0.01)
    }

    @Test fun heightFromSamples() {
        val s = listOf(ElevPoint(pt(0, 0), 10.0), ElevPoint(pt(0, 100), 20.0))
        near(elevationAt(pt(0, 50), s), 15.0, 0.01)
        near(elevationAt(pt(0, 0), s), 10.0, 0.01)
        assertNull(elevationAt(pt(0, 1000), s))
    }

    @Test fun samplePointsAlongHole() {
        val h = Hole(1, 4, pt(0, 0), Green(pt(0, 200)), listOf(pt(0, 0), pt(0, 200)))
        val pts = elevationSamplePoints(h)
        assertTrue(pts.size in 6..7, "tee, a point every 40 m, green: ${pts.size}")
    }
}

class RecordTest {
    private val green = Green(pt(0, 380), null, rect(-12, 365, 12, 395))
    private val hole = Hole(1, 4, pt(0, 0), green, listOf(pt(0, 0), pt(0, 380)),
        fairways = listOf(rect(-15, 150, 15, 340)), hazards = listOf(Hazard(HazardKind.BUNKER, rect(20, 340, 35, 360))))
    private val course = Course("way/1", "Test", LAT0, LON0, listOf(listOf(hole)), null, emptyList())

    @Test fun recordKeepsOrderLiesAndLengths() {
        val r = Round(course).markShot(pt(0, 0), "Dr").markShot(pt(0, 240), "8i").addPutt(pt(0, 374)).addPutt()
        val rec = recordOf(r, 99)
        val h = rec.holes.single()
        assertEquals(listOf(StrokeKind.SHOT, StrokeKind.SHOT, StrokeKind.PUTT, StrokeKind.PUTT), h.sequence.map { it.kind })
        assertEquals(listOf(Lie.TEE, Lie.FAIRWAY, Lie.GREEN, Lie.GREEN), h.sequence.map { it.lie })
        near(h.sequence[0].length, 240.0)
        near(h.sequence[1].length, 134.0)
        near(h.sequence[2].toHole, 6.0)
        assertEquals(true, h.gir)
        assertEquals(4, rec.strokes)
    }

    @Test fun sandLie() {
        assertEquals(Lie.SAND, lieAt(hole, pt(27, 350)))
        assertEquals(Lie.ROUGH, lieAt(hole, pt(60, 200)))
    }

    @Test fun strokesGainedAddsUp() {
        // Par 4 in 4: drive, approach to 6 m, two putts. Total SG = E(tee) - 4.
        val r = Round(course).markShot(pt(0, 0), "Dr").markShot(pt(0, 240), "8i").addPutt(pt(0, 374)).addPutt()
        val sg = strokesGained(recordOf(r, 99))
        assertEquals(1, sg.holesCounted)
        near(sg.total, Baseline.expected(Lie.TEE, 380.0) - 4, 1e-3)
        assertTrue(sg.offTee != 0.0 && sg.approach != 0.0 && sg.putting != 0.0)
        assertEquals(0.0, sg.aroundGreen)
    }

    @Test fun penaltyCountsAgainstTheShot() {
        val r = Round(course).markShot(pt(0, 0), "Dr").addPenalty().markShot(pt(0, 240)).addPutt(pt(0, 374)).addPutt()
        val sg = strokesGained(recordOf(r, 99))
        near(sg.total, Baseline.expected(Lie.TEE, 380.0) - 5, 1e-3)
    }

    @Test fun baselineIsMonotonicOnTheGreen() {
        assertTrue(Baseline.expected(Lie.GREEN, 1.0) < Baseline.expected(Lie.GREEN, 3.0))
        assertTrue(Baseline.expected(Lie.ROUGH, 100.0) > Baseline.expected(Lie.FAIRWAY, 100.0))
    }

    @Test fun recordRoundTripsAsJson() {
        val r = Round(course).markShot(pt(0, 0), "Dr").addPutt()
        val rec = recordOf(r, 99)
        val j = kotlinx.serialization.json.Json.encodeToString(RoundRecord.serializer(), rec)
        assertEquals(rec, kotlinx.serialization.json.Json.decodeFromString(RoundRecord.serializer(), j))
    }
}
