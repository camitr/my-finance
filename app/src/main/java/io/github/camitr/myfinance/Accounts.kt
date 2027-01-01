package io.github.camitr.myfinance

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ACCOUNT_ICONS = listOf(
    CategoryIcon("Card", 4, "card cc credit debit visa rupay mastercard", "M3 6H21V18H3ZM3 10H21M6 15H10"),
    CategoryIcon("Cash", 2, "cash wallet petty", "M4 7H20V19H4ZM4 7L15 4V7M15 13H20"),
    CategoryIcon("UPI", 0, "upi gpay paytm phonepe bhim", "M7 3H17V21H7ZM11 18H13"),
    CategoryIcon("Savings", 3, "saving invest mutual fund mf sip fd rd ppf epf nps ssy stock share gold deposit", "M4 18L10 12L13 15L20 7M15 7H20V12"),
    CategoryIcon("Bank", 1, "", "M3 9L12 4L21 9ZM5 9V17M10 9V17M14 9V17M19 9V17M3 20H21"),
)

/** Judged by the account's name, then its group; a bank if neither says. */
fun accountIcon(a: Account): CategoryIcon = listOf(a.name, a.group).firstNotNullOfOrNull { text ->
    words(text).firstNotNullOfOrNull { word -> ACCOUNT_ICONS.firstOrNull { it.matches(word) } }
} ?: ACCOUNT_ICONS.last()

/** Whether money sent there is saved or invested, not spent. */
val Account.invests get() = accountIcon(this).key == "Savings" || words(group).any { it.startsWith("invest") || it.startsWith("saving") }

@Composable
fun Accounts(model: MainViewModel, settings: () -> Unit) {
    val data = model.data
    val balances = remember(data) { data.balances() }
    var editing by remember { mutableStateOf<Account?>(null) }
    var editingType by remember { mutableStateOf<String?>(null) }
    fun balance(a: Account) = balances[a.id] ?: 0L

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Accounts", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconAction(Icons.settings, "Settings", onClick = settings)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(10.dp)) {
            Card {
                Text("Net balance", color = Palette.muted, fontSize = 13.sp)
                Amount(balances.values.sum(), 34)
                HorizontalDivider(Modifier.padding(vertical = 10.dp), color = Palette.line)
                Row {
                    Figure("You have", brief(balances.values.filter { it > 0 }.sum()), Palette.good)
                    Figure("You owe", brief(-balances.values.filter { it < 0 }.sum()), Palette.expense)
                }
            }
            data.accounts.groupBy { it.group }.forEach { (group, accounts) ->
                Card(horizontal = 0.dp) {
                    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Edit account type") { editingType = group }.heightIn(min = 44.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Text(group.ifBlank { "Other" }, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        // With one account the total would only repeat its balance.
                        if (accounts.size > 1) Text(brief(accounts.sumOf(::balance)), color = Palette.muted, fontSize = 13.sp)
                        Text("›", color = Palette.muted)
                    }
                    accounts.forEach { a ->
                        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Edit account") { editing = a }.heightIn(min = 54.dp).padding(16.dp, 6.dp),
                            Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            IconTile(accountIcon(a))
                            Text(a.name, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Amount(balance(a), 15)
                        }
                    }
                }
            }
            OutlinedButton({ editing = Account(0, "", "") }, Modifier.fillMaxWidth().padding(bottom = 8.dp)) { Text("+ Add account") }
        }
    }
    editing?.let { a ->
        val used = data.txs.count { it.accountId == a.id || it.toAccountId == a.id }
        AccountDialog(a, used, { editing = null }, { model.run { it.deleteAccount(a.id) } }) { saved -> model.run { it.save(saved) } }
    }
    editingType?.let { type ->
        TypeDialog(type, data.accounts.map { it.group }.toSet() - type, { editingType = null }) { to -> model.run { it.renameGroup(type, to) } }
    }
}

/** Red below zero, faint at zero. */
@Composable
private fun Amount(paise: Long, size: Int) = Text(brief(paise), fontSize = size.sp, lineHeight = (size * 1.25f).sp,
    color = when { paise < 0 -> Palette.expense; paise == 0L -> Palette.muted; else -> Palette.text },
    fontWeight = if (size > 20) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1)

@Composable
private fun AccountDialog(a: Account, used: Int, close: () -> Unit, delete: () -> Unit, save: (Account) -> Unit) {
    var name by remember(a) { mutableStateOf(a.name) }
    var group by remember(a) { mutableStateOf(a.group) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (a.id == 0L) "New account" else "Edit account") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(group, { group = it }, label = { Text("Type") }, singleLine = true)
                if (used > 0) Text("Used by $used ${if (used == 1) "entry" else "entries"}, so it can't be deleted.", Modifier.padding(top = 10.dp), Palette.muted, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton({
                val saved = a.copy(name = name.trim(), group = group.trim())
                save(saved)
                close()
            }, enabled = name.isNotBlank()) { Text("Save") }
        },
        dismissButton = {
            if (a.id != 0L && used == 0) TextButton({ delete(); close() }) { Text("Delete", color = Palette.expense) }
            TextButton(close) { Text("Cancel") }
        },
    )
}

/** Types are only names on accounts, so deleting one leaves its accounts under "Other". */
@Composable
private fun TypeDialog(type: String, others: Set<String>, close: () -> Unit, rename: (String) -> Unit) {
    var name by remember(type) { mutableStateOf(type) }
    val to = name.trim()
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Edit account type") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                val hint = when {
                    to in others -> "\"$to\" already exists. Its accounts will be shown together with these."
                    type.isNotBlank() -> "Deleting the type keeps its accounts and entries. The accounts move to \"Other\"."
                    else -> "These accounts have no type. Name one to group them."
                }
                Text(hint, Modifier.padding(top = 10.dp), Palette.muted, fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton({ rename(to); close() }, enabled = to.isNotEmpty()) { Text("Save") } },
        dismissButton = {
            if (type.isNotBlank()) TextButton({ rename(""); close() }) { Text("Delete", color = Palette.expense) }
            TextButton(close) { Text("Cancel") }
        },
    )
}
