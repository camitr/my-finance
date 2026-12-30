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

data class Category(val id: Long, val parentId: Long?, val name: String, val kind: Kind, val hidden: Boolean)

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

/** Totals per top-level category, largest first. */
fun byCategory(s: Snapshot, txs: List<Tx>, kind: Kind): List<Pair<String, Long>> =
    txs.filter { it.kind == kind }
        .groupBy { t -> s.category(t.categoryId)?.let { it.parentId ?: it.id } }
        .map { (id, list) -> (s.category(id)?.name ?: "Uncategorised") to list.sumOf { it.paise } }
        .sortedByDescending { it.second }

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
