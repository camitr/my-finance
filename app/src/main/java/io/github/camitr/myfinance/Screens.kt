package io.github.camitr.myfinance

import android.appwidget.AppWidgetManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.YearMonth

private const val REVIEW = "Payments to review"
private const val AUTOMATIC = "Automatic entry"
private const val TIDY = "Tidy up"
private const val HOME = 0
private const val TRANSACTIONS = 1
private const val STATS = 2
private const val ACCOUNTS = 3
private val TABS = listOf(Icons.home to "Home", Icons.book to "Trans.", Icons.stats to "Stats", Icons.coins to "Accounts")

@Composable
fun App(model: MainViewModel, actions: Actions) {
    val data = model.data
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var monthText by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    // null: closed, 0: new entry, otherwise the id being edited
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    var settings by rememberSaveable { mutableStateOf(false) }
    // A screen on top of the tabs or settings; empty: none
    var page by rememberSaveable { mutableStateOf("") }
    // The payment being reviewed in the entry form
    var paying by rememberSaveable { mutableStateOf<Long?>(null) }
    // null: not searching
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val month = YearMonth.parse(monthText)
    // Keeps each tab as it was left, also while an entry is open.
    val views = rememberSaveableStateHolder()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(model.message) {
        model.message?.let {
            val undo = model.undo
            val answer = snackbar.showSnackbar(it, if (undo != null) "Undo" else null, duration = if (undo != null) SnackbarDuration.Long else SnackbarDuration.Short)
            if (undo != null && answer == SnackbarResult.ActionPerformed) model.run { db -> db.undo(undo) }
            if (model.undo === undo) model.undo = null
            if (model.message == it) model.message = null
        }
    }

    fun add() {
        if (data.accounts.isEmpty()) { settings = false; tab = ACCOUNTS; model.message = "Add an account first" }
        else editing = 0L
    }

    LaunchedEffect(model.addRequested, model.loaded) {
        if (!model.addRequested || !model.loaded) return@LaunchedEffect
        model.addRequested = false
        if (editing == null) add() // Leave an entry that is already open alone.
    }

    LaunchedEffect(model.reviewRequested, model.loaded) {
        val wanted = model.reviewRequested ?: return@LaunchedEffect
        if (!model.loaded) return@LaunchedEffect
        model.reviewRequested = null
        if (editing != null || paying != null) return@LaunchedEffect
        page = REVIEW
        if (data.pending.any { it.id == wanted }) paying = wanted
    }

    val payment = data.pending.firstOrNull { it.id == paying }
    if (payment != null) {
        BackHandler { paying = null }
        Scaffold { pad -> key(payment.id) { Editor(model, null, payment, Modifier.padding(pad)) { paying = null } } }
        return
    }

    val id = editing
    if (id != null) {
        BackHandler { editing = null }
        Scaffold { pad ->
            Editor(model, data.txs.firstOrNull { it.id == id }, null, Modifier.padding(pad)) { editing = null }
        }
        return
    }

    if (page.isNotEmpty()) {
        Page(page, snackbar, { page = "" }) {
            when (page) {
                REVIEW -> Review(model) { paying = it }
                AUTOMATIC -> AutomaticEntry(model, actions)
                else -> Tidy(model)
            }
        }
        return
    }
    if (settings) {
        Page("Settings", snackbar, { settings = false }) { More(model, actions) { page = it; if (it == TIDY) model.tidied() } }
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                TABS.forEachIndexed { i, (icon, label) ->
                    if (i == STATS) Box(Modifier.weight(1f).align(Alignment.CenterVertically), Alignment.Center) {
                        FloatingActionButton(::add, Modifier.size(52.dp), CircleShape, elevation = FloatingActionButtonDefaults.elevation(0.dp)) {
                            Icon(Icons.add, "Add entry")
                        }
                    }
                    NavigationBarItem(tab == i, { tab = i }, { Icon(icon, null) }, label = { Text(label, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = Palette.accent,
                            selectedTextColor = Palette.accent, indicatorColor = Color.Transparent))
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            views.SaveableStateProvider(tab) {
                when (tab) {
                    HOME -> Home(data, search = { query = ""; tab = TRANSACTIONS }, settings = { settings = true },
                        stats = { monthText = YearMonth.now().toString(); tab = STATS },
                        review = { page = REVIEW },
                        // Once a month at most, until looked at.
                        tidy = if (model.tidied != YearMonth.now().toString() && !rememberTips(data).isNullOrEmpty()) ({ page = TIDY; model.tidied() }) else null,
                        showMonth = { monthText = it.toString(); query = null; tab = TRANSACTIONS }) { editing = it }
                    TRANSACTIONS -> Transactions(data, month, { monthText = it.toString() }, query, { query = it },
                        settings = { settings = true }) { editing = it }
                    STATS -> Stats(data, month) { monthText = it.toString() }
                    else -> Accounts(model) { settings = true }
                }
            }
        }
    }
}

@Composable
private fun Page(title: String, snackbar: SnackbarHostState, close: () -> Unit, content: @Composable () -> Unit) {
    BackHandler(onBack = close)
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconAction(Icons.back, "Back", onClick = close)
                Text(title, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

@Composable
fun Line(left: String, right: String, sub: String? = null, onClick: (() -> Unit)? = null) {
    val click = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    ListItem(
        headlineContent = { Text(left) },
        supportingContent = sub?.takeIf { it.isNotBlank() }?.let { { Text(it, maxLines = 2) } },
        trailingContent = { Text(right, style = MaterialTheme.typography.bodyLarge) },
        modifier = click,
    )
}

@Composable
fun Toggle(title: String, sub: String, on: Boolean, change: (Boolean) -> Unit) = ListItem(
    headlineContent = { Text(title) },
    supportingContent = { Text(sub) },
    trailingContent = { Switch(on, null) },
    modifier = Modifier.toggleable(on, role = Role.Switch, onValueChange = change),
)

@Composable
private fun More(model: MainViewModel, actions: Actions, open: (String) -> Unit) {
    val context = LocalContext.current
    val data = model.data
    var confirmImport by remember { mutableStateOf(false) }
    var choosingTheme by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Category?>(null) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Line("Automatic entry", if (model.readsSms || model.readsApps) "On" else "Off", "Find payments in bank SMS and app notifications") { open(AUTOMATIC) }
            Line("Tidy up", "›", "Suggestions for your categories and accounts") { open(TIDY) }
            Line("Theme", Palette.theme.name, "Colours used across the app") { choosingTheme = true }
            Toggle("App lock", "Ask for your fingerprint, or the phone's PIN, to open the app", model.lockEnabled, actions.setLock)
            Line("Add widget", "1 × 1", "A + button with this month's spending") {
                val manager = AppWidgetManager.getInstance(context)
                if (!manager.isRequestPinAppWidgetSupported || !manager.requestPinAppWidget(SmallWidget.component(context), null, null))
                    model.message = "Long-press the home screen, then choose Widgets > My Finance"
            }
            Toggle("Show amounts on widget", "Anyone who can see the home screen can read them", model.widgetAmounts, model::showWidgetAmounts)
            Line("Import backup", "›", "Money Manager .mmbak or a My Finance backup") {
                if (data.txs.isEmpty()) actions.import() else confirmImport = true
            }
            Line("Export backup", "›", "Save a copy, for example to Google Drive") {
                actions.export()
            }
            Line("Version", remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() })
        }
        listOf(Kind.EXPENSE, Kind.INCOME).forEach { kind ->
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp, 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("${kind.label()} categories", fontWeight = FontWeight.Bold)
                    TextButton({ editing = Category(0, null, "", kind, false) }) { Text("+ Add") }
                }
            }
            items(data.categories.filter { it.kind == kind && !it.hidden }.sortedBy { data.categoryLabel(it.id) }) {
                ListItem(
                    headlineContent = { Text(data.categoryLabel(it.id)) },
                    leadingContent = { IconTile(data.icon(it), 34.dp) },
                    trailingContent = { Text("›", style = MaterialTheme.typography.bodyLarge) },
                    modifier = Modifier.clickable { editing = it },
                )
            }
        }
    }
    if (choosingTheme) ThemeDialog({ Palette.choose(context, it); model.refreshWidget() }) { choosingTheme = false }
    if (confirmImport) AlertDialog(
        onDismissRequest = { confirmImport = false },
        title = { Text("Replace all data?") },
        text = { Text("Importing removes the ${data.txs.size} entries now in the app. Export a backup first if you need them.") },
        confirmButton = { TextButton({ confirmImport = false; actions.import() }) { Text("Choose file") } },
        dismissButton = { TextButton({ confirmImport = false }) { Text("Cancel") } },
    )
    editing?.let { c ->
        var name by remember(c) { mutableStateOf(c.name) }
        var parent by remember(c) { mutableStateOf(c.parentId) }
        var icon by remember(c) { mutableStateOf(c.icon) }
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
                    IconPicker(data.icon(c.copy(name = name, parentId = parent, icon = "")), icon) { icon = it }
                }
            },
            confirmButton = {
                TextButton({
                    val saved = c.copy(name = name.trim(), parentId = parent, icon = icon)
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

/** The first choice, an empty key, follows the category's name. */
@Composable
internal fun IconPicker(automatic: CategoryIcon, chosen: String, pick: (String) -> Unit) {
    Text("Icon", Modifier.padding(top = 12.dp, bottom = 4.dp), Palette.muted)
    Column(Modifier.fillMaxWidth().height(210.dp).verticalScroll(rememberScrollState())) {
        (listOf("" to automatic) + CATEGORY_ICONS.map { it.key to it }).chunked(5).forEach { row ->
            Row {
                row.forEach { (key, icon) ->
                    Column(Modifier.selectable(key == chosen, role = Role.RadioButton) { pick(key) }
                        .semantics { contentDescription = if (key.isEmpty()) "Automatic icon" else "$key icon" }
                        .border(2.dp, if (key == chosen) Palette.accent else Color.Transparent, RoundedCornerShape(14.dp)).padding(5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        IconTile(icon)
                        if (key.isEmpty()) Text("Auto", color = Palette.muted, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

/** Applies a theme as soon as it is tapped, so it can be seen behind the dialog. */
@Composable
private fun ThemeDialog(choose: (Theme) -> Unit, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Theme") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                THEME_GROUPS.forEach { (group, themes) ->
                    Text(group, Modifier.padding(start = 12.dp, top = 8.dp), Palette.muted, fontSize = 13.sp)
                    themes.forEach { t ->
                        val chosen = t === Palette.theme
                        Row(Modifier.fillMaxWidth().selectable(chosen, role = Role.RadioButton) { choose(t) }
                            .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(chosen, null, Modifier.padding(12.dp))
                            Text(t.name, Modifier.weight(1f), Palette.text)
                            Row(Modifier.background(t.background, CircleShape).border(1.dp, Palette.muted, CircleShape).padding(8.dp),
                                Arrangement.spacedBy(6.dp)) {
                                listOf(t.accent, t.expense, t.income).forEach { Box(Modifier.size(14.dp).background(it, CircleShape)) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Done") } },
    )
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
