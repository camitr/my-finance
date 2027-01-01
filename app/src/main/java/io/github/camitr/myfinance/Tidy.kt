package io.github.camitr.myfinance

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** A suggested change to the categories or accounts. [key] stays the same, so that one turned down does not return. */
sealed interface Tip { val key: String }

/** [keep] are the ones the others can be moved into, most used first. */
data class MergeTip(override val key: String, val all: List<Category>, val keep: List<Category>) : Tip
data class RenameTip(override val key: String, val changes: List<Category>) : Tip
data class HideTip(override val key: String, val category: Category, val last: LocalDate?) : Tip
data class MoveTip(override val key: String, val category: Category, val uses: Int) : Tip
data class AddTip(override val key: String, val name: String, val txs: List<Tx>, val waiting: Int) : Tip
data class AccountTip(override val key: String, val ending: Ending, val account: Account) : Tip
data class RemoveTip(override val key: String, val account: Account) : Tip

private val GENERAL = Regex("others?|misc.*|general|etc", RegexOption.IGNORE_CASE)

/** A name without capitals, spaces, signs or a plural "s". */
private fun plain(name: String) = words(name).joinToString("").let { if (it.length > 3) it.removeSuffix("s") else it }

/** Without stray spaces, and starting with a capital if it has none. */
fun tidyName(name: String) = name.trim().replace(Regex("\\s+"), " ").let { n -> if (n.any { it.isUpperCase() }) n else n.replaceFirstChar { it.uppercase() } }

/** Names for the kinds of shop that are worth a category of their own. */
private val KINDS = mapOf("Fuel" to "Fuel", "Medicine" to "Medicine", "Health" to "Health", "Car" to "Transport", "Food" to "Eating out", "Sweets" to "Sweets",
    "Dairy" to "Dairy", "Fruit" to "Fruit", "Vegetables" to "Vegetables", "Cart" to "Groceries", "Phone" to "Mobile & Internet",
    "Electricity" to "Electricity", "Gas" to "Gas", "Screen" to "Subscriptions", "Clothes" to "Clothes", "Fun" to "Entertainment")

/** What could be tidied up, judged by how the categories and accounts are used. */
fun tips(s: Snapshot, today: LocalDate): List<Tip> {
    val visible = s.categories.filter { !it.hidden }
    val parents = s.categories.mapNotNull { it.parentId }.toSet()
    val byCategory = s.txs.groupBy { it.categoryId }
    val uses = byCategory.mapValues { it.value.size }
    val first = s.txs.lastOrNull()?.date()
    // Too early to call something unused in a new app.
    val settled = first != null && first < today.minusDays(180)
    val out = mutableListOf<Tip>()

    s.endings.filter { it.accountId == null }.forEach { e ->
        val card = e.card || "card" in words(e.bank)
        val group = s.accounts.groupBy { it.group }.keys.firstOrNull { g -> words(g).any { it.startsWith("card") == card && it.startsWith(if (card) "card" else "bank") } }
        out += AccountTip("account:${e.ending}", e, Account(0, e.label.replace(" ending", ""), group ?: if (card) "Credit cards" else "Bank accounts"))
    }

    val merged = mutableSetOf<Long>()
    visible.groupBy { it.kind to plain(it.name) }.values.filter { it.size > 1 }.forEach { all ->
        // "Other" under two parents means two things.
        if (GENERAL.matches(all[0].name.trim()) && all.map { it.parentId }.toSet().size > 1) return@forEach
        val keep = all.filter { k -> k.parentId == null || all.none { it !== k && it.id in parents } }.sortedByDescending { uses[it.id] ?: 0 }
        if (keep.isEmpty()) return@forEach
        out += MergeTip("merge:" + all.map { it.id }.sorted().joinToString("+"), all, keep)
        merged += all.map { it.id }
    }

    val general = visible.filter { it.kind == Kind.EXPENSE && GENERAL.matches(it.name.trim()) }.map { it.id }.toSet()
    val names = visible.filter { it.kind == Kind.EXPENSE }.map { plain(it.name) }.toSet()
    val icons = visible.filter { it.kind == Kind.EXPENSE }.map { s.icon(it).key }.toSet()
    fun nameFor(payee: String): String? {
        val kind = shopKind(payee)
        // The kind has a category already, so the entry belongs there and not in a new one.
        return if (kind in KINDS) KINDS[kind].takeIf { kind !in icons } else tidyName(payee).takeIf { payeeKey(payee).length > 2 }
    }
    val recent = s.txs.filter { it.kind == Kind.EXPENSE && (it.categoryId == null || it.categoryId in general) && it.date() > today.minusDays(90) && it.date() <= today }
        .groupBy { nameFor(s.payee(it)?.ifEmpty { null } ?: it.note) }
    val waiting = s.pending.filter { s.guess(it).choice == null }.groupBy { nameFor(it.payee) }
    (recent.keys + waiting.keys).filterNotNull().filter { plain(it) !in names }.forEach { name ->
        val txs = recent[name].orEmpty()
        val more = waiting[name].orEmpty().size
        if (txs.size + more >= 5) out += AddTip("add:" + plain(name), name, txs, more)
    }

    val changes = visible.filter { it.id !in merged }.mapNotNull { c -> tidyName(c.name).takeIf { it != c.name && it.isNotEmpty() }?.let { c.copy(name = it) } }
    if (changes.isNotEmpty()) out += RenameTip("rename", changes)

    if (settled) {
        visible.filter { it.id !in parents && it.id !in merged }.forEach { c ->
            val last = byCategory[c.id]?.maxOf { it.date() }
            val year = byCategory[c.id].orEmpty().count { it.date() > today.minusYears(1) }
            if (last == null || last <= today.minusYears(1)) out += HideTip("hide:${c.id}", c, last)
            else if (year in 1..2 && c.parentId == null && byCategory.getValue(c.id).minOf { it.date() } < today.minusDays(90)) out += MoveTip("move:${c.id}", c, year)
        }
        val used = s.txs.flatMap { listOfNotNull(it.accountId, it.toAccountId) }.toSet() + s.endings.mapNotNull { it.accountId }
        s.accounts.filter { it.id !in used && accountIcon(it).key != "Savings" }.forEach { out += RemoveTip("remove:${it.id}", it) }
    }
    return out.filter { it.key !in s.ignored }
}

/** Null while they are worked out, which takes a moment with years of entries. */
@Composable
fun rememberTips(data: Snapshot): List<Tip>? = produceState<List<Tip>?>(null, data) {
    value = withContext(Dispatchers.Default) { tips(data, LocalDate.now()) }
}.value

@Composable
fun Tidy(model: MainViewModel) {
    val data = model.data
    val tips = rememberTips(data) ?: return
    var asking by remember { mutableStateOf<Tip?>(null) }
    val uses = remember(data) { data.txs.groupingBy { it.categoryId }.eachCount() }
    fun entries(n: Int) = if (n == 1) "1 entry" else "$n entries"

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp, 0.dp), Arrangement.spacedBy(10.dp)) {
        Text("Based on how you use your categories and accounts. Nothing changes until you choose it, and your entries are always kept.",
            Modifier.padding(4.dp), Palette.muted, fontSize = 14.sp)
        if (tips.isEmpty()) Card { Text("All tidy", fontWeight = FontWeight.SemiBold); Text("There is nothing to suggest now.", color = Palette.muted) }
        tips.forEach { tip ->
            key(tip.key) {
                fun done(text: String, change: (Db) -> Undo) = model.change(text, change)
                when (tip) {
                    is AccountTip -> TipCard(model, tip, "Add ${tip.ending.label}?", "Payments from it were found, but it is not linked to an account.",
                        "Add account", { done("Added ${tip.account.name}") { it.addAccount(tip.account, tip.ending.ending) } }, "Link to existing") { asking = tip }
                    is MergeTip -> TipCard(model, tip, "Merge ${tip.all.size} × ${tidyName(tip.all[0].name)}",
                        tip.all.joinToString("\n") { "${data.categoryLabel(it.id)}: ${entries(uses[it.id] ?: 0)}" } +
                            if (tip.all.map { it.parentId }.toSet().size > 1) "\nIgnore this if they mean different things." else "", "Merge…", { asking = tip })
                    is AddTip -> TipCard(model, tip, "Add category ${tip.name}", "${tip.txs.size + tip.waiting} payments in the last 90 days have no category of their own." +
                        if (tip.txs.isEmpty()) "" else " ${entries(tip.txs.size)} will move into it.", "Add",
                        { done("Added ${tip.name}") { it.addCategory(Category(0, null, tip.name, Kind.EXPENSE, false), tip.txs) } })
                    is RenameTip -> TipCard(model, tip, if (tip.changes.size == 1) "Tidy 1 name" else "Tidy ${tip.changes.size} names",
                        "Capitals and extra spaces: " + tip.changes.take(6).joinToString { it.name } + if (tip.changes.size > 6) "…" else "", "Rename",
                        { done("Renamed ${tip.changes.size}") { it.change(tip.changes) } })
                    is HideTip -> TipCard(model, tip, "Hide ${data.categoryLabel(tip.category.id)}",
                        if (tip.last == null) "Never used." else "Last used on ${tip.last.format(DAY)}. Its entries keep it.", "Hide",
                        { done("Hidden ${tip.category.name.trim()}") { it.change(listOf(tip.category.copy(hidden = true))) } })
                    is MoveTip -> TipCard(model, tip, "Move ${tip.category.name.trim()} under another", "Only ${entries(tip.uses)} in the last year.", "Move…", { asking = tip })
                    is RemoveTip -> TipCard(model, tip, "Remove account ${tip.account.name.trim()}", "It has no entries.", "Remove",
                        { done("Removed ${tip.account.name.trim()}") { it.deleteAccount(tip.account.id); Undo(accounts = listOf(tip.account)) } })
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    when (val tip = asking) {
        is MergeTip -> Choose("Keep which one?", tip.keep.map { it to "${data.categoryLabel(it.id)} · ${entries(uses[it.id] ?: 0)}" }, "Merge", { asking = null },
            tip.keep.first(), { keep -> "${entries(tip.all.filter { it.id != keep.id }.sumOf { uses[it.id] ?: 0 })} will move to it. The others are removed." }) { keep ->
            model.change("Merged into ${keep.name.trim()}") { it.merge(keep, tip.all - keep) }
        }
        is MoveTip -> Choose("Move ${tip.category.name.trim()} under", data.categories.filter { it.kind == tip.category.kind && it.parentId == null && !it.hidden && it.id != tip.category.id }
            .map { it to it.name.trim() }, "Move", { asking = null }) { to ->
            model.change("Moved to ${to.name.trim()}") { it.change(listOf(tip.category.copy(parentId = to.id))) }
        }
        is AccountTip -> Choose(tip.ending.label, data.accounts.map { it to it.name.trim() }, "Link", { asking = null }) { a ->
            model.run { it.link(tip.ending.ending, a.id) }
        }
        else -> {}
    }
}

@Composable
private fun TipCard(model: MainViewModel, tip: Tip, title: String, reason: String, action: String, apply: () -> Unit, other: String? = null, onOther: () -> Unit = {}) =
    Card(horizontal = 16.dp) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(reason, Modifier.padding(top = 2.dp, bottom = 4.dp), Palette.muted, fontSize = 14.sp)
        Row(Modifier.fillMaxWidth(), Arrangement.End) {
            TextButton({ model.run { it.ignore(tip.key) } }) { Text("Ignore", color = Palette.muted) }
            if (other != null) TextButton(onOther) { Text(other) }
            TextButton(apply) { Text(action, fontWeight = FontWeight.SemiBold) }
        }
    }

/** One choice from a list, confirmed with a button. */
@Composable
fun <T> Choose(title: String, options: List<Pair<T, String>>, action: String, close: () -> Unit, first: T? = null, note: (T) -> String = { "" }, pick: (T) -> Unit) {
    var chosen by remember(title) { mutableStateOf(first) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    options.forEach { (value, text) ->
                        Row(Modifier.fillMaxWidth().selectable(value == chosen, role = Role.RadioButton) { chosen = value }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(value == chosen, null, Modifier.padding(12.dp))
                            Text(text, color = Palette.text)
                        }
                    }
                }
                chosen?.let(note)?.takeIf { it.isNotEmpty() }?.let { Text(it, Modifier.padding(top = 10.dp), Palette.muted, fontSize = 13.sp) }
            }
        },
        confirmButton = { TextButton({ chosen?.let(pick); close() }, enabled = chosen != null) { Text(action) } },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}
