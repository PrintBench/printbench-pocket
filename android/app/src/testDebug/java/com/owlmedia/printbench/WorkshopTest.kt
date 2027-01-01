package com.owlmedia.printbench

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WorkshopTest {
    private val api = Workshop(ApplicationProvider.getApplicationContext())

    @Test
    fun repeatCopiesSetupWithoutReusingStockOrOutcome() {
        val run = row("status" to "failed", "notes" to "Problem", "rating" to 2,
            "printerName" to "Studio MK4S", "file" to row("id" to "part"),
            "durationMinutes" to 21, "filamentUsed" to 10,
            "filamentUsage" to org.json.JSONArray().put(row("spoolId" to "s0", "grams" to 10)),
            "settings" to row("supports" to false, "material" to "PLA", "nozzleMm" to 0.4))
        val repeat = printData(null, "Vase", repeatSetup(run), null)
        assertEquals("success", repeat.str("status"))
        assertEquals("part", repeat.str("fileId"))
        assertEquals("Studio MK4S", repeat.str("printerName"))
        assertFalse(repeat.getJSONObject("settings").getBoolean("supports"))
        assertEquals(0.4, repeat.getJSONObject("settings").getDouble("nozzleMm"), 0.0)
        assertEquals(setOf("status", "fileId", "printerName", "settings", "modelPublicId"),
            repeat.keys().asSequence().toSet())
    }

    @Test
    fun quickSearchDistinguishesModelsFromGroups() = runBlocking {
        for ((term, kind) in mapOf("helix" to "model", "rowan" to "creator",
            "weekend" to "collection", "petg" to "tag")) {
            val hit = api.call("search/quick", mapOf("q" to term)).items("data").single()
            assertEquals(kind, hit.str("kind"))
            if (kind == "model") assertEquals("Vase", hit.str("publicId"))
            else assertTrue(hit.isNull("publicId"))
        }
    }

    @Test
    fun spoolThresholdUsageAndArchiveKeepHistory() = runBlocking {
        val path = "spools/s0"
        val initial = api.call("$path/history")
        val spool = initial.getJSONObject("spool")
        val usage = initial.items("prints").single()
        assertEquals("Helix vase", usage.getJSONObject("model").name)
        assertEquals("in_progress", usage.str("status"))
        assertEquals(24, usage.getInt("grams"))
        val data = spoolDetails(spool, "21,50", "186", spool.str("remaining"))
        assertEquals(21.5, data.getDouble("purchaseCost"), 0.0)
        assertEquals(186, data.getInt("emptyWeight"))
        assertFalse(data.has("remaining"))
        assertTrue(runCatching { spoolDetails(spool, "-1", "", "10") }.isFailure)
        assertTrue(runCatching { spoolDetails(spool, "", "NaN", "10") }.isFailure)
        assertTrue(runCatching { spoolDetails(spool, "", "", "") }.isFailure)
        api.call(path, method = "PATCH", body = data)
        assertTrue(api.call("$path/history").getJSONObject("spool").getBoolean("lowStock"))
        api.call(path, method = "DELETE")
        assertTrue(api.call("filaments/f0/spools").items("data").isEmpty())
        assertEquals(0, api.call("filaments").items("data").first { it.id == "f0" }.getInt("remaining"))
        assertEquals(usage.id, api.call("$path/history").items("prints").single().id)
    }

    @Test
    fun printerHistoryFollowsAssignmentsAndOutcome() = runBlocking {
        val filter = mapOf("printerId" to "p1", "status" to "failed")
        assertEquals("r3", api.call("prints", filter).items("data").single().id)
        api.call("prints/r3", method = "PATCH", body = row("printerName" to "Studio MK4S"))
        assertTrue(api.call("prints", filter).items("data").isEmpty())
        assertEquals("r3", api.call("prints", filter + ("printerId" to "p0")).items("data").single().id)
    }

    @Test
    fun changingSpoolDetailsDoesNotRecordAMeasurement() = runBlocking {
        val before = api.call("spools/s0/history")
        val changes = before.items("changes").size
        val remaining = before.getJSONObject("spool").getDouble("remaining")
        api.call("spools/s0", method = "PATCH",
            body = row("label" to "Blue", "location" to "Dry box", "notes" to "Opened today"))
        val after = api.call("spools/s0/history")
        val spool = after.getJSONObject("spool")
        assertEquals("Blue", spool.str("label"))
        assertEquals("Dry box", spool.str("location"))
        assertEquals("Opened today", spool.str("notes"))
        assertEquals(remaining, spool.getDouble("remaining"), 0.0)
        assertEquals(changes, after.items("changes").size)
        api.call("spools/s0", method = "PATCH", body = row("location" to null))
        assertTrue(api.call("spools/s0/history").getJSONObject("spool").isNull("location"))
    }

    @Test
    fun printTotalsAndFiltersRespectModelAndSettledOutcomes() = runBlocking {
        val totals = api.call("prints/stats")
        assertEquals(5, totals.getInt("total"))
        assertEquals(2.0 / 3, totals.getDouble("successRate"), 0.0001)
        assertEquals(250, totals.getInt("totalFilament"))
        assertEquals(435, totals.getInt("totalDurationMinutes"))
        val model = mapOf("modelPublicId" to "Vase")
        assertEquals(1, api.call("prints/stats", model).getInt("total"))
        assertTrue(api.call("prints/stats", model).isNull("successRate"))
        assertTrue(api.call("prints", model + ("status" to "failed")).items("data").isEmpty())
        assertEquals("r0", api.call("prints", model).items("data").single().id)
        api.call("prints/r0", method = "PATCH", body = row("status" to "failed"))
        assertEquals(0.0, api.call("prints/stats", model).getDouble("successRate"), 0.0)
        assertEquals(2, api.call("prints", mapOf("status" to "failed")).items("data").size)
    }

    @Test
    fun membershipChangesAreIdempotentAndLeaveOtherCollectionsAlone() = runBlocking {
        val path = "models/Vase/collections/Gift ideas"
        repeat(2) { api.call(path, method = "PUT") }
        assertEquals(2, api.call("models/Vase").items("collections").size)
        repeat(2) { api.call(path, method = "DELETE") }
        val model = api.call("models/Vase")
        assertEquals("Weekend projects", model.items("collections").single().name)
        assertTrue(model.items("files").isNotEmpty())
    }

    @Test
    fun collectionAndTransferStayLinked() = runBlocking {
        api.call("models/Vase/collections/Gift ideas", method = "PUT")
        api.call(
            "models/Vase/move",
            method = "POST",
            body = row("destinationLibraryId" to "Workshop"),
        )
        val models = api.call("models", mapOf("collectionId" to "Gift ideas")).items("data")
        assertEquals("Workshop", models.first { it.id == "Vase" }.str("libraryName"))
        assertFalse(validLink("https://user@example.org"))
        val job =
            api.call(
                "imports",
                method = "POST",
                body = row("url" to "https://www.thingiverse.com/thing:123", "libraryId" to "Home"),
            )
        assertEquals("complete", api.call("imports/${job.id}").str("state"))
    }

    @Test
    fun modelBrowseUsesWebNameOrderAfterAnEdit() = runBlocking {
        api.call("models/Vase", method = "PATCH", body = row("name" to "Aardvark"))
        val models = api.call("models").items("data")
        assertEquals("Vase", models.first().id)
        assertEquals(models.map { it.name }.sorted(), models.map { it.name })
    }

    @Test
    fun completingRequestOnlyLogsOnePrint() = runBlocking {
        repeat(2) { api.call("queue/q0", method = "PATCH", body = row("status" to "done")) }
        assertEquals(6, api.call("prints").items("data").size)
        assertTrue(finished("queue/q0", "done"))
        assertFalse(finished("prints/r0", "in_progress"))
        api.call("queue/q0", method = "DELETE")
        assertFalse(api.call("queue").items("data").any { it.id == "q0" })
    }

    @Test
    fun failingRequestLogsAFailedPrintAndStaysOpen() = runBlocking {
        val before = api.queueSupport().stats
        api.call("queue/q0", method = "PATCH", body = row("status" to "failed"))
        assertEquals("failed", api.call("prints").items("data").first().str("status"))
        val after = api.queueSupport().stats
        assertEquals(before.getInt("open"), after.getInt("open"))
        assertEquals(before.getInt("printing") - 1, after.getInt("printing"))
    }

    @Test
    fun dueDatesAreReadAndSentAsADayHere() {
        val zone = java.util.TimeZone.getDefault()
        try {
            for (id in listOf("America/Los_Angeles", "Pacific/Auckland")) {
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(id))
                val day = java.time.LocalDate.of(2026, 8, 14)
                assertEquals(day, row("dueAt" to day.endOfDay()).dueDate())
            }
        } finally {
            java.util.TimeZone.setDefault(zone)
        }
    }

    @Test
    fun measurementAndDeductionSurviveArchiving() = runBlocking {
        val pla = api.call("filament-catalog").items("data").first()
        assertEquals("215", pla.suggestion("Print"))
        api.call("spools/s0/measurements", method = "POST", body = row("remaining" to 200))
        val data = printData(null, "Vase", mapOf("durationMinutes" to "10"), listOf(row("spoolId" to "s0", "grams" to "75.5")))
        assertFalse(data.has("filamentUsed"))
        api.call("prints", method = "POST", body = data)
        val history = api.call("spools/s0/history")
        assertEquals(124.5, history.getJSONObject("spool").getDouble("remaining"), 0.001)
        assertEquals("Print logged", history.items("changes").first().str("reason"))
        api.call("filaments/f0", method = "DELETE")
        assertFalse(api.call("filaments").items("data").any { it.id == "f0" })
        assertEquals(
            75.5,
            api.call("prints").items("data").first().getDouble("filamentUsed"),
            0.001,
        )
    }

    @Test
    fun printSettingsAndStockSurviveNotesAndOutcomeEdits() = runBlocking {
        suspend fun stock(id: String) =
            api.call("spools/$id/history").getJSONObject("spool").getDouble("remaining")
        val before = stock("s0")
        val other = stock("s1")
        val data = printData(null, "Vase", mapOf(
            "status" to "in_progress", "rating" to "4", "material" to "PLA",
            "supports" to "false", "layerHeightMm" to "0.2", "wallCount" to "3",
            "startedAt" to "2026-01-02T12:00:00Z", "finishedAt" to "2026-01-02T12:48:00Z"
        ), listOf(row("spoolId" to "s0", "grams" to "10"), row("spoolId" to "s1", "grams" to "20")))
        assertEquals(48, data.getInt("durationMinutes"))
        assertEquals(false, data.getJSONObject("settings").get("supports"))
        api.call("prints", method = "POST", body = data)
        assertEquals(before, stock("s0"), 0.001)
        val run = api.call("prints").items("data").first()
        val path = "prints/${run.id}"
        api.call(path, method = "PATCH", body = printData(run, null, mapOf("status" to "failed"), null))
        val patch = printData(run, null, mapOf("notes" to "Smooth walls"), null)
        assertEquals(1, patch.length())
        api.call(path, method = "PATCH", body = patch)
        assertEquals(before - 10, stock("s0"), 0.001)
        assertEquals(other - 20, stock("s1"), 0.001)
        val saved = api.call(path)
        assertEquals("Smooth walls", saved.str("notes"))
        assertEquals(4, saved.getInt("rating"))
        assertEquals("PLA", saved.getJSONObject("settings").str("material"))
        assertTrue(printData(saved, null, mapOf("rating" to ""), null).get("rating") == Row.NULL)
        api.call(path, method = "PATCH", body = printData(saved, null, emptyMap(), emptyList()))
        assertEquals(before, stock("s0"), 0.001)
        assertEquals(other, stock("s1"), 0.001)
    }

    @Test
    fun deletingTrackedRequestClearsNotification() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val tracker = Tracker(context, api)
        val target = Target("queue/q0", "Helix vase")
        tracker.refresh(target, starting = true)
        assertEquals(target, Tracker(context, api).target)
        val bench = Bench(api, demoSession(context).second, this, tracker) {}
        bench.write(target.path, method = "DELETE")
        assertNull(tracker.target)
        assertNull(Tracker(context, api).target)
    }

    @Test
    fun trackedPrinterStateIsCapitalised() {
        assertEquals("Idle", row("online" to true, "state" to "idle").probe())
        assertEquals("Offline", row("online" to false, "state" to "idle").probe())
    }
}
