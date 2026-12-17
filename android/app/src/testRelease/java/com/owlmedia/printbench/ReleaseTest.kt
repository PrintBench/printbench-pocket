package com.owlmedia.printbench

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
    fun cleanInstallStartsAtConnectionSetup() {
        ui.onNodeWithText("Get started", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Demo").assertDoesNotExist()
        ui.onNodeWithText("Models").assertDoesNotExist()
    }
}
