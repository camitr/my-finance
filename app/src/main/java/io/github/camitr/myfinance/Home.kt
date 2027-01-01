package io.github.camitr.myfinance

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val FULL_MONTH = DateTimeFormatter.ofPattern("MMMM yyyy")
private val MONTH_NAME = DateTimeFormatter.ofPattern("MMMM")
private val SHORT_MONTH = DateTimeFormatter.ofPattern("MMM")

/** An overview of the current month. */
@Composable
fun Home(data: Snapshot, search: () -> Unit, settings: () -> Unit, stats: () -> Unit, review: () -> Unit, tidy: (() -> Unit)?, showMonth: (YearMonth) -> Unit, open: (Long) -> Unit) {
    val today = LocalDate.now()
    val month = YearMonth.from(today)
    val o = remember(data, today) { overview(data, today) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(today.format(FULL_MONTH), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconAction(Icons.search, "Search", onClick = search)
            IconAction(Icons.settings, "Settings", onClick = settings)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(10.dp)) {
            if (data.txs.isEmpty()) Card {
                Text("Welcome to My Finance", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("Tap + to add your first entry. Common accounts and categories are ready, and you can change them under Accounts and Settings. To bring in older entries, import a backup in Settings.", Modifier.padding(vertical = 8.dp), Palette.muted)
                Button(settings) { Text("Open settings") }
            }
            if (data.pending.isNotEmpty()) Notice(Icons.inbox, if (data.pending.size == 1) "1 payment to review" else "${data.pending.size} payments to review", review)
            Card {
                Text("Spent this month", color = Palette.muted, fontSize = 13.sp)
                Text(brief(o.spent), fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold)
                o.saved?.let { saved ->
                    val last = today.minusMonths(1).format(MONTH_NAME)
                    val text = when {
                        saved > 0 -> "↓ ${brief(saved)} less than at this point in $last"
                        saved < 0 -> "↑ ${brief(-saved)} more than at this point in $last"
                        else -> "Same as at this point in $last"
                    }
                    Text(text, color = when { saved > 0 -> Palette.good; saved < 0 -> Palette.expense; else -> Palette.muted }, fontSize = 14.sp)
                }
                HorizontalDivider(Modifier.padding(vertical = 10.dp), color = Palette.line)
                Row {
                    Figure("Today", brief(o.today), Palette.text)
                    Figure("Income", brief(o.income), Palette.income)
                    Figure("Balance", brief(o.income - o.spent), Palette.text)
                }
            }
            if (o.top.isNotEmpty()) Card("Top categories", "Stats", stats) {
                o.top.forEach { row ->
                    val icon = data.icon(data.category(row.id))
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(row.name, Modifier.weight(0.36f), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Box(Modifier.weight(0.36f).padding(horizontal = 8.dp).height(8.dp).background(Palette.line, RoundedCornerShape(4.dp))) {
                            Box(Modifier.fillMaxWidth(row.total.toFloat() / o.top.first().total).fillMaxHeight()
                                .background(icon.color, RoundedCornerShape(4.dp)))
                        }
                        Text(brief(row.total), Modifier.weight(0.28f), fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End, maxLines = 1)
                    }
                }
            }
            if (o.months.any { it.second > 0 }) Card("Last six months") {
                val highest = o.months.maxOf { it.second }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    o.months.forEach { (m, spent) ->
                        val now = m == month
                        val ink = if (now) Palette.text else Palette.muted
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Show entries") { showMonth(m) },
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(compact(spent), color = ink, fontSize = 12.sp, maxLines = 1)
                            Box(Modifier.width(24.dp).height(90.dp * (spent.coerceAtLeast(0).toFloat() / highest))
                                .background(if (now) Palette.expense else Palette.badge, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
                            Text(m.format(SHORT_MONTH), color = ink, fontSize = 12.sp)
                        }
                    }
                }
            }
            if (tidy != null) Notice(Icons.tidy, "Ideas to tidy up your categories", tidy)
            if (o.recent.isNotEmpty()) Column(Modifier.fillMaxWidth().background(Palette.raised, RoundedCornerShape(18.dp)).padding(bottom = 6.dp)) {
                Heading("Recent", "See all", Modifier.padding(start = 16.dp, top = 6.dp, end = 4.dp)) { showMonth(month) }
                o.recent.forEach { Entry(data, it) { open(it.id) } }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** One line that leads to another screen. */
@Composable
private fun Notice(icon: ImageVector, text: String, open: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.raised).clickable(onClick = open).padding(16.dp, 14.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(22.dp), Palette.accent)
    Text(text, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    Text("›", color = Palette.muted, fontSize = 18.sp)
}

@Composable
fun RowScope.Figure(label: String, value: String, color: Color) = Column(Modifier.weight(1f)) {
    Text(label, color = Palette.muted, fontSize = 13.sp)
    Text(value, color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

@Composable
fun Card(title: String? = null, link: String? = null, onLink: () -> Unit = {}, horizontal: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Palette.raised, RoundedCornerShape(18.dp)).padding(horizontal, if (link == null) 14.dp else 6.dp)) {
        if (title != null) Heading(title, link, onLink = onLink)
        content()
    }
}

@Composable
private fun Heading(title: String, link: String?, modifier: Modifier = Modifier, onLink: () -> Unit) =
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        if (link != null) TextButton(onLink) { Text(link) }
    }
