package io.github.camitr.myfinance

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Names, numbers and amounts are made up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MessageTest {
    private val upi = "INR 42.50 debited\nA/c no. XX1234\n01-01-27, 10:15:00\nUPI/P2M/700000000001/Example Stores\nNot you? SMS BLOCKUPI Cust ID to 919000000000\nAxis Bank"

    @Test fun readsBankMessages() {
        fun check(sender: String, text: String, paise: Long, payee: String, ending: String, ref: String = "", bank: String = "Axis", card: Boolean = false) =
            assertEquals(Payment(paise, payee, ending, ref, bank, card), readSms(sender, text))
        check("AD-AXISBK-S", upi, 4250, "Example Stores", "1234", "700000000001")
        check("JD-AXISBK-S", "INR 1,250.00 debited from A/c no. XX561234 on TEST MOTORS 02-01-2027 11:20:30 IST. Avl bal: INR 90000.00. Not you? SMS BLOCKCARD XX9876 to +919000000000 - Axis Bank",
            125000, "Test Motors", "1234")
        check("AX-AXISBK-S", "Spent INR 999.9 \nusing Axis Bank Credit Card no. XX4321 on 02-01-27 11:20:30 IST at \nDEMO PAY. \nAvl limit: INR 90000.00. Not you? SMS BLOCK 4321 to +919000000000.",
            99990, "Demo Pay", "4321", card = true)
        check("VM-SBICRD-S", "Rs.610.00 spent on your SBI Credit Card ending 5678 at DEMOSHOPINDIA on 02/01/27. Trxn. not done by you? Report at https://example.com",
            61000, "Demoshopindia", "5678", bank = "SBI", card = true)
        check("VM-Pluxee-S", "Rs. 250.00 spent from Pluxee  Meal wallet, card no.xx2468 on 02-01-2027 13:05:06 at DEMO CAFE . Avl bal Rs.1750.00. Not you call 18000000000",
            25000, "Demo Cafe", "2468", bank = "Pluxee")
        check("VA-CBSSBI-S", "Your A/C XXXXX561357 Debited INR 20,000.00 on 02/01/27 -Transferred to Mr. TEST PERSON. Avl Balance INR 50,000.00-SBI",
            2000000, "Test Person", "1357", bank = "SBI")
        check("VM-SBYONO-S", "Your Ac Xx1357 debited Rs.5,000.00 for transfer to TEST P Ac Xx2222 dt 02.01.27 Ref 700000002. If not done by you, call 1800000000. YONO SBI",
            500000, "Test P", "1357", "700000002", "SBI")
        check("AD-SBICRD-S", "Transaction Successful! Rs.1,999.00 has been debited to your SBI Credit Card XX5678 against recurring e-mandate registered by you at merchant site. Details: Merchant: DEMOSUB SiHub ID: Ab12 Trxn. Ref. No.: 700000000000003 Date: 02-Jan-2027.",
            199900, "Demosub", "5678", "700000000000003", "SBI", true)
        check("BT-ICICIT-S", "Rs.75 paid at DemoTollplaza for XX00XX0000 on 02-01-2027 09:08:07 with ICICI Bank FASTag. Bal Rs.425. Call 18000000000 for dispute",
            7500, "DemoTollplaza", "FASTag", bank = "ICICI")
        check("AX-AXISBK-S", "Debit INR 2500.00\nAxis Bank A/c XX1234\n02-01-27 06:00:00\nACH-DR-DEMOFUND-DEMOFUNDXXX1\nWhatsApp BAL to 919000000000\nNot You? SMS BLOCKALL CustID to 919000000000", 250000, "Demofund", "1234", "ACH")
        check("AX-AXISBK-S", "NACH debit towards DEMOFUND for INR 2,500.00 with UMRN UTIB0000000000000000 has been successfully processed in A/c no. XX1234 today - Axis Bank", 250000, "Demofund", "1234", "NACH")
        check("VM-CBSSBI-S", "Dear Customer, Your A/C XXXXX561357 has a debit by NACH of Rs 2,500.00 on 02/01/27. Avl Bal Rs 9,000.00. Download YONO - SBI", 250000, "", "1357", "NACH", "SBI")
        check("VM-HDFCBK-S", "Sent Rs.120.00\nFrom HDFC Bank A/C *3579\nTo Example Stores\nOn 02/01/27\nRef 700000000004\nNot You? Call 18000000000",
            12000, "Example Stores", "3579", "700000000004", "HDFC")
    }

    @Test fun ignoresMessagesThatAreNotPayments() {
        listOf(
            "AX-AXISBK-S" to "123456 is the OTP for a transaction of INR 500.00 at DEMO on card XX4321",
            "AD-SBIINB-S" to "Txn of Rs 500.00 for demo with ref no SB700001 is FAILED. If debited it will be refunded within 3-5 working days-SBI",
            "JX-AXISBK-S" to "DEMO LIMITED has requested money from you on Google Pay. On approving the request, INR 500.00 will be debited from your A/c - Axis Bank",
            "AX-SBIINB-S" to "Bill of demo for Rs 500.0 is generated and shall be auto debited as scheduled. Please maintain sufficient balance in your account.- SBI",
            "CP-AXISBK-S" to "Payment of INR 500.00 for Axis Bank Credit Card no. XX4321 is due on 05-01-27 with minimum amount due of INR 100. Ignore if paid.",
            "AD-SBIPSG-T" to "Dear Customer, Your a/c no. XXXXXXXX1357 is credited by Rs.500.00 on 02-01-27 by a/c linked to mobile 9XXXXXX000-TEST (IMPS Ref# 700000000005)-SBI",
            "AX-SBICRD-S" to "We have received payment of Rs.500.00 via BBPS & the same has been credited to your SBI Credit Card. Your available limit is Rs.90,000.00.",
            "VM-AXISBK-S" to "Congratulations! Cashback of INR 100 has been credited to your Axis Bank Credit Card XX4321 towards your last month spends - Axis Bank",
            "VM-DEMOAD-P" to upi, // an advertisement sender
            "+919000000000" to upi, // a person
            "VM-DEMOAD-S" to "Flat Rs.500 off! Customers paid Rs.100 for this offer",
        ).forEach { (sender, text) -> assertNull(text, readSms(sender, text)) }
        // Only the message counts, not words in the payee's name.
        assertEquals("Refund And Due On Cafe", readSms("AD-AXISBK-S", upi.replace("Example Stores", "Refund And Due On Cafe"))!!.payee)
    }

    @Test fun readsNotifications() {
        assertEquals(Payment(12000, "Example Stores", "Google Pay", "", "Google Pay", false), readNotification("Google Pay", "Payment successful\nYou paid ₹120.00 to Example Stores"))
        assertEquals(12000L, readNotification("Google Pay", "₹120 paid to Example Stores")!!.paise)
        listOf("Test Person paid you ₹120.00", "Test Person sent you ₹120", "Test Person requested ₹120", "Win ₹120 when you pay friends", "Payment of ₹120 to Example failed")
            .forEach { assertNull(it, readNotification("Google Pay", it)) }
    }

    private fun db() = Db(RuntimeEnvironment.getApplication(), null).apply {
        replaceAll(Snapshot(listOf(Account(1, "Bank", "")), listOf(Category(1, null, "Groceries", Kind.EXPENSE, false), Category(2, null, "Medicine", Kind.EXPENSE, false))))
    }
    private val noon = 1798786800000L
    private val minute = 60_000L
    private fun sms(ref: String, paise: Long = 4250, payee: String = "Example Stores") = Payment(paise, payee, "1234", ref, "Axis", false)
    private val app = Payment(4250, "Example", "Google Pay", "", "Google Pay", false)

    @Test fun offersEachPaymentOnce() {
        val db = db()
        assertNotNull(db.add(sms("A"), Db.SMS, noon, "a"))
        assertNull("read again", db.add(sms("A"), Db.SMS, noon + 60 * minute, "a"))
        assertNotNull("same amount, other reference", db.add(sms("B"), Db.SMS, noon + minute, "b"))
        assertNull("the app reports the same payment", db.add(app, "Google Pay", noon + 2 * minute, "c"))
        assertNotNull("much later", db.add(app, "Google Pay", noon + 20 * minute, "c"))
        assertNull("the bank reports it after the app", db.add(sms("C"), Db.SMS, noon + 21 * minute, "d"))
        assertNull(db.add(sms("C"), Db.SMS, noon + 21 * minute, "d"))
        val last = db.load().pending.first()
        assertEquals("1234" to "C", last.ending to last.ref)
        assertNotNull("one more at the same shop", db.add(sms("D"), Db.SMS, noon + 22 * minute, "e"))
        // Without a reference, the same text soon after is the same message and later a new payment.
        val card = sms("", 900)
        assertNotNull(db.add(card, Db.SMS, noon, "f")); assertNull(db.add(card, Db.SMS, noon, "f")); assertNotNull(db.add(card, Db.SMS, noon + 30 * minute, "f"))
        assertEquals(6, db.load().pending.size)
        // An automatic debit told in two ways is one; two of the same kind are two.
        assertNotNull(db.add(sms("ACH", 5000), Db.SMS, noon, "g")); assertNull(db.add(sms("NACH", 5000), Db.SMS, noon + 300 * minute, "h"))
        assertNotNull(db.add(sms("ACH", 5000), Db.SMS, noon + minute, "i"))
        db.close()
    }

    @Test fun savesOnceAndLearns() {
        val db = db()
        val id = db.add(sms("A"), Db.SMS, noon, "text")!!
        var s = db.load()
        assertEquals(Guess(null, null, "Example Stores"), s.guess(s.pending.single()).copy(choices = emptyList()))
        val tx = Tx(0, Kind.EXPENSE, 4250, 1, null, 1, "weekly", "", noon)
        assertTrue(db.confirm(id, tx))
        assertFalse("second tap", db.confirm(id, tx))
        s = db.load()
        assertEquals(1, s.txs.size); assertTrue(s.pending.isEmpty())
        assertEquals(0, db.readableDatabase.rows("SELECT message FROM pending WHERE message<>''") { 1 }.size)
        assertNull("not offered again", db.add(sms("A"), Db.SMS, noon, "text"))
        db.add(sms("B", 9900, "EXAMPLE  STORES"), Db.SMS, noon + 99 * minute, "more")
        db.add(sms("C", 4250, "Test Medicos"), Db.SMS, noon + 99 * minute, "other")
        s = db.load()
        assertEquals(Guess(1, 1, "weekly", listOf(1)), s.guess(s.pending.first { it.ref == "B" }))
        assertEquals("only a choice", Guess(1, null, "Test Medicos", listOf(2, 1)), s.guess(s.pending.first { it.ref == "C" }))
        assertEquals(listOf(true, false), listOf("C", "B").map { r -> s.maybeEntered(s.pending.first { it.ref == r }) })
        // A wrong tap can be taken back, with the text.
        val undo = db.dismiss(s.pending.first { it.ref == "C" })!!
        assertNull("second tap", db.dismiss(s.pending.first { it.ref == "C" }))
        assertEquals(1, db.load().pending.size)
        db.undo(undo); assertEquals(s, db.load())
        // An import keeps waiting payments but not links to accounts that are gone.
        db.replaceAll(Snapshot())
        assertEquals(listOf(2, 0), listOf(db.load().pending.size, db.load().links.size))
        assertEquals(listOf(null), db.load().endings.map { it.accountId })
        db.close()
    }

    @Test fun learnsFromCorrections() {
        val db = db(); db.save(Account(2, "Other bank", ""))
        db.confirm(db.add(sms("A"), Db.SMS, noon, "a")!!, Tx(0, Kind.EXPENSE, 4250, 1, null, 1, "", "", noon))
        db.add(sms("B", 9900), Db.SMS, noon + 99 * minute, "b")
        fun guess() = db.load().let { s -> s.guess(s.pending.single()) }
        assertEquals(1L to 1L, guess().accountId to guess().choice)
        db.save(db.load().txs.single().copy(accountId = 2, categoryId = 2))
        assertEquals(2L to 2L, guess().accountId to guess().choice)
        db.merge(db.load().category(1)!!, listOf(db.load().category(2)!!)); assertEquals(1L, guess().choice)
        db.deleteTx(db.load().txs.single().id); assertNull(guess().choice); assertTrue(db.load().links.isEmpty())
        db.close()
    }

    @Test fun learnsTransfers() {
        val db = db(); db.save(Account(2, "Fund", ""))
        db.confirm(db.add(sms("A"), Db.SMS, noon, "a")!!, Tx(0, Kind.TRANSFER, 4250, 1, 2, null, "", "", noon))
        db.add(sms("B"), Db.SMS, noon + 30 * 24 * 60 * minute, "b")
        val s = db.load(); val p = s.pending.single()
        assertEquals(-2L, s.guess(p).choice); assertEquals("To Fund", s.choiceName(-2))
        assertEquals(Tx(0, Kind.TRANSFER, 4250, 1, 2, null, "", "", p.time), Capture.entry(s, p, -2))
        assertNull("to itself", Capture.entry(s, p, -1))
        db.close()
    }

    @Test fun sendsInvestmentsToTheirAccount() {
        val db = db(); db.save(Account(2, "ET Money", "Investments")); db.save(Account(3, "Grow", "Investments")); db.save(Account(4, "mutual funds", "")); db.save(Account(5, "Kite", "Investments")); db.link("1234", 1)
        db.add(sms("A", payee = "Groceries"), Db.SMS, noon, "a"); db.link("1234", 1)
        fun guess(payee: String) = db.load().let { it.guess(Pending(0, "sms", 100000, payee, "1234", "", noon, "")) }
        assertEquals(listOf(-2L, -3L, -5L, -5L, -4L), listOf("Etmoney", "Groww Invest Tech Pr", "Zerodha Broking Lim", "Zerodha Broking Limited", "DSPSM").map { guess(it).choice })
        assertNull("no account of that name", guess("NPS").choice); assertTrue(guess("NPS").choices.all { it < 0 })
        assertTrue(guess("Example Stores").choices.none { it < 0 })
        // The choice made for one counts more than its name.
        db.confirm(db.add(sms("B", payee = "Etmoney"), Db.SMS, noon, "b")!!, Tx(0, Kind.TRANSFER, 4250, 1, 4, null, "", "", noon)); assertEquals(-4L, guess("Etmoney").choice)
        assertEquals("Dspsm", readSms("AD-SBIINB-S", "Transaction of Rs. 1500.00 for DSPSM with reference no. SB7000000001 is Successful-SBI")!!.payee)
        db.close()
    }

    @Test fun findsCategoryForWords() {
        fun c(id: Long, name: String, kind: Kind = Kind.EXPENSE) = Category(id, null, name, kind, false)
        val s = Snapshot(listOf(Account(1, "Bank", "")), listOf(c(1, "milk"), c(2, "Tution"), c(3, "vegitables "), c(4, "Taxi"), c(5, "Salary", Kind.INCOME), c(6, "Eating out"), c(7, "Milk", Kind.EXPENSE).copy(hidden = true)),
            listOf(Tx(1, Kind.EXPENSE, 100, 1, null, 6, "samosa party", "", noon)))
        assertEquals(listOf(1L, 2L, 3L, 4L, 6L, 6L, 3L), listOf("Milk", "piano tution fees", "vegitable", "auto", "samosa", "eating", "sabzi").map { s.categoryFor(it) })
        assertEquals(listOf(null, null, null), listOf("", "zzqx", "salary").map { s.categoryFor(it) }); assertEquals(5L, s.categoryFor("salary", Kind.INCOME))
    }

    @Test fun learnsFromEntriesTypedByHand() {
        val db = db()
        fun tx(id: Long, paise: Long, category: Long, time: Long) = Tx(id, Kind.EXPENSE, paise, 1, null, category, "", "", time)
        db.replaceAll(db.load().copy(txs = listOf(tx(1, 4250, 1, noon + 200 * minute), tx(2, 500, 1, noon), tx(3, 500, 2, noon), tx(4, 700, 2, noon), tx(5, 700, 2, noon + minute), tx(6, 900, 1, noon))))
        val old = listOf(noon to sms("A"), noon to sms("B", 500, "Unclear"), noon to sms("C", 700, "Twice"), noon + 1 to sms("D", 700, "Twice"), noon - 2 * 24 * 60 * minute to sms("E", 900, "Other day"))
        val found = matches(old, db.load().txs)
        assertEquals(listOf(1L to "Example Stores", 4L to "Twice", 5L to "Twice"), found.map { it.tx.id to it.payment.payee }.sortedBy { it.first })
        db.learn(found); db.learn(found)
        assertEquals(3, db.load().links.size); assertEquals(1L, db.load().endings.single().accountId)
        db.add(sms("F", 9900, "TWICE"), Db.SMS, noon + 999 * minute, "f")
        val s = db.load(); assertEquals(Triple(1L, 2L, 2L), s.guess(s.pending.single()).let { Triple(it.accountId, it.choice, it.choices.first()) })
        // An account chosen by hand is not changed by what is learned.
        db.save(Account(2, "Other bank", "")); db.link("1234", 2); db.learn(found); assertEquals(2L, db.load().endings.single().accountId)
        db.close()
    }

    @Test fun upgradesTestBuild() {
        val app = RuntimeEnvironment.getApplication()
        Db(app, "three.db").apply { replaceAll(Snapshot(listOf(Account(1, "Bank", ""), Account(2, "SBI", "")), listOf(Category(1, null, "Loan", Kind.EXPENSE, false)), listOf(Tx(1, Kind.EXPENSE, 4250, 2, null, 1, "", "", noon)))); close() }
        android.database.sqlite.SQLiteDatabase.openDatabase(app.getDatabasePath("three.db").path, null, 0).use { d ->
            listOf("DROP TABLE tx_payee", "CREATE TABLE payee_rule(payee TEXT PRIMARY KEY, category_id INTEGER NOT NULL, note TEXT NOT NULL)", "INSERT INTO account_ending VALUES('1234','SBI',0,1)",
                "INSERT INTO pending VALUES(1,'sms',4250,'Test Person','1234','',$noon,'',0,1)", "PRAGMA user_version=3").forEach(d::execSQL) }
        val s = Db(app, "three.db").let { d -> d.load().also { d.close() } }
        assertEquals(listOf(Link(1, "test person", "1234")), s.links); assertEquals("the corrected account", 2L, s.endings.single().accountId)
    }

    /** Runs only when SMS_DUMP names a private export. Prints counts and masked text. */
    @Test fun realMessages() {
        val path = System.getenv("SMS_DUMP"); assumeTrue(path != null)
        val rows = Regex("(?m)^Row: \\d+ ").split(File(path!!).readText()).drop(1).mapNotNull { Regex("address=(.*?), body=(.*)", RegexOption.DOT_MATCHES_ALL).find(it)?.destructured?.toList() }
        fun mask(t: String) = t.replace(Regex("\\d"), "9").replace("\n", " | ").take(150)
        val upi = rows.filter { it[1].contains("UPI/P2") }
        val found = rows.map { it to readSms(it[0], it[1].trimEnd()) }
        println("SMS rows=${rows.size} payments=${found.count { it.second != null }} upi=${upi.size} upiRead=${upi.count { readSms(it[0], it[1].trimEnd()) != null }}")
        println("SMS noPayee=${found.count { it.second?.payee == "" }} noEnding=${found.count { it.second?.ending == "" }} endings=${found.mapNotNull { it.second?.ending }.toSet().size}")
        fun kinds(list: List<Pair<List<String>, Payment?>>) = list.groupBy { it.first[0].substringAfter("-") + mask(it.first[1]).replace(Regex("[9,.]+"), "9").take(30) }.values
        println("SMS READ"); kinds(found.filter { it.second != null && !it.first[1].contains("UPI/P2") }).forEach { g -> println("SMS  ${g.size} payee=[${g[0].second!!.payee.replace(Regex("\\d"), "9")}] ${mask(g[0].first[1])}") }
        println("SMS SKIPPED"); kinds(found.filter { it.second == null && Regex("debited|spent|paid|sent |withdrawn", RegexOption.IGNORE_CASE).containsMatchIn(it.first[1]) }).forEach { g -> println("SMS  ${g.size} ${g[0].first[0]} ${mask(g[0].first[1])}") }
    }
}
