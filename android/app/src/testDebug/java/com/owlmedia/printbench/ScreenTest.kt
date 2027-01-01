package com.owlmedia.printbench

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import java.io.File
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @After
    fun discardWorkshop() = resetDemoWorkshop()

    private fun tap(text: String) = ui.onAllNodesWithText(text).onFirst().performClick()

    private fun back() = ui.onNodeWithContentDescription("Back").performClick()

    private fun waitForThumbnails() {
        // The image is decoded on Dispatchers.IO, outside Compose's idle tracking.
        ui.waitUntil(timeoutMillis = 5_000) {
            ui.onAllNodesWithTag("thumbnail-placeholder", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        }
    }

    private fun screenshot(name: String) {
        ui.waitForIdle()
        val dest = File("build/screenshots/$name.png")
        dest.parentFile!!.mkdirs()
        val image =
            ui.runOnIdle {
                val view = ui.activity.window.decorView
                Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
                    view.draw(Canvas(it))
                }
            }
        dest.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test
    fun quickSearchOpensCreatorAndKeepsFullSearch() {
        tap("Models")
        ui.onNode(hasSetTextAction()).performTextInput("Rowan")
        ui.mainClock.advanceTimeBy(400)
        tap("Rowan Lee")
        ui.onNodeWithText("Helix vase").assertExists()
        ui.onNodeWithText("Planetary gear").assertDoesNotExist()
        back()
        ui.onNode(hasSetTextAction()).performTextReplacement("Helix")
        ui.mainClock.advanceTimeBy(400)
        tap("Search all models")
        tap("Helix vase")
        ui.onNodeWithText("Add to queue").assertExists()
        back()
        tap("Demo")
        tap("Workshop dashboard")
        ui.onNodeWithText("Workshop").assertIsDisplayed()
    }

    @Test
    fun dashboardLinksToDraftsAndStock() {
        ui.onNodeWithText("Workshop").assertExists()
        screenshot("workshop")
        ui.onNodeWithText("OVERDUE REQUESTS").assertExists()
        ui.onNodeWithText("MAINTENANCE").assertExists()
        ui.onNodeWithText("Marigold · 01").performScrollTo().performClick()
        ui.onNodeWithText("Planetary gear").performScrollTo().assertExists()
        ui.onNodeWithText("Archive spool").performScrollTo().performClick()
        tap("Cancel")
        back()
        ui.onNodeWithText("Helix vase").performScrollTo().performClick()
        ui.onNodeWithText("Queue again").performScrollTo().performClick()
        ui.onNode(hasSetTextAction() and hasText("Title")).assertTextContains("Helix vase")
        back()
        ui.onNodeWithText("Log another print").performScrollTo().performClick()
        ui.onNode(hasSetTextAction() and hasText("Printer")).assertTextContains("Studio MK4S")
        ui.onNodeWithText("Success").assertExists()
        back()
        back()
        tap("Printers")
        tap("Studio MK4S")
        tap("Print history")
        ui.onNodeWithText("Helix vase").assertExists()
        ui.onNodeWithText("Planetary gear").assertDoesNotExist()
        ui.onNodeWithText("67% success rate").assertDoesNotExist()
    }

    @Test
    fun appearanceSurvivesRecreationAndCanReturnToSystem() {
        tap("Demo")
        ui.onNodeWithText("System").assertIsSelected()
        for (mode in listOf("Dark", "Light")) {
            tap(mode)
            ui.onNodeWithText(mode).assertIsSelected()
            ui.activityRule.scenario.recreate()
            tap("Demo")
            ui.onNodeWithText(mode).assertIsSelected()
        }
        tap("System")
        ui.onNodeWithText("System").assertIsSelected()
    }

    @Test
    fun appLockRequiresADeviceCredential() {
        tap("Demo")
        val toggle = ui.onNodeWithContentDescription("App lock")
        toggle.assertIsOff().performClick()
        ui.onNodeWithText("Set a screen lock", substring = true).assertExists()
        toggle.assertIsOff()
    }

    @Test
    fun modelHistoryFiltersAndCollectionRemovalCanBeCancelled() {
        tap("Models")
        tap("Helix vase")
        ui.onNodeWithText("Print history").performScrollTo().performClick()
        ui.onNodeWithText("1 print").assertExists()
        ui.onNodeWithText("In progress").assertExists()
        tap("All prints")
        tap("Failed")
        ui.onNodeWithText("Nothing here yet").assertExists()
        back()
        ui.onNodeWithContentDescription("More actions").performScrollTo().performClick()
        tap("Manage collections")
        tap("Weekend projects  ✓")
        tap("Cancel")
        tap("Weekend projects  ✓")
        tap("Remove")
        ui.onNodeWithText("None").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Helix vase").assertExists()
    }

    @Test
    fun printNotesAndPhotoPickerAreAvailableFromHistory() {
        tap("Prints")
        tap("In progress")
        ui.onNodeWithText("Print notes").performTextInput("Clean edges")
        ui.onNodeWithText("Print photos").performScrollTo().performClick()
        ui.onNodeWithText("Choose photo").assertIsDisplayed()
        back()
        ui.onNodeWithText("Slicer settings").performScrollTo().performClick()
        ui.onNodeWithText("Profile").performScrollTo().performTextInput("Fine")
        ui.onNodeWithText("Save print").performScrollTo().performClick()
        tap("In progress")
        ui.onNodeWithText("Clean edges").assertExists()
        ui.onNodeWithText("Slicer settings").performScrollTo().performClick()
        ui.onNodeWithText("Fine").assertExists()
    }

    @Test
    fun workshopNavigationAndCancelDeletion() {
        tap("Models")
        ui.onNodeWithText("Helix vase").assertIsDisplayed()
        waitForThumbnails()
        screenshot("models")
        tap("Helix vase")
        ui.onNodeWithText("Add to queue").assertExists()
        waitForThumbnails()
        screenshot("model-details")
        ui.onNodeWithText("Rowan Lee").performScrollTo().performClick()
        ui.onNodeWithText("Planetary gear").assertDoesNotExist()
        ui.onNodeWithText("Helix vase").assertIsDisplayed()
        back()
        back()
        tap("Queue")
        screenshot("queue")
        tap("Closed")
        ui.onNodeWithText("Pleated shade").assertIsDisplayed()
        tap("Open")
        tap("Helix vase")
        ui.onNodeWithText("Delete request").performScrollTo().performClick()
        tap("Cancel")
        back()
        ui.onNodeWithText("Helix vase").assertIsDisplayed()
        tap("Filaments")
        screenshot("filaments")
        tap("Lagoon")
        tap("Lagoon · 01")
        ui.onNodeWithText("Record measurement").assertExists()
        tap("Prints")
        screenshot("prints")
        ui.onNodeWithText("In progress").assertExists()
        tap("Printers")
        ui.onNodeWithText("Printing").assertIsDisplayed()
        ui.onNodeWithText("Offline").assertIsDisplayed()
        ui.onAllNodesWithText("Reference").assertCountEquals(2)
        screenshot("printers")
        tap("Studio MK4S")
        ui.onNodeWithText("Printing").assertExists()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-night-xhdpi")
    fun modelShortcutsKeepTheSelectionAndManagementActions() {
        tap("Models")
        tap("Helix vase")
        ui.onNodeWithContentDescription("Unlike").assertIsDisplayed()
        ui.onNodeWithContentDescription("More actions").performScrollTo().performClick()
        tap("Edit model")
        ui.onNode(hasSetTextAction() and hasText("Helix vase")).assertExists()
        back()
        ui.onNodeWithText("Add to queue").performScrollTo().performClick()
        ui.onNode(hasSetTextAction() and hasText("Title")).assertTextContains("Helix vase")
    }

    @Test
    fun spoolEditsReachTheInventoryAndHistory() {
        tap("Filaments")
        tap("Lagoon")
        tap("Lagoon · 01")
        tap("Edit spool")
        ui.onNode(hasSetTextAction() and hasText("Spool label")).performTextReplacement("Sky")
        ui.onNode(hasSetTextAction() and hasText("Location")).performTextReplacement("Dry box")
        ui.onNode(hasSetTextAction() and hasText("Notes")).performTextInput("Opened today")
        ui.onNodeWithText("Save spool").performScrollTo().performClick()
        ui.onNodeWithText("Dry box").assertExists()
        tap("Sky")
        ui.onNodeWithText("Opened today").assertExists()
    }

    @Test
    fun filamentCanBeAddedEditedAndArchived() {
        val name = hasSetTextAction() and hasText("Name")
        val material = hasSetTextAction() and hasText("Material (PLA, PETG…)")
        tap("Filaments")
        ui.onNodeWithContentDescription("Add filament").performClick()
        tap("Enter manually")
        ui.onNode(name).performTextInput("Test filament")
        ui.onNode(material).performTextInput("PLA")
        ui.onNodeWithText("Save filament").performScrollTo().performClick()
        tap("Test filament")
        ui.onNodeWithContentDescription("Filament actions").performClick()
        tap("Edit filament")
        ui.onNode(name).performTextReplacement("Renamed filament")
        ui.onNodeWithText("Save filament").performScrollTo().performClick()
        tap("Renamed filament")
        ui.onNodeWithContentDescription("Filament actions").performClick()
        tap("Delete filament")
        tap("Cancel")
        ui.onNodeWithText("Renamed filament").assertIsDisplayed()
        ui.onNodeWithContentDescription("Filament actions").performClick()
        tap("Delete filament")
        tap("Delete")
        ui.onNodeWithText("Renamed filament").assertDoesNotExist()
    }

    @Test
    fun filamentCanBeAddedWithItsSpools() {
        fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))
        tap("Filaments")
        ui.onNodeWithContentDescription("Add filament").performClick()
        tap("From catalogue")
        tap("Galaxy Black")
        ui.onNodeWithContentDescription("More spools").performScrollTo().performClick()
        field("Grams left on spool 2").performScrollTo().performTextInput("lots")
        ui.onNodeWithText("Save filament").performScrollTo().assertIsNotEnabled()
        field("Grams left on spool 2").performScrollTo().performTextReplacement("250.5")
        field("Location").performScrollTo().performTextInput("Shelf A")
        ui.onNodeWithText("Save filament").performScrollTo().performClick()
        ui.onNodeWithText("Prusament · PLA · 2 spools").assertIsDisplayed()
        ui.onNodeWithText("1250.5 g").assertIsDisplayed()
        tap("Prusament Galaxy PLA Galaxy Black")
        ui.onNodeWithText("1000 of 1000 g").assertIsDisplayed()
        ui.onNodeWithText("250.5 of 1000 g").assertIsDisplayed()
        ui.onAllNodesWithText("Shelf A").assertCountEquals(2)
        ui.onNodeWithContentDescription("Add spool").performClick()
        field("Grams left on the spool").performTextInput("80")
        ui.onNodeWithText("Add spool").performClick()
        ui.onNodeWithText("80 of 1000 g").assertIsDisplayed()
    }

    @Test
    fun scanningABarcodeAddsRollsAndRemembersNewOnes() {
        fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))
        fun press(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
        fun look(code: String) {
            field("Number or label code").performScrollTo().performTextReplacement(code)
            press("Look up")
        }
        tap("Filaments")
        screenshot("filaments-scan-button")
        ui.onNodeWithContentDescription("Scan").performClick()
        // Known from the last roll, whose details are filled in.
        look("5901234123457")
        ui.onNodeWithText("Lagoon").assertIsDisplayed()
        field("Cost of each (optional)").assertTextContains("24.5")
        field("Location").assertTextContains("Dry box 1")
        ui.onNodeWithContentDescription("More spools").performScrollTo().performClick()
        screenshot("scan-add-rolls")
        press("Add 2 rolls")
        ui.onNodeWithText("Saved to your filaments").assertIsDisplayed()
        // Known from the catalogue, by the 13-digit form a camera reads.
        look("0198973776067")
        ui.onNodeWithText("From the catalogue. It will be added to your filaments.").assertExists()
        press("Add 1 roll")
        // The same barcode on two colours.
        look("4006381333931")
        tap("Polymaker Orange")
        press("Add 1 roll")
        // Known to nobody, until it is saved once.
        look("96385074")
        screenshot("scan-unknown")
        press("Choose a filament I have")
        tap("Sage")
        press("Add 1 roll")
        look("96385074")
        ui.onNodeWithText("Sage").assertIsDisplayed()
        back()
        ui.onNodeWithText("Scan again").assertIsDisplayed()
        look("12345670")
        press("Enter it manually")
        field("Name").performTextInput("Mystery")
        field("Material (PLA, PETG…)").performTextInput("PLA")
        press("Save filament")
        ui.onNodeWithText("Saved to your filaments").assertIsDisplayed()
        look("12345670")
        ui.onNodeWithText("Mystery").assertIsDisplayed()
        back()
        back()
        ui.onNodeWithText("PLA · 1 spool").assertExists()
        ui.onNodeWithText("Polymaker Orange").assertExists()
        ui.onNodeWithText("Prusament · PLA · 1 spool").assertExists()
        ui.onNode(hasScrollAction()).performScrollToNode(hasText("Lagoon"))
        ui.onNodeWithText("Prusament · PLA · 3 spools").assertExists()
    }

    @Test
    fun scanningALabelPutsItOnARollAndOpensItAfterThat() {
        fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))
        fun press(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
        fun look(code: String) {
            field("Number or label code").performScrollTo().performTextReplacement(code)
            press("Look up")
        }
        tap("Filaments")
        ui.onNodeWithContentDescription("Scan").performClick()
        // Two new rolls, then a label for each. One that is in use is refused.
        look("5901234123457")
        ui.onNodeWithContentDescription("More spools").performScrollTo().performClick()
        press("Add 2 rolls")
        press("Put labels on them")
        ui.onNodeWithText("2 rolls to go").assertIsDisplayed()
        screenshot("scan-labelling")
        look("https://bench.example.org/s/P0CKT2S")
        ui.onNodeWithText("That label is already on Marigold · 01. Scan one that hasn’t been used.")
            .assertIsDisplayed()
        tap("OK")
        look("NEWR010")
        ui.onNodeWithText("Last one").assertIsDisplayed()
        look("NEWR02Y")
        ui.onNodeWithText("Last one").assertDoesNotExist()

        // The label first, then the box it belongs to.
        look("NEWR03W")
        screenshot("scan-new-label")
        press("Scan its box")
        ui.onNodeWithText("Label NEWR03W goes on the next roll").assertIsDisplayed()
        look("198973776067")
        ui.onNodeWithText("NEWR03W").assertExists()
        ui.onNodeWithContentDescription("More spools").performScrollTo().assertIsNotEnabled()
        press("Add 1 roll")
        ui.onNodeWithText("Put a label on it").assertDoesNotExist()

        // A label on a spool there already, which is then a scan away.
        look("BBBBBBB")
        press("Put it on a spool I have")
        tap("Sage")
        tap("Sage · 01")
        tap("Use this label")
        ui.onNodeWithText("Label BBBBBBB is on Sage · 01").assertIsDisplayed()
        look("bbbbbbb")
        ui.onNodeWithText("870 g").assertExists()
        press("Move here").let { ui.onNodeWithText("Move here").assertIsNotEnabled() }
        field("New location").performScrollTo().performTextInput("Shelf B")
        press("Move here")
        ui.onNodeWithText("Shelf B").assertExists()
        back()

        // The next roll is offered the same place, and weighed on its spool.
        look("P0CKT1V")
        field("New location").performScrollTo().assertTextContains("Shelf B")
        press("Weight includes the spool")
        field("Scale reading (g)").performScrollTo().performTextInput("100")
        ui.onNodeWithText("Record measurement").performScrollTo().assertIsNotEnabled()
        field("Scale reading (g)").performScrollTo().performTextReplacement("693")
        ui.onNodeWithText("500 g of filament").assertExists()
        screenshot("scan-spool")
        press("Record measurement")
        ui.onNodeWithText("500 g").assertExists()
    }

    @Test
    fun printLogCanPickItsSpoolByLabel() {
        fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))
        ui.onNodeWithText("Helix vase").performScrollTo().performClick()
        ui.onNodeWithText("Log another print").performScrollTo().performClick()
        ui.onNodeWithText("Add spool").performScrollTo().performClick()
        tap("Scan a label")
        field("Number or label code").performScrollTo().performTextInput("NEWR010")
        ui.onNodeWithText("Look up").performScrollTo().performClick()
        ui.onNodeWithText("That isn’t the label of a spool", substring = true).assertIsDisplayed()
        tap("OK")
        field("Number or label code").performScrollTo().performTextReplacement("P0CKT3Q")
        ui.onNodeWithText("Look up").performScrollTo().performClick()
        field("Sage · Sage · 01 (g)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun filamentWithoutSpoolsSaysSoInsteadOfZeroGrams() {
        fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))
        tap("Filaments")
        ui.onNodeWithContentDescription("Add filament").performClick()
        tap("Enter manually")
        field("Name").performTextInput("Unopened")
        field("Material (PLA, PETG…)").performTextInput("PLA")
        ui.onNodeWithContentDescription("Fewer spools").performScrollTo().performClick()
        ui.onNodeWithText("Save filament").performScrollTo().performClick()
        ui.onNodeWithText("PLA · No spools").assertIsDisplayed()
        ui.onNodeWithText("0 g").assertDoesNotExist()
    }

    @Test
    fun setupRejectsInsecureServerBeforeTokenEntry() {
        tap("Demo")
        tap("Set up my server")
        // The saved-connection check runs on Dispatchers.IO after setup appears.
        val start = hasText("Get started  →") and isEnabled()
        ui.waitUntil(timeoutMillis = 5_000) {
            ui.onAllNodes(start).fetchSemanticsNodes().size == 1
        }
        ui.onNode(start).assertIsDisplayed()
        screenshot("welcome")
        ui.onNode(start).performClick()
        ui.onNode(hasSetTextAction()).performTextInput("http://example.org")
        tap("Continue  →")
        ui.onNodeWithText("Use HTTPS to protect your API token.").assertExists()
        ui.onNode(hasSetTextAction()).performTextReplacement("https://example.org")
        tap("Continue  →")
        ui.onNodeWithText("Personal API token").assertExists()
    }

    @Test
    fun sendingDefaultsToUploadAndRequiresConfirmation() {
        tap("Models")
        tap("Helix vase")
        ui.onNodeWithText("vase.gcode").performScrollTo().performClick()
        ui.onNode(isToggleable()).assertIsOff()
        tap("Voron 2.4")
        ui.onNodeWithText("Upload only").assertIsDisplayed()
        ui.onNodeWithText("Upload and start print").assertDoesNotExist()
        tap("Cancel")
        ui.onNode(isToggleable()).performClick()
        tap("Voron 2.4")
        ui.onNodeWithText("Upload and start print").assertIsDisplayed()
        tap("Cancel")
        tap("Printers")
        tap("Voron 2.4")
        ui.onNodeWithText("Ready").assertExists()
    }

    @Test
    fun printerWithNoConnectionIsListedButNeverAskedOrSentAFile() {
        tap("Printers")
        ui.onNodeWithText("Creality Ender 3 V3").assertExists()
        tap("Garage Ender")
        ui.onNodeWithText("PrintBench has no connection", substring = true).assertIsDisplayed()
        listOf("PRINTER STATUS", "ACCEPTED FILES", "Start tracking").forEach {
            ui.onNodeWithText(it).assertDoesNotExist()
        }
        tap("Models")
        tap("Helix vase")
        ui.onNodeWithText("vase.gcode").performScrollTo().performClick()
        ui.onNodeWithText("Voron 2.4").assertExists()
        ui.onNodeWithText("Garage Ender").assertDoesNotExist()
    }

    @Test
    fun maintenanceIsNoticedRecordedAndUndone() {
        ui.onNodeWithContentDescription("2 maintenance tasks due", useUnmergedTree = true)
            .assertExists()
        tap("Printers")
        ui.onNodeWithText("2 tasks due on 1 printer").assertIsDisplayed()
        tap("Maintenance")
        ui.onNodeWithText("No prints logged on this printer", substring = true).assertExists()
        ui.onNodeWithText("Studio MK4S").assertExists()
        tap("Clean the fans")
        ui.onNodeWithText("Undo last record").assertDoesNotExist()
        ui.onNodeWithText("Record as done").performClick()
        ui.onNodeWithText("Alex Morgan", substring = true).assertExists()
        back()
        ui.onNodeWithText("Clean the fans").assertDoesNotExist()
        ui.onAllNodesWithText("All tasks").onFirst().performScrollTo().performClick()
        ui.onNodeWithText("Clean the fans").performScrollTo().performClick()
        ui.onNodeWithText("Undo last record").performClick()
        tap("Cancel")
        ui.onNodeWithText("Undo last record").performClick()
        tap("Undo")
        ui.onNodeWithText("Undo last record").assertDoesNotExist()
        ui.onNodeWithContentDescription("2 maintenance tasks due", useUnmergedTree = true)
            .assertExists()
        // The skipped task is neither listed nor counted.
        back()
        ui.onNodeWithText("Replace the hotend silicone sock").assertDoesNotExist()
        back()
        back()
        tap("Voron 2.4")
        ui.onNodeWithText("No schedule").performClick()
        ui.onNodeWithText("No maintenance schedule").assertIsDisplayed()
    }

    @Test
    fun newQueueRequestKeepsItsSelectedModel() {
        tap("Queue")
        ui.onNodeWithContentDescription("New request").performClick()
        ui.onNode(hasSetTextAction() and hasText("Title")).performTextInput("Trial request")
        tap("Choose model")
        tap("Helix vase")
        ui.onNodeWithText("Helix vase").assertIsDisplayed()
        ui.onNodeWithText("Add to queue").performScrollTo().performClick()
        tap("Trial request")
        ui.onNodeWithText("Helix vase").assertIsDisplayed()
    }

    @Test
    fun requestCanBeAssignedToAPrinterAndMarkedFailed() {
        tap("Queue")
        ui.onNodeWithText("PB-003").assertIsDisplayed()
        tap("Ribbed planter")
        ui.onNodeWithText("Not assigned").performScrollTo().performClick()
        tap("Voron 2.4")
        ui.onNodeWithText("Pending").performScrollTo().performClick()
        tap("Failed")
        ui.onNodeWithText("Save request").performScrollTo().performClick()
        ui.onNodeWithText("Failed").assertIsDisplayed()
        ui.onAllNodes(hasText("Voron 2.4", substring = true)).assertCountEquals(2)
    }

    @Test
    fun countsAboveTheQueueFilterIt() {
        tap("Queue")
        ui.onNodeWithContentDescription("Overdue: 1").performClick()
        ui.onNodeWithText("Trefoil knot").assertIsDisplayed()
        ui.onNodeWithText("Ribbed planter").assertDoesNotExist()
        tap("Open")
        ui.onNodeWithText("Ribbed planter").assertIsDisplayed()
    }

    @Test
    fun replacingTheSelectedModelUpdatesTheSuggestedTitle() {
        tap("Queue")
        ui.onNodeWithContentDescription("New request").performClick()
        val title = hasSetTextAction() and hasText("Title")
        tap("Choose model")
        tap("Helix vase")
        ui.onNode(title).assertTextContains("Helix vase")

        tap("Choose model")
        val inPicker = hasAnyAncestor(isDialog())
        ui.onNode(hasSetTextAction() and inPicker).performTextInput("Ribbed")
        ui.waitUntil(timeoutMillis = 5_000) {
            ui.onAllNodes(hasText("Ribbed planter") and inPicker).fetchSemanticsNodes().size == 1 &&
                ui.onAllNodes(hasText("Helix vase") and inPicker).fetchSemanticsNodes().isEmpty()
        }
        tap("Ribbed planter")
        ui.onNode(title).assertTextContains("Ribbed planter")

        tap("Remove model link")
        ui.onNodeWithText("Selected model").assertDoesNotExist()
        ui.onNode(title).assertTextContains("Ribbed planter")
    }

    @Test
    fun swipeCanBeCancelledBeforeDeleting() {
        tap("Queue")
        ui.onNodeWithText("Planetary gear").performTouchInput { swipeLeft() }
        tap("Cancel")
        ui.onNodeWithText("Planetary gear").assertIsDisplayed()
        ui.onNodeWithText("Planetary gear").performTouchInput { swipeLeft() }
        tap("Delete")
        ui.onNodeWithText("Planetary gear").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun narrowModelsToolbarKeepsTitleAndCollectionsVisible() {
        tap("Models")
        ui.onNodeWithText("Demo").assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        ui.onAllNodesWithText("Models").onFirst().assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val title = layouts.single()
        check(!title.isLineEllipsized(0) && title.getLineEnd(0, visibleEnd = true) == "Models".length)
        check(title.getLineRight(0) - title.getLineLeft(0) <= title.size.width + 1f)
        ui.onNodeWithContentDescription("Collections").assertIsDisplayed().performClick()
        ui.onNodeWithText("Weekend projects").assertIsDisplayed()
    }

    @Test
    fun tagsAndCreatorsOpenMatchingModels() {
        tap("Models")
        ui.onNodeWithContentDescription("Collections").performClick()
        tap("Tags")
        tap("PLA")
        ui.onNodeWithText("Helix vase").assertIsDisplayed()
        ui.onNodeWithText("Planetary gear").assertDoesNotExist()
        back()
        back()
        tap("Creators")
        tap("Alex Morgan")
        ui.onNodeWithText("Planetary gear").assertIsDisplayed()
        ui.onNodeWithText("Helix vase").assertDoesNotExist()
    }

    @Test
    fun collectionsOpenFromModelsAndFilterTheGrid() {
        tap("Models")
        ui.onNodeWithContentDescription("Collections").assertIsDisplayed().performClick()
        tap("Weekend projects")
        ui.onNodeWithText("Helix vase").assertIsDisplayed()
        ui.onNodeWithText("Planetary gear").assertDoesNotExist()
        back()
        back()
        ui.onNodeWithText("Planetary gear").assertIsDisplayed()
    }
}
