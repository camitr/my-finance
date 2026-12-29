package io.github.camitr.myfinance

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode

/** Reads a Money Manager (.mmbak) file or this app's own export. */
fun readBackup(file: File): Snapshot =
    SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        val tables = db.rows("SELECT name FROM sqlite_master WHERE type='table'") { it.getString(0) }.toSet()
        when {
            "INOUTCOME" in tables -> readMoneyManager(db)
            tables.containsAll(listOf("tx", "account", "category", "tx_tag")) -> readSnapshot(db)
            else -> throw IllegalArgumentException("Not a Money Manager or My Finance backup")
        }
    }

private const val LIVE = "coalesce(IS_DEL,0)=0"

private fun readMoneyManager(db: SQLiteDatabase): Snapshot {
    val groups = db.rows("SELECT uid, ACC_GROUP_NAME FROM ASSETGROUP") { it.text(0) to it.text(1) }.toMap()

    val accountIds = HashMap<String, Long>()
    val accounts = db.rows("SELECT uid, NIC_NAME, groupUid FROM ASSETS ORDER BY ID") {
        val id = accountIds.size + 1L
        accountIds[it.text(0)] = id
        Account(id, it.text(1), groups[it.text(2)].orEmpty())
    }.toMutableList()

    // Money Manager: TYPE 0 is income, anything else expense.
    val rawCategories = db.rows("SELECT uid, pUid, NAME, TYPE, C_IS_DEL FROM ZCATEGORY ORDER BY ID") {
        listOf(it.text(0), it.text(1), it.text(2), it.text(3), it.text(4))
    }
    val categoryIds = rawCategories.mapIndexed { i, r -> r[0] to i + 1L }.toMap()
    val categories = rawCategories.map { (uid, parent, name, type, deleted) ->
        Category(categoryIds.getValue(uid), categoryIds[parent], name,
            if (type == "0") Kind.INCOME else Kind.EXPENSE, deleted == "1")
    }

    val tags = db.rows(
        "SELECT tt.txUid, g.name FROM TX_TAG tt JOIN TAG g ON g.uid=tt.tagUid " +
            "WHERE coalesce(tt.isDel,0)=0 AND coalesce(g.isDel,0)=0"
    ) { it.text(0) to it.text(1) }.groupBy({ it.first }, { it.second })

    // An entry can point at an account that no longer exists; keep it rather than drop money.
    var unknownId: Long? = null
    fun accountFor(uid: String) = accountIds[uid] ?: unknownId ?: (accounts.size + 1L).also {
        unknownId = it
        accounts.add(Account(it, "Unknown account", ""))
    }

    // DO_TYPE: 0 income, 1 expense, 3 transfer out, 4 the matching transfer in (skipped).
    val txs = db.rows(
        "SELECT uid, DO_TYPE, ZMONEY, assetUid, toAssetUid, ctgUid, ZCONTENT, ZDATA, ZDATE FROM INOUTCOME " +
            "WHERE $LIVE AND DO_TYPE IN ('0','1','3') ORDER BY AID"
    ) {
        val kind = when (it.text(1)) { "0" -> Kind.INCOME; "1" -> Kind.EXPENSE; else -> Kind.TRANSFER }
        val paise = BigDecimal(it.text(2)).setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact()
        Tx(0, kind, paise, accountFor(it.text(3)),
            if (kind == Kind.TRANSFER) accountFor(it.text(4)) else null,
            if (kind == Kind.TRANSFER) null else categoryIds[it.text(5)],
            it.text(6), it.text(7), it.text(8).toLong(), tags[it.text(0)].orEmpty())
    }.mapIndexed { i, t -> t.copy(id = i + 1L) }

    return Snapshot(accounts, categories, txs)
}
