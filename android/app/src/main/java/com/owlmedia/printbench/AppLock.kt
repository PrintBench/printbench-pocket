package com.owlmedia.printbench

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.View
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*

internal class AppLock(private val activity: ComponentActivity) {
    private val prefs = activity.getSharedPreferences("app_lock", Context.MODE_PRIVATE)
    var enabled by mutableStateOf(prefs.getBoolean("enabled", false))
        private set
    var locked by mutableStateOf(enabled)
        private set
    var hasOpened by mutableStateOf(!enabled)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    private enum class Request { Enable, Disable, Unlock }
    private var request by mutableStateOf<Request?>(null)
    val checking get() = request != null
    private var signal: CancellationSignal? = null
    private val keyguard = activity.getSystemService(KeyguardManager::class.java)
    private val credential =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (request != null && signal == null) {
                if (it.resultCode == Activity.RESULT_OK) success() else fail("Authentication cancelled.")
            }
        }

    init {
        if (enabled) activity.window.addFlags(FLAG_SECURE)
    }

    fun background() {
        // Hide the activity immediately, before Compose can show the lock dialog on resume.
        if (enabled && hasOpened) {
            activity.window.decorView.alpha = 0f
            activity.window.decorView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        locked = enabled
        message = null
        // The pre-Android 11 credential screen itself stops our activity.
        signal?.let {
            signal = null
            request = null
            it.cancel()
        }
    }

    fun unlock() = start(Request.Unlock)
    fun change(enable: Boolean) = start(if (enable) Request.Enable else Request.Disable)

    private fun start(action: Request) {
        if (checking) return
        request = action
        message = null
        if (!keyguard.isDeviceSecure) {
            fail("Set a screen lock in device settings, then try again.")
        } else if (Build.VERSION.SDK_INT >= 28) {
            biometric()
        } else {
            screenLock()
        }
    }

    @Suppress("DEPRECATION")
    private fun screenLock() {
        signal = null
        val intent = keyguard.createConfirmDeviceCredentialIntent("PrintBench Pocket", "Confirm your screen lock")
        if (intent == null) fail("Screen lock unavailable.") else credential.launch(intent)
    }

    @RequiresApi(28)
    private fun biometric() {
        val attempt = CancellationSignal()
        signal = attempt
        val builder = BiometricPrompt.Builder(activity)
            .setTitle(if (locked) "Unlock PrintBench Pocket" else "Change App lock")
        if (Build.VERSION.SDK_INT >= 30) {
            builder.setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
        } else {
            builder.setNegativeButton("Use screen lock", activity.mainExecutor) { _, _ ->
                if (signal === attempt) screenLock()
            }
        }
        builder.build().authenticate(attempt, activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (signal === attempt) success()
                }

                override fun onAuthenticationError(code: Int, error: CharSequence) {
                    if (signal !== attempt) return
                    if (Build.VERSION.SDK_INT < 30 && code != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED &&
                        code != BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                    ) screenLock() else fail(error.toString())
                }
            })
    }

    private fun fail(reason: String) {
        request = null
        signal = null
        message = reason
    }

    private fun success() {
        val action = request ?: return
        request = null
        signal = null
        if (action != Request.Unlock) {
            enabled = action == Request.Enable
            prefs.edit().putBoolean("enabled", enabled).apply()
            if (enabled) WorkshopWidget.hide(activity)
            if (enabled) activity.window.addFlags(FLAG_SECURE) else activity.window.clearFlags(FLAG_SECURE)
        }
        activity.window.decorView.alpha = 1f
        activity.window.decorView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        locked = false
        hasOpened = true
    }
}
