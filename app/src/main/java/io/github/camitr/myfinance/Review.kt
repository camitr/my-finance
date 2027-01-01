package io.github.camitr.myfinance

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")
private val MOMENT = DateTimeFormatter.ofPattern("d MMM, HH:mm")

/** Payments waiting for an answer, newest first. */
@Composable
fun Review(model: MainViewModel, edit: (Long) -> Unit) {
    val data = model.data
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (data.pending.isEmpty()) item { Card { Text("Nothing to review", fontWeight = FontWeight.SemiBold); Text("New payments will appear here.", color = Palette.muted) } }
        items(data.pending, { it.id }) { p ->
            val guess = remember(data, p) { data.guess(p) }
            val entered = remember(data, p) { data.maybeEntered(p) }
            var chosen by rememberSaveable(p.id, guess.choice) { mutableStateOf(guess.choice) }
            Card {
                Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Edit") { edit(p.id) }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    IconTile(chosen?.takeIf { it < 0 }?.let { data.account(-it) }?.let(::accountIcon) ?: data.icon(data.category(chosen)))
                    Column(Modifier.weight(1f)) {
                        Text(p.payee.ifEmpty { "Unknown payee" }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val account = data.account(guess.accountId)?.name?.trim() ?: data.endings.firstOrNull { it.ending == p.ending }?.label.orEmpty()
                        Text(listOf(chosen?.let { if (it < 0) data.choiceName(it) else data.categoryLabel(it) } ?: "No category yet", account).filter { it.isNotEmpty() }.joinToString(" · "),
                            color = Palette.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(Instant.ofEpochMilli(p.time).atZone(ZoneId.systemDefault()).format(MOMENT), color = Palette.muted, fontSize = 13.sp)
                        if (entered) Text("May already be entered", color = Palette.expense, fontSize = 13.sp)
                    }
                    Text(brief(p.paise), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                if (guess.choices.isNotEmpty()) FlowRow(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                    guess.choices.forEach { id -> FilterChip(id == chosen, { chosen = id }, { Text(data.choiceName(id)) }) }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.End) {
                    TextButton({ model.dismiss(p) }) { Text("Not an expense", color = Palette.muted) }
                    TextButton({ edit(p.id) }) { Text("Edit") }
                    val category = chosen
                    if (guess.accountId != null && category != null) TextButton({ Capture.entry(data, p, category)?.let { model.confirm(p.id, it) } }) { Text("Save", fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}

private class App(val id: String, val name: String)

/** Installed apps, those that are likely to report payments first. Messaging apps would only repeat the SMS. */
private fun installedApps(context: Context): List<App> {
    val manager = context.packageManager
    val sms = Telephony.Sms.getDefaultSmsPackage(context)
    val likely = Regex("pay|bank|upi|bhim|gmail|mail|card|cred|phonepe|pluxee|zeta|yono|sbi|axis|wallet", RegexOption.IGNORE_CASE)
    return manager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { App(it.activityInfo.packageName, it.loadLabel(manager).toString()) }.distinctBy { it.id }
        .filter { it.id != context.packageName && it.id != sms && "messaging" !in it.id }
        .sortedWith(compareBy({ !likely.containsMatchIn(it.name) }, { it.name.lowercase() }))
}

@Composable
fun AutomaticEntry(model: MainViewModel, actions: Actions) {
    val context = LocalContext.current
    val data = model.data
    var linking by remember { mutableStateOf<Ending?>(null) }
    val apps by produceState(emptyList<App>(), model.readsApps) {
        value = if (model.readsApps) withContext(Dispatchers.IO) { installedApps(context) } else emptyList()
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text("My Finance can find payments in your messages and suggest an entry. You confirm each one. Messages are read on this phone only and never leave it.",
                Modifier.padding(16.dp, 4.dp), Palette.muted, fontSize = 14.sp)
            Toggle("Read bank SMS", "Payments in messages from your banks", model.readsSms, actions.readSms)
            if (model.readsSms) Line("Check the last 7 days", "›", "Finds payments in the SMS you already have") { model.scan(7) }
            Toggle("Read app notifications", "Payments that come without an SMS. You choose the apps", model.readsApps, actions.readApps)
            if (model.needsPermission) Column(Modifier.padding(16.dp, 4.dp)) {
                Text("Android has not allowed this. Open the app's page in the phone's settings. If the option is greyed out, tap the three dots there and choose \"Allow restricted settings\" first.",
                    color = Palette.expense, fontSize = 14.sp)
                TextButton({ context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) },
                    contentPadding = PaddingValues(0.dp)) { Text("Open phone settings") }
            }
        }
        if (data.endings.isNotEmpty()) {
            item { Heading2("Accounts in messages") }
            items(data.endings, { "e" + it.ending }) { e ->
                Line(e.label, data.account(e.accountId)?.name?.trim() ?: "Choose", if (e.accountId == null) "Not linked to an account yet" else null) { linking = e }
            }
        }
        if (model.readsApps) {
            item { Heading2("Apps to read") }
            items(apps, { "a" + it.id }) { app ->
                val on = app.id in model.apps
                ListItem(headlineContent = { Text(app.name) }, trailingContent = { Checkbox(on, null) },
                    modifier = Modifier.toggleable(on, role = Role.Checkbox) { model.readApp(app.id, it) })
            }
        }
    }
    linking?.let { e ->
        Choose(e.label, data.accounts.map { it to it.name.trim() }, "Link", { linking = null }, data.account(e.accountId)) { a -> model.run { it.link(e.ending, a.id) } }
    }
}

@Composable
private fun Heading2(text: String) = Text(text, Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp), fontWeight = FontWeight.Bold)
