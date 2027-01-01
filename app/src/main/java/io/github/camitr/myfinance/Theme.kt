package io.github.camitr.myfinance

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** [accent] is for controls; expense and income keep their meaning in every theme. */
class Theme(
    val name: String, val dialog: Int, val dark: Boolean, val accent: Color, val onAccent: Color,
    val background: Color, val sunken: Color, val raised: Color, val line: Color, val badge: Color,
) {
    val text = if (dark) Color(0xFFF4F4F5) else Color(0xFF1B1C1F)
    val muted = if (dark) Color(0xFFA0A1A7) else Color(0xFF63656C)
    val expense = if (dark) Color(0xFFFF6150) else Color(0xFFB93224)
    val income = if (dark) Color(0xFF549FF8) else Color(0xFF1A60B8)

    /** Chart colours, in an order whose neighbours stay distinct for colour-blind readers. */
    val series = if (dark) listOf(Color(0xFF338CED), Color(0xFFE76624), Color(0xFF00A888), Color(0xFFD28E05), Color(0xFFE24D8B))
        else listOf(Color(0xFF257DE0), Color(0xFFF47230), Color(0xFF00B894), Color(0xFFF2A600), Color(0xFFEE7FAC))
}

private val BOLD = listOf(
    Theme("Coral", R.style.Dialog_Coral, true, Color(0xFFFF6150), Color.White, Color(0xFF26272C), Color(0xFF1C1D1F),
        Color(0xFF303136), Color(0xFF3D3E43), Color(0xFF6B6C70)),
    Theme("Ocean", R.style.Dialog_Ocean, true, Color(0xFF4FC3F7), Color(0xFF06202E), Color(0xFF14222E), Color(0xFF0D1821),
        Color(0xFF1D3040), Color(0xFF2B4051), Color(0xFF4A6276)),
    Theme("Violet", R.style.Dialog_Violet, true, Color(0xFFB79CFF), Color(0xFF1E1040), Color(0xFF221E30), Color(0xFF181522),
        Color(0xFF2E2941), Color(0xFF3E3853), Color(0xFF625A7E)),
)

/** Muted pastels. */
private val SOFT = listOf(
    Theme("Dusty Rose", R.style.Dialog_DustyRose, false, Color(0xFF96505F), Color.White, Color(0xFFF8EEEE), Color(0xFFF1E0E1),
        Color(0xFFFFFBFB), Color(0xFFE6CFD1), Color(0xFFDFC1C5)),
    Theme("Powder Blue", R.style.Dialog_PowderBlue, false, Color(0xFF3B6585), Color.White, Color(0xFFEBF2F7), Color(0xFFDBE7F0),
        Color(0xFFFAFCFE), Color(0xFFC8D8E4), Color(0xFFB8CDDD)),
    Theme("Vanilla", R.style.Dialog_Vanilla, false, Color(0xFF855A2C), Color.White, Color(0xFFFAF4E8), Color(0xFFF2E8D3),
        Color(0xFFFFFDF8), Color(0xFFE6D8BC), Color(0xFFDCCAA6)),
)

val THEME_GROUPS = listOf("Bold" to BOLD, "Soft" to SOFT)
val THEMES = BOLD + SOFT

/** The colours of the chosen theme. Reading one in the UI makes it follow theme changes. */
object Palette {
    var theme by mutableStateOf(THEMES.first())
        private set

    val background get() = theme.background
    val sunken get() = theme.sunken
    val badge get() = theme.badge
    val line get() = theme.line
    val accent get() = theme.accent
    val expense get() = theme.expense
    val income get() = theme.income
    val text get() = theme.text
    val muted get() = theme.muted
    val series get() = theme.series
    val raised get() = theme.raised
    val good get() = if (theme.dark) Color(0xFF6FD8A6) else Color(0xFF0B6B3A)

    /** A chart colour strong enough for a small icon; -1 is neutral. */
    fun icon(tint: Int) = when {
        tint < 0 -> theme.muted
        theme.dark -> lerp(theme.series[tint], Color.White, 0.2f)
        else -> lerp(theme.series[tint], Color.Black, 0.3f)
    }

    fun restore(context: Context) {
        val name = Settings(context).theme
        theme = THEMES.firstOrNull { it.name == name } ?: THEMES.first()
    }

    fun choose(context: Context, next: Theme) {
        theme = next
        Settings(context).theme = next.name
    }
}

@Composable
fun FinanceTheme(content: @Composable () -> Unit) {
    val t = Palette.theme
    val base = if (t.dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(base.copy(
        primary = t.accent, onPrimary = t.onAccent, primaryContainer = t.accent, onPrimaryContainer = t.onAccent,
        secondaryContainer = t.line, onSecondaryContainer = t.text,
        background = t.background, onBackground = t.text, surface = t.background, onSurface = t.text,
        surfaceVariant = t.line, onSurfaceVariant = t.muted, surfaceContainer = t.sunken,
        surfaceContainerHigh = t.raised, surfaceContainerHighest = t.line,
        outline = t.muted, outlineVariant = t.line, error = t.expense,
    ), content = content)
}

/** Line icons on a 24 x 24 grid. */
object Icons {
    internal fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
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
    val lock = icon("lock", "M6 11H18V20H6ZM8.5 11V7.5A3.5 3.5 0 0 1 15.5 7.5V11M12 14.5V16.5")
    val home = icon("home", "M4 11L12 4L20 11V20H4ZM10 20V14H14V20")
    val inbox = icon("inbox", "M4 13L7 5H17L20 13V19H4ZM4 13H9L10.5 15.5H13.5L15 13H20")
    val tidy = icon("tidy", "M4 6H20M7 12H17M10 18H14")
    val settings = icon("settings", "M4 7H14M18 7H20M14 7A2 2 0 1 0 18 7A2 2 0 1 0 14 7M4 17H6M10 17H20M6 17A2 2 0 1 0 10 17A2 2 0 1 0 6 17")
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
