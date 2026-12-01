package caddie.wear.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Switch
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.ToggleChip
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import androidx.wear.compose.navigation.rememberSwipeDismissableNavHostState
import caddie.core.CLUBS
import caddie.core.Units
import caddie.core.convert
import caddie.core.distance
import caddie.core.roundStats
import caddie.core.suggestClub
import caddie.wear.CaddieState
import caddie.wear.Gps
import caddie.wear.RoundController
import kotlinx.coroutines.launch

object Routes {
    const val HOME = "home"
    const val LOOPS = "loops"
    const val ROUND = "round"
    const val CLUB = "club"
    const val SCORECARD = "scorecard"
    const val CLUBS = "clubs"
    const val SETTINGS = "settings"
    const val END = "end"
}

@Composable
fun CaddieApp(controller: RoundController, onRequestPermission: () -> Unit) {
    CaddieTheme {
        val state by controller.state.collectAsStateWithLifecycle()
        val nav = rememberSwipeDismissableNavController()
        val boxState = rememberSwipeToDismissBoxState()
        val navState = rememberSwipeDismissableNavHostState(boxState)
        // Open straight onto the round when one is in play.
        val start = remember { if (controller.state.value.roundActive) Routes.ROUND else Routes.HOME }

        SwipeDismissableNavHost(navController = nav, startDestination = start, state = navState) {
            composable(Routes.HOME) { HomeScreen(state, controller, nav, onRequestPermission) }
            composable(Routes.LOOPS) { LoopScreen(state, controller, nav) }
            composable(Routes.ROUND) {
                if (state.round == null) {
                    // Round ended (or timed out): go back to the course list.
                    LaunchedEffect(Unit) {
                        if (!nav.popBackStack(Routes.HOME, inclusive = false)) nav.navigate(Routes.HOME) { popUpTo(0) }
                    }
                } else {
                    RoundScreen(state, controller, nav, boxState)
                }
            }
            composable(Routes.CLUB) { ClubPickScreen(state, controller, nav) }
            composable(Routes.SCORECARD) { ScorecardScreen(state, controller, nav) }
            composable(Routes.CLUBS) { ClubsScreen(state) }
            composable(Routes.SETTINGS) { SettingsScreen(state, controller, onRequestPermission) }
            composable(Routes.END) { EndScreen(state, controller, nav) }
        }
    }
}

/** A scrolling list screen with the time at the top and a scroll bar. */
@Composable
fun ListScreen(content: ScalingLazyListScope.() -> Unit) {
    val listState = rememberScalingLazyListState()
    Scaffold(
        timeText = { TimeText() },
        vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) },
    ) {
        ScalingLazyColumn(
            modifier = Modifier.fillMaxWidth(),
            state = listState,
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

@Composable
private fun WideChip(label: String, secondary: String? = null, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Chip(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        enabled = enabled,
        colors = if (primary) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors(),
        label = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        secondaryLabel = secondary?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
    )
}

@Composable
private fun Note(text: String, color: Color = Muted) {
    Text(text, color = color, fontSize = 13.sp, textAlign = TextAlign.Center,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
}

private fun awayText(m: Double, units: Units): String {
    val km = m / 1000
    return if (units == Units.METRES) (if (km < 10) "%.1f".format(km) else "${km.toInt()}") + " km away"
    else (km / 1.609).let { mi -> (if (mi < 10) "%.1f".format(mi) else "${mi.toInt()}") + " mi away" }
}

@Composable
fun HomeScreen(state: CaddieState, controller: RoundController, nav: NavHostController, onRequestPermission: () -> Unit) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    fun open(block: suspend () -> RoundController.Opened) {
        error = null
        scope.launch {
            when (val r = block()) {
                RoundController.Opened.Playing -> nav.navigate(Routes.ROUND)
                RoundController.Opened.PickLoop -> nav.navigate(Routes.LOOPS)
                is RoundController.Opened.Failed -> error = r.message
            }
        }
    }
    val busy = state.loadingCourse != null

    ListScreen {
        item { ListHeader { Text("Round Caddie") } }
        if (state.gps == Gps.NO_PERMISSION) {
            item { Note("Round Caddie needs your location to measure distances on the course.") }
            item { WideChip("Allow location", primary = true, onClick = onRequestPermission) }
        }
        state.round?.let { r ->
            item {
                WideChip("Resume round", r.course.name + (r.currentHole?.let { " · hole ${it.ref}" } ?: ""), primary = true) {
                    nav.navigate(Routes.ROUND)
                }
            }
        }
        if (busy) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Loading ${state.loadingCourse}...", fontSize = 13.sp, maxLines = 2)
                }
            }
            item { Note("Map servers can be slow. It's a one-time wait per course.") }
        }
        error?.let { item { Note(it, Flag) } }
        when {
            state.gps == Gps.WAITING && state.fix == null -> item { Note("Waiting for GPS...") }
            state.gps == Gps.ERROR -> item { Note("GPS isn't available. Check that location is on.", Flag) }
            state.searching -> item { Note("Finding golf courses...") }
        }
        state.message?.let { item { Note(it, Flag) } }
        state.courses?.let { list ->
            if (list.isEmpty() && !state.searching) item { Note("No golf courses found within 15 km.") }
            itemsIndexed(list) { _, c ->
                WideChip(c.name, awayText(c.dist, state.units), enabled = !busy) { open { controller.openCourse(c) } }
            }
        }
        if (state.fix != null) {
            item { WideChip("Nearest green", "Any course", enabled = !busy) { open { controller.openNearestGreens() } } }
            item { WideChip("Search again", enabled = !state.searching && !busy) { controller.findCourses() } }
        }
        item { WideChip("My club distances") { nav.navigate(Routes.CLUBS) } }
        item { WideChip("Settings") { nav.navigate(Routes.SETTINGS) } }
        item { Note("Course maps © OpenStreetMap contributors") }
    }
}

@Composable
fun LoopScreen(state: CaddieState, controller: RoundController, nav: NavHostController) {
    val course = state.pickLoop
    if (course == null) { ListScreen { item { Note("No course to choose.") } }; return }
    val first = caddie.core.pickLoop(course.loops, state.fix?.at)
    val order = listOf(first) + course.loops.indices.filter { it != first }
    ListScreen {
        item { ListHeader { Text(course.name, maxLines = 2, textAlign = TextAlign.Center) } }
        itemsIndexed(order) { i, li ->
            val loop = course.loops[li]
            val par = loop.sumOf { it.par }
            val sub = "${loop.size} holes" + (if (par > 0) " · par $par" else "") + (if (i == 0 && state.fix != null) " · nearest" else "")
            WideChip(course.loopName(li) + if (course.loopNames != null) " course" else "", sub, primary = i == 0) {
                controller.chooseLoop(li)
                nav.navigate(Routes.ROUND) { popUpTo(Routes.HOME) }
            }
        }
    }
}

/** After marking a shot: which club? The likeliest club for the distance to the green comes first. */
@Composable
fun ClubPickScreen(state: CaddieState, controller: RoundController, nav: NavHostController) {
    val round = state.round
    val from = round?.score?.shots?.lastOrNull()?.at
    val toGreen = from?.let { f -> round.currentHole?.green?.target?.let { distance(f, it) } }
    val suggested = toGreen?.let { suggestClub(it, state.clubs)?.club }
        ?: if (round != null && round.score.shots.size == 1 && (round.currentHole?.par ?: 0) >= 4) "Dr" else null
    val order = listOfNotNull(suggested) + CLUBS.filter { it != suggested }
    fun pick(c: String?) { controller.edit { it.setClubOfLastShot(c) }; nav.popBackStack() }
    ListScreen {
        item { ListHeader { Text("Club for this shot?") } }
        toGreen?.let { item { Note("${convert(it, state.units)} ${state.units.label()} to the green") } }
        itemsIndexed(order) { i, c ->
            val avg = state.clubs.firstOrNull { it.club == c }
            WideChip(c, avg?.let { "avg ${convert(it.average, state.units)} ${state.units.label()}" }, primary = i == 0 && c == suggested) { pick(c) }
        }
        item { WideChip("Skip") { pick(null) } }
    }
}

@Composable
fun ScorecardScreen(state: CaddieState, controller: RoundController, nav: NavHostController) {
    val round = state.round ?: run { ListScreen { item { Note("No round in play.") } }; return }
    val stats = roundStats(round)
    ListScreen {
        item { ListHeader { Text("Scorecard") } }
        item {
            val tp = stats.toPar
            Text(
                (if (stats.par == 0) "${stats.strokes}" else if (tp == 0) "E" else if (tp > 0) "+$tp" else "$tp") +
                    "  thru ${stats.holesPlayed}",
                fontFamily = Digits, fontSize = 28.sp,
            )
        }
        item {
            Note("Putts ${stats.putts}" +
                (if (stats.fairwayChances > 0) " · FW ${stats.fairwaysHit}/${stats.fairwayChances}" else "") +
                (if (stats.girChances > 0) " · GIR ${stats.girs}/${stats.girChances}" else ""))
        }
        itemsIndexed(round.scores) { i, s ->
            val h = round.course.holes.getOrNull(i)
            val par = h?.par ?: 0
            val label = if (h != null) "Hole ${h.ref}" + (if (par > 0) "  ·  par $par" else "") else "Nearest green"
            val color = when {
                s.strokes == 0 || par == 0 -> Color.White
                s.strokes < par -> Fairway
                s.strokes > par -> Flag
                else -> Color.White
            }
            Chip(
                modifier = Modifier.fillMaxWidth(),
                onClick = { controller.edit { it.goTo(i) }; nav.popBackStack(Routes.ROUND, inclusive = false) },
                colors = if (i == round.hole) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors(),
                label = {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(label, fontSize = 14.sp)
                        Text(if (s.strokes == 0) "–" else "${s.strokes}", fontFamily = Digits, fontSize = 20.sp,
                            color = if (i == round.hole) Color.Black else color)
                    }
                },
                secondaryLabel = if (s.putts > 0) { { Text("${s.putts} putt" + if (s.putts > 1) "s" else "") } } else null,
            )
        }
    }
}

@Composable
fun ClubsScreen(state: CaddieState) {
    ListScreen {
        item { ListHeader { Text("Club distances") } }
        if (state.clubs.isEmpty()) {
            item { Note("Mark each shot and pick the club. After a few rounds your average for each club shows here, and the app suggests a club for each distance.") }
        }
        itemsIndexed(state.clubs) { _, c ->
            Chip(
                modifier = Modifier.fillMaxWidth(),
                onClick = {},
                colors = ChipDefaults.secondaryChipColors(),
                label = {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(c.club, fontSize = 16.sp)
                        Text("${convert(c.average, state.units)} ${state.units.label()}", fontFamily = Digits, fontSize = 20.sp)
                    }
                },
                secondaryLabel = { Text("${c.count} shots · longest ${convert(c.longest, state.units)}") },
            )
        }
    }
}

@Composable
fun SettingsScreen(state: CaddieState, controller: RoundController, onRequestPermission: () -> Unit) {
    ListScreen {
        item { ListHeader { Text("Settings") } }
        item {
            ToggleChip(
                modifier = Modifier.fillMaxWidth(),
                checked = state.units == Units.METRES,
                onCheckedChange = { controller.setUnits(if (it) Units.METRES else Units.YARDS) },
                label = { Text("Metres") },
                secondaryLabel = { Text(if (state.units == Units.METRES) "Distances in metres" else "Distances in yards") },
                toggleControl = { Switch(checked = state.units == Units.METRES) },
            )
        }
        item {
            ToggleChip(
                modifier = Modifier.fillMaxWidth(),
                checked = state.autoAdvance,
                onCheckedChange = controller::setAutoAdvance,
                label = { Text("Next hole at its tee") },
                secondaryLabel = { Text("Moves on by itself") },
                toggleControl = { Switch(checked = state.autoAdvance) },
            )
        }
        item {
            ToggleChip(
                modifier = Modifier.fillMaxWidth(),
                checked = state.trackClubs,
                onCheckedChange = controller::setTrackClubs,
                label = { Text("Ask for the club") },
                secondaryLabel = { Text("After each shot") },
                toggleControl = { Switch(checked = state.trackClubs) },
            )
        }
        item {
            ToggleChip(
                modifier = Modifier.fillMaxWidth(),
                checked = state.playsLike,
                onCheckedChange = controller::setPlaysLike,
                label = { Text("Plays-like distance") },
                secondaryLabel = { Text("Adjusts for height and wind") },
                toggleControl = { Switch(checked = state.playsLike) },
            )
        }
        if (state.canDetectShots) {
            item {
                ToggleChip(
                    modifier = Modifier.fillMaxWidth(),
                    checked = state.autoShots,
                    onCheckedChange = controller::setAutoShots,
                    label = { Text("Detect shots") },
                    secondaryLabel = { Text("Marks full swings for you") },
                    toggleControl = { Switch(checked = state.autoShots) },
                )
            }
        }
        item {
            ToggleChip(
                modifier = Modifier.fillMaxWidth(),
                checked = state.trackWorkout,
                onCheckedChange = { on ->
                    controller.setTrackWorkout(on)
                    if (on && !controller.workoutPermitted()) onRequestPermission()
                },
                label = { Text("Log as workout") },
                secondaryLabel = { Text("Heart rate, steps, calories") },
                toggleControl = { Switch(checked = state.trackWorkout) },
            )
        }
        item { Note("Course, hole and hazard outlines come from OpenStreetMap. Anyone can add a missing course at openstreetmap.org.") }
    }
}

@Composable
fun EndScreen(state: CaddieState, controller: RoundController, nav: NavHostController) {
    val round = state.round
    ListScreen {
        item { ListHeader { Text("End round?") } }
        if (round != null) {
            val s = roundStats(round)
            item { Note("${s.strokes} strokes over ${s.holesPlayed} holes" + if (s.par > 0) " (par ${s.par})" else "") }
        }
        item {
            Button(
                onClick = {
                    controller.endRound()
                    nav.navigate(Routes.HOME) { popUpTo(0) }
                },
                colors = ButtonDefaults.primaryButtonColors(),
                modifier = Modifier.padding(4.dp),
            ) { Text("End") }
        }
        item { WideChip("Keep playing") { nav.popBackStack() } }
    }
}
