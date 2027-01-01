package io.github.camitr.myfinance

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Process
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CaptureTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val db get() = Db.shared(app)
    private val shown get() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
    private val now = System.currentTimeMillis()

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        db.replaceAll(Snapshot(listOf(Account(1, "Bank", "")), listOf(Category(1, null, "Groceries", Kind.EXPENSE, false)),
            endings = listOf(Ending("1234", "Axis", false, 1))))
    }

    private fun pay(ref: String, payee: String) = Capture.found(app, Payment(12000, payee, "1234", ref, "Axis", false), Db.SMS, now, "text $ref")
    private fun Notification.actionNames() = actions.map { it.title.toString() }

    @Test fun asksAndSavesOnce() {
        pay("A", "Example Mart"); pay("A", "Example Mart")
        val n = shown.single()
        assertEquals("₹120 to Example Mart" to "What was it for?", n.extras.getString(Notification.EXTRA_TITLE) to n.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(listOf("Groceries", "Type"), n.actionNames())
        assertTrue(n.actions[0].isAuthenticationRequired)
        // The lock screen shows neither the amount nor the payee.
        assertEquals("Payment to review", n.publicVersion.extras.getString(Notification.EXTRA_TITLE)); assertNull(n.publicVersion.extras.getString(Notification.EXTRA_TEXT))
        assertTrue(db.load().txs.isEmpty())
        val id = db.load().pending.single().id
        assertTrue(Capture.save(app, id, 1)); assertFalse(Capture.save(app, id, 1))
        assertEquals(listOf(Tx(1, Kind.EXPENSE, 12000, 1, null, 1, "Example Mart", "", now)), db.load().txs)

        pay("B", "Example Mart") // the same again that day
        assertEquals("May already be entered", shown.last().extras.getString(Notification.EXTRA_TEXT)); assertEquals(listOf("Edit"), shown.last().actionNames())
        Capture.found(app, Payment(5000, "EXAMPLE MART", "1234", "C", "Axis", false), Db.SMS, now, "text C")
        val known = shown.single { it.extras.getString(Notification.EXTRA_TITLE) == "₹50 to EXAMPLE MART" }
        assertEquals("Groceries · Bank", known.extras.getString(Notification.EXTRA_TEXT)); assertEquals(listOf("Save", "Type", "Edit"), known.actionNames())
    }

    @Test fun asksForWhatIsMissing() {
        pay("A", "Zzqx")
        assertEquals("What was it for?", shown.single().extras.getString(Notification.EXTRA_TEXT)); assertEquals(listOf("Type"), shown.single().actionNames())
        assertFalse("no such category", Capture.save(app, db.load().pending.single().id, 99))
    }

    @Test fun offersChoicesAndReminds() {
        val s = db.load()
        db.replaceAll(s.copy(categories = s.categories + Category(2, null, "Gifts", Kind.EXPENSE, false) + Category(3, null, "Fun", Kind.EXPENSE, false),
            txs = listOf(Tx(1, Kind.EXPENSE, 12000, 1, null, 2, "", "", now - 9 * 86400000L), Tx(2, Kind.EXPENSE, 90000, 1, null, 3, "", "", now - 9 * 86400000L))))
        pay("A", "Zzqx")
        assertEquals("closest amount first", listOf("Gifts", "Fun", "Type"), shown.single().actionNames())
        val alarms = shadowOf(app.getSystemService(android.app.AlarmManager::class.java))
        assertEquals(1, alarms.scheduledAlarms.size)
        Capture.showReminder(app); assertTrue(shown.any { it.extras.getString(Notification.EXTRA_TITLE) == "1 payment to review" })
        Capture.save(app, db.load().pending.single().id, 2); assertEquals(2L, db.load().txs.first().categoryId)
        val before = shown.size; Capture.showReminder(app); assertEquals(before, shown.size); assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test fun answersFromTheNotification() {
        fun title() = shown.maxByOrNull { it.`when` }!!.extras.getString(Notification.EXTRA_TITLE)
        pay("A", "Zzqx"); val id = db.load().pending.single().id
        assertEquals(1, shown.single().actions.last().remoteInputs.size)
        Capture.answer(app, id, null, "blah")
        assertEquals("₹120 not saved yet", title()); assertEquals(1, db.load().pending.size)
        Capture.answer(app, id, null, " weekly groceries ")
        assertEquals("Saved ₹120", title()); assertEquals("weekly groceries" to 1L, db.load().txs.single().let { it.note to it.categoryId })
        Capture.answer(app, id, null, "groceries"); assertEquals(1, db.load().txs.size)
        pay("B", "Zzqx"); val s = db.load(); assertEquals(1L, s.guess(s.pending.single()).choice) // learned
    }

    @Test fun readsOnlyChosenApps() {
        fun waitFor(size: Int) { val end = System.currentTimeMillis() + 5000; while (db.load().pending.size != size && System.currentTimeMillis() < end) Thread.sleep(20); Thread.sleep(100); assertEquals(size, db.load().pending.size) }
        listOf("pay.app", "chat.app").forEach { id -> shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = id
            applicationInfo = ApplicationInfo().apply { packageName = id; name = id; nonLocalizedLabel = "App $id" } }) }
        val listener = Robolectric.setupService(AppListener::class.java)
        var post = 0
        fun post(id: String, text: String) = listener.onNotificationPosted(StatusBarNotification(id, id, ++post, null, Process.myUid(), 0, 0,
            Notification.Builder(app, "c").setContentTitle("Payment").setContentText(text).build(), UserHandle.getUserHandleForUid(Process.myUid()), now))
        val settings = Settings(app)
        post("pay.app", "You paid ₹10 to A"); waitFor(0) // off
        settings.readApps = true; post("pay.app", "You paid ₹10 to A"); waitFor(0) // not ticked
        settings.apps = setOf("pay.app")
        post("chat.app", "You paid ₹10 to A"); waitFor(0)
        post("pay.app", "Hello"); waitFor(0)
        post("pay.app", "You paid ₹10 to A"); waitFor(1)
        assertEquals("App pay.app", db.load().pending.single().ending)
    }

    @Test fun messageReceiverIsProtected() {
        val info = app.packageManager.queryBroadcastReceivers(Intent("android.provider.Telephony.SMS_RECEIVED"), 0).single { it.activityInfo.packageName == app.packageName }.activityInfo
        assertEquals(Manifest.permission.BROADCAST_SMS, info.permission)
        SmsReceiver().onReceive(app, Intent("android.provider.Telephony.SMS_RECEIVED")) // off, and empty
        assertTrue(db.load().pending.isEmpty())
        assertEquals(listOf(5L * 3600_000, 90L * 3600_000), listOf(Capture.sentAt(5L * 3600_000, 6L * 3600_000), Capture.sentAt(5L * 3600_000, 90L * 3600_000)))
    }

    @Test fun exportKeepsWhatWasLearned() {
        pay("A", "Example Mart"); Capture.save(app, db.load().pending.single().id, 1)
        val file = java.io.File.createTempFile("out", ".mfbak"); file.outputStream().use(db::copyTo)
        assertEquals(db.load(), readBackup(file))
        assertEquals(listOf(Link(1, "example mart", "1234")), readBackup(file).links)
    }
}
