package io.github.camitr.myfinance

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

enum class Kind { INCOME, EXPENSE, TRANSFER }

data class Account(val id: Long, val name: String, val group: String)

data class Category(val id: Long, val parentId: Long?, val name: String, val kind: Kind, val hidden: Boolean,
    /** Key of the chosen icon; empty to pick one from the name. */
    val icon: String = "")

/** Amounts are whole paise so that sums are exact. */
data class Tx(
    val id: Long,
    val kind: Kind,
    val paise: Long,
    val accountId: Long,
    val toAccountId: Long?,
    val categoryId: Long?,
    val note: String,
    val details: String,
    val time: Long,
    val tags: List<String> = emptyList(),
) {
    fun date(): LocalDate = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()
}

/** A payment read from a message, waiting for an answer. [source] is "sms" or the app it came from. */
data class Pending(val id: Long, val source: String, val paise: Long, val payee: String, val ending: String, val ref: String, val time: Long, val message: String) {
    fun date(): LocalDate = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()
}

/** Who an entry was paid to and from which account, as the bank wrote it. The choices are read from the entry, so correcting it teaches the app. */
data class Link(val txId: Long, val payee: String, val ending: String)

/** The last digits in bank messages and the account they belong to, once known. */
data class Ending(val ending: String, val bank: String, val card: Boolean, val accountId: Long?) {
    val label get() = when {
        ending.any { !it.isDigit() } -> if (ending.startsWith(bank)) ending else "$bank $ending"
        else -> "$bank ${if (card) "card " else ""}ending $ending"
    }
}

/** The app's suggestion for a payment; null where it has none. [choices] are the likely ones, best first. A choice below zero is a transfer to that account. */
data class Guess(val accountId: Long?, val choice: Long?, val note: String, val choices: List<Long> = emptyList()) {
    val complete get() = accountId != null && choice != null
}

data class Snapshot(
    val accounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val txs: List<Tx> = emptyList(),
    val pending: List<Pending> = emptyList(),
    val links: List<Link> = emptyList(),
    val endings: List<Ending> = emptyList(),
    /** Keys of the tidy-up suggestions that were turned down. */
    val ignored: Set<String> = emptySet(),
) {
    fun account(id: Long?) = accounts.firstOrNull { it.id == id }
    fun category(id: Long?) = categoryOf[id]

    fun categoryLabel(id: Long?): String {
        val c = category(id) ?: return "Uncategorised"
        val parent = category(c.parentId) ?: return c.name
        return "${parent.name} / ${c.name}"
    }

    /** The categories used most in the last 90 days, most used first. */
    fun oftenUsed(kind: Kind, today: LocalDate, limit: Int = 8): List<Category> = txs
        .filter { it.kind == kind && it.date() > today.minusDays(90) && it.date() <= today }
        .groupingBy { it.categoryId }.eachCount().entries.sortedByDescending { it.value }
        .mapNotNull { category(it.key) }.filter { !it.hidden }.take(limit)

    private val categoryOf: Map<Long?, Category> by lazy { categories.associateBy { it.id } }
    private val linkOf by lazy { links.associateBy { it.txId } }

    /** Entries with a known payee, newest first. */
    private val paid by lazy { txs.filter { it.kind != Kind.INCOME && it.id in linkOf } }

    fun payee(t: Tx) = linkOf[t.id]?.payee

    /** What a payment can be filed as: a category, or minus an account for a transfer to it. */
    private fun choice(t: Tx): Long? = if (t.kind == Kind.TRANSFER) t.toAccountId?.let { -it } else t.categoryId

    private fun usable(choice: Long?): Boolean = if (choice != null && choice < 0) account(-choice) != null
        else category(choice)?.let { !it.hidden && it.kind == Kind.EXPENSE } == true

    fun choiceName(choice: Long) = if (choice < 0) "To ${account(-choice)?.name?.trim()}" else category(choice)?.name?.trim().orEmpty()

    /** Accounts an investment could go to. The first is the right one if its name says so, as [named] tells. */
    private class Investment(val accounts: List<Account>, val named: Boolean)

    private fun investment(payee: String): Investment? {
        val names = investing(payee) ?: return null
        val own = accounts.filter { it.invests }
        val fitting = own.filter { a -> words(a.name).let { w -> w.any { it in names } || w.joinToString("") in names } }
        return Investment((fitting + own).distinct(), fitting.size == 1)
    }

    /** A choice is suggested only if past ones for this payee mostly agree. Everything else is right too seldom, so it only adds choices. */
    fun guess(p: Pending): Guess {
        val account = account(endings.firstOrNull { it.ending == p.ending }?.accountId)?.id
        val zone = ZoneId.systemDefault()
        val key = payeeKey(p.payee)
        val before = if (key.isEmpty()) emptyList() else paid.filter { linkOf.getValue(it.id).payee == key && usable(choice(it)) }
        val votes = mutableMapOf<Long, Double>()
        // Recent choices count more, and so does the same amount: a monthly fee is not a one-off.
        before.forEachIndexed { i, t -> votes.merge(choice(t)!!, (if (t.paise == p.paise) 3.0 else 1.0) / (1 + i * 0.3), Double::plus) }
        val known = votes.entries.sortedByDescending { it.value }.map { it.key }
        val sure = known.firstOrNull()?.takeIf { votes.getValue(it) >= 0.6 * votes.values.sum() }

        // Money sent to a fund or broker is not spent. Only an earlier transfer knows better where it goes.
        investment(p.payee)?.takeIf { it.accounts.isNotEmpty() && known.none { k -> k < 0 } }?.let { i ->
            return Guess(account, if (i.named) -i.accounts[0].id else null, before.firstOrNull()?.note ?: p.payee, (i.accounts.map { -it.id } + known).take(5))
        }

        // How much each earlier expense looks like this one: its amount, the time of day, a payment every month, a shared name.
        val at = Instant.ofEpochMilli(p.time).atZone(zone)
        val names = key.split(" ").filter { it.length > 2 }.toSet()
        val likely = mutableMapOf<Long, Double>()
        for (t in txs) {
            val age = (p.time - t.time) / 86_400_000.0
            if (age > 400) break // newest first
            if (age < 0 || t.kind != Kind.EXPENSE || t.paise <= 0 || !usable(t.categoryId)) continue
            val then = Instant.ofEpochMilli(t.time).atZone(zone)
            val apart = abs(ln(t.paise.toDouble() / p.paise))
            var score = exp(-2 * apart)
            if (apart == 0.0) score += if (p.paise % 1000 == 0L) 1.5 else 3.0
            if (abs(then.hour - at.hour).let { minOf(it, 24 - it) } <= 1) score *= 2
            if (p.paise > 50_000 && age >= 25 && apart < 0.1 && abs(then.dayOfMonth - at.dayOfMonth).let { minOf(it, 30 - it) } <= 3) score += 8
            if (names.isNotEmpty() && linkOf[t.id]?.payee?.split(" ")?.any { it in names } == true) score += 5
            likely.merge(t.categoryId!!, score * exp(-age / 60), Double::plus)
        }
        // A shop's name says something, even if it is not sure enough to choose for the user.
        val shop = if (known.isNotEmpty()) null else shopKind(p.payee)?.let(::categoryLike)
        val choices = (known + listOfNotNull(shop) + likely.entries.sortedByDescending { it.value }.map { it.key }).distinct().take(5)
        return Guess(account, sure, before.firstOrNull()?.note ?: p.payee, choices)
    }

    private val uses by lazy { txs.groupingBy { it.categoryId }.eachCount() }

    /** The most used category with this icon. */
    private fun categoryLike(icon: String, kind: Kind = Kind.EXPENSE) =
        categories.filter { it.kind == kind && !it.hidden && icon(it).key == icon }.maxByOrNull { uses[it.id] ?: 0 }?.id

    /** The category meant by a few words such as "milk and curd": one of that name, else what such notes were filed as, else one of that kind. */
    fun categoryFor(text: String, kind: Kind = Kind.EXPENSE): Long? {
        fun same(a: String, b: String) = a == b || minOf(a.length, b.length) >= 4 && (a.startsWith(b) || b.startsWith(a))
        val said = words(text).filter { it.length > 2 }
        if (said.isEmpty()) return null
        val visible = categories.filter { it.kind == kind && !it.hidden }
        fun hits(name: String) = words(name).let { n -> if (n.isEmpty()) 0.0 else n.count { w -> said.any { same(w, it) } }.toDouble() / n.size }
        visible.map { it to hits(it.name) }.filter { it.second >= 0.5 }
            .maxWithOrNull(compareBy({ it.second }, { uses[it.first.id] ?: 0 }))?.let { return it.first.id }
        val ids = visible.map { it.id }.toSet()
        txs.asSequence().filter { it.kind == kind && it.categoryId in ids && it.note.isNotBlank() && words(it.note).any { w -> said.any { s -> same(w, s) } } }
            .take(30).groupingBy { it.categoryId }.eachCount().maxByOrNull { it.value }?.let { return it.key }
        return guessIcon(text)?.key?.let { categoryLike(it, kind) }
    }

    /** An entry of the same amount on that day could be the same one, typed in by hand. */
    fun maybeEntered(p: Pending) = txs.any { it.kind != Kind.INCOME && it.paise == p.paise && it.date() == p.date() }

    fun month(m: YearMonth) = txs.filter { YearMonth.from(it.date()) == m }

    /** Entries containing every word of the query. */
    fun search(query: String): List<Tx> {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return txs.filter { t ->
            val text = listOf(t.note, t.details, account(t.accountId)?.name, account(t.toAccountId)?.name,
                t.categoryId?.let(::categoryLabel), t.tags.joinToString(" ")).joinToString(" ") { it.orEmpty() }
            words.all { text.contains(it, ignoreCase = true) }
        }
    }

    fun balances(): Map<Long, Long> {
        val out = accounts.associate { it.id to 0L }.toMutableMap()
        fun add(id: Long, v: Long) { out[id] = (out[id] ?: 0L) + v }
        for (t in txs) when (t.kind) {
            Kind.INCOME -> add(t.accountId, t.paise)
            Kind.EXPENSE -> add(t.accountId, -t.paise)
            Kind.TRANSFER -> { add(t.accountId, -t.paise); t.toAccountId?.let { add(it, t.paise) } }
        }
        return out
    }
}

/** A payment in an old message that an entry was typed for. */
data class Match(val tx: Tx, val payment: Payment)

/** Pairs old payments with entries of the same amount on the same day. Skips those where it is unclear which belongs to which. */
fun matches(payments: List<Pair<Long, Payment>>, txs: List<Tx>): List<Match> {
    fun day(time: Long) = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()
    val entries = txs.filter { it.kind != Kind.INCOME }.groupBy { day(it.time) to it.paise }
    return payments.groupBy { (time, p) -> day(time) to p.paise }.flatMap { (key, paid) ->
        val typed = entries[key].orEmpty().sortedBy { it.time }
        val clear = typed.size == paid.size && (typed.size == 1 || typed.map { Triple(it.categoryId, it.accountId, it.toAccountId) }.toSet().size == 1)
        if (clear) paid.sortedBy { it.first }.zip(typed) { (_, p), t -> Match(t, p) } else emptyList()
    }
}

fun total(txs: List<Tx>, kind: Kind) = txs.filter { it.kind == kind }.sumOf { it.paise }

/** A category's total, its twelve months, and its subcategories if it has any. */
data class ReportRow(val id: Long?, val name: String, val months: List<Long>, val children: List<ReportRow> = emptyList()) {
    val total = months.sum()
}

/** Totals per top-level category, largest first. */
fun report(s: Snapshot, txs: List<Tx>): List<ReportRow> {
    val categories = s.categories.associateBy { it.id }
    fun row(id: Long?, name: String, list: List<Tx>, children: List<ReportRow> = emptyList()): ReportRow {
        val months = LongArray(12)
        list.forEach { months[it.date().monthValue - 1] += it.paise }
        return ReportRow(id, name, months.toList(), children.sortedByDescending { it.total })
    }
    return txs.groupBy { t -> categories[t.categoryId]?.let { categories[it.parentId]?.id ?: it.id } }.map { (id, list) ->
        val name = categories[id]?.name ?: "Uncategorised"
        val parts = list.groupBy { it.categoryId }
        val children = if (id == null || parts.keys == setOf<Long?>(id)) emptyList()
            else parts.map { (part, txs) -> row(part, if (part == id) "$name (general)" else categories[part]?.name.orEmpty(), txs) }
        row(id, name, list, children)
    }.sortedByDescending { it.total }
}

/** What the home screen shows. [saved] compares with last month up to the same day; null without entries to compare. */
class Overview(val spent: Long, val today: Long, val income: Long, val saved: Long?, val top: List<ReportRow>,
    val months: List<Pair<YearMonth, Long>>, val recent: List<Tx>)

fun overview(s: Snapshot, today: LocalDate): Overview {
    val month = YearMonth.from(today)
    val expenses = s.txs.filter { it.kind == Kind.EXPENSE }.groupBy { YearMonth.from(it.date()) }
    val now = expenses[month].orEmpty()
    // On the last day of a month, compare with the whole of a longer one.
    val upTo = if (today == month.atEndOfMonth()) 31 else today.dayOfMonth
    val before = expenses[month.minusMonths(1)].orEmpty().filter { it.date().dayOfMonth <= upTo }
    val soFar = now.filter { it.date() <= today }
    return Overview(
        spent = now.sumOf { it.paise },
        today = now.filter { it.date() == today }.sumOf { it.paise },
        income = total(s.month(month), Kind.INCOME),
        saved = if (before.isEmpty()) null else before.sumOf { it.paise } - soFar.sumOf { it.paise },
        top = report(s, now).filter { it.total > 0 }.take(4),
        months = (5L downTo 0).map { back -> month.minusMonths(back).let { m -> m to expenses[m].orEmpty().sumOf { it.paise } } },
        recent = s.txs.filter { it.date() <= today }.take(5),
    )
}

data class Slice(val id: Long?, val name: String, val paise: Long, val other: Boolean = false)

/** At most five categories and "Other", since more slices cannot be told apart. */
fun slices(rows: List<ReportRow>): List<Slice> {
    val positive = rows.filter { it.total > 0 }
    val rest = positive.drop(5).sumOf { it.total }
    return positive.take(5).map { Slice(it.id, it.name, it.total) } +
        if (rest > 0) listOf(Slice(null, "Other", rest, other = true)) else emptyList()
}

/** Totals per day of the month, or per month of the year. */
fun trend(txs: List<Tx>, month: YearMonth, yearly: Boolean): List<Long> {
    val out = LongArray(if (yearly) 12 else month.lengthOfMonth())
    txs.forEach { val d = it.date(); out[(if (yearly) d.monthValue else d.dayOfMonth) - 1] += it.paise }
    return out.toList()
}

/** A round step (1, 2 or 5 times a power of ten rupees) giving at most five gridlines. */
fun axisStep(max: Long): Long {
    var unit = 100L
    while (true) {
        for (m in listOf(1, 2, 5)) if (unit * m * 5 >= max) return unit * m
        unit *= 10
    }
}

fun percent(part: Long, whole: Long): String =
    if (whole == 0L) "–" else String.format(Locale.ENGLISH, "%.1f%%", part * 100.0 / whole)

/** Short axis label: 500, 20K, 1.5L, 2Cr. */
fun compact(paise: Long): String {
    val r = paise / 100.0
    val (value, unit) = when { r >= 1e7 -> r / 1e7 to "Cr"; r >= 1e5 -> r / 1e5 to "L"; r >= 1e3 -> r / 1e3 to "K"; else -> r to "" }
    return BigDecimal(value).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + unit
}

/** Returns null unless the text is a positive amount. */
fun parsePaise(text: String): Long? = try {
    BigDecimal(text.trim().replace(",", "")).setScale(2, RoundingMode.HALF_UP)
        .movePointRight(2).longValueExact().takeIf { it > 0 }
} catch (e: ArithmeticException) { null } catch (e: NumberFormatException) { null }

fun money(paise: Long): String =
    NumberFormat.getCurrencyInstance(Locale.forLanguageTag("en-IN")).format(BigDecimal.valueOf(paise, 2))

/** The same grouping as [money], without the currency sign. */
fun amount(paise: Long): String = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN"))
    .apply { minimumFractionDigits = 2; maximumFractionDigits = 2 }.format(BigDecimal.valueOf(paise, 2))

/** Like [money], but without ".00". */
fun brief(paise: Long): String = money(paise).removeSuffix(".00")

/** Rounded to whole rupees, for tight spaces. */
fun rupees(paise: Long): String = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN"))
    .apply { maximumFractionDigits = 0; roundingMode = RoundingMode.HALF_UP }.format(BigDecimal.valueOf(paise, 2))
