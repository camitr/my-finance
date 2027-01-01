package io.github.camitr.myfinance

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val db = Db.shared(app)
    private val lock = Mutex()

    var data by mutableStateOf(Snapshot())
        private set
    var loaded by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)

    private val settings = Settings(app)
    var lockEnabled by mutableStateOf(settings.lock)
        private set
    var locked by mutableStateOf(settings.lock)
    var widgetAmounts by mutableStateOf(settings.widgetAmounts)
        private set

    /** Set by the widget's + button until the entry form has opened. */
    var addRequested by mutableStateOf(false)

    /** A payment whose notification was tapped, until its form has opened. */
    var reviewRequested by mutableStateOf<Long?>(null)

    /** Takes back the change that [message] tells about. */
    var undo by mutableStateOf<Undo?>(null)

    // On only while Android allows it, which can change outside the app.
    var readsSms by mutableStateOf(false)
        private set
    var readsApps by mutableStateOf(false)
        private set
    /** Android refused, and only its own settings can change that. */
    var needsPermission by mutableStateOf(false)
    var apps by mutableStateOf(settings.apps)
        private set
    var tidied by mutableStateOf(settings.tidied)
        private set

    init {
        run {}
        checkAccess()
        viewModelScope.launch { Capture.changes.drop(1).collect { run {} } }
    }

    /** Looks at what Android allows, and reads messages that came while the app could not. */
    fun checkAccess() {
        readsSms = settings.readSms && Capture.canReadSms(getApplication())
        readsApps = settings.readApps && Capture.canReadApps(getApplication())
        if (readsSms || readsApps) needsPermission = false
        if (readsSms) check(settings.smsChecked - HOUR, quiet = true)
    }

    fun readSms(on: Boolean) {
        settings.readSms = on
        if (on) settings.smsChecked = System.currentTimeMillis()
        needsPermission = on && !Capture.canReadSms(getApplication())
        checkAccess()
    }

    fun readApps(on: Boolean) { settings.readApps = on; checkAccess() }

    fun readApp(id: String, on: Boolean) {
        settings.apps = if (on) settings.apps + id else settings.apps - id
        apps = settings.apps
    }

    fun scan(days: Int) = check(System.currentTimeMillis() - days * 24 * HOUR, quiet = false)

    private fun check(since: Long, quiet: Boolean) = run { db ->
        val now = System.currentTimeMillis()
        val found = Capture.scan(getApplication(), db, since)
        settings.smsChecked = now
        val today = LocalDate.now().toString()
        if (settings.learned != today) { Capture.learn(getApplication(), db); settings.learned = today }
        Capture.remind(getApplication(), db.load().pending.isNotEmpty())
        if (!quiet) message = when (found) { 0 -> "No new payments found"; 1 -> "Found 1 payment to review"; else -> "Found $found payments to review" }
    }

    fun confirm(id: Long, t: Tx) = run { it.confirm(id, t); Capture.clear(getApplication(), id) }

    fun dismiss(p: Pending) { Capture.clear(getApplication(), p.id); change("Removed from the list") { it.dismiss(p) } }

    /** Makes a change that can be taken back. */
    fun change(text: String, block: (Db) -> Undo?) = run { db -> block(db)?.let { undo = it; message = text } }

    fun tidied() { settings.tidied = YearMonth.now().toString(); tidied = settings.tidied }

    fun run(block: (Db) -> Unit) {
        viewModelScope.launch {
            lock.withLock {
                try {
                    data = withContext(Dispatchers.IO) { block(db); db.load() }
                    loaded = true
                    refreshWidget()
                } catch (e: Exception) {
                    message = "Something went wrong: ${e.message}"
                }
            }
        }
    }

    fun refreshWidget() = SmallWidget.update(getApplication(), data)

    fun saveLock(on: Boolean) {
        settings.lock = on
        lockEnabled = on
        locked = false
        // The widget is readable without unlocking, so locking the app also hides its amounts.
        if (on) showWidgetAmounts(false)
    }

    fun showWidgetAmounts(show: Boolean) {
        settings.widgetAmounts = show
        widgetAmounts = show
        refreshWidget()
    }

    /** The file is read fully before any existing data is replaced. */
    fun import(uri: Uri) = run { db ->
        val app = getApplication<Application>()
        val temp = File.createTempFile("import", ".db", app.cacheDir)
        try {
            app.contentResolver.openInputStream(uri)!!.use { input -> temp.outputStream().use { input.copyTo(it) } }
            val snapshot = readBackup(temp)
            db.replaceAll(snapshot)
            message = "Imported ${snapshot.txs.size} entries"
        } finally {
            temp.delete()
        }
    }

    fun export(uri: Uri) = run { db ->
        val app = getApplication<Application>()
        app.contentResolver.openOutputStream(uri, "wt")!!.use(db::copyTo)
        message = "Backup saved"
    }

    private companion object { const val HOUR = 60 * 60_000L }
}
