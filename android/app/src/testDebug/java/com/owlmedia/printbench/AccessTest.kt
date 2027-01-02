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
    fun dashboardShortcutsOpenReviewScreensAndReturnToWorkshop() {
        lateinit var session: Bench
        ui.setContent {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            session = remember {
                val (api, me) = demoSession(context)
                Bench(api, me, scope, Tracker(context, api)) {}
            }
            MaterialTheme { session.Dashboard() }
        }
        val link = "https://makerworld.com/en/models/1"
        for ((action, expected) in listOf(
            "search" to "Search all models", "queue" to "Title", "filament" to "Add filament",
            "import" to "Choose library", link to link,
        )) {
            ui.runOnIdle { session.launchDestination(action) }
            ui.onAllNodesWithText(expected).onFirst().assertExists()
            if (action == "search") {
                ui.onNodeWithText("Helix vase").performClick()
                ui.onNodeWithText("Log print").assertExists()
                ui.onNodeWithContentDescription("Back").performClick()
            }
            ui.onNodeWithContentDescription("Back").performClick()
            ui.onNodeWithText("Workshop").assertExists()
        }
    }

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
        ui.onNodeWithText("ACTIVE PRINTS").assertDoesNotExist()
        ui.onNodeWithText("LOW STOCK").assertDoesNotExist()
        ui.onNodeWithText("Models").performClick()
        ui.onNodeWithText("Helix vase").performClick()
        listOf("Edit model", "Add to queue", "Move model", "Delete model", "Unlike", "Log print")
            .forEach { ui.onNodeWithText(it).assertDoesNotExist() }
        ui.onNodeWithContentDescription("Unlike").assertDoesNotExist()
        ui.onNodeWithContentDescription("More actions").assertDoesNotExist()
        ui.onNodeWithText("Queue").performClick()
        ui.onNodeWithContentDescription("New request").assertDoesNotExist()
        ui.onNodeWithText("Helix vase").performClick()
        ui.onNodeWithText("Save request").assertDoesNotExist()
        ui.onNodeWithText("Delete request").assertDoesNotExist()
        ui.onNodeWithText("Filaments").performClick()
        ui.onNodeWithText("Permission needed").assertIsDisplayed()
        ui.onNodeWithText("Printers").performClick()
        ui.onNodeWithText("Printing").assertDoesNotExist()
        ui.onNodeWithText("Studio MK4S").performClick()
        ui.onNodeWithText("Printer status requires printer:send access.").assertExists()
        ui.onNodeWithText("Refresh").assertDoesNotExist()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Maintenance").performClick()
        ui.onNodeWithText("Clean the fans").performClick()
        ui.onNodeWithText("Turn the printer off.").assertExists()
        ui.onNodeWithText("Record as done").assertDoesNotExist()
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

    /** A server from before references, printers and the failed status rejects all of them. */
    private class EarlierServer(private val workshop: Api) : Api by workshop {
        override suspend fun call(path: String, query: Query, method: String, body: Row?): Row {
            val unknown = listOf("failed", "reprint")
            check(query["status"].orEmpty().split(",").none { it in unknown }) { "Invalid status" }
            check(query["due"] == null && body?.has("printerId") != true) { "Unknown field" }
            check(path != "queue/requesters" && path != "queue/printers") { "Not found" }
            if (path == "maintenance") throw HttpFailure(404, "Not found")
            if (path == "queue/stats") return row("waiting" to 2, "printing" to 1)
            if (path == "printers")
                return workshop.call(path, query, method, body).also { page ->
                    page.items("data").forEach { printer ->
                        listOf("manufacturer", "model", "kind").forEach(printer::remove)
                    }
                }
            return workshop.call(path, query, method, body)
        }
    }

    /** Loses the connection once, while the second spool is being added. */
    private class DroppedSpool(private val workshop: Api) : Api by workshop {
        val writes = mutableListOf<String>()

        override suspend fun call(path: String, query: Query, method: String, body: Row?): Row {
            if (method != "GET") writes += "$method ${path.substringAfterLast('/')}"
            check(writes.size != 3 || method == "GET") { "Connection lost." }
            return workshop.call(path, query, method, body)
        }
    }

    /** Shows photos but has no way to remove one. */
    private class KeepsPhotos(private val workshop: Api) : Api by workshop {
        override suspend fun allows(method: String, path: String) = false
    }

    private fun showPhotos(vararg scopes: String) {
        ui.setContent {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val session = remember {
                val api = KeepsPhotos(Workshop(context))
                val me = row(
                    "user" to row("name" to "Sample"),
                    "token" to row("scopes" to JSONArray(scopes.toList())),
                )
                Bench(api, me, scope, Tracker(context, api)) {}
            }
            MaterialTheme { session.Dashboard() }
        }
        ui.onNodeWithText("Prints").performClick()
        val card = "Photo 1 of 1, Planetary gear"
        ui.waitUntil(5_000) {
            ui.onAllNodesWithContentDescription(card).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithContentDescription(card).performScrollTo().performClick()
        ui.onNodeWithContentDescription("Photo 1 of 1").performTouchInput { longClick() }
    }

    @Test
    fun aServerThatCannotRemovePhotosSaysSo() {
        showPhotos("print:read", "print:write")
        ui.onNodeWithText("Remove photo", substring = true).assertIsNotEnabled()
        ui.onNodeWithText("can’t remove photos yet", substring = true).assertExists()
    }

    @Test
    fun readOnlyAccountSeesPhotosWithoutWaysToChangeThem() {
        showPhotos("print:read")
        ui.onNodeWithText("Remove photo").assertDoesNotExist()
        ui.onNodeWithContentDescription("Add photos").assertDoesNotExist()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Add photos to Planetary gear").assertDoesNotExist()
    }

    @Test
    fun retryingAfterASpoolFailsAddsOnlyWhatIsMissing() {
        lateinit var api: DroppedSpool
        ui.setContent {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val session = remember {
                api = DroppedSpool(Workshop(context))
                val me = row(
                    "user" to row("name" to "Sample"),
                    "token" to
                        row("scopes" to JSONArray(listOf("filament:read", "filament:write"))),
                )
                Bench(api, me, scope, Tracker(context, api)) {}
            }
            MaterialTheme { session.Dashboard() }
        }
        fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))
        ui.onNodeWithText("Filaments").performClick()
        ui.onNodeWithText("Add filament").performClick()
        ui.onNodeWithText("Enter manually").performClick()
        field("Name").performTextInput("Test filament")
        field("Material (PLA, PETG…)").performTextInput("PLA")
        repeat(2) {
            ui.onNodeWithContentDescription("More spools").performScrollTo().performClick()
        }
        ui.onNodeWithText("Save filament").performScrollTo().performClick()
        ui.onNodeWithText("spool 2 of 3 wasn’t added", substring = true).assertIsDisplayed()
        ui.onNodeWithText("OK").performClick()
        ui.onNode(hasText("Grams left on spool 1") and isNotEnabled()).assertExists()
        ui.onNodeWithText("Save filament").performScrollTo().performClick()
        ui.onNodeWithText("PLA · 3 spools").assertIsDisplayed()
        ui.onAllNodesWithText("Test filament").assertCountEquals(1)
        org.junit.Assert.assertEquals(
            listOf("POST filaments") + List(2) { "POST spools" },
            api.writes.take(3),
        )
        org.junit.Assert.assertTrue(api.writes[3].startsWith("PATCH "))
        org.junit.Assert.assertEquals(List(2) { "POST spools" }, api.writes.drop(4))
    }

    @Test
    fun printersOnAnEarlierServerStillShowTheirStatus() {
        ui.setContent {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val session = remember {
                val api = EarlierServer(Workshop(context))
                val me = row(
                    "user" to row("name" to "Sample"),
                    "token" to row("scopes" to JSONArray(listOf("printer:read", "printer:send"))),
                )
                Bench(api, me, scope, Tracker(context, api)) {}
            }
            MaterialTheme { session.Dashboard() }
        }
        ui.onNodeWithText("Printers").performClick()
        ui.onNodeWithText("Maintenance").assertDoesNotExist()
        ui.onNodeWithText("Voron 2.4").performClick()
        ui.onNodeWithText("Ready").assertExists()
        ui.onNodeWithText("Model").assertDoesNotExist()
        ui.onNodeWithText("Maintenance").assertDoesNotExist()
    }

    @Test
    fun queueStillWorksOnAnEarlierServer() {
        ui.setContent {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val session = remember {
                val api = EarlierServer(Workshop(context))
                val me = row(
                    "user" to row("name" to "Sample"),
                    "token" to row("scopes" to JSONArray(listOf("queue:read", "queue:write"))),
                )
                Bench(api, me, scope, Tracker(context, api)) {}
            }
            MaterialTheme { session.Dashboard() }
        }
        ui.onNodeWithText("Queue").performClick()
        ui.onNodeWithText("Overdue").assertDoesNotExist()
        ui.onNodeWithText("Planetary gear").performClick()
        ui.onNodeWithText("Not assigned").assertDoesNotExist()
        ui.onNodeWithText("Pending").performScrollTo().performClick()
        ui.onNodeWithText("Re-print").assertDoesNotExist()
        ui.onNodeWithText("Printed").performClick()
        ui.onNodeWithText("Save request").performScrollTo().performClick()
        ui.onNodeWithText("Closed").performClick()
        ui.onNodeWithText("Planetary gear").assertIsDisplayed()
    }
}
