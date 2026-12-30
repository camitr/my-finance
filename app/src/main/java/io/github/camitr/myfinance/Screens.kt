package io.github.camitr.myfinance

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth

private val TABS = listOf(Icons.book to "Trans.", Icons.stats to "Stats", Icons.coins to "Accounts", Icons.more to "More")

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
            if (tab == 0 && data.accounts.isNotEmpty()) FloatingActionButton({ editing = 0L }, shape = CircleShape) {
                Icon(Icons.add, "Add entry")
            }
        },
        bottomBar = {
            NavigationBar {
                TABS.forEachIndexed { i, (icon, label) ->
                    NavigationBarItem(tab == i, { tab = i }, { Icon(icon, null) }, label = { Text(label) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = Palette.accent,
                            selectedTextColor = Palette.accent, indicatorColor = Color.Transparent))
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> Transactions(data, month, { monthText = it.toString() }) { editing = it }
                1 -> {
                    PeriodPicker(month.format(MONTH)) { monthText = month.plusMonths(it).toString() }
                    Summary(data, month)
                }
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

fun Kind.label() = name.lowercase().replaceFirstChar { it.uppercase() }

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
