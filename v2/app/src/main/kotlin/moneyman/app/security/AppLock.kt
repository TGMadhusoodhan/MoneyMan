package moneyman.app.security

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal val lockTimeoutChoices = listOf(
    0L to "Immediately",
    30_000L to "After 30 seconds",
    60_000L to "After 1 minute",
    300_000L to "After 5 minutes",
    900_000L to "After 15 minutes",
)

internal data class LockSettings(val enabled: Boolean, val timeoutMillis: Long)

/** Activity-scoped authorization. Only the policy, never the authenticated session, persists. */
internal class AppLock(private val activity: ComponentActivity) : DefaultLifecycleObserver {
    private val preferences = activity.getSharedPreferences("app-lock-policy", Context.MODE_PRIVATE)
    private val keyguard = activity.getSystemService(KeyguardManager::class.java)
    private val _settings = MutableStateFlow(readSettings())
    val settings = _settings.asStateFlow()
    private val _locked = MutableStateFlow(_settings.value.enabled)
    val locked = _locked.asStateFlow()
    private val _status = MutableStateFlow<String?>(null)
    val status = _status.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    private var sessionLocked = _settings.value.enabled
    private var pausedAt: Long? = null
    private var resumed = false
    private var attempt = 0L
    private var cancelSignal: CancellationSignal? = null
    private var pending: (() -> Unit)? = null
    private var authenticated: (() -> Unit)? = null
    private var credentialOutstanding = false

    private val credential = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (credentialOutstanding) {
            credentialOutstanding = false
            complete(it.resultCode == Activity.RESULT_OK)
        }
    }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) lockNow()
        }
    }

    init {
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) {
            activity.registerReceiver(screenOff, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            activity.registerReceiver(screenOff, filter)
        }
        activity.lifecycle.addObserver(this)
    }

    fun unlock() {
        if (_settings.value.enabled && sessionLocked) authorize {
            sessionLocked = false
            publishVisibility()
        }
    }

    fun enable() {
        if (!_settings.value.enabled) authorize {
            saveSettings(_settings.value.copy(enabled = true))
        }
    }

    fun disable() {
        if (_settings.value.enabled && !sessionLocked) authorize {
            saveSettings(_settings.value.copy(enabled = false))
        }
    }

    fun setTimeout(milliseconds: Long) {
        require(lockTimeoutChoices.any { it.first == milliseconds })
        if (_settings.value.enabled && !sessionLocked) authorize {
            saveSettings(_settings.value.copy(timeoutMillis = milliseconds))
        } else if (!_settings.value.enabled) {
            saveSettings(_settings.value.copy(timeoutMillis = milliseconds))
        }
    }

    fun lockNow() {
        invalidateAuthorization()
        if (_settings.value.enabled) sessionLocked = true
        publishVisibility()
    }

    /** Request fresh system authentication for a sensitive user action. */
    fun authorize(onAuthenticated: () -> Unit) {
        if (!resumed || _busy.value || credentialOutstanding) return
        if (keyguard?.isDeviceSecure != true) {
            _status.value = "Set a PIN, pattern, or password in Android settings first."
            return
        }
        _status.value = null
        _busy.value = true
        pending = onAuthenticated
        val request = ++attempt
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                val signal = CancellationSignal()
                cancelSignal = signal
                BiometricPrompt.Builder(activity)
                    .setTitle("Verify your identity")
                    .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
                    .build()
                    .authenticate(signal, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            if (request == attempt) complete(true)
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            if (request == attempt) complete(false)
                        }
                    })
            } else {
                startDeviceCredential()
            }
        } catch (_: RuntimeException) {
            if (request == attempt) {
                invalidateAuthorization()
                _status.value = "Android authentication is unavailable."
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun startDeviceCredential() {
        val intent = keyguard?.createConfirmDeviceCredentialIntent(
            "Verify your identity",
            "Unlock MoneyMan with your Android screen lock",
        )
        if (intent == null) {
            invalidateAuthorization()
            _status.value = "Android authentication is unavailable."
        } else {
            credentialOutstanding = true
            try {
                credential.launch(intent)
            } catch (failure: RuntimeException) {
                credentialOutstanding = false
                throw failure
            }
        }
    }

    override fun onPause(owner: LifecycleOwner) {
        resumed = false
        pausedAt = SystemClock.elapsedRealtime()
        publishVisibility()
    }

    override fun onResume(owner: LifecycleOwner) {
        resumed = true
        val elapsed = pausedAt?.let { SystemClock.elapsedRealtime() - it }
        pausedAt = null
        if (_settings.value.enabled && (keyguard?.isDeviceLocked != false ||
                (elapsed != null && elapsed >= _settings.value.timeoutMillis))) {
            sessionLocked = true
        }
        runAuthenticated()
        publishVisibility()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        invalidateAuthorization()
        activity.unregisterReceiver(screenOff)
        owner.lifecycle.removeObserver(this)
    }

    private fun complete(success: Boolean) {
        val action = pending ?: return
        pending = null
        cancelSignal = null
        if (success) {
            authenticated = action
            runAuthenticated()
        } else {
            _busy.value = false
            _status.value = "Authentication did not complete."
        }
    }

    private fun runAuthenticated() {
        if (!resumed) return
        val action = authenticated ?: return
        authenticated = null
        _busy.value = false
        if (keyguard?.isDeviceLocked != false || keyguard?.isDeviceSecure != true) {
            _status.value = "Android authentication is unavailable."
            return
        }
        action()
    }

    private fun invalidateAuthorization() {
        attempt++
        pending = null
        authenticated = null
        _busy.value = false
        cancelSignal?.cancel()
        cancelSignal = null
    }

    private fun publishVisibility() {
        _locked.value = _settings.value.enabled && (sessionLocked || !resumed)
    }

    private fun readSettings(): LockSettings {
        // Invalid policy data is treated as an enabled lock with the strictest timeout.
        return try {
            LockSettings(
                preferences.getBoolean("enabled", false),
                preferences.getLong("timeout", 0L).takeIf { value ->
                    lockTimeoutChoices.any { it.first == value }
                } ?: 0L,
            )
        } catch (_: ClassCastException) {
            LockSettings(enabled = true, timeoutMillis = 0L)
        }
    }

    private fun saveSettings(policy: LockSettings) {
        if (!preferences.edit().putBoolean("enabled", policy.enabled).putLong("timeout", policy.timeoutMillis).commit()) {
            sessionLocked = _settings.value.enabled
            publishVisibility()
            _status.value = "Could not save the app lock settings."
            return
        }
        _settings.value = policy
        sessionLocked = false
        publishVisibility()
    }
}
