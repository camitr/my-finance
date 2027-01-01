package io.github.camitr.myfinance

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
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
fun Editor(model: MainViewModel, old: Tx?, payment: Pending?, modifier: Modifier, close: () -> Unit) {
    val data = model.data
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val amountFocus = remember { FocusRequester() }
    val zone = ZoneId.systemDefault()
    val guess = remember(payment?.id) { payment?.let(data::guess) }
    // The entry or payment that fills the form.
    val given = old?.time ?: payment?.time
    val oldTime = given?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }

    var kind by rememberSaveable { mutableStateOf(old?.kind ?: if ((guess?.choice ?: 0) < 0) Kind.TRANSFER else Kind.EXPENSE) }
    var amount by rememberSaveable { mutableStateOf((old?.paise ?: payment?.paise)?.let { BigDecimal.valueOf(it, 2).toPlainString() }.orEmpty()) }
    var account by rememberSaveable { mutableStateOf(old?.accountId ?: guess?.accountId) }
    var toAccount by rememberSaveable { mutableStateOf(old?.toAccountId ?: guess?.choice?.takeIf { it < 0 }?.let { -it }) }
    var category by rememberSaveable { mutableStateOf(old?.categoryId ?: guess?.choice?.takeIf { it > 0 }) }
    // The note picks the category until one is chosen by hand.
    var fromNote by rememberSaveable { mutableStateOf(category == null) }
    var note by rememberSaveable { mutableStateOf(old?.note ?: guess?.note.orEmpty()) }
    var details by rememberSaveable { mutableStateOf(old?.details.orEmpty()) }
    var tags by rememberSaveable { mutableStateOf(old?.tags?.joinToString(", ").orEmpty()) }
    var day by rememberSaveable { mutableStateOf((old?.date() ?: payment?.date() ?: LocalDate.now()).toString()) }
    var clock by rememberSaveable { mutableStateOf((oldTime ?: LocalTime.now()).truncatedTo(ChronoUnit.MINUTES).toString()) }
    // A new entry starts by asking for the account.
    var panel by rememberSaveable { mutableStateOf(when {
        old != null || guess?.complete == true -> Panel.NONE
        guess?.accountId != null -> Panel.CATEGORY
        else -> Panel.ACCOUNT
    }) }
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
                    KindButton(k, kind == k) { if (kind != k) { kind = k; category = null; fromNote = true } }
                }
            }
            if (payment != null) Column(Modifier.padding(16.dp, 0.dp, 16.dp, 6.dp).fillMaxWidth().background(Palette.sunken, RoundedCornerShape(10.dp)).padding(12.dp, 8.dp)) {
                if (data.maybeEntered(payment)) Text("May already be entered", color = Palette.expense, fontSize = 13.sp)
                Text(payment.message.trim(), color = Palette.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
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
            Choice(if (transfer) "From" else "Account", data.account(account)?.name, panel == Panel.ACCOUNT, data.account(account)?.let(::accountIcon)) { show(Panel.ACCOUNT) }
            if (transfer) Choice("To", data.account(toAccount)?.name, panel == Panel.TO_ACCOUNT, data.account(toAccount)?.let(::accountIcon)) { show(Panel.TO_ACCOUNT) }
            else Choice("Category", category?.let(data::categoryLabel), panel == Panel.CATEGORY, data.category(category)?.let(data::icon)) { show(Panel.CATEGORY) }
            Input("Amount", amount, typing, Modifier.focusRequester(amountFocus), KeyboardType.Decimal) { amount = it }
            Input("Note", note, typing, hint = if (fromNote && !transfer) "What for? It can choose the category" else "") {
                note = it
                if (fromNote && !transfer) category = data.categoryFor(it, kind)
            }
            Box(Modifier.padding(top = 16.dp).fillMaxWidth().height(8.dp).background(Palette.sunken))
            Input("Details", details, typing, singleLine = false) { details = it }
            Input("Tags", tags, typing, hint = "Separated by commas") { tags = it }
            Button({
                // Keep the exact original time unless the date or time was changed.
                val same = given != null && Instant.ofEpochMilli(given).atZone(zone).toLocalDate() == date && oldTime?.truncatedTo(ChronoUnit.MINUTES) == time
                val millis = if (same) given else date.atTime(time).atZone(zone).toInstant().toEpochMilli()
                val tx = Tx(old?.id ?: 0, kind, paise!!, account!!, toAccount.takeIf { transfer },
                    category.takeIf { !transfer }, note.trim(), details.trim(), millis,
                    tags.split(",").map { it.trim() }.filter { it.isNotEmpty() })
                if (payment != null) model.confirm(payment.id, tx) else model.run { it.save(tx) }
                close()
            }, Modifier.fillMaxWidth().padding(16.dp), enabled = valid, shape = RoundedCornerShape(6.dp)) {
                Text("Save", fontSize = 16.sp)
            }
        }
        val accounts = data.accounts.map { Tile<Long?>(it.id, it.name, accountIcon(it)) }
        when (panel) {
            Panel.NONE -> {}
            Panel.ACCOUNT -> Tiles("Account", accounts, account, { panel = Panel.NONE }) {
                account = it
                panel = when {
                    transfer && toAccount == null -> Panel.TO_ACCOUNT
                    !transfer && category == null -> Panel.CATEGORY
                    else -> { toAmount(); Panel.NONE }
                }
            }
            Panel.TO_ACCOUNT -> Tiles("To account", accounts.filter { it.value != account }, toAccount, { panel = Panel.NONE }) {
                toAccount = it; toAmount()
            }
            Panel.CATEGORY -> CategoryTiles(data, kind, category, { panel = Panel.NONE }) { category = it; fromNote = false; toAmount() }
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
        Text(label, Modifier.width(88.dp), Palette.muted, fontSize = 16.sp)
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically, content = content)
            HorizontalDivider(thickness = if (active) 1.5.dp else 0.5.dp, color = if (active) Palette.accent else Palette.line)
        }
    }
}

@Composable
private fun Choice(label: String, value: String?, active: Boolean, icon: CategoryIcon?, onClick: () -> Unit) = Field(label, active) {
    if (icon != null) { IconTile(icon, 28.dp); Spacer(Modifier.width(10.dp)) }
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

/** One choice in a picker. [more] marks a category that opens its subcategories. */
private class Tile<T>(val value: T, val name: String, val icon: CategoryIcon, val under: String = "", val more: Boolean = false)

@Composable
private fun <T> TileButton(tile: Tile<T>, selected: Boolean, modifier: Modifier = Modifier, pick: (T) -> Unit) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).selectable(selected, role = Role.RadioButton) { pick(tile.value) }
        .background(if (selected) Palette.accent.copy(alpha = 0.14f) else Color.Transparent)
        .border(1.5.dp, if (selected) Palette.accent else Color.Transparent, RoundedCornerShape(14.dp)).padding(1.dp, 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            IconTile(tile.icon, 46.dp)
            if (tile.more) Box(Modifier.align(Alignment.BottomEnd).offset(5.dp, 5.dp).size(18.dp).background(Palette.badge, CircleShape), Alignment.Center) {
                Icon(Icons.next, "has subcategories", Modifier.size(11.dp), Palette.text)
            }
        }
        Text(tile.name, Modifier.padding(top = 6.dp), if (selected) Palette.accent else Palette.text, fontSize = 11.5.sp, lineHeight = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (tile.under.isNotEmpty()) Text(tile.under, color = Palette.muted, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A sheet of icon tiles under the form, with [often] in a row of its own above the rest. */
@Composable
private fun <T> Tiles(title: String, tiles: List<Tile<T>>, selected: T, close: () -> Unit, back: (() -> Unit)? = null,
    often: List<Tile<T>> = emptyList(), search: (@Composable () -> Unit)? = null, pick: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Palette.raised, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))) {
        Row(Modifier.fillMaxWidth().padding(4.dp, 4.dp, 4.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
            if (back != null) IconAction(Icons.back, "All categories", onClick = back)
            Text(title, Modifier.weight(1f).padding(start = if (back == null) 12.dp else 4.dp), fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconAction(Icons.close, "Close", onClick = close)
        }
        search?.invoke()
        LazyVerticalGrid(GridCells.Adaptive(80.dp), Modifier.fillMaxWidth().heightIn(max = 340.dp), contentPadding = PaddingValues(6.dp, 4.dp, 6.dp, 12.dp)) {
            if (often.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Caption("Often used")
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        often.forEach { TileButton(it, it.value == selected, Modifier.width(82.dp), pick) }
                    }
                    Caption("All")
                }
            }
            items(tiles) { TileButton(it, it.value == selected, pick = pick) }
            if (tiles.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text("No category matches", Modifier.padding(vertical = 24.dp), Palette.muted, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Caption(text: String) = Text(text, Modifier.padding(start = 10.dp, top = 6.dp, bottom = 2.dp), Palette.muted, fontSize = 13.sp)

/** Often used and top-level categories first; one with subcategories opens them. Search covers every level. */
@Composable
private fun CategoryTiles(data: Snapshot, kind: Kind, selected: Long?, close: () -> Unit, pick: (Long?) -> Unit) {
    var parentId by rememberSaveable(kind) { mutableStateOf<Long?>(null) }
    var query by rememberSaveable(kind) { mutableStateOf("") }
    val visible = remember(data, kind) { data.categories.filter { it.kind == kind && !it.hidden } }
    val often = remember(data, kind) { data.oftenUsed(kind, LocalDate.now()) }
    val parent = visible.firstOrNull { it.id == parentId }
    fun tile(c: Category, name: String = c.name, under: String = "") = Tile<Long?>(c.id, name, data.icon(c), under)
    fun withParent(c: Category) = tile(c, under = data.category(c.parentId)?.name.orEmpty())

    BackHandler(parent != null || query.isNotEmpty()) { if (query.isNotEmpty()) query = "" else parentId = null }
    if (parent != null) {
        val children = visible.filter { it.parentId == parent.id }.map { tile(it) }
        Tiles(parent.name, listOf(tile(parent, "General")) + children, selected, close, { parentId = null }, pick = pick)
        return
    }
    val search = @Composable { SearchBox(query) { query = it } }
    val wanted = query.trim()
    if (wanted.isNotEmpty()) {
        Tiles("Category", visible.filter { data.categoryLabel(it.id).contains(wanted, ignoreCase = true) }.map(::withParent), selected, close, search = search, pick = pick)
    } else {
        // A subcategory whose parent is hidden stays reachable from the first level.
        val top = visible.filter { c -> visible.none { it.id == c.parentId } }
        val tiles = top.map { c -> if (visible.any { it.parentId == c.id }) Tile<Long?>(-c.id, c.name, data.icon(c), more = true) else tile(c) } + Tile<Long?>(null, "No category", CATEGORY_ICONS.last())
        // Mark the parent of a chosen subcategory. Before a choice, 0 marks nothing, not even "No category".
        val parentOf = data.category(selected)?.let { c -> if (tiles.any { it.value == c.id }) c.id else -(visible.firstOrNull { it.id == c.parentId } ?: c).id }
        val mark = parentOf ?: 0L
        Tiles("Category", tiles, mark, close, often = often.map(::withParent), search = search) { id ->
            // An often used category is picked at once; the same one in the list below opens its subcategories.
            if (id != null && id < 0) parentId = -id else pick(id)
        }
    }
}

@Composable
private fun SearchBox(query: String, change: (String) -> Unit) {
    BasicTextField(query, change, Modifier.fillMaxWidth().padding(12.dp, 0.dp, 12.dp, 4.dp), singleLine = true,
        textStyle = TextStyle(Palette.text, fontSize = 15.sp), cursorBrush = SolidColor(Palette.accent), decorationBox = { inner ->
            Row(Modifier.background(Palette.background, RoundedCornerShape(12.dp)).padding(12.dp, 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Icon(Icons.search, null, Modifier.size(18.dp), Palette.muted)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search categories", color = Palette.muted, fontSize = 15.sp)
                    inner()
                }
            }
        })
}
