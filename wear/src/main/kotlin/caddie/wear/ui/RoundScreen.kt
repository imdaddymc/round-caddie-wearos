package caddie.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.wear.compose.foundation.SwipeToDismissBoxState
import androidx.wear.compose.foundation.edgeSwipeToDismiss
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CompactButton
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.Switch
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.ToggleChip
import caddie.core.Green
import caddie.core.HazardKind
import caddie.core.LatLon
import caddie.core.PlaysLike
import caddie.core.bearing
import caddie.core.distance
import caddie.core.elevationAt
import caddie.core.playsLike
import caddie.core.Side
import caddie.core.convert
import caddie.core.greenDistances
import caddie.core.hazardsAhead
import caddie.core.nearestGreenOf
import caddie.core.shotProgress
import caddie.core.suggestClub
import caddie.core.targetDistances
import caddie.wear.CaddieState
import caddie.wear.RoundController
import kotlin.math.abs

private const val PAGES = 4

@Composable
fun RoundScreen(state: CaddieState, controller: RoundController, nav: NavHostController, box: SwipeToDismissBoxState) {
    val round = state.round ?: return
    if (state.ambient) { AmbientScreen(state); return }

    val pager = rememberPagerState(pageCount = { PAGES })
    // Layup spot tapped on the map, per hole.
    var target by remember(round.hole) { mutableStateOf<LatLon?>(null) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pager,
            // A swipe in from the left edge still goes back, even from the pages.
            modifier = Modifier.fillMaxSize().edgeSwipeToDismiss(box),
            beyondViewportPageCount = 0,
        ) { page ->
            when (page) {
                0 -> DistancePage(state, controller, nav, pager)
                1 -> MapPage(state, target) { target = it }
                2 -> HazardPage(state)
                else -> MorePage(state, controller, nav)
            }
        }
        PageDots(pager, Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp))
    }
}

@Composable
private fun PageDots(pager: PagerState, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(PAGES) { i ->
            Box(Modifier.size(5.dp).clip(CircleShape).background(if (pager.currentPage == i) Color.White else Color(0xFF555555)))
        }
    }
}

/** The target the distances are to: this hole's green, or the nearest green on the course. */
private fun targetGreen(state: CaddieState): Green? {
    val r = state.round ?: return null
    return r.currentHole?.green ?: state.fix?.let { nearestGreenOf(r.course.greens, it.at) }
}

private fun gpsColor(acc: Int?) = when {
    acc == null -> Color(0xFF555555)
    acc <= 8 -> Fairway
    acc <= 20 -> Flag
    else -> Danger
}

@Composable
private fun DistancePage(state: CaddieState, controller: RoundController, nav: NavHostController, pager: PagerState) {
    val round = state.round ?: return
    val hole = round.currentHole
    val green = targetGreen(state)
    val here = state.fix?.at
    val d = if (here != null && green != null) greenDistances(here, green) else null
    val u = state.units
    val progress = shotProgress(round.score, here)
    val club = d?.center?.let { suggestClub(it, state.clubs)?.club }
    var showTips by remember { mutableStateOf(!controller.seenTips) }

    // Turning the crown (or bezel) changes hole.
    val focus = remember { FocusRequester() }
    var spin by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(pager.currentPage) { if (pager.currentPage == 0) runCatching { focus.requestFocus() } }

    BoxWithConstraints(
        Modifier.fillMaxSize()
            .onRotaryScrollEvent { e ->
                spin += e.verticalScrollPixels
                if (abs(spin) > 80f) {
                    val step = if (spin > 0) 1 else -1
                    spin = 0f
                    controller.edit { it.goTo(it.hole + step) }
                }
                true
            }
            .focusRequester(focus)
            .focusable(),
    ) {
        // Small round watches are 192dp across; most are 210-230dp.
        val small = maxWidth < 200.dp
        val big = if (small) 50.sp else 60.sp
        val side = if (small) 18.sp else 21.sp

        TimeText()
        Column(
            Modifier.fillMaxSize().padding(top = if (small) 22.dp else 26.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(gpsColor(state.fix?.accuracy)))
                Spacer(Modifier.width(4.dp))
                Text(
                    if (hole != null) "HOLE ${hole.ref}" + (if (hole.par > 0) "  PAR ${hole.par}" else "") else "NEAREST GREEN",
                    fontSize = 12.sp, color = Muted, fontWeight = FontWeight.Bold,
                )
            }
            Text("B ${convert(d?.back, u).orDash()}", fontFamily = Digits, fontSize = side, color = Muted)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(convert(d?.center, u).orDash(), fontFamily = Digits, fontSize = big, color = Color.White, lineHeight = big)
                Text(u.label(), fontSize = 12.sp, color = Muted, modifier = Modifier.padding(bottom = 10.dp, start = 2.dp))
            }
            val plays = playsLikeTo(state, green?.target)
            Row(verticalAlignment = Alignment.Bottom) {
                Text("F ${convert(d?.front, u).orDash()}", fontFamily = Digits, fontSize = side, color = Muted)
                // Plays-like: the centre distance adjusted for height and wind, when it differs.
                if (plays != null && kotlin.math.abs(plays.metres - (d?.center ?: plays.metres)) >= 2) {
                    Text("  plays ", fontSize = 11.sp, color = Flag, modifier = Modifier.padding(bottom = 2.dp))
                    Text("${convert(plays.metres, u)}", fontFamily = Digits, fontSize = side, color = Flag)
                }
            }
            val autoNote = rememberRecent(state.autoShotAt, 8_000)
            Text(
                if (autoNote) "Shot detected \u00b7 Undo if not" else buildString {
                    append("Strokes ${round.score.strokes}")
                    progress.sinceLast?.let { append("  ·  so far ${convert(it, u)}") }
                        ?: progress.lastShot?.let { append("  ·  last ${convert(it, u)}") }
                    if (club != null && progress.sinceLast == null) append("  ·  $club")
                },
                fontSize = 11.sp, color = if (autoNote) Flag else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                CompactButton(onClick = { controller.edit { it.undo() } }, colors = ButtonDefaults.secondaryButtonColors()) {
                    Text("Undo", fontSize = 9.sp)
                }
                Button(
                    onClick = {
                        controller.markShot()
                        if (state.trackClubs && state.fix != null) nav.navigate(Routes.CLUB)
                    },
                    colors = ButtonDefaults.primaryButtonColors(),
                    modifier = Modifier.size(ButtonDefaults.DefaultButtonSize),
                ) { Text("Shot", fontWeight = FontWeight.Bold) }
                CompactButton(onClick = { controller.edit { it.addPutt() } }, colors = ButtonDefaults.secondaryButtonColors()) {
                    Text("Putt", fontSize = 9.sp)
                }
            }
        }

        // Previous and next hole, at the edges.
        if (hole != null) {
            val holes = round.course.holes
            val prev = holes.getOrNull(round.hole - 1)
            val next = holes.getOrNull(round.hole + 1)
            if (prev != null) EdgeTap("‹ ${prev.ref}", Modifier.align(Alignment.CenterStart)) { controller.edit { it.goTo(it.hole - 1) } }
            if (next != null) EdgeTap("${next.ref} ›", Modifier.align(Alignment.CenterEnd)) { controller.edit { it.goTo(it.hole + 1) } }
        }

        if (showTips) {
            Box(
                Modifier.fillMaxSize().background(Color(0xEE000000)).clickable { showTips = false; controller.seenTips = true },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Shot: mark where you hit from\nPutt: add a putt\nCrown or arrows: change hole\nSwipe left: map, hazards, more\n\nTap to start",
                    fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(20.dp),
                )
            }
        }
    }
}

/** The plays-like distance from the player to [target], or null when heights and wind aren't known. */
private fun playsLikeTo(state: CaddieState, target: LatLon?): PlaysLike? {
    if (!state.playsLike || target == null) return null
    val here = state.fix?.at ?: return null
    val heights = state.round?.course?.elevation.orEmpty()
    val from = elevationAt(here, heights)
    val to = elevationAt(target, heights)
    val rise = if (from != null && to != null) to - from else null
    if (rise == null && state.wind == null) return null
    return playsLike(distance(here, target), rise, state.wind, bearing(here, target))
}

/** True for [forMs] after an event at [atElapsed] (SystemClock.elapsedRealtime), then false again. */
@Composable
private fun rememberRecent(atElapsed: Long, forMs: Long): Boolean {
    var on by remember(atElapsed) {
        mutableStateOf(atElapsed > 0 && android.os.SystemClock.elapsedRealtime() - atElapsed < forMs)
    }
    LaunchedEffect(atElapsed) {
        if (on) { kotlinx.coroutines.delay(forMs - (android.os.SystemClock.elapsedRealtime() - atElapsed)); on = false }
    }
    return on
}

@Composable
private fun EdgeTap(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.width(48.dp).height(64.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 14.sp, color = Muted, fontFamily = Digits) }
}

@Composable
private fun MapPage(state: CaddieState, target: LatLon?, onTarget: (LatLon?) -> Unit) {
    val round = state.round ?: return
    val hole = round.currentHole
    val here = state.fix?.at
    val u = state.units
    if (hole == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No hole map in Nearest green mode", textAlign = TextAlign.Center, color = Muted, modifier = Modifier.padding(24.dp))
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        HoleMap(hole, here, state.fix?.accuracy, target, onTarget, Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.TopCenter).padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (target != null && here != null) {
                val t = targetDistances(here, target, hole.green)
                Text("${convert(t.toTarget, u)}", fontFamily = Digits, fontSize = 26.sp, color = Flag)
                Text("then ${convert(t.targetToGreen, u)} to pin", fontSize = 11.sp, color = Color.White)
            } else {
                val c = here?.let { greenDistances(it, hole.green).center }
                Text(convert(c, u).orDash(), fontFamily = Digits, fontSize = 26.sp)
                Text("tap for a layup", fontSize = 11.sp, color = Muted)
            }
        }
        Text("${hole.ref}", fontFamily = Digits, fontSize = 16.sp, color = Muted,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
    }
}

@Composable
private fun HazardPage(state: CaddieState) {
    val round = state.round ?: return
    val hole = round.currentHole
    val here = state.fix?.at
    val u = state.units
    val list = if (hole != null && here != null) hazardsAhead(here, hole.green.target, hole.hazards) else emptyList()
    ListScreen {
        item { ListHeader { Text("Hazards") } }
        when {
            hole == null -> item { Text("Not available in Nearest green mode", color = Muted, textAlign = TextAlign.Center) }
            here == null -> item { Text("Waiting for GPS...", color = Muted) }
            list.isEmpty() -> item {
                Text(
                    if (hole.hazards.isEmpty()) "No bunkers or water mapped on this hole" else "Nothing left between you and the green",
                    color = Muted, textAlign = TextAlign.Center, fontSize = 13.sp,
                )
            }
        }
        itemsIndexed(list) { _, h ->
            val name = if (h.kind == HazardKind.WATER) "Water" else "Bunker"
            val where = when (h.side) { Side.LEFT -> "left"; Side.RIGHT -> "right"; Side.CENTER -> "in play" }
            Chip(
                modifier = Modifier.fillMaxWidth(),
                onClick = {},
                colors = ChipDefaults.chipColors(backgroundColor = if (h.kind == HazardKind.WATER) Color(0xFF173A55) else Color(0xFF4A4231)),
                label = {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("$name · $where", fontSize = 14.sp)
                        Text("${convert(h.reach, u)}", fontFamily = Digits, fontSize = 18.sp)
                    }
                },
                secondaryLabel = { Text("carry ${convert(h.carry, u)} ${u.label()}") },
            )
        }
    }
}

@Composable
private fun MorePage(state: CaddieState, controller: RoundController, nav: NavHostController) {
    val round = state.round ?: return
    val hole = round.currentHole
    ListScreen {
        item { ListHeader { Text(round.course.name, maxLines = 2, textAlign = TextAlign.Center) } }
        item {
            Chip(modifier = Modifier.fillMaxWidth(), onClick = { nav.navigate(Routes.SCORECARD) }, colors = ChipDefaults.primaryChipColors(),
                label = { Text("Scorecard") })
        }
        item {
            Chip(modifier = Modifier.fillMaxWidth(), onClick = { controller.edit { it.addPenalty() } }, colors = ChipDefaults.secondaryChipColors(),
                label = { Text("Add penalty stroke") },
                secondaryLabel = if (round.score.penalties > 0) { { Text("${round.score.penalties} on this hole") } } else null)
        }
        if (hole != null && hole.par >= 4) {
            item {
                val fw = round.score.fairway == true
                ToggleChip(
                    modifier = Modifier.fillMaxWidth(),
                    checked = fw,
                    onCheckedChange = { v -> controller.edit { it.setFairway(v) } },
                    label = { Text("Fairway hit") },
                    secondaryLabel = { Text(if (round.score.fairway == null) "Not set" else if (fw) "Yes" else "No") },
                    toggleControl = { Switch(checked = fw) },
                )
            }
        }
        item {
            Chip(modifier = Modifier.fillMaxWidth(), onClick = { nav.navigate(Routes.CLUBS) }, colors = ChipDefaults.secondaryChipColors(),
                label = { Text("Club distances") })
        }
        item {
            Chip(modifier = Modifier.fillMaxWidth(), onClick = { nav.navigate(Routes.SETTINGS) }, colors = ChipDefaults.secondaryChipColors(),
                label = { Text("Settings") })
        }
        item {
            Chip(modifier = Modifier.fillMaxWidth(), onClick = { nav.navigate(Routes.END) }, colors = ChipDefaults.secondaryChipColors(),
                label = { Text("End round", color = Flag) })
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

/**
 * Always-on screen when the wrist drops: just the distances, thin and mostly black,
 * so it uses little power and avoids burn-in.
 */
@Composable
private fun AmbientScreen(state: CaddieState) {
    val round = state.round ?: return
    val hole = round.currentHole
    val here = state.fix?.at
    val green = targetGreen(state)
    val d = if (here != null && green != null) greenDistances(here, green) else null
    val u = state.units
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (hole != null) "HOLE ${hole.ref}" else "GREEN", fontSize = 12.sp, color = Color.Gray)
            Text("${convert(d?.back, u).orDash()}", fontSize = 18.sp, color = Color.Gray, fontWeight = FontWeight.Light)
            Text(convert(d?.center, u).orDash(), fontSize = 52.sp, color = Color.White, fontWeight = FontWeight.Light)
            Text("${convert(d?.front, u).orDash()}", fontSize = 18.sp, color = Color.Gray, fontWeight = FontWeight.Light)
        }
    }
}
