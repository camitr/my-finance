package io.github.camitr.myfinance

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle as NameStyle
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private val VIEWS = listOf("Month", "Year", "Report")
private val CHARTS = listOf("Pie", "Bar", "Line")
private val MONTHS = Month.entries.map { it.getDisplayName(NameStyle.SHORT, Locale.ENGLISH) }

@Composable
fun Stats(data: Snapshot, month: YearMonth, setMonth: (YearMonth) -> Unit) {
    var view by rememberSaveable { mutableIntStateOf(0) }
    var chart by rememberSaveable { mutableIntStateOf(0) }
    var kind by rememberSaveable { mutableStateOf(Kind.EXPENSE) }
    val yearly = view > 0
    val txs = remember(data, month, yearly, kind) {
        data.txs.filter { it.kind == kind && if (yearly) it.date().year == month.year else YearMonth.from(it.date()) == month }
    }
    val rows = remember(data, txs) { report(data, txs) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            PeriodPicker(if (yearly) month.year.toString() else month.format(MONTH)) {
                setMonth(if (yearly) month.plusYears(it) else month.plusMonths(it))
            }
            TextButton({ kind = if (kind == Kind.EXPENSE) Kind.INCOME else Kind.EXPENSE }) { Text("${kind.label()} ⇄") }
        }
        PrimaryTabRow(view, containerColor = Palette.background, divider = { HorizontalDivider(color = Palette.line) }) {
            VIEWS.forEachIndexed { i, name ->
                Tab(view == i, { view = i }, unselectedContentColor = Palette.muted, selectedContentColor = Palette.text,
                    text = { Text(name, fontSize = 15.sp, maxLines = 1) })
            }
        }
        when {
            rows.isEmpty() -> Text("No ${kind.label().lowercase()} in this period", Modifier.padding(16.dp), Palette.muted)
            view == 2 -> AnnualReport(rows, month.year, kind)
            else -> Charts(rows, txs, month, yearly, kind, chart) { chart = it }
        }
    }
}

@Composable
private fun Charts(rows: List<ReportRow>, txs: List<Tx>, month: YearMonth, yearly: Boolean, kind: Kind, chart: Int, pick: (Int) -> Unit) {
    val total = rows.sumOf { it.total }
    val slices = remember(rows) { slices(rows) }
    var open by remember(rows) { mutableStateOf(emptySet<Long?>()) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.padding(16.dp, 12.dp)) {
                Text("Total ${kind.label().lowercase()}", color = Palette.muted, fontSize = 14.sp)
                Text(money(total), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) {
                    CHARTS.forEachIndexed { i, name -> FilterChip(chart == i, { pick(i) }, { Text(name) }) }
                }
            }
            if (chart == 0) Pie(slices, total) else {
                val values = remember(txs, yearly, month) { trend(txs, month, yearly) }
                Trend(values, month, yearly, kindColor(kind), line = chart == 2)
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = Palette.line)
        }
        rows.forEachIndexed { i, row ->
            val expanded = row.id in open
            item(key = "row ${row.id}") {
                val swatch = when { chart != 0 -> null; slices.any { it.id == row.id && !it.other } -> Palette.series[i]; else -> Palette.muted }
                ShareRow(row.name, row.total, total, swatch,
                    if (row.children.isEmpty()) null else ({ open = if (expanded) open - row.id else open + row.id }), expanded)
            }
            if (expanded) items(row.children) { ShareRow(it.name, it.total, total, null, null, false, child = true) }
        }
    }
}

@Composable
private fun ShareRow(name: String, paise: Long, total: Long, swatch: Color?, toggle: (() -> Unit)?, expanded: Boolean, child: Boolean = false) {
    Row(Modifier.fillMaxWidth().optionalClick(toggle).padding(start = if (child) 40.dp else 16.dp, end = 16.dp)
        .heightIn(min = if (child) 36.dp else 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (swatch != null) Box(Modifier.padding(end = 10.dp).size(12.dp).background(swatch, CircleShape))
        val arrow = when { toggle == null -> ""; expanded -> "  ▴"; else -> "  ▾" }
        Text(name + arrow, Modifier.weight(1f), if (child) Palette.muted else Palette.text, fontSize = if (child) 14.sp else 16.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(percent(paise, total), Modifier.width(56.dp), Palette.muted, fontSize = 13.sp, textAlign = TextAlign.End)
        Text(money(paise), Modifier.widthIn(min = 116.dp), if (child) Palette.muted else Palette.text, fontSize = 15.sp,
            textAlign = TextAlign.End, maxLines = 1)
    }
}

/** Tap a slice to read it; the list below names every colour. */
@Composable
private fun Pie(slices: List<Slice>, total: Long) {
    var selected by remember(slices) { mutableIntStateOf(0) }
    val sum = slices.sumOf { it.paise }
    if (sum <= 0) return
    val sweeps = slices.map { 360f * it.paise / sum }
    val text = rememberTextMeasurer()
    fun color(i: Int) = if (slices[i].other) Palette.muted else Palette.series[i]
    Readout(slices[selected].name, "${money(slices[selected].paise)}  ·  ${percent(slices[selected].paise, total)}")
    Canvas(Modifier.fillMaxWidth().height(230.dp).padding(8.dp)
        .semantics { contentDescription = "Pie chart. " + slices.joinToString { "${it.name} ${percent(it.paise, total)}" } }
        .pointerInput(slices) {
            detectTapGestures { p ->
                val x = p.x - size.width / 2f
                val y = p.y - size.height / 2f
                if (hypot(x, y) > size.height / 2f) return@detectTapGestures
                var angle = (Math.toDegrees(atan2(y, x).toDouble()).toFloat() + 450f) % 360f
                val hit = sweeps.indexOfFirst { angle -= it; angle < 0 }
                if (hit >= 0) selected = hit
            }
        }) {
        val full = size.minDimension / 2
        var start = -90f
        sweeps.forEachIndexed { i, sweep ->
            val r = if (i == selected) full else full - 6.dp.toPx()
            val box = Offset(center.x - r, center.y - r)
            drawArc(color(i), start, sweep, true, box, Size(r * 2, r * 2))
            start += sweep
        }
        // Gaps in the surface colour separate the slices.
        if (slices.size > 1) sweeps.forEach { sweep ->
            start += sweep
            val a = Math.toRadians(start.toDouble())
            drawLine(Palette.background, center, center + Offset(cos(a).toFloat(), sin(a).toFloat()) * full, 2.dp.toPx())
        }
        sweeps.forEachIndexed { i, sweep ->
            if (sweep >= 25f) {
                val ink = if (color(i).luminance() > 0.33f) Color(0xFF0B0B0B) else Color.White
                val a = Math.toRadians((start + sweep / 2).toDouble())
                val label = text.measure("${Math.round(sweep / 3.6f)}%", TextStyle(ink, 13.sp, FontWeight.Bold))
                val at = center + Offset(cos(a).toFloat(), sin(a).toFloat()) * (full * 0.68f)
                drawText(label, topLeft = at - Offset(label.size.width / 2f, label.size.height / 2f))
            }
            start += sweep
        }
    }
}

@Composable
private fun Readout(label: String, value: String) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), Palette.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(value, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
}

/** One value per day of the month, or per month of the year. Tap or drag to read a value. */
@Composable
private fun Trend(values: List<Long>, month: YearMonth, yearly: Boolean, color: Color, line: Boolean) {
    var selected by remember(values) { mutableStateOf<Int?>(null) }
    val top = values.indices.maxBy { values[it] }
    val shown = selected ?: top
    fun name(i: Int) = if (yearly) "${MONTHS[i]} ${month.year}" else "${i + 1} ${month.format(MONTH)}"
    val text = rememberTextMeasurer()
    val step = axisStep(values[top])
    val lines = ((values[top] + step - 1) / step).coerceAtLeast(1)
    // A line stops at today instead of dropping to zero for days still to come.
    val today = LocalDate.now()
    val last = when {
        yearly && month.year == today.year -> today.monthValue - 1
        !yearly && month == YearMonth.from(today) -> today.dayOfMonth - 1
        else -> values.lastIndex
    }.coerceAtLeast(values.indexOfLast { it != 0L })

    Readout(if (selected == null) "Highest: ${name(shown)}" else name(shown), money(values[shown]))
    val left = 44.dp
    Canvas(Modifier.fillMaxWidth().height(230.dp).padding(16.dp, 12.dp)
        .semantics { contentDescription = "${if (line) "Line" else "Bar"} chart. Highest ${name(top)}, ${money(values[top])}" }
        .pointerInput(values) {
            detectTapGestures { selected = slot(it.x - left.toPx(), size.width - left.toPx(), values.size) }
        }
        .pointerInput(values) {
            detectHorizontalDragGestures { change, _ ->
                selected = slot(change.position.x - left.toPx(), size.width - left.toPx(), values.size)
            }
        }) {
        val x0 = left.toPx()
        val base = size.height - 20.dp.toPx()
        val roof = 8.dp.toPx()
        val band = (size.width - x0) / values.size
        fun x(i: Int) = x0 + band * (i + 0.5f)
        fun y(v: Long) = base - (base - roof) * (v.coerceAtLeast(0).toFloat() / (step * lines))
        for (n in 0..lines) {
            drawLine(Palette.line, Offset(x0, y(n * step)), Offset(size.width, y(n * step)), 1.dp.toPx())
            label(text, compact(n * step), Offset(x0 - 6.dp.toPx(), y(n * step)), right = true)
        }
        values.indices.filter { yearly || it == 0 || (it + 1) % 5 == 0 }.forEach {
            label(text, if (yearly) MONTHS[it] else "${it + 1}", Offset(x(it), base + 11.dp.toPx()))
        }
        if (line) {
            val path = Path().apply { for (i in 0..last) if (i == 0) moveTo(x(i), y(values[i])) else lineTo(x(i), y(values[i])) }
            val area = Path().apply { addPath(path); lineTo(x(last), base); lineTo(x(0), base); close() }
            drawPath(area, color, alpha = 0.1f)
            if (selected != null) drawLine(Palette.muted, Offset(x(shown), roof), Offset(x(shown), base), 1.dp.toPx())
            drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (shown <= last) {
                drawCircle(Palette.background, 6.dp.toPx(), Offset(x(shown), y(values[shown])))
                drawCircle(color, 4.dp.toPx(), Offset(x(shown), y(values[shown])))
            }
        } else values.forEachIndexed { i, v ->
            if (v <= 0) return@forEachIndexed
            val w = minOf(band - 2.dp.toPx(), 24.dp.toPx())
            val r = CornerRadius(minOf(4.dp.toPx(), w / 2))
            val bar = Path().apply { addRoundRect(RoundRect(Rect(x(i) - w / 2, y(v), x(i) + w / 2, base), topLeft = r, topRight = r)) }
            drawPath(bar, color, alpha = if (selected == null || i == shown) 1f else 0.45f)
        }
    }
}

private fun slot(x: Float, width: Float, count: Int) = (x / width * count).toInt().coerceIn(0, count - 1)

private fun DrawScope.label(text: TextMeasurer, value: String, at: Offset, right: Boolean = false) {
    val t = text.measure(value, TextStyle(Palette.muted, 11.sp))
    drawText(t, topLeft = Offset(at.x - if (right) t.size.width.toFloat() else t.size.width / 2f, at.y - t.size.height / 2f))
}

/** Categories down, months across. The name column stays put while the rest scrolls. */
@Composable
private fun AnnualReport(rows: List<ReportRow>, year: Int, kind: Kind) {
    val total = rows.sumOf { it.total }
    val scroll = rememberScrollState()
    val months = (0 until 12).map { m -> rows.sumOf { it.months[m] } }
    val used = months.count { it != 0L }.coerceAtLeast(1)
    var open by remember(rows) { mutableStateOf(emptySet<Long?>()) }

    @Composable
    fun Cells(name: String, share: String, sum: String, cells: List<String>, bold: Boolean = false, child: Boolean = false, onClick: (() -> Unit)? = null) {
        val color = if (child) Palette.muted else Palette.text
        val weight = if (bold) FontWeight.Bold else null
        Row(Modifier.fillMaxWidth().optionalClick(onClick).heightIn(min = if (child) 34.dp else 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.width(132.dp).padding(start = if (child) 28.dp else 16.dp, end = 4.dp), color, fontSize = 14.sp,
                fontWeight = weight, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.weight(1f).horizontalScroll(scroll).padding(end = 16.dp)) {
                Text(sum, Modifier.width(92.dp), color, fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End, maxLines = 1)
                Text(share, Modifier.width(56.dp), Palette.muted, fontSize = 13.sp, textAlign = TextAlign.End, maxLines = 1)
                cells.forEach { Text(it, Modifier.width(80.dp), color, fontSize = 13.sp, fontWeight = weight, textAlign = TextAlign.End, maxLines = 1) }
            }
        }
        HorizontalDivider(color = Palette.line)
    }
    fun cells(values: List<Long>) = values.map { if (it == 0L) "–" else rupees(it) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.padding(16.dp, 12.dp)) {
                Text("${kind.label()} in $year", color = Palette.muted, fontSize = 14.sp)
                Text(money(total), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text("Average ${money(total / used)} a month, over $used ${if (used == 1) "month" else "months"} with entries",
                    color = Palette.muted, fontSize = 13.sp)
                Text("Whole rupees. Swipe the table sideways for each month.", color = Palette.muted, fontSize = 13.sp)
            }
        }
        stickyHeader {
            Column(Modifier.background(Palette.sunken)) { Cells("Category", "Share", "Total", MONTHS, bold = true) }
        }
        item { Cells("All categories", "100%", rupees(total), cells(months), bold = true) }
        rows.forEach { row ->
            val expanded = row.id in open
            item(key = "report ${row.id}") {
                Cells(row.name + when { row.children.isEmpty() -> ""; expanded -> " ▴"; else -> " ▾" }, percent(row.total, total),
                    rupees(row.total), cells(row.months),
                    onClick = if (row.children.isEmpty()) null else ({ open = if (expanded) open - row.id else open + row.id }))
            }
            if (expanded) items(row.children) { Cells(it.name, percent(it.total, total), rupees(it.total), cells(it.months), child = true) }
        }
    }
}
