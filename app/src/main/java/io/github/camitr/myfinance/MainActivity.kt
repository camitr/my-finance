package io.github.camitr.myfinance

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()
    private val authenticator = Authenticator(this)

    // Registered here, not in a screen, so that a chosen file still arrives if the app locked meanwhile.
    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::import) }
    private val createFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        it?.let(model::export)
    }

    private val askSms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { model.readSms(true) }
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { openListenerSettings() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Palette.restore(this)
        if (savedInstanceState == null) handle(intent)
        val actions = Actions(
            import = { openFile.launch(arrayOf("*/*")) },
            export = { createFile.launch("my-finance-${LocalDate.now()}.mfbak") },
            setLock = ::setLock,
            readSms = { on ->
                if (!on || Capture.canReadSms(this)) model.readSms(on)
                else askSms.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS) +
                    if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray())
            },
            readApps = { on ->
                model.readApps(on)
                if (on && !Capture.canReadApps(this)) {
                    model.needsPermission = true // until it is allowed there
                    if (Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS) else openListenerSettings()
                }
            },
        )
        setContent {
            val dark = Palette.theme.dark
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(bars, bars)
            }
            LaunchedEffect(model.lockEnabled) { hideFromRecents(model.lockEnabled) }
            // Locking removes the whole app from the screen; its state, such as a half-typed entry, is kept.
            val app = rememberSaveableStateHolder()
            FinanceTheme {
                if (model.locked) LockScreen(::unlock) else app.SaveableStateProvider("app") { App(model, actions) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        // Reopening from the recent apps list repeats the old intent.
        val repeated = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (intent.action == SmallWidget.ADD && !repeated) model.addRequested = true
        if (intent.action == Capture.REVIEW && !repeated) model.reviewRequested = intent.getLongExtra(Capture.ID, 0)
    }

    override fun onResume() {
        super.onResume()
        model.checkAccess()
        if (model.locked) unlock()
    }

    private fun openListenerSettings() = try {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    } catch (e: ActivityNotFoundException) { model.message = "Open Notification access in the phone's settings" }

    override fun onStop() {
        super.onStop()
        if (model.lockEnabled && !isChangingConfigurations) model.locked = true
    }

    private fun unlock() {
        // With the phone's own lock removed nothing can be asked, and the data must stay reachable.
        if (!authenticator.available) {
            model.saveLock(false)
            model.message = "App lock is off because this phone has no screen lock"
        } else authenticator.ask("Unlock My Finance") { model.locked = false }
    }

    private fun setLock(on: Boolean) {
        if (!authenticator.available) model.message = "First set up a fingerprint or screen lock in the phone's settings"
        else authenticator.ask(if (on) "Turn on app lock" else "Turn off app lock") { model.saveLock(on) }
    }

    private fun hideFromRecents(hide: Boolean) {
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!hide)
        else window.setFlags(if (hide) WindowManager.LayoutParams.FLAG_SECURE else 0, WindowManager.LayoutParams.FLAG_SECURE)
    }
}

/** What screens ask of the activity. */
class Actions(val import: () -> Unit, val export: () -> Unit, val setLock: (Boolean) -> Unit,
    val readSms: (Boolean) -> Unit, val readApps: (Boolean) -> Unit)
