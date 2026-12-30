package io.github.camitr.myfinance

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy (EEE)")
private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")

private enum class Panel { NONE, ACCOUNT, TO_ACCOUNT, CATEGORY }

@Composable
fun Editor(model: MainViewModel, old: Tx?, modifier: Modifier, close: () -> Unit) {
    val data = model.data
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val amountFocus = remember { FocusRequester() }
    val zone = ZoneId.systemDefault()
    val oldTime = old?.let { Instant.ofEpochMilli(it.time).atZone(zone).toLocalTime() }

    var kind by rememberSaveable { mutableStateOf(old?.kind ?: Kind.EXPENSE) }
    var amount by rememberSaveable { mutableStateOf(old?.let { BigDecimal.valueOf(it.paise, 2).toPlainString() }.orEmpty()) }
    var account by rememberSaveable { mutableStateOf(old?.accountId) }
    var toAccount by rememberSaveable { mutableStateOf(old?.toAccountId) }
    var category by rememberSaveable { mutableStateOf(old?.categoryId) }
    var note by rememberSaveable { mutableStateOf(old?.note.orEmpty()) }
    var details by rememberSaveable { mutableStateOf(old?.details.orEmpty()) }
    var tags by rememberSaveable { mutableStateOf(old?.tags?.joinToString(", ").orEmpty()) }
    var day by rememberSaveable { mutableStateOf((old?.date() ?: LocalDate.now()).toString()) }
    var clock by rememberSaveable { mutableStateOf((oldTime ?: LocalTime.now()).truncatedTo(ChronoUnit.MINUTES).toString()) }
    // A new entry starts by asking for the account.
    var panel by rememberSaveable { mutableStateOf(if (old == null) Panel.ACCOUNT else Panel.NONE) }
    var confirmDelete by remember { mutableStateOf(false) }

    val date = LocalDate.parse(day)
    val time = LocalTime.parse(clock)
    val paise = parsePaise(amount)
    val transfer = kind == Kind.TRANSFER
    val valid = paise != null && account != null && (!transfer || (toAccount != null && toAccount != account))

    fun show(next: Panel) { focus.clearFocus(); panel = next }
    fun toAmount() { panel = Panel.NONE; if (amount.isEmpty()) amountFocus.requestFocus() }
    val typing: () -> Unit = { panel = Panel.NONE }

    BackHandler(panel != Panel.NONE) { panel = Panel.NONE }

    Column(modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.back, "Back", onClick = close)
            Text(kind.label(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
            if (old != null) TextButton({ confirmDelete = true }) { Text("Delete") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(16.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
                Kind.entries.forEach { k ->
                    KindButton(k, kind == k) { if (kind != k) { kind = k; category = null } }
                }
            }
            Field("Date") {
                Text(date.format(DATE), Modifier.clickable {
                    focus.clearFocus()
                    DatePickerDialog(context, Palette.theme.dialog, { _, y, m, d -> day = LocalDate.of(y, m + 1, d).toString() },
                        date.year, date.monthValue - 1, date.dayOfMonth).show()
                }.padding(vertical = 12.dp), fontSize = 16.sp)
                Spacer(Modifier.width(20.dp))
                Text(time.format(CLOCK), Modifier.clickable {
                    focus.clearFocus()
                    TimePickerDialog(context, Palette.theme.dialog, { _, h, m -> clock = LocalTime.of(h, m).toString() }, time.hour, time.minute, true).show()
                }.padding(vertical = 12.dp), fontSize = 16.sp)
            }
            Choice(if (transfer) "From" else "Account", data.account(account)?.name, panel == Panel.ACCOUNT) { show(Panel.ACCOUNT) }
            if (transfer) Choice("To", data.account(toAccount)?.name, panel == Panel.TO_ACCOUNT) { show(Panel.TO_ACCOUNT) }
            else Choice("Category", category?.let(data::categoryLabel), panel == Panel.CATEGORY) { show(Panel.CATEGORY) }
            Input("Amount", amount, typing, Modifier.focusRequester(amountFocus), KeyboardType.Decimal) { amount = it }
            Input("Note", note, typing) { note = it }
            Box(Modifier.padding(top = 16.dp).fillMaxWidth().height(8.dp).background(Palette.sunken))
            Input("Details", details, typing, singleLine = false) { details = it }
            Input("Tags", tags, typing, hint = "Separated by commas") { tags = it }
            Button({
                // Keep the exact original time unless the date or time was changed.
                val same = old != null && old.date() == date && oldTime?.truncatedTo(ChronoUnit.MINUTES) == time
                val millis = if (same) old.time else date.atTime(time).atZone(zone).toInstant().toEpochMilli()
                val tx = Tx(old?.id ?: 0, kind, paise!!, account!!, toAccount.takeIf { transfer },
                    category.takeIf { !transfer }, note.trim(), details.trim(), millis,
                    tags.split(",").map { it.trim() }.filter { it.isNotEmpty() })
                model.run { it.save(tx) }
                close()
            }, Modifier.fillMaxWidth().padding(16.dp), enabled = valid, shape = RoundedCornerShape(6.dp)) {
                Text("Save", fontSize = 16.sp)
            }
        }
        val accounts = data.accounts.map { it.id to it.name }
        when (panel) {
            Panel.NONE -> {}
            Panel.ACCOUNT -> Grid("Accounts", accounts, account, { panel = Panel.NONE }) {
                account = it
                panel = when {
                    transfer && toAccount == null -> Panel.TO_ACCOUNT
                    !transfer && category == null -> Panel.CATEGORY
                    else -> { toAmount(); Panel.NONE }
                }
            }
            Panel.TO_ACCOUNT -> Grid("To account", accounts.filter { it.first != account }, toAccount, { panel = Panel.NONE }) {
                toAccount = it; toAmount()
            }
            Panel.CATEGORY -> CategoryGrid(data, kind, category, { panel = Panel.NONE }) { category = it; toAmount() }
        }
    }
    if (confirmDelete && old != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this entry?") },
        confirmButton = { TextButton({ model.run { it.deleteTx(old.id) }; close() }) { Text("Delete") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
}

@Composable
private fun RowScope.KindButton(kind: Kind, selected: Boolean, onClick: () -> Unit) {
    val color = kindColor(kind)
    val shape = RoundedCornerShape(6.dp)
    Box(Modifier.weight(1f).background(if (selected) Palette.background else Palette.sunken, shape)
        .border(1.dp, if (selected) color else Palette.line, shape).clickable(onClick = onClick).padding(vertical = 10.dp),
        Alignment.Center) { Text(kind.label(), color = if (selected) color else Palette.muted, fontSize = 16.sp) }
}

@Composable
private fun Field(label: String, active: Boolean = false, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(76.dp), Palette.muted, fontSize = 16.sp)
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically, content = content)
            HorizontalDivider(thickness = if (active) 1.5.dp else 0.5.dp, color = if (active) Palette.accent else Palette.line)
        }
    }
}

@Composable
private fun Choice(label: String, value: String?, active: Boolean, onClick: () -> Unit) = Field(label, active) {
    Text(value.orEmpty(), Modifier.fillMaxWidth().clickable(onClickLabel = "Choose $label", onClick = onClick)
        .padding(vertical = 12.dp), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Input(
    label: String, value: String, onFocus: () -> Unit, modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true, hint: String = "", change: (String) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Field(label, focused) {
        BasicTextField(value, change, modifier.fillMaxWidth()
            .onFocusChanged { if (it.isFocused && !focused) onFocus(); focused = it.isFocused },
            textStyle = TextStyle(Palette.text, fontSize = 16.sp), cursorBrush = SolidColor(Palette.accent), singleLine = singleLine,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            decorationBox = { inner ->
                Box(Modifier.padding(vertical = 12.dp)) {
                    if (value.isEmpty()) Text(hint, color = Palette.muted, fontSize = 14.sp)
                    inner()
                }
            })
    }
}

@Composable
private fun <T> Grid(title: String, options: List<Pair<T, String>>, selected: T, close: () -> Unit, back: (() -> Unit)? = null, pick: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Palette.panel).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) IconAction(Icons.back, "All categories", Color.Black, back)
        Text(title, Modifier.weight(1f).padding(start = 12.dp), Color.Black, fontSize = 17.sp)
        IconAction(Icons.close, "Close", Color.Black, close)
    }
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxWidth().heightIn(max = 300.dp).background(Palette.sunken)) {
        items(options) { (value, name) ->
            Box(Modifier.height(60.dp).background(Palette.background).border(0.5.dp, Palette.line)
                .clickable { pick(value) }.padding(6.dp), Alignment.Center) {
                Text(name, color = if (value == selected) Palette.accent else Palette.text, fontSize = 15.sp,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Top-level categories first; one with subcategories opens a second grid. */
@Composable
private fun CategoryGrid(data: Snapshot, kind: Kind, selected: Long?, close: () -> Unit, pick: (Long?) -> Unit) {
    var parentId by rememberSaveable(kind) { mutableStateOf<Long?>(null) }
    val visible = data.categories.filter { it.kind == kind && !it.hidden }
    val parent = visible.firstOrNull { it.id == parentId }
    if (parent == null) {
        // A subcategory whose parent is hidden stays reachable from the first grid.
        val top = visible.filter { c -> visible.none { it.id == c.parentId } }
        val options = top.map { c -> c.id as Long? to c.name + if (visible.any { it.parentId == c.id }) " ›" else "" }
        Grid("Category", options + (null to "Uncategorised"), selected, close) { id ->
            if (id != null && visible.any { it.parentId == id }) parentId = id else pick(id)
        }
    } else {
        val children = visible.filter { it.parentId == parent.id }.map { it.id as Long? to it.name }
        Grid(parent.name, listOf(parent.id as Long? to "${parent.name} (general)") + children, selected, close, { parentId = null }, pick)
    }
}
