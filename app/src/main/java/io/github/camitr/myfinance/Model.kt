package io.github.camitr.myfinance

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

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

data class Snapshot(
    val accounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val txs: List<Tx> = emptyList(),
) {
    fun account(id: Long?) = accounts.firstOrNull { it.id == id }
    fun category(id: Long?) = categories.firstOrNull { it.id == id }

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
