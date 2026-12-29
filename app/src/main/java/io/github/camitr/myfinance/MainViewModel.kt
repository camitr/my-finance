package io.github.camitr.myfinance

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val db = Db(app)
    private val lock = Mutex()

    var data by mutableStateOf(Snapshot())
        private set
    var message by mutableStateOf<String?>(null)

    init { run {} }

    fun run(block: (Db) -> Unit) {
        viewModelScope.launch {
            lock.withLock {
                try {
                    data = withContext(Dispatchers.IO) { block(db); db.load() }
                } catch (e: Exception) {
                    message = "Something went wrong: ${e.message}"
                }
            }
        }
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
        db.close()
        app.contentResolver.openOutputStream(uri, "wt")!!.use { out ->
            app.getDatabasePath("finance.db").inputStream().use { it.copyTo(out) }
        }
        message = "Backup saved"
    }

    override fun onCleared() = db.close()
}
