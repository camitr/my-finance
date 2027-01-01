package io.github.camitr.myfinance

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.io.OutputStream
import kotlin.math.abs

internal fun <T> SQLiteDatabase.rows(sql: String, map: (Cursor) -> T): List<T> =
    rawQuery(sql, null).use { c -> buildList { while (c.moveToNext()) add(map(c)) } }

internal fun Cursor.longOrNull(i: Int) = if (isNull(i)) null else getLong(i)
internal fun Cursor.text(i: Int) = if (isNull(i)) "" else getString(i)

class Db(context: Context, name: String? = "finance.db") : SQLiteOpenHelper(context, name, null, 4) {

    // A single-file database, so an exported copy is complete.
    init { setWriteAheadLoggingEnabled(false) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE account(id INTEGER PRIMARY KEY, name TEXT NOT NULL, grp TEXT NOT NULL)")
        db.execSQL("CREATE TABLE category(id INTEGER PRIMARY KEY, parent_id INTEGER, name TEXT NOT NULL, kind INTEGER NOT NULL, hidden INTEGER NOT NULL DEFAULT 0, icon TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE TABLE tx(id INTEGER PRIMARY KEY, kind INTEGER NOT NULL, paise INTEGER NOT NULL, account_id INTEGER NOT NULL, to_account_id INTEGER, category_id INTEGER, note TEXT NOT NULL, details TEXT NOT NULL, time INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE tx_tag(tx_id INTEGER NOT NULL, tag TEXT NOT NULL, PRIMARY KEY(tx_id, tag))")
        createMessageTables(db)
        val sample = sampleSetup()
        sample.accounts.forEach { db.insertOrThrow("account", null, values(it)) }
        sample.categories.forEach { db.insertOrThrow("category", null, values(it)) }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE category ADD COLUMN icon TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 3) createMessageTables(db)
        if (oldVersion == 3) { // only test builds had it
            db.execSQL("DROP TABLE payee_rule")
            createLinks(db)
            // The account an entry has now may be a correction of the one that was remembered.
            db.rows("SELECT t.id, p.payee, p.ending, t.account_id FROM pending p JOIN tx t ON t.paise=p.paise AND t.time=p.time WHERE p.answered=1 ORDER BY t.time") {
                Link(it.getLong(0), payeeKey(it.text(1)), it.text(2)) to it.getLong(3)
            }.forEach { (link, account) -> put(db, link); link(db, link.ending, account) }
        }
    }

    private fun createMessageTables(db: SQLiteDatabase) {
        // Answered payments stay without their text, so that reading a message again does not offer them again.
        db.execSQL("CREATE TABLE pending(id INTEGER PRIMARY KEY, source TEXT NOT NULL, paise INTEGER NOT NULL, payee TEXT NOT NULL, ending TEXT NOT NULL, ref TEXT NOT NULL, time INTEGER NOT NULL, message TEXT NOT NULL, hash INTEGER NOT NULL, answered INTEGER NOT NULL DEFAULT 0)")
        createLinks(db)
        db.execSQL("CREATE TABLE account_ending(ending TEXT PRIMARY KEY, bank TEXT NOT NULL, card INTEGER NOT NULL, account_id INTEGER)")
        db.execSQL("CREATE TABLE ignored_suggestion(key TEXT PRIMARY KEY)")
    }

    private fun createLinks(db: SQLiteDatabase) = db.execSQL("CREATE TABLE tx_payee(tx_id INTEGER PRIMARY KEY, payee TEXT NOT NULL, ending TEXT NOT NULL)")

    @Synchronized fun load(): Snapshot = readSnapshot(readableDatabase)

    /** Copies the whole database, with nothing being written meanwhile. */
    @Synchronized fun copyTo(out: OutputStream) {
        val file = File(readableDatabase.path)
        close()
        file.inputStream().use { it.copyTo(out) }
    }

    /** Payments read from messages on this phone stay; what was learned belongs to the old accounts and categories. */
    fun replaceAll(s: Snapshot) = write { db ->
        listOf("tx_tag", "tx", "category", "account", "tx_payee", "ignored_suggestion").forEach { db.delete(it, null, null) }
        db.execSQL("UPDATE account_ending SET account_id=NULL")
        s.endings.forEach { put(db, it) }
        s.links.forEach { put(db, it) }
        s.ignored.forEach { ignore(db, it) }
        s.accounts.forEach { db.insertOrThrow("account", null, values(it)) }
        s.categories.forEach { db.insertOrThrow("category", null, values(it)) }
        s.txs.forEach { insertTx(db, it) }
    }

    /** An id of 0 means a new row. */
    fun save(t: Tx) = write { db ->
        if (t.id != 0L) {
            // Another account for a payment that came from a message also counts for the next ones.
            db.rows("SELECT p.ending FROM tx_payee p JOIN tx t ON t.id=p.tx_id WHERE t.id=${t.id} AND t.account_id<>${t.accountId}") { it.text(0) }.forEach { link(db, it, t.accountId) }
            delete(db, t.id)
        }
        insertTx(db, t)
    }

    fun deleteTx(id: Long) = write { delete(it, id); it.delete("tx_payee", "tx_id=$id", null) }

    /** Remembers the payees of entries typed by hand, and the accounts of endings that are not known yet. */
    fun learn(found: List<Match>) = write { db ->
        val known = db.rows("SELECT tx_id FROM tx_payee") { it.getLong(0) }.toSet()
        found.filter { it.tx.id !in known }.forEach { put(db, Link(it.tx.id, payeeKey(it.payment.payee), it.payment.ending)) }
        found.groupBy { it.payment.ending }.forEach { (ending, list) ->
            addEnding(db, list[0].payment)
            val account = list.groupingBy { it.tx.accountId }.eachCount().maxByOrNull { it.value }!!.key
            db.execSQL("UPDATE account_ending SET account_id=? WHERE ending=? AND account_id IS NULL", arrayOf<Any>(account, ending))
        }
    }

    fun save(a: Account) = write { it.replaceOrThrow("account", null, values(a)) }

    /** Does nothing if an entry uses the account. */
    fun deleteAccount(id: Long) = write {
        it.execSQL("DELETE FROM account WHERE id=? AND NOT EXISTS (SELECT 1 FROM tx WHERE account_id=? OR to_account_id=?)", arrayOf<Any>(id, id, id))
        it.execSQL("UPDATE account_ending SET account_id=NULL WHERE account_id NOT IN (SELECT id FROM account)")
    }

    /** Moves every account of one type to another; an empty name means no type. */
    fun renameGroup(from: String, to: String) = write { it.execSQL("UPDATE account SET grp=? WHERE grp=?", arrayOf<Any>(to, from)) }

    fun save(c: Category) = write { it.replaceOrThrow("category", null, values(c)) }

    /** Stores a payment to ask about. Returns its id, or null if it was known already. */
    fun add(p: Payment, source: String, time: Long, message: String): Long? = write { db ->
        addEnding(db, p)
        val hash = message.hashCode()
        class Known(val id: Long, val source: String, val paise: Long, val payee: String, val ref: String, val time: Long, val hash: Int)
        val known = db.rows("SELECT id, source, paise, payee, ref, time, hash FROM pending WHERE paise=${p.paise}") {
            Known(it.getLong(0), it.text(1), it.getLong(2), it.text(3), it.text(4), it.getLong(5), it.getInt(6))
        }.filter { k ->
            val near = abs(k.time - time) < TEN_MINUTES
            when {
                p.ref in AUTO_DEBITS && k.ref in AUTO_DEBITS -> if (p.ref == k.ref) near && k.hash == hash else abs(k.time - time) < DAY
                p.ref.isNotEmpty() && k.ref.isNotEmpty() -> p.ref == k.ref
                // The same message read twice, or one payment reported by both the bank and an app.
                else -> near && (k.hash == hash || k.source != source)
            }
        }.minByOrNull { abs(it.time - time) }
        if (known == null) db.insertOrThrow("pending", null, ContentValues().apply {
            put("source", source); put("paise", p.paise); put("payee", p.payee); put("ending", p.ending)
            put("ref", p.ref); put("time", time); put("message", message); put("hash", hash)
        }) else {
            // Bank messages name the account, apps often name the payee better than nothing.
            if (source == SMS && known.source != SMS) db.execSQL("UPDATE pending SET ending=? WHERE id=?", arrayOf<Any>(p.ending, known.id))
            if (known.payee.isEmpty()) db.execSQL("UPDATE pending SET payee=? WHERE id=?", arrayOf<Any>(p.payee, known.id))
            if (known.ref.isEmpty()) db.execSQL("UPDATE pending SET ref=? WHERE id=?", arrayOf<Any>(p.ref, known.id))
            null
        }
    }

    /** Saves the entry for a payment and remembers the choices. Returns false if it was answered before. */
    fun confirm(id: Long, t: Tx): Boolean = write { db ->
        val p = db.rows("SELECT $PENDING_COLUMNS FROM pending WHERE id=$id AND answered=0", ::pending).firstOrNull() ?: return@write false
        answer(db, id)
        put(db, Link(insertTx(db, t), payeeKey(p.payee), p.ending))
        link(db, p.ending, t.accountId)
        true
    }

    /** Returns null if it was answered before, so that undoing cannot bring back a saved payment. */
    fun dismiss(p: Pending): Undo? = write { db ->
        if (db.rows("SELECT 1 FROM pending WHERE id=${p.id} AND answered=0") { true }.isEmpty()) null
        else { answer(db, p.id); Undo(pending = p) }
    }

    fun link(ending: String, accountId: Long?) = write { link(it, ending, accountId) }

    fun ignore(key: String) = write { ignore(it, key) }

    /** Moves everything in the other categories to [keep] and removes them. */
    fun merge(keep: Category, others: List<Category>): Undo = write { db ->
        val ids = others.map { it.id }.filter { it != keep.id }.joinToString(",")
        val s = readSnapshot(db)
        val children = s.categories.filter { c -> others.any { it.id == c.parentId } && others.none { it.id == c.id } }
        require(children.isEmpty() || keep.parentId == null) { "A subcategory cannot have subcategories" }
        val undo = Undo(categories = s.categories.filter { c -> others.any { it.id == c.id } } + children,
            txs = s.txs.filter { t -> others.any { it.id == t.categoryId } }.associate { it.id to it.categoryId })
        db.execSQL("UPDATE tx SET category_id=${keep.id} WHERE category_id IN ($ids)")
        db.execSQL("DELETE FROM category WHERE id IN ($ids)")
        db.execSQL("UPDATE category SET parent_id=${keep.id} WHERE parent_id IN ($ids)")
        undo
    }

    /** Hides, moves or renames categories. */
    fun change(changed: List<Category>): Undo = write { db ->
        val old = readSnapshot(db).categories.filter { c -> changed.any { it.id == c.id } }
        changed.forEach { db.replaceOrThrow("category", null, values(it)) }
        Undo(categories = old)
    }

    /** Adds a category and moves entries into it. */
    fun addCategory(c: Category, txs: List<Tx>): Undo = write { db ->
        val id = db.insertOrThrow("category", null, values(c))
        txs.forEach { db.execSQL("UPDATE tx SET category_id=$id WHERE id=${it.id}") }
        Undo(added = id, txs = txs.associate { it.id to it.categoryId })
    }

    /** Adds an account for the digits in bank messages. */
    fun addAccount(a: Account, ending: String): Undo = write { db ->
        val id = db.insertOrThrow("account", null, values(a))
        db.execSQL("UPDATE account_ending SET account_id=? WHERE ending=?", arrayOf<Any>(id, ending))
        Undo(addedAccount = id)
    }

    fun undo(u: Undo) = write { db ->
        u.accounts.forEach { db.replaceOrThrow("account", null, values(it)) }
        u.categories.forEach { db.replaceOrThrow("category", null, values(it)) }
        u.txs.forEach { (id, category) -> db.execSQL("UPDATE tx SET category_id=? WHERE id=?", arrayOf<Any?>(category, id)) }
        u.added?.let { db.execSQL("DELETE FROM category WHERE id=$it AND NOT EXISTS (SELECT 1 FROM tx WHERE category_id=$it)") }
        u.addedAccount?.let {
            db.execSQL("DELETE FROM account WHERE id=$it AND NOT EXISTS (SELECT 1 FROM tx WHERE account_id=$it OR to_account_id=$it)")
            db.execSQL("UPDATE account_ending SET account_id=NULL WHERE account_id NOT IN (SELECT id FROM account)")
        }
        u.pending?.let { db.execSQL("UPDATE pending SET answered=0, message=? WHERE id=?", arrayOf<Any>(it.message, it.id)) }
    }

    private fun answer(db: SQLiteDatabase, id: Long) = db.execSQL("UPDATE pending SET answered=1, message='' WHERE id=$id")

    private fun addEnding(db: SQLiteDatabase, p: Payment) =
        db.execSQL("INSERT OR IGNORE INTO account_ending VALUES(?,?,?,NULL)", arrayOf<Any>(p.ending, p.bank, if (p.card) 1 else 0))

    private fun link(db: SQLiteDatabase, ending: String, accountId: Long?) =
        db.execSQL("UPDATE account_ending SET account_id=? WHERE ending=?", arrayOf<Any?>(accountId, ending))

    private fun put(db: SQLiteDatabase, l: Link) = db.execSQL("INSERT OR REPLACE INTO tx_payee VALUES(?,?,?)", arrayOf<Any>(l.txId, l.payee, l.ending))

    private fun put(db: SQLiteDatabase, e: Ending) =
        db.execSQL("INSERT OR REPLACE INTO account_ending VALUES(?,?,?,?)", arrayOf<Any?>(e.ending, e.bank, if (e.card) 1 else 0, e.accountId))

    private fun ignore(db: SQLiteDatabase, key: String) = db.execSQL("INSERT OR IGNORE INTO ignored_suggestion VALUES(?)", arrayOf<Any>(key))

    @Synchronized private fun <T> write(block: (SQLiteDatabase) -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val result = block(db)
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
        }
    }

    private fun delete(db: SQLiteDatabase, id: Long) {
        db.delete("tx_tag", "tx_id=$id", null)
        db.delete("tx", "id=$id", null)
    }

    private fun insertTx(db: SQLiteDatabase, t: Tx): Long {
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
        return id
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

    companion object {
        const val SMS = "sms"
        private const val DAY = 24 * 60 * 60_000L
        private const val TEN_MINUTES = 10 * 60_000L
        private var shared: Pair<Context, Db>? = null

        /** One database for the app, its widget and the message readers, so that they wait for each other. */
        @Synchronized fun shared(context: Context): Db {
            val app = context.applicationContext
            return (shared?.takeIf { it.first === app } ?: (app to Db(app)).also { shared = it }).second
        }
    }
}

/** What to put back to take a change back. */
class Undo(val categories: List<Category> = emptyList(), val txs: Map<Long, Long?> = emptyMap(),
    val accounts: List<Account> = emptyList(), val added: Long? = null, val addedAccount: Long? = null, val pending: Pending? = null)

private const val PENDING_COLUMNS = "id, source, paise, payee, ending, ref, time, message"

private fun pending(c: Cursor) = Pending(c.getLong(0), c.text(1), c.getLong(2), c.text(3), c.text(4), c.text(5), c.getLong(6), c.text(7))

internal fun readSnapshot(db: SQLiteDatabase): Snapshot {
    val tags = db.rows("SELECT tx_id, tag FROM tx_tag ORDER BY tag") { it.getLong(0) to it.getString(1) }
        .groupBy({ it.first }, { it.second })
    // Backups from before icons could be chosen have no such column.
    val icon = if ("icon" in db.rows("PRAGMA table_info(category)") { it.getString(1) }) "icon" else "''"
    val tables = db.rows("SELECT name FROM sqlite_master WHERE type='table'") { it.text(0) }.toSet()
    fun <T> ifPresent(table: String, sql: String, map: (Cursor) -> T): List<T> = if (table in tables) db.rows(sql, map) else emptyList()
    return Snapshot(
        db.rows("SELECT id, name, grp FROM account ORDER BY grp, name") { Account(it.getLong(0), it.text(1), it.text(2)) },
        db.rows("SELECT id, parent_id, name, kind, hidden, $icon FROM category ORDER BY name") {
            Category(it.getLong(0), it.longOrNull(1), it.text(2), Kind.entries[it.getInt(3)], it.getInt(4) != 0, it.text(5))
        },
        db.rows("SELECT id, kind, paise, account_id, to_account_id, category_id, note, details, time FROM tx ORDER BY time DESC, id DESC") {
            Tx(it.getLong(0), Kind.entries[it.getInt(1)], it.getLong(2), it.getLong(3), it.longOrNull(4),
                it.longOrNull(5), it.text(6), it.text(7), it.getLong(8), tags[it.getLong(0)].orEmpty())
        },
        ifPresent("pending", "SELECT $PENDING_COLUMNS FROM pending WHERE answered=0 ORDER BY time DESC, id DESC", ::pending),
        ifPresent("tx_payee", "SELECT tx_id, payee, ending FROM tx_payee ORDER BY tx_id") { Link(it.getLong(0), it.text(1), it.text(2)) },
        ifPresent("account_ending", "SELECT ending, bank, card, account_id FROM account_ending ORDER BY bank, ending") { Ending(it.text(0), it.text(1), it.getInt(2) != 0, it.longOrNull(3)) },
        ifPresent("ignored_suggestion", "SELECT key FROM ignored_suggestion") { it.text(0) }.toSet(),
    )
}
