package io.github.camitr.myfinance

import android.app.DatePickerDialog
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TABS = listOf("◔" to "Summary", "☰" to "Entries", "₹" to "Accounts", "⚙" to "More")
private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy")
private val DAY = DateTimeFormatter.ofPattern("EEE, d MMM yyyy")

@Composable
fun App(model: MainViewModel) {
    val data = model.data
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var monthText by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    // null: closed, 0: new entry, otherwise the id being edited
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    val month = YearMonth.parse(monthText)
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(model.message) {
        model.message?.let { snackbar.showSnackbar(it); model.message = null }
    }

    val id = editing
    if (id != null) {
        BackHandler { editing = null }
        Scaffold { pad ->
            Editor(model, data.txs.firstOrNull { it.id == id }, Modifier.padding(pad)) { editing = null }
        }
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (tab < 2 && data.accounts.isNotEmpty()) FloatingActionButton({ editing = 0L }) { Text("+") }
        },
        bottomBar = {
            NavigationBar {
                TABS.forEachIndexed { i, (icon, label) ->
                    NavigationBarItem(tab == i, { tab = i }, { Text(icon) }, label = { Text(label) })
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (tab < 2) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                TextButton({ monthText = month.minusMonths(1).toString() }) { Text("‹ Prev") }
                Text(month.format(MONTH), style = MaterialTheme.typography.titleMedium)
                TextButton({ monthText = month.plusMonths(1).toString() }) { Text("Next ›") }
            }
            when (tab) {
                0 -> Summary(data, month)
                1 -> Entries(data, month) { editing = it }
                2 -> Accounts(model)
                else -> More(model)
            }
        }
    }
}

@Composable
private fun Line(left: String, right: String, sub: String? = null, onClick: (() -> Unit)? = null) {
    val click = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    ListItem(
        headlineContent = { Text(left) },
        supportingContent = sub?.takeIf { it.isNotBlank() }?.let { { Text(it, maxLines = 2) } },
        trailingContent = { Text(right, style = MaterialTheme.typography.bodyLarge) },
        modifier = click,
    )
}

@Composable
private fun Summary(data: Snapshot, month: YearMonth) {
    val txs = remember(data, month) { data.month(month) }
    val spent = total(txs, Kind.EXPENSE)
    val income = total(txs, Kind.INCOME)
    val categories = remember(data, month) { byCategory(data, txs, Kind.EXPENSE) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(16.dp)) {
                Text("Spent", style = MaterialTheme.typography.labelLarge)
                Text(money(spent), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                Text("Income ${money(income)}  ·  Net ${money(income - spent)}")
                if (data.accounts.isEmpty()) Text("\nTo start, open More and import your backup, or add an account.")
            }
        }
        items(categories) { (name, paise) ->
            Line(name, money(paise))
            LinearProgressIndicator(
                progress = { if (spent == 0L) 0f else paise.toFloat() / spent },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
        }
    }
}

@Composable
private fun Entries(data: Snapshot, month: YearMonth, open: (Long) -> Unit) {
    val days = remember(data, month) { data.month(month).groupBy { it.date() }.toList() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
        if (days.isEmpty()) item { Text("No entries this month", Modifier.padding(16.dp)) }
        days.forEach { (date, txs) ->
            item(key = date.toString()) {
                Row(Modifier.fillMaxWidth().padding(16.dp, 16.dp, 16.dp, 4.dp), Arrangement.SpaceBetween) {
                    Text(date.format(DAY), fontWeight = FontWeight.Bold)
                    Text(money(total(txs, Kind.EXPENSE)), color = MaterialTheme.colorScheme.error)
                }
            }
            items(txs, key = { it.id }) { t ->
                val account = data.account(t.accountId)?.name.orEmpty()
                val title = if (t.kind == Kind.TRANSFER) "$account → ${data.account(t.toAccountId)?.name.orEmpty()}"
                else data.categoryLabel(t.categoryId)
                val sign = when (t.kind) { Kind.INCOME -> "+"; Kind.EXPENSE -> "−"; else -> "" }
                val sub = listOf(t.note.ifBlank { t.details }, if (t.kind == Kind.TRANSFER) "" else account,
                    t.tags.joinToString(" ") { "#$it" }).filter { it.isNotBlank() }.joinToString(" · ")
                Line(title, sign + money(t.paise), sub) { open(t.id) }
            }
        }
    }
}

@Composable
private fun Accounts(model: MainViewModel) {
    val data = model.data
    val balances = remember(data) { data.balances() }
    var editing by remember { mutableStateOf<Account?>(null) }
    LazyColumn(Modifier.fillMaxSize()) {
        item { Line("Net balance", money(balances.values.sum())) }
        data.accounts.groupBy { it.group }.forEach { (group, accounts) ->
            item { Text(group.ifBlank { "Other" }, Modifier.padding(16.dp, 16.dp), fontWeight = FontWeight.Bold) }
            items(accounts, key = { it.id }) { a -> Line(a.name, money(balances[a.id] ?: 0)) { editing = a } }
        }
        item { TextButton({ editing = Account(0, "", "") }, Modifier.padding(8.dp)) { Text("+ Add account") } }
    }
    editing?.let { a ->
        var name by remember(a) { mutableStateOf(a.name) }
        var group by remember(a) { mutableStateOf(a.group) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (a.id == 0L) "New account" else "Edit account") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(group, { group = it }, label = { Text("Group") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton({
                    val saved = a.copy(name = name.trim(), group = group.trim())
                    model.run { it.save(saved) }
                    editing = null
                }, enabled = name.isNotBlank()) { Text("Save") }
            },
            dismissButton = { TextButton({ editing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun More(model: MainViewModel) {
    val data = model.data
    var confirmImport by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Category?>(null) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::import) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        it?.let(model::export)
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Line("Import backup", "›", "Money Manager .mmbak or a My Finance backup") {
                if (data.txs.isEmpty()) open.launch(arrayOf("*/*")) else confirmImport = true
            }
            Line("Export backup", "›", "Save a copy, for example to Google Drive") {
                create.launch("my-finance-${LocalDate.now()}.mfbak")
            }
        }
        listOf(Kind.EXPENSE, Kind.INCOME).forEach { kind ->
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp, 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("${kind.label()} categories", fontWeight = FontWeight.Bold)
                    TextButton({ editing = Category(0, null, "", kind, false) }) { Text("+ Add") }
                }
            }
            items(data.categories.filter { it.kind == kind && !it.hidden }.sortedBy { data.categoryLabel(it.id) }) {
                Line(data.categoryLabel(it.id), "›") { editing = it }
            }
        }
    }
    if (confirmImport) AlertDialog(
        onDismissRequest = { confirmImport = false },
        title = { Text("Replace all data?") },
        text = { Text("Importing removes the ${data.txs.size} entries now in the app. Export a backup first if you need them.") },
        confirmButton = { TextButton({ confirmImport = false; open.launch(arrayOf("*/*")) }) { Text("Choose file") } },
        dismissButton = { TextButton({ confirmImport = false }) { Text("Cancel") } },
    )
    editing?.let { c ->
        var name by remember(c) { mutableStateOf(c.name) }
        var parent by remember(c) { mutableStateOf(c.parentId) }
        val hasChildren = data.categories.any { it.parentId == c.id && !it.hidden }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (c.id == 0L) "New category" else "Edit category") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    if (c.id == 0L) Picker("Under", parent,
                        listOf<Pair<Long?, String>>(null to "(top level)") + data.categories
                            .filter { it.kind == c.kind && it.parentId == null && !it.hidden }.map { it.id to it.name },
                    ) { parent = it }
                }
            },
            confirmButton = {
                TextButton({
                    val saved = c.copy(name = name.trim(), parentId = parent)
                    model.run { it.save(saved) }
                    editing = null
                }, enabled = name.isNotBlank()) { Text("Save") }
            },
            dismissButton = {
                // Hiding keeps the category on past entries.
                if (c.id != 0L && !hasChildren) TextButton({
                    model.run { it.save(c.copy(hidden = true)) }
                    editing = null
                }) { Text("Hide") }
                TextButton({ editing = null }) { Text("Cancel") }
            },
        )
    }
}

private fun Kind.label() = name.lowercase().replaceFirstChar { it.uppercase() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Picker(label: String, selected: T, options: List<Pair<T, String>>, pick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(
            value = options.firstOrNull { it.first == selected }?.second.orEmpty(),
            onValueChange = {}, readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(open, { open = false }) {
            options.forEach { (value, text) -> DropdownMenuItem({ Text(text) }, { pick(value); open = false }) }
        }
    }
}

@Composable
private fun Editor(model: MainViewModel, old: Tx?, modifier: Modifier, close: () -> Unit) {
    val data = model.data
    val context = LocalContext.current
    var kind by rememberSaveable { mutableStateOf(old?.kind ?: Kind.EXPENSE) }
    var amount by rememberSaveable {
        mutableStateOf(old?.let { java.math.BigDecimal.valueOf(it.paise, 2).toPlainString() }.orEmpty())
    }
    var account by rememberSaveable { mutableStateOf(old?.accountId ?: data.accounts.firstOrNull()?.id) }
    var toAccount by rememberSaveable { mutableStateOf(old?.toAccountId) }
    var category by rememberSaveable { mutableStateOf(old?.categoryId) }
    var note by rememberSaveable { mutableStateOf(old?.note.orEmpty()) }
    var details by rememberSaveable { mutableStateOf(old?.details.orEmpty()) }
    var tags by rememberSaveable { mutableStateOf(old?.tags?.joinToString(", ").orEmpty()) }
    var day by rememberSaveable { mutableStateOf((old?.date() ?: LocalDate.now()).toString()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val date = LocalDate.parse(day)
    val paise = parsePaise(amount)
    val valid = paise != null && account != null &&
        (kind != Kind.TRANSFER || (toAccount != null && toAccount != account))
    val accounts: List<Pair<Long?, String>> = data.accounts.map { it.id to it.name }

    Column(
        modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Kind.entries.forEach { k ->
                FilterChip(kind == k, { if (kind != k) { kind = k; category = null } }, { Text(k.label()) })
            }
        }
        OutlinedTextField(amount, { amount = it }, label = { Text("Amount (₹)") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
        OutlinedButton({
            DatePickerDialog(context, { _, y, m, d -> day = LocalDate.of(y, m + 1, d).toString() },
                date.year, date.monthValue - 1, date.dayOfMonth).show()
        }) { Text(date.format(DAY)) }
        Picker(if (kind == Kind.TRANSFER) "From account" else "Account", account, accounts) { account = it }
        if (kind == Kind.TRANSFER) Picker("To account", toAccount, accounts) { toAccount = it }
        else Picker("Category", category,
            listOf<Pair<Long?, String>>(null to "Uncategorised") + data.categories
                .filter { it.kind == kind && (!it.hidden || it.id == category) }
                .map { it.id to data.categoryLabel(it.id) }.sortedBy { it.second },
        ) { category = it }
        OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(details, { details = it }, label = { Text("Details") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(tags, { tags = it }, label = { Text("Tags, separated by commas") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({
                // Keep the original time of day when only other fields change.
                val zone = ZoneId.systemDefault()
                val time = if (old != null && old.date() == date) old.time else {
                    val clock = old?.let { java.time.Instant.ofEpochMilli(it.time).atZone(zone).toLocalTime() } ?: LocalTime.now()
                    date.atTime(clock).atZone(zone).toInstant().toEpochMilli()
                }
                val tx = Tx(old?.id ?: 0, kind, paise!!, account!!, toAccount.takeIf { kind == Kind.TRANSFER },
                    category.takeIf { kind != Kind.TRANSFER }, note.trim(), details.trim(), time,
                    tags.split(",").map { it.trim() }.filter { it.isNotEmpty() })
                model.run { it.save(tx) }
                close()
            }, enabled = valid) { Text("Save") }
            OutlinedButton(close) { Text("Cancel") }
            if (old != null) TextButton({ confirmDelete = true }) { Text("Delete") }
        }
    }
    if (confirmDelete && old != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this entry?") },
        confirmButton = { TextButton({ model.run { it.deleteTx(old.id) }; close() }) { Text("Delete") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
}
