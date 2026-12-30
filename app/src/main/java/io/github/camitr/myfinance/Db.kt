package io.github.camitr.myfinance

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

internal fun <T> SQLiteDatabase.rows(sql: String, map: (Cursor) -> T): List<T> =
    rawQuery(sql, null).use { c -> buildList { while (c.moveToNext()) add(map(c)) } }

internal fun Cursor.longOrNull(i: Int) = if (isNull(i)) null else getLong(i)
internal fun Cursor.text(i: Int) = if (isNull(i)) "" else getString(i)

class Db(context: Context, name: String? = "finance.db") : SQLiteOpenHelper(context, name, null, 2) {

    // A single-file database, so an exported copy is complete.
    init { setWriteAheadLoggingEnabled(false) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE account(id INTEGER PRIMARY KEY, name TEXT NOT NULL, grp TEXT NOT NULL)")
        db.execSQL("CREATE TABLE category(id INTEGER PRIMARY KEY, parent_id INTEGER, name TEXT NOT NULL, kind INTEGER NOT NULL, hidden INTEGER NOT NULL DEFAULT 0, icon TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE TABLE tx(id INTEGER PRIMARY KEY, kind INTEGER NOT NULL, paise INTEGER NOT NULL, account_id INTEGER NOT NULL, to_account_id INTEGER, category_id INTEGER, note TEXT NOT NULL, details TEXT NOT NULL, time INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE tx_tag(tx_id INTEGER NOT NULL, tag TEXT NOT NULL, PRIMARY KEY(tx_id, tag))")
        val sample = sampleSetup()
        sample.accounts.forEach { db.insertOrThrow("account", null, values(it)) }
        sample.categories.forEach { db.insertOrThrow("category", null, values(it)) }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE category ADD COLUMN icon TEXT NOT NULL DEFAULT ''")
    }

    fun load(): Snapshot = readSnapshot(readableDatabase)

    fun replaceAll(s: Snapshot) = write { db ->
        listOf("tx_tag", "tx", "category", "account").forEach { db.delete(it, null, null) }
        s.accounts.forEach { db.insertOrThrow("account", null, values(it)) }
        s.categories.forEach { db.insertOrThrow("category", null, values(it)) }
        s.txs.forEach { insertTx(db, it) }
    }

    /** An id of 0 means a new row. */
    fun save(t: Tx) = write { db ->
        if (t.id != 0L) delete(db, t.id)
        insertTx(db, t)
    }

    fun deleteTx(id: Long) = write { delete(it, id) }

    fun save(a: Account) = write { it.replaceOrThrow("account", null, values(a)) }

    /** Does nothing if an entry uses the account. */
    fun deleteAccount(id: Long) = write {
        it.execSQL("DELETE FROM account WHERE id=? AND NOT EXISTS (SELECT 1 FROM tx WHERE account_id=? OR to_account_id=?)", arrayOf<Any>(id, id, id))
    }

    /** Moves every account of one type to another; an empty name means no type. */
    fun renameGroup(from: String, to: String) = write { it.execSQL("UPDATE account SET grp=? WHERE grp=?", arrayOf<Any>(to, from)) }

    fun save(c: Category) = write { it.replaceOrThrow("category", null, values(c)) }

    private fun write(block: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            block(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun delete(db: SQLiteDatabase, id: Long) {
        db.delete("tx_tag", "tx_id=$id", null)
        db.delete("tx", "id=$id", null)
    }

    private fun insertTx(db: SQLiteDatabase, t: Tx) {
        val id = db.insertOrThrow("tx", null, ContentValues().apply {
            if (t.id != 0L) put("id", t.id)
            put("kind", t.kind.ordinal)
            put("paise", t.paise)
            put("account_id", t.accountId)
            put("to_account_id", t.toAccountId)
            put("category_id", t.categoryId)
            put("note", t.note)
            put("details", t.details)
            put("time", t.time)
        })
        t.tags.distinct().forEach { tag ->
            db.insertOrThrow("tx_tag", null, ContentValues().apply { put("tx_id", id); put("tag", tag) })
        }
    }

    private fun values(a: Account) = ContentValues().apply {
        if (a.id != 0L) put("id", a.id)
        put("name", a.name)
        put("grp", a.group)
    }

    private fun values(c: Category) = ContentValues().apply {
        if (c.id != 0L) put("id", c.id)
        put("parent_id", c.parentId)
        put("name", c.name)
        put("kind", c.kind.ordinal)
        put("hidden", c.hidden)
        put("icon", c.icon)
    }
}

internal fun readSnapshot(db: SQLiteDatabase): Snapshot {
    val tags = db.rows("SELECT tx_id, tag FROM tx_tag ORDER BY tag") { it.getLong(0) to it.getString(1) }
        .groupBy({ it.first }, { it.second })
    // Backups from before icons could be chosen have no such column.
    val icon = if ("icon" in db.rows("PRAGMA table_info(category)") { it.getString(1) }) "icon" else "''"
    return Snapshot(
        db.rows("SELECT id, name, grp FROM account ORDER BY grp, name") { Account(it.getLong(0), it.text(1), it.text(2)) },
        db.rows("SELECT id, parent_id, name, kind, hidden, $icon FROM category ORDER BY name") {
            Category(it.getLong(0), it.longOrNull(1), it.text(2), Kind.entries[it.getInt(3)], it.getInt(4) != 0, it.text(5))
        },
        db.rows("SELECT id, kind, paise, account_id, to_account_id, category_id, note, details, time FROM tx ORDER BY time DESC, id DESC") {
            Tx(it.getLong(0), Kind.entries[it.getInt(1)], it.getLong(2), it.getLong(3), it.longOrNull(4),
                it.longOrNull(5), it.text(6), it.text(7), it.getLong(8), tags[it.getLong(0)].orEmpty())
        },
    )
}
