package io.github.camitr.myfinance

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.Settings.Secure
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.concurrent.thread
import kotlin.math.abs

/** Finds payments in messages and asks about them. Nothing becomes an entry without an answer. */
object Capture {
    const val REVIEW = "io.github.camitr.myfinance.REVIEW"
    const val ID = "id"
    const val CATEGORY = "category"
    const val WORDS = "words"
    private const val CHANNEL = "payments"
    private const val DAY = 24 * 60 * 60_000L

    /** Counts changes made outside the app's screens, so that they can reload. */
    val changes = MutableStateFlow(0)

    fun canReadSms(context: Context) = listOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
        .all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun canReadApps(context: Context) = Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        .split(":").any { ComponentName.unflattenFromString(it) == ComponentName(context, AppListener::class.java) }

    /** Stores a payment and asks about it with a notification. */
    fun found(context: Context, p: Payment, source: String, time: Long, message: String) {
        val db = Db.shared(context)
        val id = db.add(p, source, time, message)
        if (id != null) { ask(context, db.load(), id); remind(context, true) }
        // Also when known, since a second message can add the account.
        changes.update { it + 1 }
    }

    /** Reads messages in the phone's inbox since [since]. Returns how many new payments were found. */
    fun scan(context: Context, db: Db, since: Long): Int =
        inbox(context, since).count { (time, payment, body) -> db.add(payment, Db.SMS, time, body) != null }

    /** Learns payees and accounts from entries typed by hand, by comparing them with the messages of the last year. */
    fun learn(context: Context, db: Db) = db.learn(matches(inbox(context, System.currentTimeMillis() - 365 * DAY).map { (time, p) -> time to p }, db.load().txs))

    private fun inbox(context: Context, since: Long): List<Triple<Long, Payment, String>> {
        val found = mutableListOf<Triple<Long, Payment, String>>()
        context.contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("address", "body", "date", "date_sent"),
            "date>=?", arrayOf(since.toString()), "date ASC")?.use { c ->
            while (c.moveToNext()) {
                val body = c.text(1)
                val payment = readSms(c.text(0), body) ?: continue
                found += Triple(sentAt(c.getLong(3), c.getLong(2)), payment, body)
            }
        }
        return found
    }

    /** The time of sending is the time of paying, unless the network gave a wrong one. */
    fun sentAt(sent: Long, received: Long) = if (sent > 0 && sent <= received + 5 * 60_000 && abs(received - sent) < DAY) sent else received

    private fun ask(context: Context, data: Snapshot, id: Long) {
        val p = data.pending.firstOrNull { it.id == id } ?: return
        show(context, id.toInt(), notification(context, data, p))
    }

    private fun show(context: Context, id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.payments), NotificationManager.IMPORTANCE_HIGH))
        manager.notify(id, n)
    }

    /** Sets or removes the evening reminder about payments still waiting. */
    fun remind(context: Context, waiting: Boolean) {
        val alarm = PendingIntent.getBroadcast(context, 0, Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val manager = context.getSystemService(AlarmManager::class.java)
        if (!waiting) return manager.cancel(alarm)
        val now = LocalDateTime.now()
        val evening = now.toLocalDate().atTime(20, 30).let { if (it > now) it else it.plusDays(1) }
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, evening.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), alarm)
    }

    /** Shows the reminder, if there still is something to answer. */
    fun showReminder(context: Context) {
        val waiting = Db.shared(context).load().pending
        if (waiting.isNotEmpty()) show(context, 0, Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.logo_small)
            .setContentTitle(if (waiting.size == 1) "1 payment to review" else "${waiting.size} payments to review").setContentText("Tap to add them to your expenses")
            .setContentIntent(open(context, 0)).setAutoCancel(true).build())
        remind(context, waiting.isNotEmpty())
    }

    private fun open(context: Context, id: Long) = PendingIntent.getActivity(context, id.toInt(), Intent(REVIEW).setClass(context, MainActivity::class.java).putExtra(ID, id)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun notification(context: Context, data: Snapshot, p: Pending): Notification {
        Palette.restore(context)
        val guess = data.guess(p)
        val entered = data.maybeEntered(p)
        val open = open(context, p.id)
        fun builder() = Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.logo_small)
        val text = when {
            entered -> "May already be entered"
            guess.complete -> "${label(data, guess.choice!!)} · ${data.account(guess.accountId)?.name?.trim()}"
            guess.choice == null -> "What was it for?"
            else -> "Choose an account"
        }
        return builder()
            .setContentTitle(brief(p.paise) + if (p.payee.isEmpty()) " spent" else " to ${p.payee}")
            .setContentText(text).setContentIntent(open).setAutoCancel(true).setWhen(p.time).setShowWhen(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(builder().setContentTitle(context.getString(R.string.payment_to_review)).build())
            .apply {
                // Android shows three buttons. Tapping the notification itself also opens the form.
                if (guess.accountId != null && !entered) guess.choices.take(if (guess.complete) 1 else 2).forEach { category ->
                    val label = if (category == guess.choice) "Save" else data.choiceName(category)
                    // The address makes each button's intent a different one.
                    val save = Intent(context, SaveReceiver::class.java).setData(Uri.parse("payment:${p.id}/$category")).putExtra(ID, p.id).putExtra(CATEGORY, category)
                    addAction(Notification.Action.Builder(null as Icon?, label, PendingIntent.getBroadcast(context, 0, save, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                        .apply { if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(true) }.build())
                }
                if (guess.accountId != null && !entered) addAction(describe(context, p.id))
                if (guess.complete || entered || guess.accountId == null) addAction(Notification.Action.Builder(null as Icon?, "Edit", open).build())
            }.build()
    }

    private fun label(data: Snapshot, choice: Long) = if (choice < 0) data.choiceName(choice) else data.categoryLabel(choice)

    /** A box in the notification, to say in a few words what the payment was for. */
    private fun describe(context: Context, id: Long): Notification.Action {
        val intent = Intent(context, SaveReceiver::class.java).setData(Uri.parse("payment:$id/words")).putExtra(ID, id)
        // Android adds the words to the intent, so this one has to be changeable. It names its receiver, so only that gets it.
        val send = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return Notification.Action.Builder(null as Icon?, "Type", send).addRemoteInput(RemoteInput.Builder(WORDS).setLabel("For example: milk").build())
            .apply { if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(true) }.build()
    }

    /** Replaces the question with what was done. A notification that was typed in cannot simply be removed. */
    private fun tell(context: Context, id: Long, title: String, text: String, stay: Boolean) = show(context, id.toInt(),
        Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.logo_small).setContentTitle(title).setContentText(text).setContentIntent(open(context, id))
            .setOnlyAlertOnce(true).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).apply { if (!stay) setTimeoutAfter(6000) }.build())

    /** Answers a payment from its notification, with a [choice] or with [words] for it. */
    fun answer(context: Context, id: Long, choice: Long?, words: String?) {
        val db = Db.shared(context)
        val data = db.load()
        val p = data.pending.firstOrNull { it.id == id } ?: return clear(context, id)
        val chosen = choice ?: words?.let { data.categoryFor(it) }
        val entry = chosen?.let { entry(data, p, it) }?.let { if (words.isNullOrBlank()) it else it.copy(note = words.trim()) }
        if (entry != null && db.confirm(id, entry)) tell(context, id, "Saved ${brief(p.paise)}", label(data, chosen), stay = false)
        else tell(context, id, "${brief(p.paise)} not saved yet", if (words == null) "Tap to choose" else "No category fits \"${words.trim()}\". Tap to choose", stay = true)
    }

    /** Saves a payment in the category. Returns false if it was answered before or something is missing. */
    fun save(context: Context, id: Long, category: Long): Boolean {
        val db = Db.shared(context)
        val data = db.load()
        val p = data.pending.firstOrNull { it.id == id } ?: return false
        return db.confirm(id, entry(data, p, category) ?: return false)
    }

    fun entry(data: Snapshot, p: Pending, category: Long): Tx? = data.guess(p).let { g ->
        if (g.accountId == null || g.accountId == -category || (if (category < 0) data.account(-category) == null else data.category(category) == null)) null
        else Tx(0, if (category < 0) Kind.TRANSFER else Kind.EXPENSE, p.paise, g.accountId, (-category).takeIf { category < 0 }, category.takeIf { it > 0 }, g.note, "", p.time)
    }

    fun clear(context: Context, id: Long) = context.getSystemService(NotificationManager::class.java).cancel(id.toInt())
}

/** Runs off the main thread, and lets Android know when it has finished. */
private fun BroadcastReceiver.work(block: () -> Unit) {
    val pending = goAsync()
    thread {
        // The message itself is never logged.
        try { block() } catch (e: Exception) { Log.w("MyFinance", "A payment could not be read: ${e.javaClass.simpleName}") } finally { pending.finish() }
    }
}

/** Only Android itself can send to it; see the permission in the manifest. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION || !Settings(context).readSms) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)?.filterNotNull().orEmpty()
        val first = parts.firstOrNull() ?: return
        val text = parts.joinToString("") { it.messageBody.orEmpty() }
        val payment = readSms(first.originatingAddress.orEmpty(), text) ?: return
        work { Capture.found(context, payment, Db.SMS, Capture.sentAt(first.timestampMillis, System.currentTimeMillis()), text) }
    }
}

/** The buttons and the text box of a notification. */
class SaveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (context.getSystemService(KeyguardManager::class.java).isDeviceLocked) return
        val id = intent.getLongExtra(Capture.ID, 0)
        work {
            val words = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Capture.WORDS)?.toString()
            Capture.answer(context, id, intent.getLongExtra(Capture.CATEGORY, 0).takeIf { it != 0L }, words)
            SmallWidget.update(context, Db.shared(context).load())
            Capture.changes.update { it + 1 }
        }
    }
}

/** The evening reminder. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = work { Capture.showReminder(context) }
}

/** Reads notifications of the apps that were ticked, and no others. */
class AppListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val settings = Settings(this)
        if (!settings.readApps || sbn.packageName !in settings.apps || sbn.packageName == packageName) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = sbn.notification.extras
        val body = extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT)
        val text = listOfNotNull(extras.getCharSequence(Notification.EXTRA_TITLE), body).joinToString("\n")
        val label = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }
            catch (e: PackageManager.NameNotFoundException) { return }
        val payment = readNotification(label, text) ?: return
        thread {
            try { Capture.found(applicationContext, payment, sbn.packageName, sbn.postTime, text) }
            catch (e: Exception) { Log.w("MyFinance", "A payment could not be read: ${e.javaClass.simpleName}") }
        }
    }
}
