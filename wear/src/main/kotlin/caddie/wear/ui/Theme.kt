package caddie.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme
import caddie.core.Units
import caddie.wear.R

val Fairway = Color(0xFF7BD389)
val Flag = Color(0xFFFFC857)
val Sand = Color(0xFFE6D3A3)
val Water = Color(0xFF4FA3E0)
val Rough = Color(0xFF1E3A2A)
val GreenFill = Color(0xFF9BE3A6)
val Muted = Color(0xFFAAAAAA)
val Danger = Color(0xFFFF6B6B)

/** Narrow, bold digits that stay readable at a glance in sunlight. */
val Digits = FontFamily(Font(R.font.barlow_semicondensed_bold))

private val colors = Colors(
    primary = Fairway,
    primaryVariant = Color(0xFF4E9E5C),
    secondary = Flag,
    secondaryVariant = Color(0xFFC79A2E),
    error = Danger,
    onPrimary = Color.Black,
    onSecondary = Color.Black,
)

@Composable
fun CaddieTheme(content: @Composable () -> Unit) {
    // Wear OS asks for a black background everywhere (it saves power on OLED screens too).
    MaterialTheme(colors = colors, content = content)
}

fun Int?.orDash(): String = this?.toString() ?: "–"

fun Units.label(): String = if (this == Units.METRES) "m" else "yd"
