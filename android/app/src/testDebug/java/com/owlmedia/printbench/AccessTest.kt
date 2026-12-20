package com.owlmedia.printbench

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.json.JSONArray
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w320dp-h640dp")
class AccessTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun readOnlyAccountCannotSubmitChangesOrProbePrinters() {
        ui.setContent {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val session = remember {
                val api = Workshop(context)
                val me =
                    row(
                        "user" to row("name" to "Sample"),
                        "token" to
                            row(
                                "scopes" to
                                    JSONArray(listOf("model:read", "queue:read", "printer:read"))
                            ),
                    )
                Bench(api, me, scope, Tracker(context, api)) {}
            }
            MaterialTheme { session.Dashboard() }
        }
        ui.onNodeWithText("Helix vase").performClick()
        listOf("Edit model", "Add to queue", "Move model", "Delete model", "Unlike", "Log print")
            .forEach { ui.onNodeWithText(it).assertDoesNotExist() }
        ui.onNodeWithText("Queue").performClick()
        ui.onNodeWithContentDescription("New request").assertDoesNotExist()
        ui.onNodeWithText("Helix vase").performClick()
        ui.onNodeWithText("Save request").assertDoesNotExist()
        ui.onNodeWithText("Delete request").assertDoesNotExist()
        ui.onNodeWithText("Filaments").performClick()
        ui.onNodeWithText("Permission needed").assertIsDisplayed()
        ui.onNodeWithText("Printers").performClick()
        ui.onNodeWithText("Studio MK4S").performClick()
        ui.onNodeWithText("Printer status requires printer:send access.").assertExists()
        ui.onNodeWithText("Refresh").assertDoesNotExist()
    }

    @Test
    fun queueWriterWithoutModelReadCanCreateOnlyAnUnlinkedRequest() {
        ui.setContent {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val session = remember {
                val api = Workshop(context)
                val me = row(
                    "user" to row("name" to "Sample"),
                    "token" to row("scopes" to JSONArray(listOf("queue:read", "queue:write"))),
                )
                Bench(api, me, scope, Tracker(context, api)) {}
            }
            MaterialTheme { session.Dashboard() }
        }
        ui.onNodeWithText("Queue").performClick()
        ui.onNodeWithContentDescription("New request").performClick()
        ui.onNodeWithText("Choose model").assertDoesNotExist()
        ui.onNode(hasSetTextAction() and hasText("Title")).performTextInput("Standalone request")
        ui.onNodeWithText("Add to queue").performScrollTo().performClick()
        ui.onNodeWithContentDescription("New request").assertExists()
        ui.onNodeWithText("Standalone request").assertIsDisplayed()
    }

}
