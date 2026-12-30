package io.github.camitr.myfinance

import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Asks for the phone's fingerprint or face, or its PIN, pattern or password. Create it with the activity. */
class Authenticator(private val activity: ComponentActivity) {
    private var busy = false
    private var success: () -> Unit = {}

    private val confirm = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        busy = false
        if (it.resultCode == Activity.RESULT_OK) success()
    }

    /** False when the phone itself has no screen lock, so there is nothing to ask for. */
    val available get() = keyguard.isDeviceSecure

    private val keyguard get() = activity.getSystemService(KeyguardManager::class.java)

    fun ask(title: String, onSuccess: () -> Unit) {
        if (busy) return
        busy = true
        success = onSuccess
        if (Build.VERSION.SDK_INT < 29) {
            @Suppress("DEPRECATION")
            confirm.launch(keyguard.createConfirmDeviceCredentialIntent(title, null))
            return
        }
        val prompt = BiometricPrompt.Builder(activity).setTitle(title).apply {
            if (Build.VERSION.SDK_INT >= 30) setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
            else @Suppress("DEPRECATION") setDeviceCredentialAllowed(true)
        }.build()
        prompt.authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { busy = false; success() }
            override fun onAuthenticationError(code: Int, message: CharSequence?) { busy = false }
        })
    }
}

@Composable
fun LockScreen(unlock: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Palette.background), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(Icons.lock, null, Modifier.size(56.dp), Palette.accent)
        Text("My Finance is locked", Modifier.padding(16.dp), Palette.text, style = MaterialTheme.typography.titleLarge)
        Button(unlock) { Text("Unlock") }
    }
}
