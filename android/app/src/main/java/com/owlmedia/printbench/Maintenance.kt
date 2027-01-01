@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.owlmedia.printbench

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.*

/*
 * What each printer is due, worked out by the server. Pocket shows it and never counts for itself.
 */

private const val NO_SCHEDULE =
    "PrintBench has maintenance schedules for Bambu Lab printers so far, and matches them by make and model. An admin can set a printer’s model on desktop."

private val Row.scheduled
    get() = optJSONObject("schedule") != null

/** Leaves out tasks an admin has said this printer does not need. */
private fun Row.tasks(status: String) =
    items("tasks").filter { !it.optBoolean("skipped") && it.str("status") == status }

fun Row.standing() =
    when {
        !scheduled -> "No schedule"
        optInt("due") > 0 -> "${optInt("due")} due"
        optInt("soon") > 0 -> "${optInt("soon")} coming up"
        else -> "Up to date"
    }

private fun taskStatus(status: String) =
    when (status) {
        "soon" -> "Coming up"
        "ok" -> "Up to date"
        "as-needed" -> "When needed"
        else -> status.pretty()
    }

@Composable
private fun taskTint(status: String) =
    when (status) {
        "due" -> critical
        "soon" -> orange
        "ok" -> green
        else -> muted
    }

/** Each interval reads as a sentence of its own, so the later ones lose their capital. */
private fun Row.taskSummary(): String {
    val often = words("intervals").joinToString(", or ").replace(", or Every", ", or every")
    return listOfNotNull(str("reason").optional(), often.optional() ?: words("triggers").firstOrNull())
        .joinToString(" · ")
}

private fun day(timestamp: String): String? =
    runCatching { OffsetDateTime.parse(timestamp).atZoneSameInstant(ZoneId.systemDefault()) }
        .map { it.toLocalDate() }
        .recoverCatching { LocalDate.parse(timestamp) }
        .getOrNull()
        ?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

private fun String.sentence() = replaceFirstChar { it.uppercase() }

val Bench.maintenanceDue
    get() = maintenance.orEmpty().sumOf { it.optInt("due") }

/** The server lists printers by name, and the sort keeps that order among equals. */
private val Bench.scheduledMaintenance
    get() =
        maintenance
            .orEmpty()
            .filter { it.scheduled }
            .sortedWith(compareBy({ -it.optInt("due") }, { -it.optInt("soon") }))

suspend fun Bench.loadMaintenance() {
    if (!can("printer:read")) return
    val request = ++maintenanceRequest
    try {
        val latest = api.every("maintenance")
        if (request != maintenanceRequest) return
        maintenance = latest
        api.device?.widget("Maintenance due", maintenanceDue.toString())
        maintenanceFailure = null
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        if (request != maintenanceRequest) return
        // A server from before maintenance, or an account that may not see it.
        if ((e as? HttpFailure)?.code in listOf(403, 404, 405)) maintenance = null
        maintenanceFailure = e.message ?: "Unable to load"
    }
}

private suspend fun Bench.recordMaintenance(printer: String, task: String) {
    val body = row("printerId" to printer, "taskIds" to org.json.JSONArray().put(task))
    val updated = api.call("maintenance/records", method = "POST", body = body)
    // Any reading that began before this one is out of date.
    maintenanceRequest++
    maintenance = maintenance?.map { if (it.id == updated.id) updated else it }
}

private suspend fun Bench.undoMaintenance(record: String) {
    api.call("maintenance/records/$record", method = "DELETE")
    loadMaintenance()
}

/** On the Printers tab in the navigation. */
@Composable
fun Bench.MaintenanceCount() {
    val due = maintenanceDue
    if (due > 0) {
        val label = "$due maintenance ${if (due == 1) "task" else "tasks"} due"
        androidx.compose.material3.Badge(
            Modifier.clearAndSetSemantics { contentDescription = label }
        ) {
            Text("$due")
        }
    }
}

/** On the Printers screen, where there is a schedule to follow. */
@Composable
fun Bench.MaintenanceNotice() {
    val printers = scheduledMaintenance
    if (printers.isEmpty()) return
    val due = maintenanceDue
    val soon = printers.sumOf { it.optInt("soon") }
    val detail =
        if (due > 0) {
            val count = printers.count { it.optInt("due") > 0 }
            "$due ${if (due == 1) "task" else "tasks"} due on " +
                "$count ${if (count == 1) "printer" else "printers"}"
        } else if (soon > 0) "Nothing due yet, $soon coming up" else "Up to date"
    Column(Modifier.padding(16.dp, 8.dp)) {
        Group {
            LinkRow({ open("Maintenance") { MaintenanceScreen() } }) {
                Bar {
                    WorkshopIcon(Icons.Outlined.Build, if (due > 0) critical else bench)
                    Column {
                        Heading("Maintenance")
                        Text(
                            detail,
                            color = if (due > 0) MaterialTheme.colorScheme.error else muted,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                        )
                    }
                }
            }
        }
    }
}

/** Maintenance is read for the whole app, so its screens share one way to refresh and to fail. */
@Composable
private fun Bench.MaintenancePage(content: @Composable ColumnScope.() -> Unit) = Screen {
    var loading by remember { mutableStateOf(false) }
    val local = rememberCoroutineScope()
    fun refresh() {
        local.launch {
            loading = true
            try {
                loadMaintenance()
            } finally {
                loading = false
            }
        }
    }
    PullToRefreshBox(loading, ::refresh) {
        Form {
            maintenanceFailure?.let { Retry(it, ::refresh) }
            content()
        }
    }
}

@Composable
private fun Bench.MaintenanceScreen() = MaintenancePage {
    scheduledMaintenance.forEach { printer ->
        val id = printer.id
        val pressing = printer.tasks("due") + printer.tasks("soon")
        val rows =
            pressing.map<Row, @Composable () -> Unit> { { TaskRow(id, it, true) } } +
                {
                    LinkRow({ open(printer.name) { PrinterTasks(id) } }) {
                        Info("All tasks", if (printer.optInt("due") > 0) "" else printer.standing())
                    }
                }
        Group(printer.name, *rows.drop(1).toTypedArray(), first = rows.first())
        if (printer.optBoolean("usageUnknown")) UsageUnknown()
    }
    val others = maintenance.orEmpty().filterNot { it.scheduled }
    if (others.isNotEmpty()) {
        Section("Without a schedule") {
            others.forEach {
                Column {
                    Text(it.name)
                    Caption(it.make)
                }
            }
        }
        Caption(NO_SCHEDULE)
    }
}

/** One printer's tasks, by how pressing they are. */
@Composable
fun Bench.PrinterTasks(id: String) = MaintenancePage {
    val printer = maintenance?.find { it.id == id } ?: return@MaintenancePage
    val schedule = printer.optJSONObject("schedule")
    if (schedule == null) {
        Heading("No maintenance schedule")
        Caption(NO_SCHEDULE)
        return@MaintenancePage
    }
    if (printer.optBoolean("usageUnknown")) UsageUnknown()
    listOf("due", "soon", "ok", "as-needed").forEach { status ->
        val rows =
            printer.tasks(status).map<Row, @Composable () -> Unit> { { TaskRow(id, it, false) } }
        if (rows.isNotEmpty())
            Group(taskStatus(status), *rows.drop(1).toTypedArray(), first = rows.first())
    }
    WebLink("${schedule.str("publisher")}’s maintenance guide", schedule.str("sourceUrl"))
    schedule.words("notes").forEach { Caption(it) }
    day(printer.str("since"))?.let { Caption("Tasks never recorded are counted from $it.") }
}

@Composable
private fun Bench.TaskRow(printer: String, task: Row, badge: Boolean) {
    val title = maintenance?.find { it.id == printer }?.name ?: "Maintenance"
    LinkRow({ open(title) { TaskScreen(printer, task.id) } }) {
        Heading(task.name)
        if (badge) Badge(taskStatus(task.str("status")), taskTint(task.str("status")))
        Caption(task.taskSummary())
    }
}

/** How to do a task, and the record of doing it. */
@Composable
private fun Bench.TaskScreen(printer: String, id: String) = MaintenancePage {
    val task =
        maintenance?.find { it.id == printer }?.items("tasks")?.find { it.id == id }
            ?: return@MaintenancePage
    val done = task.optJSONObject("lastDone")
    Section {
        Heading(task.name)
        Badge(taskStatus(task.str("status")), taskTint(task.str("status")))
        Caption(task.taskSummary())
        if (task.words("requires").isNotEmpty())
            Caption("Only for a printer fitted with: ${task.words("requires").joinToString(", ")}.")
    }
    Section {
        val by = done.str("userName").optional()?.let { " by $it" }.orEmpty()
        Info("Last done", done?.let { (day(it.str("at")) ?: "Recorded") + by } ?: "Not recorded")
    }
    if (can("print:write")) {
        Action("Record as done", !busy) { launch { recordMaintenance(printer, id) } }
        if (done?.optBoolean("canUndo") == true)
            Action("Undo last record", !busy, danger = true) {
                confirmation =
                    Confirmation(
                        "Undo last record?",
                        "This removes the record. The one before it, if any, counts again.",
                        "Undo",
                    ) {
                        undoMaintenance(done.id)
                    }
            }
    }
    val advice =
        when (task.str("power")) {
            "off" -> "Turn the printer off first."
            "on" -> "The printer needs to be on."
            "both" ->
                "Turn the printer off to work on it, and on for the steps that move or heat it."
            else -> null
        }
    if (task.words("warnings").isNotEmpty() || advice != null)
        Section("Before you start") {
            task.words("warnings").forEach {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.WarningAmber, "Warning", tint = orange)
                    Text(it)
                }
            }
            advice?.let { Text(it) }
        }
    if (task.words("instructions").isNotEmpty())
        Section("Steps") {
            task.words("instructions").forEachIndexed { i, step ->
                Row(
                    Modifier.semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("${i + 1}.", color = muted)
                    Text(step)
                }
            }
        }
    WebLink("Full guide", task.str("guideUrl"))
    listOf("Also do it when" to "triggers", "Tools" to "tools", "Supplies" to "supplies").forEach {
        (title, key) ->
        if (task.words(key).isNotEmpty())
            Section(title) { task.words(key).forEach { Text(it.sentence()) } }
    }
}

@Composable
private fun UsageUnknown() =
    Caption(
        "No prints logged on this printer in the last 30 days, so tasks counted in spools or print hours may be due sooner than shown."
    )

/** Links come from the server, so only web pages are opened. */
@Composable
private fun Bench.WebLink(label: String, address: String) {
    val uri = LocalUriHandler.current
    if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(address))
        Action(label) {
            runCatching { uri.openUri(address) }.onFailure { message = "No app can open this link." }
        }
}
