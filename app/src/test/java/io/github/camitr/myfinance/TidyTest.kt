package io.github.camitr.myfinance

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TidyTest {
    private val today = LocalDate.of(2027, 1, 1)
    private var id = 0L
    private fun tx(category: Long?, back: Long, note: String = "", account: Long = 1) = Tx(++id, Kind.EXPENSE, 100 + id, account, null, category, note, "",
        today.minusDays(back).atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
    private fun c(id: Long, name: String, parent: Long? = null) = Category(id, parent, name, Kind.EXPENSE, false)
    private fun snapshot(categories: List<Category>, txs: List<Tx>, accounts: List<Account> = listOf(Account(1, "Bank", "Bank accounts"))) =
        Snapshot(accounts, categories, txs.sortedByDescending { it.time })
    private inline fun <reified T : Tip> Snapshot.find() = tips(this, today).filterIsInstance<T>()

    @Test fun mergesSameNames() {
        val s = snapshot(listOf(c(1, "Car"), c(2, "car ", 3), c(3, "Travel"), c(4, "Cars", 1), c(5, "Other", 1), c(6, "others", 3), c(7, "Card")), List(3) { tx(2, 5) } + tx(1, 5))
        val tip = s.find<MergeTip>().single()
        assertEquals(setOf(1L, 2L, 4L), tip.all.map { it.id }.toSet())
        assertEquals("a category with subcategories stays on top", listOf(1L), tip.keep.map { it.id }.filter { it != 4L && it != 2L })
        assertTrue(s.copy(ignored = setOf(tip.key)).find<MergeTip>().isEmpty())
        val flat = snapshot(listOf(c(1, "Car"), c(2, "car ", 3), c(3, "Travel")), List(3) { tx(2, 5) } + tx(1, 5)).find<MergeTip>().single()
        assertEquals("most used first", listOf(2L, 1L), flat.keep.map { it.id })
    }

    @Test fun hidesAndMovesRarelyUsed() {
        val categories = listOf(c(1, "Never"), c(2, "Old"), c(3, "Rare"), c(4, "Often"), c(5, "Parent"), c(6, "Child", 5), c(7, "New"))
        val txs = listOf(tx(2, 400), tx(3, 200), tx(4, 1), tx(4, 2), tx(4, 3), tx(6, 1), tx(6, 2), tx(6, 3), tx(7, 10))
        val accounts = listOf(Account(1, "Bank", ""), Account(2, "Wallet", ""), Account(3, "Mutual fund", "Investments"))
        val s = snapshot(categories, txs, accounts)
        assertEquals(listOf(1L, 2L), s.find<HideTip>().map { it.category.id })
        assertEquals(listOf(3L), s.find<MoveTip>().map { it.category.id })
        assertEquals(listOf(2L), s.find<RemoveTip>().map { it.account.id })
        // Nothing is called unused in a new app.
        assertTrue(tips(s.copy(txs = txs.filter { it.date() > today.minusDays(100) }), today).none { it is HideTip || it is MoveTip || it is RemoveTip })
        assertTrue(tips(sampleSetup(), today).isEmpty())
    }

    @Test fun addsCategoriesAndAccounts() {
        val s = snapshot(listOf(c(1, "Other"), c(2, "Medicine")), List(5) { tx(1, 5, "Demo Petroleum $it") } + List(5) { tx(1, 6, "Gamma Zed") } +
            List(4) { tx(1, 7, "Seldom") } + List(5) { tx(1, 8, "Test Medical") } + List(5) { tx(1, 100, "Past") })
        assertEquals(listOf("Fuel" to 5, "Gamma Zed" to 5), s.find<AddTip>().map { it.name to it.txs.size })
        val e = s.copy(endings = listOf(Ending("4321", "Axis", true, null), Ending("1234", "Axis", false, null), Ending("9", "SBI", false, 1)))
        assertEquals(listOf("Axis card 4321" to "Credit cards", "Axis 1234" to "Bank accounts"), e.find<AccountTip>().map { it.account.name to it.account.group })
    }

    @Test fun tidiesNames() {
        val s = snapshot(listOf(c(1, "milk "), c(2, "EMI"), c(3, "Eating  out"), c(4, "iPad")), emptyList())
        assertEquals(listOf("Milk", "Eating out"), s.find<RenameTip>().single().changes.map { it.name })
    }

    @Test fun everyChangeCanBeUndone() {
        val db = Db(RuntimeEnvironment.getApplication(), null)
        db.replaceAll(snapshot(listOf(c(1, "Car"), c(2, "car", 3), c(3, "Travel"), c(4, "Fuel", 2), c(5, "Other")), listOf(tx(1, 1), tx(2, 1), tx(2, 2), tx(4, 1), tx(5, 1, "Demo")))
            .copy(links = listOf(Link(1, "garage", "1")), endings = listOf(Ending("1", "B", false, 1), Ending("2", "B", false, null))))
        check(db, "merge") { s -> db.merge(s.category(1)!!, listOf(s.category(2)!!)).also {
            val now = db.load()
            assertEquals(listOf(1L, 1L, 1L, 4L, 5L), now.txs.map { it.categoryId!! }.sorted()); assertNull(now.category(2))
            assertEquals(1L, now.category(4)!!.parentId)
        } }
        assertThrows(IllegalArgumentException::class.java) { db.merge(db.load().category(4)!!, listOf(db.load().category(2)!!)) }
        check(db, "hide") { s -> db.change(listOf(s.category(5)!!.copy(hidden = true, name = "X"))) }
        check(db, "add") { s -> db.addCategory(Category(0, null, "New", Kind.EXPENSE, false), s.txs.filter { it.categoryId == 5L }).also {
            val now = db.load(); val new = now.categories.first { it.name == "New" }.id
            assertEquals(1, now.txs.count { it.categoryId == new })
        } }
        check(db, "account") { db.addAccount(Account(0, "B 2", ""), "2").also { assertNotNull(db.load().endings.first { it.ending == "2" }.accountId) } }
        db.close()
    }

    /** Applies a change, checks that money stayed the same, takes it back and expects everything as before. */
    private fun check(db: Db, name: String, change: (Snapshot) -> Undo) {
        val before = db.load()
        val undo = change(before)
        val after = db.load()
        assertNotEquals(name, before, after)
        assertEquals(name, before.txs.map { it.copy(categoryId = null) }, after.txs.map { it.copy(categoryId = null) })
        assertEquals(name, before.balances(), after.balances().filterKeys { it in before.balances() })
        db.undo(undo)
        assertEquals(name, before, db.load())
    }

    /** Runs only when REAL_DB names a private copy of the app's database. Entries are never printed. */
    @Test fun realData() {
        val path = System.getenv("REAL_DB"); assumeTrue(path != null)
        val app = RuntimeEnvironment.getApplication()
        val before = readBackup(File(path!!))
        File(path).copyTo(app.getDatabasePath("real.db").apply { parentFile!!.mkdirs() }, overwrite = true)
        val db = Db(app, "real.db")
        db.load().let { assertTrue("upgrade keeps everything", before.txs == it.txs && before.categories == it.categories && before.accounts == it.accounts) }
        val start = System.nanoTime(); val tips = tips(db.load(), LocalDate.now())
        println("TIPS ${tips.size} in ${(System.nanoTime() - start) / 1_000_000} ms")
        val s = db.load()
        tips.forEach { t -> println("TIPS " + when (t) {
            is MergeTip -> "merge ${t.all.map { s.categoryLabel(it.id) }} keep=${t.keep.size}"
            is RenameTip -> "rename ${t.changes.size}"; is HideTip -> "hide ${s.categoryLabel(t.category.id)} ${t.last}"; is MoveTip -> "move ${t.category.name} ${t.uses}"
            is AddTip -> "add ${t.txs.size}"; is AccountTip -> "account"; is RemoveTip -> "remove ${t.account.name}" }) }
        tips.forEach { t -> when (t) {
            is MergeTip -> t.keep.forEach { k -> check(db, t.key) { db.merge(k, t.all - k) } }
            is RenameTip -> check(db, t.key) { db.change(t.changes) }
            is HideTip -> check(db, t.key) { db.change(listOf(t.category.copy(hidden = true))) }
            is AddTip -> check(db, t.key) { db.addCategory(Category(0, null, t.name, Kind.EXPENSE, false), t.txs) }
            else -> {} } }
        println("TIPS all undone exactly"); db.close()
    }
}
