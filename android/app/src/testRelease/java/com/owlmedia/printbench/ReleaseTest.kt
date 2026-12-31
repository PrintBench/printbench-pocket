package com.owlmedia.printbench

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReleaseTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test
    fun verifiedConnectionOffersOptionalAppLockBeforeSaving() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"user":{"name":"Demo"},"token":{"scopes":[]}}"""))
            ui.onNodeWithText("Get started", substring = true).performClick()
            ui.onNodeWithText("Server address").performTextInput(server.url("/").toString())
            ui.onNodeWithText("Continue", substring = true).performClick()
            ui.onNodeWithText("Personal API token").performTextInput("sample")
            ui.onNodeWithText("Verify connection", substring = true).performClick()
            ui.waitUntil(5_000) {
                ui.onAllNodesWithContentDescription("App lock").fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithContentDescription("App lock").assertIsOff().performClick()
            ui.onNodeWithText("Set a screen lock", substring = true).assertExists()
            ui.onNodeWithText("Open PrintBench", substring = true).assertIsEnabled()
        }
    }

    @Test
    fun appLockBlocksSetupAndStaysLockedWhenAuthenticationIsUnavailable() {
        ui.activity.getSharedPreferences("app_lock", 0).edit().putBoolean("enabled", true).apply()
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("Unlock").performClick()
        ui.onNodeWithText("Set a screen lock", substring = true).assertExists()
        ui.onNodeWithText("Get started", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Pocket is locked").assertIsDisplayed()
    }

    @Test
    fun cleanInstallStartsAtConnectionSetup() {
        ui.onNodeWithText("Get started", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Demo").assertDoesNotExist()
        ui.onNodeWithText("Models").assertDoesNotExist()
    }
}
