package caddie.wear.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import caddie.core.HazardKind
import caddie.core.Hole
import caddie.core.LatLon
import caddie.core.Xy
import caddie.core.distanceToLine
import caddie.core.project
import caddie.core.unproject
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Maps a hole onto the screen: tee at the bottom, green at the top, scaled to fit
 * inside the round display. Built once per hole and screen size, so redrawing for a
 * new GPS fix only moves the player dot (cheap on slower watches).
 */
class HoleProjection(private val hole: Hole, private val size: Size, include: LatLon? = null) {
    private val origin = hole.tee
    private val theta: Double
    private val scale: Float
    private val bx: Double
    private val by: Double

    init {
        val g = project(origin, hole.green.target)
        theta = atan2(g.x, g.y)
        val pts = buildList {
            addAll(hole.line); hole.green.poly?.let { addAll(it) }; add(hole.green.target)
            // The player, when they are off the drawn hole (in the rough, behind the tee).
            include?.let { add(it) }
        }.map { rot(project(origin, it)) }
        val minX = pts.minOf { it.x }; val maxX = pts.maxOf { it.x }
        val minY = pts.minOf { it.y }; val maxY = pts.maxOf { it.y }
        // Leave a margin for the round edge and the text at the top.
        val w = (maxX - minX).coerceAtLeast(60.0) + 40
        val h = (maxY - minY).coerceAtLeast(60.0) + 30
        scale = min(size.width * 0.62 / w, size.height * 0.74 / h).toFloat()
        bx = (minX + maxX) / 2
        by = (minY + maxY) / 2 + 8   // nudge down a little, below the distance text
    }

    /** Screen pixels per metre, for the GPS accuracy ring. */
    val pxPerMetre: Float get() = scale

    /** Whether a point lands inside the visible round area. */
    fun onScreen(p: LatLon): Boolean {
        val o = toScreen(p)
        val dx = o.x - size.width / 2; val dy = o.y - size.height / 2
        val r = size.minDimension / 2 * 0.88f
        return dx * dx + dy * dy <= r * r
    }

    private fun rot(p: Xy) = Xy(p.x * cos(theta) - p.y * sin(theta), p.x * sin(theta) + p.y * cos(theta))

    fun toScreen(p: LatLon): Offset {
        val r = rot(project(origin, p))
        return Offset(size.width / 2 + ((r.x - bx) * scale).toFloat(), size.height / 2 - ((r.y - by) * scale).toFloat())
    }

    fun toLatLon(o: Offset): LatLon {
        val rx = (o.x - size.width / 2) / scale + bx
        val ry = (size.height / 2 - o.y) / scale + by
        val x = rx * cos(theta) + ry * sin(theta)
        val y = -rx * sin(theta) + ry * cos(theta)
        return unproject(origin, Xy(x, y))
    }

    fun path(poly: List<LatLon>, close: Boolean = true): Path = Path().apply {
        poly.forEachIndexed { i, p -> val o = toScreen(p); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
        if (close) close()
    }
}

private class HolePaths(val proj: HoleProjection, hole: Hole) {
    val fairways = hole.fairways.map { proj.path(it) }
    val bunkers = hole.hazards.filter { it.kind == HazardKind.BUNKER }.map { proj.path(it.poly) }
    val water = hole.hazards.filter { it.kind == HazardKind.WATER }.map { proj.path(it.poly) }
    val green = hole.green.poly?.let { proj.path(it) }
    val line = proj.path(hole.line, close = false)
    val pin = proj.toScreen(hole.green.target)
    val tee = proj.toScreen(hole.tee)
}

/** How far off the hole's line of play the map still widens to show the player. */
private const val MAX_FIT_M = 250.0

private val FairwayFill = Color(0xFF2E6B40)
private val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))

@Composable
fun HoleMap(hole: Hole, here: LatLon?, accuracy: Int?, target: LatLon?, onTarget: (LatLon?) -> Unit, modifier: Modifier) {
    var px by remember { mutableStateOf(IntSize.Zero) }
    // Where the player was when the map last had to widen to show them.
    var fitTo by remember(hole) { mutableStateOf<LatLon?>(null) }
    val paths = remember(hole, px, fitTo) {
        if (px.width == 0) null else HolePaths(HoleProjection(hole, Size(px.width.toFloat(), px.height.toFloat()), fitTo), hole)
    }
    // Keep the player's GPS spot on the map: when they walk off the drawn area but are
    // still playing this hole (rough, trees, behind the tee), widen the map to include them.
    // Further away (the car park, the next tee) the dot waits at the edge instead.
    // This only rebuilds the map when they leave the view, not on every fix.
    LaunchedEffect(here, paths) {
        val p = paths ?: return@LaunchedEffect
        if (here != null && !p.proj.onScreen(here) && distanceToLine(here, hole.line) < MAX_FIT_M) fitTo = here
    }
    Canvas(
        modifier
            .onSizeChanged { px = it }
            .pointerInput(paths) {
                if (paths != null) detectTapGestures(
                    onTap = { onTarget(paths.proj.toLatLon(it)) },
                    onLongPress = { onTarget(null) },
                )
            },
    ) {
        val p = paths ?: return@Canvas
        val dp1 = size.minDimension / 200f
        p.fairways.forEach { drawPath(it, FairwayFill) }
        p.water.forEach { drawPath(it, Water) }
        p.bunkers.forEach { drawPath(it, Sand) }
        p.green?.let { drawPath(it, GreenFill) }
        drawPath(p.line, Color(0x88FFFFFF), style = Stroke(width = 1.5f * dp1, pathEffect = dash))
        drawCircle(Color.White, radius = 3f * dp1, center = p.tee)
        // Pin: a short flag.
        drawLine(Color.White, p.pin, p.pin.copy(y = p.pin.y - 12 * dp1), strokeWidth = 1.5f * dp1)
        drawCircle(Flag, radius = 3f * dp1, center = p.pin.copy(y = p.pin.y - 10 * dp1))

        val me = here?.let { p.proj.toScreen(it) }?.let { clampToCircle(it, size) }
        val t = target?.let { p.proj.toScreen(it) }
        if (t != null) {
            if (me != null) drawLine(Flag, me, t, strokeWidth = 2f * dp1, cap = StrokeCap.Round)
            drawLine(Flag.copy(alpha = 0.6f), t, p.pin, strokeWidth = 1.5f * dp1, pathEffect = dash)
            drawCircle(Flag, radius = 6f * dp1, center = t, style = Stroke(width = 2f * dp1))
        }
        if (me != null) {
            // GPS accuracy ring, when it is bigger than the dot.
            val ring = (accuracy ?: 0) * p.proj.pxPerMetre
            if (here != null && p.proj.onScreen(here) && ring > 7f * dp1) {
                drawCircle(Water.copy(alpha = 0.18f), radius = ring, center = me)
                drawCircle(Water.copy(alpha = 0.5f), radius = ring, center = me, style = Stroke(width = 1f * dp1))
            }
            drawCircle(Water, radius = 6f * dp1, center = me)
            drawCircle(Color.White, radius = 3.5f * dp1, center = me)
        }
    }
}

/** Keeps the player dot on screen when they are off the drawn hole (on the next tee, say). */
private fun clampToCircle(o: Offset, size: Size): Offset {
    val c = Offset(size.width / 2, size.height / 2)
    val r = size.minDimension / 2 * 0.88f
    val d = o - c
    val len = d.getDistance()
    return if (len <= r) o else c + d * (r / len)
}
