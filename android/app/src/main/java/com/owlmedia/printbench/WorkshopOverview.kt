package com.owlmedia.printbench

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*

private data class LowSpool(val filament: String, val spool: Row)

// The filament summary doesn't include per-spool thresholds. Bound concurrent reads.
private suspend fun Api.lowSpools(): List<LowSpool> = coroutineScope {
    every("filaments").filter { it.optInt("spoolCount") > 0 }.chunked(4).flatMap { batch ->
        batch.map { filament ->
            async {
                every("filaments/${filament.id}/spools").filter { it.optBoolean("lowStock") }
                    .map { LowSpool(filament.name, it) }
            }
        }.awaitAll().flatten()
    }.sortedBy { it.spool.optDouble("remaining") }
}

@Composable
private fun <T> OverviewSection(
    title: String,
    empty: String,
    refresh: Int,
    load: suspend () -> List<T>,
    content: @Composable (List<T>) -> Unit,
) {
    var entries by remember { mutableStateOf<List<T>?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(refresh) {
        try {
            entries = load()
            failure = null
        } catch (e: Exception) {
            ensureActive()
            failure = e.message ?: "Unable to load"
        }
    }
    Section(title) {
        val rows = entries
        when {
            failure != null -> Caption(failure.orEmpty())
            rows == null -> LinearProgressIndicator()
            rows.isEmpty() -> Caption(empty)
            else -> content(rows)
        }
    }
}

@Composable
fun Bench.WorkshopOverview() = Screen(actions = {
    Glyph(Icons.Outlined.Refresh, "Refresh workshop") { revision++ }
}) {
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose {}
    }
    val refresh = revision + resumes
    Form {
        if (can("print:read")) OverviewSection("Active prints", "No prints in progress", refresh, {
            api.call("prints", mapOf("status" to "in_progress", "limit" to "3")).items("data")
        }) { runs ->
            runs.forEach { run ->
                LinkRow({ open("Print details") { PrintEditor(run) } }) {
                    Heading(run.getJSONObject("model").name)
                    run.str("printerName").optional()?.let { Caption(it) }
                }
            }
            Action("View active prints") { open("Active prints") { Prints(initial = "in_progress") } }
        }
        if (can("queue:read")) OverviewSection("Overdue requests", "Nothing overdue", refresh, {
            val stats = api.call("queue/stats")
            api.device?.widget("Open", stats.str("open").optional())
            check(stats.has("overdue")) { "Update PrintBench to see overdue requests." }
            api.call("queue", mapOf("due" to "overdue", "limit" to "3")).items("data")
        }) { requests ->
            requests.forEach { request ->
                LinkRow({ open("Request") { RequestEditor(request) } }) {
                    Heading(request.str("title"))
                    request.dueDate()?.let { Text(it.toString(), color = critical) }
                }
            }
            Action("View overdue requests") { open("Queue") { Queue("Overdue") } }
        }
        if (can("printer:read")) Section("Maintenance") {
            val scheduled = maintenance.orEmpty().filter { !it.isNull("schedule") }
            val upcoming = scheduled.filter { it.optInt("due") + it.optInt("soon") > 0 }
            when {
                maintenanceFailure != null -> Caption("Maintenance unavailable")
                maintenance == null -> LinearProgressIndicator()
                scheduled.isEmpty() -> Caption("No schedules")
                upcoming.isEmpty() -> Caption("Up to date")
                else -> upcoming.forEach { p ->
                    LinkRow({ open(p.name) { PrinterTasks(p.id) } }) {
                        Heading(p.name)
                        Caption("${p.optInt("due")} due · ${p.optInt("soon")} soon")
                    }
                }
            }
        }
        if (can("filament:read")) OverviewSection("Low stock", "No spools low", refresh, {
            api.lowSpools().also { api.device?.widget("Low stock", it.size.toString()) }
        }) { spools ->
            spools.forEach { (filament, spool) ->
                LinkRow({ open(spool.spoolName) { Spool(spool) } }) {
                    Heading(spool.spoolName)
                    Caption("$filament · ${spool.str("remaining").removeSuffix(".0")} g")
                }
            }
        }
        if (listOf("queue", "filament", "print", "printer").none { can("$it:read") })
            Caption("Open a tab below to browse. Workshop updates need print, queue, printer or filament read access.")
    }
}
