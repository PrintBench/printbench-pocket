package com.owlmedia.printbench

import android.app.KeyguardManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import java.util.concurrent.Executor
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [AppLockTest.SystemPrompt::class])
class AppLockTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Implements(BiometricPrompt::class)
    class SystemPrompt {
        companion object {
            lateinit var pending: BiometricPrompt.AuthenticationCallback
        }

        @Implementation
        fun authenticate(
            cancel: CancellationSignal,
            executor: Executor,
            callback: BiometricPrompt.AuthenticationCallback,
        ) {
            pending = callback
        }
    }

    private fun approve() = ui.runOnIdle {
        SystemPrompt.pending.onAuthenticationSucceeded(
            Shadow.newInstanceOf(BiometricPrompt.AuthenticationResult::class.java)
        )
    }

    @Test
    fun onlyCurrentSuccessfulPromptUnlocksOrChangesProtection() {
        shadowOf(ui.activity.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        ui.onNodeWithText("Demo").performClick()
        val toggle = ui.onNodeWithContentDescription("App lock")
        toggle.performScrollTo().assertIsDisplayed().performClick()
        approve()
        toggle.assertIsOn().performClick()
        val stale = ui.runOnIdle { SystemPrompt.pending }
        val scenario = ui.activityRule.scenario
        scenario.moveToState(Lifecycle.State.CREATED)
        scenario.moveToState(Lifecycle.State.RESUMED)
        ui.runOnIdle {
            stale.onAuthenticationSucceeded(Shadow.newInstanceOf(BiometricPrompt.AuthenticationResult::class.java))
        }
        val unlock = ui.onNodeWithText("Unlock")
        unlock.assertIsDisplayed().performClick()
        ui.runOnIdle {
            SystemPrompt.pending.onAuthenticationError(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "Cancelled")
        }
        unlock.assertIsDisplayed().performClick()
        approve()
        toggle.assertIsOn().performClick()
        approve()
        toggle.assertIsOff()
        scenario.recreate()
        ui.onNodeWithText("Demo").assertExists()
    }
}
