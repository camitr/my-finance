package io.github.camitr.myfinance

import android.database.sqlite.SQLiteDatabase
import android.widget.FrameLayout
import android.widget.TextView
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
        fun amount() = Widget.views(app, data).apply(app, FrameLayout(app)).findViewById<TextView>(R.id.widget_amount).text.toString()
        assertEquals("₹777", amount())
        assertFalse(MainViewModel(app).locked)

        MainViewModel(app).saveLock(true)
        assertEquals("My Finance", amount())
        assertTrue("locked on the next start", MainViewModel(app).locked)

        MainViewModel(app).showWidgetAmounts(true)
        assertEquals("₹777", amount())
        MainViewModel(app).saveLock(false)
        assertFalse(MainViewModel(app).locked)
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
