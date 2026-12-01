package caddie.wear

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import caddie.core.ClubAverage
import caddie.core.Course
import caddie.core.CourseSummary
import caddie.core.Osm
import caddie.core.Round
import caddie.core.Units
import caddie.core.acceptSwing
import caddie.core.recordOf
import caddie.core.Wind
import caddie.core.elevationSamplePoints
import caddie.core.clubAverages
import caddie.core.convert
import caddie.core.greenDistances
import caddie.core.nearestGreenOf
import caddie.core.measuredShots
import caddie.wear.data.Fix
import caddie.wear.data.LocationSource
import caddie.wear.data.Overpass
import caddie.wear.data.Settings
import caddie.wear.data.ShotSensor
import caddie.wear.data.PhoneSync
import caddie.wear.data.Workout
import caddie.wear.data.OpenMeteo
import caddie.wear.data.Storage
import caddie.wear.glance.Glance
import caddie.wear.glance.GlanceUpdates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Gps { NO_PERMISSION, WAITING, OK, ERROR }

data class CaddieState(
    val fix: Fix? = null,
    val gps: Gps = Gps.NO_PERMISSION,
    /** Nearby courses; null until the first search finishes. */
    val courses: List<CourseSummary>? = null,
    val searching: Boolean = false,
    val message: String? = null,
    val loadingCourse: String? = null,
    /** A club with several courses, waiting for the player to pick which one to play. */
    val pickLoop: Course? = null,
    val round: Round? = null,
    val units: Units = Units.YARDS,
    val autoAdvance: Boolean = true,
    val trackClubs: Boolean = true,
    val autoShots: Boolean = true,
    val playsLike: Boolean = true,
    /** Wind at the course now, for plays-like distances. */
    val wind: Wind? = null,
    /** The watch has the motion sensors for automatic shot detection. */
    val canDetectShots: Boolean = false,
    val trackWorkout: Boolean = true,
    /** When the motion sensors last marked a shot (elapsed ms), for the "shot detected" note. */
    val autoShotAt: Long = 0,
    val clubs: List<ClubAverage> = emptyList(),
    val ambient: Boolean = false,
) {
    val roundActive: Boolean get() = round?.active == true
}

/**
 * Everything the app knows, shared by the screens and the round service: GPS, course
 * lookup, and the round in play. Lives as long as the app process.
 */
class RoundController(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val storage = Storage(context)
    private val settings = Settings(context)
    private val overpass = Overpass(context)
    private val location = LocationSource(context)

    private val _state = MutableStateFlow(
        CaddieState(
            round = storage.round()?.takeIf { it.active && fresh(it) },
            units = settings.units,
            autoAdvance = settings.autoAdvance,
            trackClubs = settings.trackClubs,
            autoShots = settings.autoShots,
            playsLike = settings.playsLike,
            trackWorkout = settings.trackWorkout,
        )
    )
    val state: StateFlow<CaddieState> = _state.asStateFlow()

    private var historyShots = storage.clubShots()
    private var uiVisible = false
    private var gpsJob: Job? = null
    private var gpsInterval = 0L

    private val shotSensor = ShotSensor(context) { onSwing() }

    private val workout = Workout(context)

    init {
        refreshClubs()
        _state.update { it.copy(canDetectShots = shotSensor.available) }
        updateSensors()
        // Pick the workout back up if the app was restarted mid-round.
        _state.value.round?.let { r -> if (settings.trackWorkout) scope.launch { workout.start(r.startedAt) } }
    }

    fun workoutPermitted() = workout.hasPermission()

    /** After the permission prompt: start the workout for a round already in play. */
    fun onWorkoutPermission() {
        val r = _state.value.round ?: return
        if (settings.trackWorkout && workout.hasPermission()) scope.launch { workout.start(r.startedAt) }
    }

    // ---------- automatic shot detection ----------

    /** Motion sensors run only during a round with the setting on. */
    private fun updateSensors() {
        val s = _state.value
        if (s.roundActive && s.autoShots && s.round?.greensOnly == false) shotSensor.start() else shotSensor.stop()
    }

    private fun onSwing() {
        val s = _state.value
        val r = s.round ?: return
        val now = System.currentTimeMillis()
        if (!acceptSwing(r, s.fix?.at, now)) return
        save(r.markShot(s.fix?.at, time = now, auto = true).copy(touchedAt = now))
        refreshClubs()
        _state.update { it.copy(autoShotAt = android.os.SystemClock.elapsedRealtime()) }
        buzz(double = true)
    }

    // ---------- GPS ----------

    fun onPermission(granted: Boolean) {
        _state.update { it.copy(gps = if (granted) (if (it.fix != null) Gps.OK else Gps.WAITING) else Gps.NO_PERMISSION) }
        updateGps()
    }

    fun setVisible(visible: Boolean) { uiVisible = visible; updateGps() }

    fun setAmbient(ambient: Boolean) { _state.update { it.copy(ambient = ambient) }; updateGps() }

    /**
     * GPS runs while the app is on screen or a round is in play. It asks for a fix every
     * second while the player is looking, and every 4 s when the screen is dimmed or off,
     * which roughly halves the GPS battery cost over a round.
     */
    private fun updateGps() {
        val s = _state.value
        val want = s.gps != Gps.NO_PERMISSION && (uiVisible || s.roundActive)
        val interval = if (uiVisible && !s.ambient) 1000L else 4000L
        if (!want) { gpsJob?.cancel(); gpsJob = null; return }
        if (gpsJob?.isActive == true && interval == gpsInterval) return
        gpsJob?.cancel()
        gpsInterval = interval
        gpsJob = scope.launch {
            location.fixes(interval)
                .catch { _state.update { it.copy(gps = Gps.ERROR) } }
                .collect { onFix(it) }
        }
    }

    private fun onFix(f: Fix) {
        _state.update { it.copy(fix = f, gps = Gps.OK) }
        val s = _state.value
        if (s.courses == null && !s.searching) findCourses()
        val r = s.round
        if (r != null && r.active && s.autoAdvance) {
            val next = r.autoAdvance(f.at)
            if (next.hole != r.hole) { save(next); buzz() }
        }
        glances.push(glance())
        ensurePlaysLikeData()
    }

    // ---------- plays-like: heights and wind ----------

    private val meteo = OpenMeteo()
    private var windAt = 0L
    private var elevTriedAt = 0L

    /**
     * Fetches ground heights along the course once (then cached with it) and the wind
     * every 15 minutes. Cheap to call on every fix: it only starts a lookup when due.
     */
    private fun ensurePlaysLikeData() {
        val s = _state.value
        val r = s.round ?: return
        if (!s.playsLike || r.greensOnly) return
        val now = System.currentTimeMillis()
        if (now - windAt > WIND_MAX_AGE_MS) {
            windAt = now
            scope.launch { meteo.wind(r.course.lat, r.course.lon)?.let { w -> _state.update { it.copy(wind = w) } } }
        }
        if (r.course.elevation.isEmpty() && now - elevTriedAt > ELEV_RETRY_MS) {
            elevTriedAt = now
            val id = r.course.id
            scope.launch {
                val pts = r.course.holes.flatMap { elevationSamplePoints(it) }
                val heights = meteo.elevations(pts) ?: return@launch
                val cur = _state.value.round ?: return@launch
                if (cur.course.id != id) return@launch
                save(cur.copy(course = cur.course.copy(elevation = heights)))
                withContext(Dispatchers.IO) {
                    storage.course(id)?.let { c -> storage.saveCourse(c.copy(elevation = (c.elevation + heights).distinct())) }
                }
            }
        }
    }

    // ---------- tile and complication ----------

    private val glances = GlanceUpdates(context)

    /** What the tile and watch-face complication show: the hole and distances to the green. */
    fun glance(): Glance? {
        val s = _state.value
        val r = s.round?.takeIf { it.active } ?: return null
        val hole = r.currentHole
        val here = s.fix?.at
        val green = hole?.green ?: here?.let { nearestGreenOf(r.course.greens, it) }
        val d = if (here != null && green != null) greenDistances(here, green) else null
        return Glance(
            hole = hole?.ref ?: 0, par = hole?.par ?: 0, units = s.units,
            front = convert(d?.front, s.units), center = convert(d?.center, s.units), back = convert(d?.back, s.units),
        )
    }

    // ---------- courses ----------

    fun findCourses() {
        val f = _state.value.fix ?: run { _state.update { it.copy(message = "Waiting for GPS...") }; return }
        _state.update { it.copy(searching = true, message = null) }
        scope.launch {
            val json = overpass.query(Osm.coursesQuery(f.at.lat, f.at.lon))
            val list = json?.let { j -> withContext(Dispatchers.Default) { runCatching { Osm.parseCourses(j, f.at) }.getOrNull() } }
            _state.update {
                it.copy(searching = false, courses = list ?: it.courses ?: emptyList(),
                    message = if (list == null) "No signal. Course lookup failed." else null)
            }
        }
    }

    sealed interface Opened {
        data object Playing : Opened
        data object PickLoop : Opened
        data class Failed(val message: String) : Opened
    }

    suspend fun openCourse(c: CourseSummary): Opened {
        storage.course(c.id)?.let { return start(it) }
        _state.update { it.copy(loadingCourse = c.name) }
        try {
            var parsed = load(Osm.courseFeaturesQuery(c, loose = false)) ?: return Opened.Failed("Could not load the course. Try again.")
            if (parsed.loops.isEmpty() || parsed.loops[0].isEmpty()) {
                // Outline missing or drawn too small: look around the middle instead.
                parsed = load(Osm.courseFeaturesQuery(c, loose = true)) ?: return Opened.Failed("Could not load the course. Try again.")
                // A wide search can pick up a few stray holes; fewer than 6 in a row isn't a course.
                if ((parsed.loops.firstOrNull()?.size ?: 0) < 6) return Opened.Failed("No holes mapped for this course yet. Try Nearest green.")
            }
            val course = Osm.toCourse(c, parsed)
            withContext(Dispatchers.IO) { storage.saveCourse(course) }
            return start(course)
        } finally {
            _state.update { it.copy(loadingCourse = null) }
        }
    }

    suspend fun openNearestGreens(): Opened {
        val f = _state.value.fix ?: return Opened.Failed("Waiting for GPS...")
        _state.update { it.copy(loadingCourse = "greens near you") }
        try {
            val parsed = load(Osm.greensNearQuery(f.at.lat, f.at.lon)) ?: return Opened.Failed("Could not load greens. Try again.")
            if (parsed.greens.isEmpty()) return Opened.Failed("No greens mapped near you.")
            val c = Course("near/0", "Nearest green", f.at.lat, f.at.lon, emptyList(), null, parsed.greens)
            newRound(c)
            return Opened.Playing
        } finally {
            _state.update { it.copy(loadingCourse = null) }
        }
    }

    private suspend fun load(q: String): Osm.Parsed? {
        val json = overpass.query(q) ?: return null
        return withContext(Dispatchers.Default) { runCatching { Osm.parseCourse(json) }.getOrNull() }
    }

    private fun start(c: Course): Opened =
        if (c.loops.size > 1) { _state.update { it.copy(pickLoop = c) }; Opened.PickLoop }
        else { newRound(c); Opened.Playing }

    fun chooseLoop(i: Int) {
        val c = _state.value.pickLoop ?: return
        _state.update { it.copy(pickLoop = null) }
        newRound(c.withLoop(i))
    }

    // ---------- round ----------

    private fun newRound(c: Course) {
        val now = System.currentTimeMillis()
        save(Round(course = c, startedAt = now, touchedAt = now))
        if (settings.trackWorkout) scope.launch { workout.start(now) }
    }

    /** Apply a change to the round in play and save it. */
    fun edit(f: (Round) -> Round) {
        val r = _state.value.round ?: return
        save(f(r).copy(touchedAt = System.currentTimeMillis()))
        refreshClubs()
    }

    fun markShot() = edit { it.markShot(_state.value.fix?.at, time = System.currentTimeMillis()) }

    fun addPutt() = edit { it.addPutt(_state.value.fix?.at) }

    private val phone = PhoneSync(context)

    fun endRound() {
        val r = _state.value.round ?: return
        // The phone app keeps the history, works out stats and logs the workout; send it the round.
        val ended = System.currentTimeMillis()
        scope.launch {
            val w = workout.end(ended)
            if (r.scores.any { it.strokes > 0 }) runCatching { phone.send(recordOf(r, ended, w)) }
        }
        historyShots = (historyShots + measuredShots(r)).takeLast(600)
        scope.launch(Dispatchers.IO) { storage.addClubShots(measuredShots(r)) }
        save(r.copy(active = false))
        _state.update { it.copy(round = null) }
        refreshClubs()
        updateGps()
    }

    private fun save(r: Round) {
        _state.update { it.copy(round = if (r.active) r else null) }
        scope.launch(Dispatchers.IO) { storage.saveRound(r) }
        updateGps()
        updateSensors()
        glances.push(glance())
    }

    private fun refreshClubs() {
        val current = _state.value.round?.let { measuredShots(it) } ?: emptyList()
        _state.update { it.copy(clubs = clubAverages(historyShots + current)) }
    }

    private fun fresh(r: Round) = System.currentTimeMillis() - r.touchedAt < ROUND_TTL_MS

    // ---------- settings ----------

    fun setUnits(u: Units) { settings.units = u; _state.update { it.copy(units = u) } }
    fun setAutoAdvance(v: Boolean) { settings.autoAdvance = v; _state.update { it.copy(autoAdvance = v) } }
    fun setTrackClubs(v: Boolean) { settings.trackClubs = v; _state.update { it.copy(trackClubs = v) } }
    fun setPlaysLike(v: Boolean) { settings.playsLike = v; _state.update { it.copy(playsLike = v) }; ensurePlaysLikeData() }
    fun setTrackWorkout(v: Boolean) {
        settings.trackWorkout = v; _state.update { it.copy(trackWorkout = v) }
        val r = _state.value.round ?: return
        scope.launch { if (v) workout.start(r.startedAt) else workout.end(System.currentTimeMillis()) }
    }
    fun setAutoShots(v: Boolean) { settings.autoShots = v; _state.update { it.copy(autoShots = v) }; updateSensors() }
    var seenTips: Boolean
        get() = settings.seenTips
        set(v) { settings.seenTips = v }

    @Suppress("DEPRECATION")
    private fun buzz(double: Boolean = false) {
        val v = context.getSystemService(Vibrator::class.java) ?: return
        v.vibrate(
            if (double) VibrationEffect.createWaveform(longArrayOf(0, 60, 80, 60), -1)
            else VibrationEffect.createOneShot(200, VibrationEffect.DEFAULT_AMPLITUDE)
        )
    }

    private companion object {
        /** A round left alone this long is treated as finished. */
        const val ROUND_TTL_MS = 14 * 3600 * 1000L
        const val WIND_MAX_AGE_MS = 15 * 60 * 1000L
        const val ELEV_RETRY_MS = 5 * 60 * 1000L
    }
}
