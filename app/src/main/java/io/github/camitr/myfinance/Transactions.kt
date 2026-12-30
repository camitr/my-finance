package io.github.camitr.myfinance

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

val MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy")
private val WEEKDAY = DateTimeFormatter.ofPattern("EEE")
private val MONTH_OF_YEAR = DateTimeFormatter.ofPattern("MM.yyyy")
private val VIEWS = listOf("Daily", "Calendar", "Monthly")

@Composable
fun Transactions(data: Snapshot, month: YearMonth, setMonth: (YearMonth) -> Unit, open: (Long) -> Unit) {
    var view by rememberSaveable { mutableIntStateOf(0) }
    // null: not searching
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val searching = query
    val yearly = view == 2

    Column(Modifier.fillMaxSize()) {
        if (searching != null) {
            BackHandler { query = null }
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconAction(Icons.back, "Close search") { query = null }
                OutlinedTextField(searching, { query = it }, Modifier.weight(1f).padding(end = 12.dp),
                    placeholder = { Text("Note, category, account or tag") }, singleLine = true)
            }
            val found = remember(data, searching) { data.search(searching) }
            Totals(found)
            DayList(data, found, if (searching.isBlank()) "Type to search all entries" else "Nothing found", open)
            return@Column
        }

        Row(Modifier.fillMaxWidth().padding(4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            PeriodPicker(if (yearly) month.year.toString() else month.format(MONTH)) {
                setMonth(if (yearly) month.plusYears(it) else month.plusMonths(it))
            }
            IconAction(Icons.search, "Search") { query = "" }
        }
        PrimaryTabRow(view, containerColor = Palette.background, divider = { HorizontalDivider(color = Palette.line) }) {
            VIEWS.forEachIndexed { i, name ->
                Tab(view == i, { view = i }, unselectedContentColor = Palette.muted, selectedContentColor = Palette.text,
                    text = { Text(name, fontSize = 16.sp) })
            }
        }
        val txs = remember(data, month, yearly) {
            if (yearly) data.txs.filter { it.date().year == month.year } else data.month(month)
        }
        Totals(txs)
        when (view) {
            0 -> DayList(data, txs, if (data.accounts.isEmpty())
                "To start, open More and import your backup, or add an account under Accounts."
                else "No entries this month", open)
            1 -> Calendar(data, month, txs, open)
            else -> Months(txs) { setMonth(it); view = 0 }
        }
    }
}

@Composable
private fun Totals(txs: List<Tx>) {
    val income = total(txs, Kind.INCOME)
    val expense = total(txs, Kind.EXPENSE)
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        listOf(Triple("Income", income, Palette.income), Triple("Expenses", expense, Palette.accent),
            Triple("Total", income - expense, Palette.text)).forEach { (label, paise, color) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, fontSize = 14.sp)
                Text(amount(paise), color = color, fontSize = 16.sp, maxLines = 1)
            }
        }
    }
    HorizontalDivider(color = Palette.line)
}

@Composable
private fun DayList(data: Snapshot, txs: List<Tx>, empty: String, open: (Long) -> Unit) {
    val days = remember(txs) { txs.groupBy { it.date() }.toList() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
        if (days.isEmpty()) item { Text(empty, Modifier.padding(16.dp), color = Palette.muted) }
        days.forEach { (date, list) -> day(data, date, list, open) }
    }
}

private fun LazyListScope.day(data: Snapshot, date: LocalDate, txs: List<Tx>, open: (Long) -> Unit) {
    item(key = date.toString()) {
        Row(Modifier.fillMaxWidth().padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("%02d".format(date.dayOfMonth), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(date.format(WEEKDAY), Modifier.padding(horizontal = 6.dp)
                .background(Color(0xFF6B6C70), RoundedCornerShape(3.dp)).padding(horizontal = 5.dp, vertical = 1.dp), fontSize = 12.sp)
            Text(date.format(MONTH_OF_YEAR), color = Palette.muted, fontSize = 12.sp)
            Text(money(total(txs, Kind.INCOME)), Modifier.weight(1f), Palette.income, fontSize = 14.sp, textAlign = TextAlign.End, maxLines = 1)
            Text(money(total(txs, Kind.EXPENSE)), Modifier.widthIn(min = 104.dp).padding(start = 8.dp), Palette.accent, fontSize = 14.sp,
                textAlign = TextAlign.End, maxLines = 1)
        }
        HorizontalDivider(color = Palette.line)
    }
    items(txs, key = { it.id }) { Entry(data, it) { open(it.id) } }
    item(key = "$date end") { Box(Modifier.fillMaxWidth().height(8.dp).background(Palette.sunken)) }
}

@Composable
private fun Small(text: String) {
    if (text.isNotBlank()) Text(text, color = Palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Entry(data: Snapshot, t: Tx, onClick: () -> Unit) {
    val category = data.category(t.categoryId)
    val parent = data.category(category?.parentId)
    val account = data.account(t.accountId)?.name.orEmpty()
    val transfer = t.kind == Kind.TRANSFER
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(16.dp, 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(0.3f).padding(end = 8.dp)) {
            Text(if (transfer) "Transfer" else (parent ?: category)?.name ?: "Uncategorised", color = Palette.muted,
                fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (parent != null) Small(category?.name.orEmpty())
        }
        Column(Modifier.weight(0.42f)) {
            val where = if (transfer) "$account → ${data.account(t.toAccountId)?.name.orEmpty()}" else account
            val note = t.note.ifBlank { t.details }
            Text(note.ifBlank { where }, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (note.isNotBlank()) Small(where)
            Small(t.tags.joinToString(" ") { "#$it" })
        }
        Text(money(t.paise), Modifier.weight(0.3f), kindColor(t.kind), fontSize = 14.sp, textAlign = TextAlign.End, maxLines = 1)
    }
}

fun kindColor(kind: Kind) = when (kind) {
    Kind.INCOME -> Palette.income
    Kind.EXPENSE -> Palette.accent
    Kind.TRANSFER -> Palette.text
}

@Composable
private fun Calendar(data: Snapshot, month: YearMonth, txs: List<Tx>, open: (Long) -> Unit) {
    val byDay = remember(txs) { txs.groupBy { it.date() } }
    var selected by rememberSaveable(month.toString()) {
        mutableIntStateOf(if (month == YearMonth.now()) LocalDate.now().dayOfMonth else 1)
    }
    // Weeks start on Sunday.
    val lead = month.atDay(1).dayOfWeek.value % 7
    val cells = List(lead) { null } + (1..month.lengthOfMonth()).toList()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
        item {
            Row(Modifier.padding(vertical = 4.dp)) {
                listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat").forEach {
                    Text(it, Modifier.weight(1f), Palette.muted, fontSize = 12.sp, textAlign = TextAlign.Center)
                }
            }
        }
        items(cells.chunked(7)) { week ->
            Row {
                week.forEach { day -> DayCell(day, byDay[day?.let(month::atDay)].orEmpty(), day == selected) { selected = it } }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
        val date = month.atDay(selected.coerceAtMost(month.lengthOfMonth()))
        day(data, date, byDay[date].orEmpty(), open)
    }
}

@Composable
private fun RowScope.DayCell(day: Int?, txs: List<Tx>, selected: Boolean, pick: (Int) -> Unit) {
    Column(Modifier.weight(1f).height(58.dp).border(0.5.dp, if (selected) Palette.accent else Palette.line)
        .optionalClick(day?.let { { pick(it) } }).padding(3.dp)) {
        if (day == null) return@Column
        Text("$day", fontSize = 12.sp, lineHeight = 15.sp)
        listOf(Kind.INCOME, Kind.EXPENSE).forEach { kind ->
            val paise = total(txs, kind)
            // Whole rupees, so that the figure fits the cell.
            if (paise > 0) Text(amount(paise).substringBeforeLast('.'), Modifier.fillMaxWidth(), kindColor(kind), fontSize = 10.sp,
                lineHeight = 13.sp, textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Months(txs: List<Tx>, open: (YearMonth) -> Unit) {
    val months = remember(txs) { txs.groupBy { YearMonth.from(it.date()) }.toList().sortedByDescending { it.first } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
        if (months.isEmpty()) item { Text("No entries this year", Modifier.padding(16.dp), color = Palette.muted) }
        items(months) { (month, list) ->
            val income = total(list, Kind.INCOME)
            val expense = total(list, Kind.EXPENSE)
            Row(Modifier.fillMaxWidth().clickable { open(month) }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(month.format(DateTimeFormatter.ofPattern("MMM")), Modifier.width(48.dp), fontSize = 17.sp)
                Text(money(income), Modifier.weight(1f), Palette.income, fontSize = 14.sp, textAlign = TextAlign.End, maxLines = 1)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text(money(expense), color = Palette.accent, fontSize = 14.sp, maxLines = 1)
                    Small(money(income - expense))
                }
            }
            HorizontalDivider(color = Palette.line)
        }
    }
}
