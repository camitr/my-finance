package io.github.camitr.myfinance

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

object Palette {
    val background = Color(0xFF26272C)
    val sunken = Color(0xFF1C1D1F)
    val panel = Color(0xFF7E7F84)
    val line = Color(0xFF3D3E43)
    val accent = Color(0xFFFF6150)
    val income = Color(0xFF549FF8)
    val text = Color(0xFFF4F4F5)
    val muted = Color(0xFFA0A1A7)
}

@Composable
fun FinanceTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Palette.accent, onPrimary = Color.White,
        primaryContainer = Palette.accent, onPrimaryContainer = Color.White,
        secondaryContainer = Palette.line, onSecondaryContainer = Palette.text,
        background = Palette.background, onBackground = Palette.text,
        surface = Palette.background, onSurface = Palette.text,
        surfaceVariant = Palette.line, onSurfaceVariant = Palette.muted,
        surfaceContainer = Palette.sunken, surfaceContainerHigh = Color(0xFF303136),
        surfaceContainerHighest = Palette.line,
        outline = Palette.muted, outlineVariant = Palette.line, error = Palette.accent,
    ),
    content = content,
)

/** Line icons on a 24 x 24 grid. */
object Icons {
    private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(path), stroke = SolidColor(Color.White), strokeLineWidth = 1.6f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ).build()

    val previous = icon("previous", "M15 5L8 12L15 19")
    val next = icon("next", "M9 5L16 12L9 19")
    val back = icon("back", "M20 12H4M11 5L4 12L11 19")
    val close = icon("close", "M6 6L18 18M18 6L6 18")
    val add = icon("add", "M12 5V19M5 12H19")
    val search = icon("search", "M4 10.5A6.5 6.5 0 1 0 17 10.5A6.5 6.5 0 1 0 4 10.5M15.3 15.3L21 21")
    val book = icon("book", "M5 5.5A2.5 2.5 0 0 1 7.5 3H19V21H7.5A2.5 2.5 0 0 1 5 18.5V5.5M5 18.5A2.5 2.5 0 0 1 7.5 16H19M9 7H15M9 10.5H15")
    val stats = icon("stats", "M4 4V20H20M8.5 16V12M12.5 16V7M16.5 16V10")
    val coins = icon("coins", "M4 7A8 3 0 1 0 20 7A8 3 0 1 0 4 7M4 7V12C4 13.7 7.6 15 12 15S20 13.7 20 12V7M4 12V17C4 18.7 7.6 20 12 20S20 18.7 20 17V12")
    val more = icon("more", "M5 12H5.1M12 12H12.1M19 12H19.1")
}

@Composable
fun IconAction(icon: ImageVector, label: String, tint: Color = Palette.text, onClick: () -> Unit) =
    IconButton(onClick) { Icon(icon, label, tint = tint) }

/** The "‹ Dec 2026 ›" control. */
@Composable
fun PeriodPicker(text: String, move: (Long) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    IconAction(Icons.previous, "Previous") { move(-1) }
    Text(text, style = MaterialTheme.typography.titleLarge)
    IconAction(Icons.next, "Next") { move(1) }
}

@Composable
fun Modifier.optionalClick(onClick: (() -> Unit)?) = if (onClick == null) this else clickable(onClick = onClick)
