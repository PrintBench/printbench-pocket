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
