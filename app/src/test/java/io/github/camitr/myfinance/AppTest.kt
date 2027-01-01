package io.github.camitr.myfinance

import android.database.sqlite.SQLiteDatabase
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.graphics.luminance
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppTest {

    @Test fun parsesAmounts() {
        assertEquals(123450L, parsePaise("1,234.5"))
        assertEquals(10L, parsePaise("0.1"))
        listOf("", "0", "-5", "abc", "1e30").forEach { assertNull(it, parsePaise(it)) }
    }

    @Test fun formatsAmounts() {
        // Desktop Java and Android group lakhs differently, so stay below that.
        assertEquals("1,234.50", amount(123450))
        assertEquals("-5.00", amount(-500))
    }

    @Test fun summarisesForCharts() {
        val rows = (1L..8L).map { ReportRow(it, "C$it", List(12) { m -> if (m == 0) 1000 - it else 0L }) }
        val slices = slices(rows)
        assertEquals(6, slices.size)
        assertTrue(slices.last().other)
        assertEquals(rows.sumOf { it.total }, slices.sumOf { it.paise })
        assertEquals(5, slices(rows.take(5)).size)

        assertEquals(500000L, axisStep(2300000)) // 23,000 rupees: a line every 5,000
        assertEquals(100L, axisStep(0))
        assertEquals(listOf("0", "500", "20K", "1.5L", "2Cr"), listOf(0L, 50000L, 2000000L, 15000000L, 2000000000L).map(::compact))
        assertEquals("33.3%", percent(1, 3))
    }

    @Test fun lockHidesWidgetAmounts() {
        val app = RuntimeEnvironment.getApplication()
        val data = Snapshot(txs = listOf(Tx(1, Kind.EXPENSE, 77700, 1, null, null, "", "", System.currentTimeMillis())))
        fun amount() = SmallWidget.views(app, data).apply(app, FrameLayout(app)).findViewById<TextView>(R.id.widget_caption).text.toString()
        assertEquals("₹777", amount())
        assertFalse(MainViewModel(app).locked)

        MainViewModel(app).saveLock(true)
        assertEquals("Add", amount())
        assertTrue("locked on the next start", MainViewModel(app).locked)

        MainViewModel(app).showWidgetAmounts(true)
        assertEquals("₹777", amount())
        MainViewModel(app).saveLock(false)
        assertFalse(MainViewModel(app).locked)
    }

    @Test fun picksCategoryIcons() {
        val s = Snapshot(categories = listOf(Category(1, null, "Dairy", Kind.EXPENSE, false), Category(2, 1, "Asha", Kind.EXPENSE, false),
            Category(3, null, "Bonus", Kind.INCOME, false), Category(4, null, "Zzz", Kind.EXPENSE, false),
            Category(5, 1, "milk", Kind.EXPENSE, false, "Gift")))
        assertEquals(listOf("Dairy", "Dairy", "Income", "Tag", "Gift"), s.categories.map { s.icon(it).key })
        assertEquals(listOf("Vegetables", "Food", "Train", null, null), listOf("vegitables", "out food", "Bus", "business", "").map { guessIcon(it)?.key })
        assertEquals(CATEGORY_ICONS.size, CATEGORY_ICONS.map { it.key }.toSet().size)
    }

    @Test fun newInstallHasSampleSetup() {
        val db = Db(RuntimeEnvironment.getApplication(), null)
        val s = db.load()
        assertEquals(sampleSetup().accounts.toSet(), s.accounts.toSet())
        assertEquals(sampleSetup().categories.toSet(), s.categories.toSet())
        assertTrue(s.txs.isEmpty())
        val plain = s.categories.filter { it.kind == Kind.EXPENSE && s.icon(it) == CATEGORY_ICONS.last() }
        assertEquals(listOf("Other"), plain.map { it.name })
        db.replaceAll(Snapshot())
        assertTrue(db.load().accounts.isEmpty()) // an import replaces the sample
        db.close()
    }

    @Test fun editsAccountTypesAndDeletesUnusedAccounts() {
        val db = Db(RuntimeEnvironment.getApplication(), null)
        val txs = listOf(Tx(1, Kind.TRANSFER, 100, 1, 2, null, "", "", 0))
        db.replaceAll(Snapshot(listOf(Account(1, "A", "Bank's"), Account(2, "B", "Bank's"), Account(3, "C", "Loans")), emptyList(), txs))
        fun groups() = db.load().accounts.associate { it.id to it.group }
        db.renameGroup("Bank's", "Banks"); assertEquals(mapOf(1L to "Banks", 2L to "Banks", 3L to "Loans"), groups())
        db.renameGroup("Loans", "Banks"); assertEquals(setOf("Banks"), groups().values.toSet())
        db.renameGroup("Banks", ""); assertEquals(setOf(""), groups().values.toSet())
        listOf(1L, 2L, 3L).forEach(db::deleteAccount) // 1 and 2 are the two sides of a transfer
        assertEquals(setOf(1L, 2L), groups().keys)
        assertEquals(1, db.load().txs.size)
        db.close()
    }

    @Test fun listsOftenUsedCategories() {
        val today = LocalDate.of(2026, 12, 31)
        var id = 0L
        fun tx(category: Long?, back: Long, kind: Kind = Kind.EXPENSE) = Tx(++id, kind, 100, 1, null, category, "", "",
            today.minusDays(back).atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        val categories = (1L..4L).map { Category(it, null, "C$it", Kind.EXPENSE, hidden = it == 4L) }
        val txs = listOf(tx(2, 0), tx(2, 5), tx(1, 89), tx(3, 90), tx(3, -1), tx(4, 1), tx(4, 1), tx(4, 1), tx(null, 1), tx(1, 1, Kind.INCOME))
        val s = Snapshot(listOf(Account(1, "A", "")), categories, txs)
        assertEquals(listOf(2L, 1L), s.oftenUsed(Kind.EXPENSE, today).map { it.id }) // not old, future, hidden or uncategorised
        assertEquals(listOf(2L), s.oftenUsed(Kind.EXPENSE, today, 1).map { it.id })
    }

    @Test fun themesAreReadable() {
        fun contrast(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color): Float {
            val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
            return (high + 0.05f) / (low + 0.05f)
        }
        assertEquals(THEMES.size, THEMES.map { it.name }.toSet().size)
        THEMES.filter { it.name !in listOf("Coral", "Ocean", "Violet") }.forEach { t ->
            listOf(t.text, t.muted, t.accent, t.expense, t.income).forEach { ink ->
                listOf(t.background, t.raised).forEach { assertTrue("${t.name} $ink on $it", contrast(ink, it) >= 4.2f) }
            }
            assertTrue(t.name, contrast(t.onAccent, t.accent) >= 4.5f)
        }
    }

    @Test fun picksAccountIcons() {
        fun key(name: String, group: String = "") = accountIcon(Account(1, name, group)).key
        assertEquals(listOf("Card", "Cash", "UPI", "Savings", "Savings", "Bank"), listOf("Axis cc", "Cash", "UPI", "My mf", "Stocks", "Alpha").map { key(it) })
        assertEquals("Card", key("Alpha", "Credit Card"))
        assertEquals("Cash", key("Cash", "Savings")) // the name wins
    }

    @Test fun summarisesTheMonth() {
        fun tx(day: String, paise: Long, kind: Kind = Kind.EXPENSE) = Tx(0, kind, paise, 1, null, null, "", "",
            java.time.LocalDate.parse(day).atTime(9, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
        val s = Snapshot(txs = listOf(tx("2026-12-20", 900), tx("2026-12-10", 300), tx("2026-12-01", 100), tx("2026-12-01", 5000, Kind.INCOME),
            tx("2026-11-25", 7000), tx("2026-11-10", 1000)))
        val o = overview(s, java.time.LocalDate.parse("2026-12-10"))
        assertEquals(listOf(1300L, 300L, 5000L, 600L), listOf(o.spent, o.today, o.income, o.saved)) // 1000 by 10 Nov, 400 by 10 Dec
        assertEquals(listOf(8000L, 1300L), o.months.map { it.second }.takeLast(2))
        assertEquals(listOf(300L, 100L, 5000L, 7000L, 1000L), o.recent.map { it.paise })
        assertNull(overview(s, java.time.LocalDate.parse("2026-11-10")).saved)
        assertEquals(6800L, overview(s, java.time.LocalDate.parse("2026-12-31")).saved!! + 100)
        assertEquals(listOf("₹10.55", "₹10"), listOf(1055L, 1000L).map(::brief))
    }

    @Test fun upgradesOldDatabaseAndBackup() {
        val app = RuntimeEnvironment.getApplication()
        val file = app.getDatabasePath("old.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            listOf(
                "CREATE TABLE account(id INTEGER PRIMARY KEY, name TEXT NOT NULL, grp TEXT NOT NULL)",
                "CREATE TABLE category(id INTEGER PRIMARY KEY, parent_id INTEGER, name TEXT NOT NULL, kind INTEGER NOT NULL, hidden INTEGER NOT NULL DEFAULT 0)",
                "CREATE TABLE tx(id INTEGER PRIMARY KEY, kind INTEGER NOT NULL, paise INTEGER NOT NULL, account_id INTEGER NOT NULL, to_account_id INTEGER, category_id INTEGER, note TEXT NOT NULL, details TEXT NOT NULL, time INTEGER NOT NULL)",
                "CREATE TABLE tx_tag(tx_id INTEGER NOT NULL, tag TEXT NOT NULL, PRIMARY KEY(tx_id, tag))",
                "INSERT INTO account VALUES(1,'Cash','')", "INSERT INTO category VALUES(1,NULL,'Food',1,0)",
                "INSERT INTO tx VALUES(1,1,500,1,NULL,1,'tea','',1700000000000)", "PRAGMA user_version=1",
            ).forEach(db::execSQL)
        }
        val before = readBackup(file)
        val db = Db(app, "old.db")
        assertEquals(before, db.load())
        db.save(before.categories.single().copy(icon = "Gift"))
        assertEquals("Gift", db.load().categories.single().icon)
        db.close()
        assertEquals("Gift", readBackup(file).categories.single().icon)
    }

    /** Made-up data in the Money Manager layout. */
    private fun fixture(): File {
        val file = File.createTempFile("fixture", ".mmbak").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            listOf(
                "CREATE TABLE ASSETGROUP(uid, ACC_GROUP_NAME)",
                "CREATE TABLE ASSETS(ID, uid, NIC_NAME, groupUid)",
                "CREATE TABLE ZCATEGORY(ID, uid, pUid, NAME, TYPE, C_IS_DEL)",
                "CREATE TABLE TAG(uid, name, isDel)",
                "CREATE TABLE TX_TAG(txUid, tagUid, isDel)",
                "CREATE TABLE INOUTCOME(AID, uid, DO_TYPE, ZMONEY, assetUid, toAssetUid, ctgUid, ZCONTENT, ZDATA, ZDATE, IS_DEL)",
                "INSERT INTO ASSETGROUP VALUES('g','Bank')",
                "INSERT INTO ASSETS VALUES(1,'a','Alpha','g'),(2,'b','Beta','g')",
                "INSERT INTO ZCATEGORY VALUES(1,'food','0','Food',1,0),(2,'tea','food','Tea',1,0),(3,'pay','0','Pay',0,0)",
                "INSERT INTO TAG VALUES('t','trip',0)",
                "INSERT INTO TX_TAG VALUES('x2','t',0)",
                "INSERT INTO INOUTCOME VALUES(1,'x1','0','1000.0','a','','pay','','','1700000000000',0)",
                "INSERT INTO INOUTCOME VALUES(2,'x2','1','10.55','a','','tea','chai','','1700000000000',0)",
                "INSERT INTO INOUTCOME VALUES(3,'x3','3','200.0','a','b','','','','1700000000000',0)",
                "INSERT INTO INOUTCOME VALUES(4,'x4','4','200.0','b','a','','','','1700000000000',0)",
                "INSERT INTO INOUTCOME VALUES(5,'x5','1','99.0','a','','tea','','','1700000000000',1)",
            ).forEach(db::execSQL)
        }
        return file
    }

    @Test fun importsStoresAndReloads() {
        val s = readBackup(fixture())
        assertEquals(3, s.txs.size)
        assertEquals(listOf(78945L, 20000L), s.accounts.map { s.balances()[it.id] })
        val food = report(s, s.txs.filter { it.kind == Kind.EXPENSE }).single()
        assertEquals("Food" to 1055L, food.name to food.total)
        assertEquals(listOf("Tea"), food.children.map { it.name })
        assertEquals(1055L, food.months[10]) // November 2023
        assertEquals(listOf("chai"), s.search("FOOD alpha").map { it.note })
        assertEquals(1, s.search("trip").size)
        assertEquals(0, s.search("chai beta").size)
        assertEquals(0, s.search("  ").size)
        assertEquals(listOf("trip"), s.txs.first { it.note == "chai" }.tags)

        val db = Db(RuntimeEnvironment.getApplication(), "test.db")
        db.replaceAll(s)
        assertEquals(s.balances(), db.load().balances())
        db.save(db.load().txs.first { it.note == "chai" }.copy(paise = 2000))
        assertEquals(2000L, total(db.load().txs, Kind.EXPENSE))
        db.close()
        // The app's own database is also an accepted backup format.
        assertEquals(3, readBackup(RuntimeEnvironment.getApplication().getDatabasePath("test.db")).txs.size)
    }

    /** Runs only when MMBAK points at a real backup. Prints counts and yes/no checks, never records. */
    @Test fun realBackup() {
        val path = System.getenv("MMBAK")
        assumeTrue(path != null)
        val s = readBackup(File(path!!))
        println("REAL accounts=${s.accounts.size} categories=${s.categories.size} " +
            Kind.entries.joinToString(" ") { k -> "$k=${s.txs.count { it.kind == k }}" } +
            " tagged=${s.txs.sumOf { it.tags.size }} unknownAccount=${s.accounts.any { it.name == "Unknown account" }}")
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY).use { raw ->
            for ((type, kind) in listOf("0" to Kind.INCOME, "1" to Kind.EXPENSE, "3" to Kind.TRANSFER)) {
                val expected = raw.rows("SELECT sum(CAST(round(ZMONEY*100) AS INTEGER)) FROM INOUTCOME WHERE DO_TYPE='$type' AND coalesce(IS_DEL,0)=0") { it.getLong(0) }.first()
                assertTrue("$kind total differs", expected == total(s.txs, kind))
            }
        }
        val db = Db(RuntimeEnvironment.getApplication(), "real.db")
        db.replaceAll(s)
        assertTrue("stored balances differ", s.balances() == db.load().balances())
        db.close()
    }
}
