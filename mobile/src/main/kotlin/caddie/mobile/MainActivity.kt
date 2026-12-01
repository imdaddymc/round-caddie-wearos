package caddie.mobile

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import androidx.compose.material3.Button
import caddie.core.HoleRecord
import caddie.core.RoundRecord
import caddie.core.StrokesGained
import caddie.core.strokesGained
import com.google.android.gms.wearable.DataItemBuffer
import com.google.android.gms.wearable.Wearable
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/** Whether rounds go to Health Connect: not installed, not yet allowed, or on. */
enum class Health { UNAVAILABLE, ASK, ON }

class MainActivity : ComponentActivity() {
    private val health = MutableStateFlow(Health.UNAVAILABLE)

    private val askHealth = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { got ->
        if (HealthPermission.getWritePermission(ExerciseSessionRecord::class) in got) {
            health.value = Health.ON
            // Log the rounds already on the phone too.
            lifecycleScope.launch { HealthLog.write(this@MainActivity, RoundStore.rounds.value) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val h by health.collectAsState()
            CaddieTheme { PhoneScreens(onDelete = ::deleteRound, health = h, onHealth = { askHealth.launch(HealthLog.permissions) }) }
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            health.value = when {
                !HealthLog.available(this@MainActivity) -> Health.UNAVAILABLE
                HealthPermission.getWritePermission(ExerciseSessionRecord::class) in HealthLog.granted(this@MainActivity) -> Health.ON
                else -> Health.ASK
            }
        }
        // Catch up on rounds that arrived while the listener couldn't run.
        Wearable.getDataClient(this).dataItems.addOnSuccessListener { buf: DataItemBuffer ->
            try { buf.forEach { RoundListenerService.saveItem(it) } } finally { buf.release() }
        }
    }

    private fun deleteRound(id: String) {
        RoundStore.delete(id)
        // Remove it from the data layer too, so it doesn't come back on the next sync.
        val uri = Uri.Builder().scheme("wear").path("${RoundListenerService.PATH}/$id").build()
        Wearable.getDataClient(this).deleteDataItems(uri)
    }
}

private val Fairway = Color(0xFF2E7D32)

@Composable
private fun CaddieTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = Color(0xFF81C784), secondary = Color(0xFFFFD54F))
    } else {
        lightColorScheme(primary = Fairway, secondary = Color(0xFFF9A825))
    }
    MaterialTheme(colorScheme = scheme) { Surface(Modifier.fillMaxSize(), content = content) }
}

private enum class Tab(val label: String, val glyph: String) { ROUNDS("Rounds", "⛳"), TRENDS("Trends", "📈") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneScreens(onDelete: (String) -> Unit, health: Health, onHealth: () -> Unit) {
    val rounds by RoundStore.rounds.collectAsState()
    var tab by rememberSaveable { mutableStateOf(Tab.ROUNDS) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val open = rounds.firstOrNull { it.id == openId }
    BackHandler(enabled = open != null) { openId = null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(open?.course ?: "Round Caddie", maxLines = 1) },
                navigationIcon = {
                    if (open != null) TextButton(onClick = { openId = null }) { Text("Back") }
                },
                actions = {
                    if (open != null) {
                        var ask by remember { mutableStateOf(false) }
                        TextButton(onClick = { ask = true }) { Text("Delete") }
                        if (ask) AlertDialog(
                            onDismissRequest = { ask = false },
                            title = { Text("Delete this round?") },
                            text = { Text("It is removed from this phone and from your stats.") },
                            confirmButton = {
                                TextButton(onClick = { ask = false; openId = null; onDelete(open.id) }) { Text("Delete") }
                            },
                            dismissButton = { TextButton(onClick = { ask = false }) { Text("Cancel") } },
                        )
                    }
                },
            )
        },
        bottomBar = {
            if (open == null) NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Text(t.glyph) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad)) {
            when {
                open != null -> RoundDetail(open)
                rounds.isEmpty() -> Empty()
                tab == Tab.ROUNDS -> RoundList(rounds, health, onHealth) { openId = it }
                else -> Trends(rounds)
            }
        }
    }
}

@Composable
private fun Empty() {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("No rounds yet", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Play a round with Round Caddie on your watch and tap End round. " +
                "It shows up here the next time your phone and watch are connected.",
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

// ---------- Formatting ----------

private val dateFmt: DateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM)
private fun date(ms: Long) = dateFmt.format(Date(ms))
private fun toPar(n: Int) = when { n == 0 -> "E"; n > 0 -> "+$n"; else -> "$n" }
private fun signed(x: Double) = (if (x >= 0) "+" else "−") + "%.1f".format(abs(x))
private fun pct(n: Int, of: Int) = if (of == 0) "–" else "${(100.0 * n / of).toInt()}%"

@Composable
private fun sgColor(x: Double) = if (x >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error

// ---------- Rounds ----------

@Composable
private fun RoundList(rounds: List<RoundRecord>, health: Health, onHealth: () -> Unit, onOpen: (String) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Summary(rounds) }
        if (health == Health.ASK) item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Log rounds as workouts", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Save each round to Health Connect as golf, with the calories, steps and distance your watch measured.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onHealth) { Text("Turn on") }
                }
            }
        }
        items(rounds, key = { it.id }) { r ->
            Card(Modifier.fillMaxWidth().clickable { onOpen(r.id) }) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.course, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Text(
                            "${date(r.startedAt)} · ${r.holesPlayed} holes",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${r.strokes}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text(toPar(r.strokes - r.par), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun Summary(rounds: List<RoundRecord>) {
    val holes = rounds.flatMap { it.holes }.filter { it.strokes > 0 }
    val per18 = if (holes.isEmpty()) null else holes.sumOf { it.strokes - it.par } * 18.0 / holes.size
    val fw = holes.filter { it.fairway != null }
    val gir = holes.filter { it.gir != null }
    val putts = if (holes.isEmpty()) null else holes.sumOf { it.putts } * 18.0 / holes.size
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("${rounds.size} rounds", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat("To par / 18", per18?.let { signed(it) } ?: "–")
                Stat("Fairways", pct(fw.count { it.fairway == true }, fw.size))
                Stat("Greens", pct(gir.count { it.gir == true }, gir.size))
                Stat("Putts / 18", putts?.let { "%.1f".format(it) } ?: "–")
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color = Color.Unspecified) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = color)
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

// ---------- One round ----------

@Composable
private fun RoundDetail(r: RoundRecord) {
    val sg = strokesGained(r)
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(date(r.startedAt), style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("${r.strokes}", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Text(toPar(r.strokes - r.par), style = MaterialTheme.typography.titleMedium)
                    }
                    r.workout?.let { w ->
                        val parts = listOfNotNull(
                            "${w.activeMs / 60_000} min",
                            w.steps?.let { "$it steps" },
                            w.calories?.let { "${it.toInt()} kcal" },
                            w.avgHeartRate?.let { "avg ${it.toInt()} bpm" },
                        )
                        Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item { SgCard("Strokes gained this round", sg) }
        item { Scorecard(r.holes) }
    }
}

@Composable
private fun SgCard(title: String, sg: StrokesGained) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (sg.holesCounted == 0) {
                Text(
                    "Needs GPS-marked shots. Mark each shot on the watch (or let it detect them) to see where strokes go.",
                    style = MaterialTheme.typography.bodySmall,
                )
                return@Column
            }
            Text(
                "Against a tour baseline, from ${sg.holesCounted} fully marked holes.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SG_PARTS.forEach { p -> val v = p.of(sg); Stat(p.label, signed(v), sgColor(v)) }
                Stat("Total", signed(sg.total), sgColor(sg.total))
            }
        }
    }
}

@Composable
private fun Scorecard(holes: List<HoleRecord>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Scorecard", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            ScoreRow(listOf("Hole", "Par", "Score", "Putts", "FW", "GIR"), bold = true)
            HorizontalDivider()
            holes.forEach { h ->
                ScoreRow(listOf(
                    "${h.ref}", "${h.par}", "${h.strokes}", "${h.putts}",
                    when (h.fairway) { true -> "✓"; false -> "✗"; null -> "" },
                    when (h.gir) { true -> "✓"; false -> "✗"; null -> "" },
                ), scoreVsPar = h.strokes - h.par)
            }
        }
    }
}

@Composable
private fun ScoreRow(cells: List<String>, bold: Boolean = false, scoreVsPar: Int? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        cells.forEachIndexed { i, c ->
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val mark = if (i == 2 && scoreVsPar != null && scoreVsPar != 0) {
                    if (scoreVsPar < 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                } else null
                if (mark != null) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(mark.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                        Text(c, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Text(c, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}

// ---------- Trends ----------

private class SgPart(val label: String, val color: Color, val of: (StrokesGained) -> Double)

private val SG_PARTS = listOf(
    SgPart("Off tee", Color(0xFF42A5F5)) { it.offTee },
    SgPart("Approach", Color(0xFF66BB6A)) { it.approach },
    SgPart("Short game", Color(0xFFFFA726)) { it.aroundGreen },
    SgPart("Putting", Color(0xFFAB47BC)) { it.putting },
)

@Composable
private fun Trends(rounds: List<RoundRecord>) {
    // Oldest first, only rounds with enough marked holes to say something.
    val series = rounds.reversed().map { it to strokesGained(it) }.filter { it.second.holesCounted >= 6 }.takeLast(20)
    val recent = series.takeLast(5).fold(StrokesGained()) { a, p -> a + p.second }.per18()
    val all = series.fold(StrokesGained()) { a, p -> a + p.second }.per18()
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (series.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        "Strokes-gained trends need rounds with at least 6 holes of GPS-marked shots.",
                        Modifier.padding(16.dp),
                    )
                }
            }
            return@LazyColumn
        }
        item { SgCard("Last ${minOf(5, series.size)} rounds, per 18 holes", recent) }
        item { Biggest(recent) }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Per 18 holes, round by round", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    SgChart(series.map { it.second.per18() })
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        SG_PARTS.forEach { p ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(p.color))
                                Spacer(Modifier.width(4.dp))
                                Text(p.label, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
        if (series.size > 5) item { SgCard("All ${series.size} rounds, per 18 holes", all) }
    }
}

@Composable
private fun Biggest(sg: StrokesGained) {
    val worst = SG_PARTS.minBy { it.of(sg) }
    val best = SG_PARTS.maxBy { it.of(sg) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Where to practise", style = MaterialTheme.typography.titleMedium)
            Text(
                "${worst.label} costs you the most lately (${signed(worst.of(sg))} a round). " +
                    "${best.label} is your strongest part (${signed(best.of(sg))}).",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun SgChart(points: List<StrokesGained>) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    val zero = MaterialTheme.colorScheme.outline
    Canvas(Modifier.fillMaxWidth().height(180.dp)) {
        val values = points.flatMap { p -> SG_PARTS.map { it.of(p) } }
        val span = max(2.0, ceil(values.maxOf { abs(it) })).toFloat()
        fun y(v: Double) = size.height / 2 - (v.toFloat() / span) * (size.height / 2)
        fun x(i: Int) = if (points.size == 1) size.width / 2 else i * size.width / (points.size - 1)
        drawLine(grid, Offset(0f, 0f), Offset(size.width, 0f), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        drawLine(zero, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 2f)
        SG_PARTS.forEach { part ->
            val pts = points.mapIndexed { i, p -> Offset(x(i), y(part.of(p))) }
            pts.zipWithNext { a, b -> drawLine(part.color, a, b, strokeWidth = 5f) }
            pts.forEach { drawCircle(part.color, 6f, it) }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Older", style = MaterialTheme.typography.labelSmall)
        Text("Above the line gains strokes", style = MaterialTheme.typography.labelSmall)
        Text("Newer", style = MaterialTheme.typography.labelSmall)
    }
}
