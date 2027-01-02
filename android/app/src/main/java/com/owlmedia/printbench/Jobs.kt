package com.owlmedia.printbench

import android.app.DatePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.text.DateFormat
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import kotlinx.coroutines.*

@Composable
fun LinkRow(click: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Row(
        wide.background(panel).clickable(onClick = click).padding(14.dp, 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(7.dp),
            content = content,
        )
        Icon(Icons.Outlined.ChevronRight, null, tint = muted.copy(.55f))
    }
}

private val statuses = listOf("requested", "printing", "failed", "reprint", "done", "cancelled")
private val earlierStatuses = listOf("requested", "printing", "done", "cancelled")

/** The names PrintBench uses on the web. */
fun requestStatus(status: String) =
    when (status) {
        "requested" -> "Pending"
        "reprint" -> "Re-print"
        "done" -> "Printed"
        else -> status.pretty()
    }

@Composable
private fun requestTint(status: String) =
    when (status) {
        "done" -> green
        "failed" -> critical
        "reprint" -> orange
        "cancelled", "requested" -> muted
        else -> bench
    }

/** The demo workshop replaces this to keep its dates fixed in screenshots. */
var today: () -> LocalDate = { LocalDate.now() }

/** Due dates arrive as the end of a day somewhere, so they are read back as a day here. */
fun Row?.dueDate(): LocalDate? {
    val due = str("dueAt").optional() ?: return null
    return runCatching { OffsetDateTime.parse(due).atZoneSameInstant(ZoneId.systemDefault()) }
        .map { it.toLocalDate() }
        .recoverCatching { LocalDate.parse(due) }
        .getOrNull()
}

/** Something needed on Friday is not overdue on Friday morning. */
fun LocalDate.endOfDay(): String =
    atTime(23, 59, 59).atZone(ZoneId.systemDefault()).toInstant().toString()

private fun LocalDate.text() = format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

private fun Row.overdue() =
    !finished("queue", str("status")) && dueDate()?.isBefore(today()) == true

/**
 * What the connected server's queue can do. Older servers count neither open nor due soon, reject
 * the failed and re-print statuses, and have no list of people or printers.
 */
class QueueSupport(
    val stats: Row,
    val people: List<Row> = emptyList(),
    val printers: List<Row> = emptyList(),
) {
    val current = stats.has("open")
    val statuses = if (current) com.owlmedia.printbench.statuses else earlierStatuses
}

suspend fun Api.queueSupport(choices: Boolean = false): QueueSupport {
    val stats = call("queue/stats")
    if (!choices || !stats.has("open")) return QueueSupport(stats)
    return QueueSupport(stats, every("queue/requesters"), every("queue/printers"))
}

@Composable
fun Bench.Queue(initialFocus: String = "Open") {
    val edit = can("queue:write")
    var focus by state(initialFocus)
    var support by remember { mutableStateOf<QueueSupport?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(revision) {
        try {
            support = api.queueSupport()
            failure = null
        } catch (e: Exception) {
            ensureActive()
            // Keep the last counts. The list reports its own failures.
            failure = e.message ?: "Unable to load"
        }
    }
    Screen(
        actions = {
            if (edit)
                Glyph(Icons.Outlined.Add, "New request") { open("New request") { RequestEditor() } }
        }
    ) {
        Row(
            wide
                .padding(16.dp, 8.dp)
                .background(muted.copy(.12f), RoundedCornerShape(10.dp))
                .padding(2.dp)
        ) {
            listOf("Open", "Closed").forEach { title ->
                val selected = (focus == "Closed") == (title == "Closed")
                Box(
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) panel else Color.Transparent)
                        .clickable { focus = title }
                        .padding(6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(title, fontWeight = if (selected) Bold else null, fontSize = 14.sp)
                }
            }
        }
        val known = support
        if (known == null) {
            if (failure == null) CircularProgressIndicator(Modifier.padding(16.dp))
            else {
                Caption(failure.orEmpty())
                Action("Retry") { revision++ }
            }
            return@Screen
        }
        if (known.current)
            FlowRow(
                wide.padding(16.dp, 0.dp),
                maxItemsInEachRow = if (LocalDensity.current.fontScale > 1.25f) 2 else 4,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val stats = known.stats
                Stat("Open requests", "Open", stats.optInt("open"), focus) { focus = it }
                Stat("Overdue", "Overdue", stats.optInt("overdue"), focus, critical) { focus = it }
                Stat("Due soon", "Due soon", stats.optInt("dueSoon"), focus, orange) { focus = it }
                Stat("Printing now", "Printing", stats.optInt("printing"), focus) { focus = it }
            }
        val query =
            when (focus) {
                "Overdue" -> mapOf("due" to "overdue")
                "Due soon" -> mapOf("due" to "soon")
                "Printing" -> mapOf("status" to "printing")
                else ->
                    mapOf(
                        "status" to
                            known.statuses
                                .filter { finished("queue", it) == (focus == "Closed") }
                                .joinToString(",")
                    )
            }
        Feed("queue", query) { q ->
            Swipe(edit, { remove("queue/${q.id}", q.str("title"), false) }) {
                LinkRow({ open("Request") { RequestEditor(q) } }) {
                    Bar {
                        Text(q.str("title"), Modifier.weight(1f), fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold)
                        Text("×${q.optInt("quantity")}", color = muted, fontSize = 15.sp)
                    }
                    Caption(
                        listOfNotNull(
                                q.str("requestedBy").optional()?.let { "For $it" },
                                q.str("material").optional(),
                                q.optJSONObject("printer").str("name").optional(),
                                q.dueDate()?.let { "Due ${it.text()}" },
                            )
                            .joinToString(" · ")
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (q.str("reference").isNotBlank())
                            Text(q.str("reference"), color = muted, fontSize = 12.sp,
                                lineHeight = 21.sp, fontFamily = FontFamily.Monospace)
                        val status = q.str("status")
                        Badge(requestStatus(status), requestTint(status))
                        if (q.overdue()) Badge("Overdue", critical)
                        if (q.str("priority") != "normal")
                            Badge(
                                q.str("priority"),
                                if (q.str("priority") == "high") orange else muted,
                            )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Stat(
    description: String,
    label: String,
    count: Int,
    focus: String,
    alert: Color = Color.Unspecified,
    select: (String) -> Unit,
) {
    val selected = focus == label
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.weight(1f)
            .clip(shape)
            .background(if (selected) highlight else panel)
            .border(1.dp, if (selected) bench else rule, shape)
            .clickable { select(label) }
            .clearAndSetSemantics {
                contentDescription = "$description: $count"
                role = Role.Button
                this.selected = selected
                onClick {
                    select(label)
                    true
                }
            }
            .padding(4.dp, 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "$count",
            color = when {
                count > 0 && alert != Color.Unspecified -> alert
                selected -> bench
                else -> Color.Unspecified
            },
            fontSize = 20.sp,
            fontWeight = Bold,
        )
        Text(label, color = if (selected) bench else muted, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

@Composable
fun Bench.RequestEditor(q: Row? = null, model: Row? = null, template: Row? = null) = Screen {
    val edit = can("queue:write")
    val context = LocalContext.current
    var title by state(q.str("title", model.str("name")))
    var person by state(q.str("requestedBy"))
    var quantity by rememberSaveable { mutableIntStateOf(q?.optInt("quantity", 1) ?: 1) }
    var priority by state(q.str("priority", "normal"))
    var material by state(q.str("material", template?.optJSONObject("settings").str("material")))
    var notes by state(q.str("notes"))
    var status by state(q.str("status", "requested"))
    var due by state(q.dueDate()?.toString().orEmpty())
    // A removed printer has no id, but the request still shows its name.
    val assigned = q?.optJSONObject("printer")
    val assignedId = assigned?.str("id", "removed").orEmpty()
    var printer by state(assignedId)
    val linked = q?.optJSONObject("model")
    val linkedId = linked?.id.orEmpty()
    var modelId by state(linked?.id ?: model?.id.orEmpty())
    var modelName by state(linked?.name ?: model?.name.orEmpty())
    var choosingModel by rememberSaveable { mutableStateOf(false) }
    var support by remember { mutableStateOf<QueueSupport?>(null) }
    var suggested by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!can("queue:read")) return@LaunchedEffect
        try {
            support = api.queueSupport(choices = true)
            val previous = template.str("printerId")
            if (!suggested && support?.printers?.any { it.id == previous } == true) {
                printer = previous
                suggested = true
            }
        } catch (e: Exception) {
            // The form works without these. It only loses the suggestions and printer list.
            ensureActive()
        }
    }
    if (choosingModel && !LocalAppLocked.current) {
        QueueModelPicker(cancel = { choosingModel = false }) { selected ->
            if (title.isBlank() || title == modelName) title = selected.name
            modelId = selected.id
            modelName = selected.name
            choosingModel = false
        }
    }
    Form {
        q.str("reference").optional()?.let { Info("Reference", it) }
        val unchanged = linked != null && modelId == linkedId
        if (unchanged && can("model:read")) Action(modelName) { model(modelId) }
        if (edit && can("model:read")) {
            Section("Model") {
                if (modelId.isEmpty())
                    Caption(
                        "Not in the library yet? Describe it below and link the model once you have it."
                    )
                else if (!unchanged) Info("Selected model", modelName)
                Action("Choose model") { choosingModel = true }
                if (modelId.isNotEmpty()) {
                    Action("Remove model link") {
                        modelId = ""
                        modelName = ""
                    }
                }
            }
        }
        Section("Request") {
            Field("Title", title, edit) { title = it }
            Field("Requested by", person, edit) { person = it }
            val people = support?.people.orEmpty().map { it.name }
            if (edit && people.isNotEmpty())
                Choice("Choose a person", person.takeIf { it in people }.orEmpty(), people, edit) {
                    person = it
                }
            Bar {
                Text("Quantity · $quantity", Modifier.weight(1f))
                IconButton({ quantity-- }, enabled = edit && quantity > 1) {
                    Icon(Icons.Outlined.Remove, "Decrease")
                }
                IconButton({ quantity++ }, enabled = edit && quantity < 999) {
                    Icon(Icons.Outlined.Add, "Increase")
                }
            }
            Choice("Priority", priority, listOf("low", "normal", "high"), edit) { priority = it }
            Field("Material", material, edit) { material = it }
            Field("Notes", notes, edit, multiline = true) { notes = it }
            val day = due.optional()?.let(LocalDate::parse)
            Bar {
                Row(
                    Modifier.weight(1f)
                        .clickable(edit) {
                            val shown = day ?: today()
                            DatePickerDialog(
                                    context,
                                    { _, y, m, d -> due = LocalDate.of(y, m + 1, d).toString() },
                                    shown.year,
                                    shown.monthValue - 1,
                                    shown.dayOfMonth,
                                )
                                .show()
                        }
                        .padding(vertical = 10.dp)
                ) {
                    Text("Needed by", Modifier.weight(1f))
                    Text(day?.text() ?: "Any time", color = muted)
                }
                if (edit && day != null)
                    IconButton({ due = "" }) { Icon(Icons.Outlined.Close, "Clear date") }
            }
        }
        val printers =
            support?.printers.orEmpty().associate { it.id to it.name } +
                if (assigned != null) mapOf(assignedId to assigned.name) else emptyMap()
        if (printers.isNotEmpty())
            Section {
                Choice("Printer", printer, listOf("") + printers.keys, edit, printers::label) {
                    printer = it
                }
                Caption("Records where this is printed. Nothing is sent to the printer.")
            }
        if (q != null) {
            val before = q.str("status")
            Section {
                val known = support?.statuses ?: earlierStatuses
                val options = if (status in known) known else known + status
                Choice("Status", status, options, edit, ::requestStatus) { status = it }
                if (modelId.isNotEmpty() && status != before)
                    Caption(
                        when {
                            status == "done" -> "Saving will also log a print for this model."
                            support?.current != true -> ""
                            status == "failed" ->
                                "Saving will also log a failed print for this model."
                            status == "requested" && before in listOf("done", "failed") ->
                                "Saving will also withdraw the print this request logged."
                            else -> ""
                        }
                    )
            }
            if (!finished("queue", before)) Track("queue/${q.id}", q.str("title"))
        }
        if (edit) {
            Action(if (q == null) "Add to queue" else "Save request", title.isNotBlank()) {
                val data =
                    row(
                        "title" to title.trim(),
                        "quantity" to quantity,
                        "priority" to priority,
                        "material" to material.optional(),
                        "notes" to notes.optional(),
                        "requestedBy" to person.optional(),
                    )
                // Sent only when changed. Older servers do not know every value, and some changes
                // need more access than editing your own request.
                fun change(key: String, value: String?) = data.put(key, value ?: Row.NULL)
                if (printer != assignedId) change("printerId", printer.optional())
                if (modelId != linkedId) change("modelPublicId", modelId.optional())
                if (due != q.dueDate()?.toString().orEmpty())
                    change("dueAt", due.optional()?.let { LocalDate.parse(it).endOfDay() })
                if (q != null) {
                    if (status != q.str("status")) data.put("status", status)
                    save("queue/${q.id}", data, "PATCH")
                } else save("queue", data)
            }
            if (q != null)
                Action("Delete request", danger = true) {
                    remove("queue/${q.id}", q.str("title"), true)
                }
        }
    }
}

private fun Map<String, String>.label(id: String) = this[id] ?: "Not assigned"

@Composable
private fun Bench.QueueModelPicker(cancel: () -> Unit, select: (Row) -> Unit) {
    Dialog(onDismissRequest = cancel) {
        Surface(Modifier.fillMaxWidth().fillMaxHeight(.8f), shape = rounded) {
            Column {
                var query by state()
                val term = searchTerm(query, "Search models") { query = it }
                TextButton(onClick = cancel, modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text("Cancel")
                }
                Feed(
                    if (term.isEmpty()) "models" else "search",
                    if (term.isEmpty()) emptyMap() else mapOf("q" to term),
                ) { model ->
                    LinkRow({ select(model) }) {
                        Heading(model.name)
                        Caption(model.str("libraryName"))
                    }
                }
            }
        }
    }
}

@Composable
fun Bench.Prints(modelId: String? = null, printerId: String? = null, initial: String = "all prints") = Screen {
    var outcome by rememberSaveable(modelId) { mutableStateOf(initial) }
    val addPhotos = photoPicker()
    val scope = when {
        printerId != null -> mapOf("printerId" to printerId)
        modelId != null -> mapOf("modelPublicId" to modelId)
        else -> emptyMap()
    }
    val all = outcome == "all prints"
    val query = if (all) scope else scope + ("status" to outcome)
    var totals by remember(scope, revision) { mutableStateOf<Row?>(null) }
    LaunchedEffect(scope, revision) {
        if (printerId != null) return@LaunchedEffect
        try {
            totals = api.call("prints/stats", scope)
        } catch (_: Exception) {
            ensureActive() // History still works without statistics.
        }
    }
    Box(Modifier.padding(horizontal = 16.dp)) {
        Choice("Result", outcome, listOf("all prints") + printOutcomes, true) { outcome = it }
    }
    val summary = totals?.takeIf { all && it.has("total") }
    Feed("prints", query, header = summary?.let { { PrintSummary(it) } }) { run ->
        LinkRow({ open("Print details") { PrintEditor(run) } }) {
            Bar {
                Text(run.optJSONObject("model").str("name", "Unknown model"), Modifier.weight(1f),
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                val status = run.str("status")
                Badge(status, when (status) {
                    "success" -> green
                    "failed" -> critical
                    "partial" -> orange
                    else -> bench
                })
            }
            if (run.str("printerName").isNotBlank()) Bar {
                Icon(Icons.Outlined.Print, null, Modifier.size(16.dp), tint = muted)
                Text(run.str("printerName"), color = muted, fontSize = 15.sp)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val date = run.str("createdAt").take(10)
                Caption(runCatching { LocalDate.parse(date).text() }.getOrDefault(date))
                if (!run.isNull("durationMinutes"))
                    PrintMetric(Icons.Outlined.Schedule, "${run.optInt("durationMinutes")} min")
                if (!run.isNull("filamentUsed"))
                    PrintMetric(Icons.Outlined.Scale, run.str("filamentUsed").removeSuffix(".0") + " g")
            }
            PhotoStrip(run, add = addPhotos)
        }
    }
}

val printOutcomes = listOf("in_progress", "success", "partial", "failed")

@Composable
private fun PrintSummary(stats: Row) {
    Column(wide.benchPanel().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val count = stats.optInt("total")
        Heading(if (count == 1) "1 print" else "$count prints")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!stats.isNull("successRate")) {
                val rate = java.text.NumberFormat.getPercentInstance().format(stats.getDouble("successRate"))
                Caption("$rate success rate")
            }
            Caption("${stats.optInt("successes")} successful")
            Caption("${stats.optInt("failures")} failed")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrintMetric(Icons.Outlined.Schedule, "${stats.optInt("totalDurationMinutes")} min")
            PrintMetric(Icons.Outlined.Scale, stats.str("totalFilament").removeSuffix(".0") + " g")
        }
    }
}

@Composable
private fun PrintMetric(icon: ImageVector, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, null, Modifier.size(14.dp), tint = muted)
        Caption(value)
    }
}

val Row.make
    get() = listOf(str("manufacturer"), str("model")).filter { it.isNotBlank() }.joinToString(" ")

@Composable
fun Bench.Printers() = Screen {
    MaintenanceNotice()
    Feed("printers") { p ->
        LinkRow({ open(p.name) { Printer(p) } }) {
            Bar {
                WorkshopIcon(Icons.Outlined.Print)
                Column(Modifier.weight(1f)) {
                    Heading(p.name)
                    Caption(p.make)
                    if (LocalDensity.current.fontScale > 1.3f) PrinterSnapshot(p)
                }
                if (LocalDensity.current.fontScale <= 1.3f) PrinterSnapshot(p)
            }
        }
    }
}

@Composable
private fun Row.probeTint() = when (probe()) {
    "Offline" -> muted
    "Ready", "Idle", "Online" -> green
    "Paused" -> orange
    "Error", "Failed" -> critical
    else -> bench
}

@Composable
private fun Bench.PrinterSnapshot(p: Row) {
    if (p.str("kind") == "reference") {
        Badge("Reference", muted)
    } else if (can("printer:send")) {
        var status by remember(p.id) { mutableStateOf<Row?>(null) }
        // Only the detail screen polls. Do not infer "offline" from a failed request.
        LaunchedEffect(p.id, revision) {
            status = try {
                api.call("printers/${p.id}/status")
            } catch (e: Exception) {
                ensureActive()
                null
            }
        }
        status?.let { Badge(it.probe(), it.probeTint()) }
    }
}

@Composable
private fun Bench.Printer(p: Row) = Screen {
    val path = "printers/${p.id}/status"
    val accepted = p.words("acceptedExtensions")
    Form {
        if (p.make.isNotEmpty()) Section { Info("Model", p.make) }
        if (can("print:read")) Action("Print history") {
            open(p.name) { Prints(printerId = p.id) }
        }
        maintenance?.find { it.id == p.id }?.let { upkeep ->
            Group {
                LinkRow({ open(p.name) { PrinterTasks(p.id) } }) {
                    Info("Maintenance", upkeep.standing())
                }
            }
        }
        // Servers before printer models send no kind, and every printer there has a connection.
        if (p.str("kind") == "reference")
            Caption(
                "PrintBench has no connection to this printer, so there is no status to show. " +
                    "You can still give it queue requests and log prints on it."
            )
        else if (can("printer:send")) {
            var reading by remember { mutableStateOf<Row?>(null) }
            var checked by state()
            var failure by state()
            LifecycleResumeEffect(revision) {
                val refresh =
                    scope.launch {
                        while (isActive) {
                            try {
                                reading = api.call(path)
                                checked = DateFormat.getTimeInstance().format(Date())
                                failure = ""
                            } catch (e: Exception) {
                                ensureActive()
                                failure = e.message.orEmpty()
                            }
                            delay(20_000)
                        }
                    }
                onPauseOrDispose { refresh.cancel() }
            }
            Section("Printer status") {
                reading?.let {
                    Badge(it.probe(), it.probeTint())
                    if (it.has("version")) Info("Version", it.str("version"))
                    Info("Checked", checked)
                } ?: if (failure.isEmpty()) CircularProgressIndicator() else Unit
                Caption(failure)
                Action("Refresh") { revision++ }
            }
            Track(path, p.name)
        } else Caption("Printer status requires printer:send access.")
        if (accepted.isNotEmpty())
            Section("Accepted files") { Text(accepted.joinToString(" · ").uppercase()) }
    }
}

@Composable
fun Bench.SendFile(file: Row) = Screen {
    var start by remember { mutableStateOf(false) }
    Section {
        Heading(file.str("filename"))
        Bar {
            Text("Start after upload", Modifier.weight(1f))
            Switch(start, { start = it })
        }
    }
    // A printer that takes no files at all is not a destination.
    Feed(
        "printers",
        empty = "None of your printers can be sent files",
        keep = { it.words("acceptedExtensions").isNotEmpty() },
    ) { p ->
        Action(p.name, file.str("extension").lowercase() in p.words("acceptedExtensions")) {
            val confirmedStart = start
            confirmation =
                Confirmation(
                    "Send ${file.str("filename")} to ${p.name}?",
                    if (confirmedStart) "This will start a physical print."
                    else "The printer will remain stopped.",
                    if (confirmedStart) "Upload and start print" else "Upload only",
                ) {
                    try {
                        write(
                            "printers/${p.id}/jobs",
                            row("fileId" to file.id, "startPrint" to confirmedStart),
                        )
                        message =
                            (if (confirmedStart) "Print started on " else "Uploaded to ") + p.name
                    } catch (e: Exception) {
                        error("${e.message} Check the printer before retrying.")
                    } finally {
                        start = false
                    }
                }
        }
    }
}
