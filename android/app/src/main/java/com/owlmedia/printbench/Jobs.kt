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
import androidx.compose.ui.platform.LocalContext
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
import org.json.JSONArray

@Composable
fun LinkRow(click: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Row(
        wide.background(panel).clickable(onClick = click).padding(16.dp, 15.dp),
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
        "failed" -> Color.Red
        "reprint" -> orange
        "cancelled" -> muted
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
    suspend fun every(path: String): List<Row> {
        val rows = mutableListOf<Row>()
        var cursor: String? = null
        do {
            val page = call(path, cursor?.let { mapOf("cursor" to it) } ?: emptyMap())
            rows += page.items("data")
            cursor = page.str("nextCursor").optional()
        } while (cursor != null)
        return rows
    }
    val stats = call("queue/stats")
    if (!choices || !stats.has("open")) return QueueSupport(stats)
    return QueueSupport(stats, every("queue/requesters"), every("queue/printers"))
}

@Composable
fun Bench.Queue() {
    val edit = can("queue:write")
    var focus by state("Open")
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
            Row(wide.padding(16.dp, 0.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val stats = known.stats
                Stat("Open requests", "Open", stats.optInt("open"), focus) { focus = it }
                Stat("Overdue", "Overdue", stats.optInt("overdue"), focus, Color.Red) { focus = it }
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
                    Caption(q.str("reference"))
                    Heading(q.str("title"))
                    Bar {
                        val status = q.str("status")
                        Badge(requestStatus(status), requestTint(status))
                        if (q.overdue()) Badge("Overdue", Color.Red)
                        if (q.str("priority") != "normal")
                            Badge(
                                q.str("priority"),
                                if (q.str("priority") == "high") orange else muted,
                            )
                        Spacer(Modifier.weight(1f))
                        Text("×${q.optInt("quantity")}")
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
            .background(panel)
            .then(if (selected) Modifier.border(1.5.dp, bench, shape) else Modifier)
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
            color = if (count > 0) alert else Color.Unspecified,
            fontSize = 20.sp,
            fontWeight = Bold,
        )
        Text(label, color = muted, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
fun Bench.RequestEditor(q: Row? = null, model: Row? = null) = Screen {
    val edit = can("queue:write")
    val context = LocalContext.current
    var title by state(q.str("title", model.str("name")))
    var person by state(q.str("requestedBy"))
    var quantity by rememberSaveable { mutableIntStateOf(q?.optInt("quantity", 1) ?: 1) }
    var priority by state(q.str("priority", "normal"))
    var material by state(q.str("material"))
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
    LaunchedEffect(Unit) {
        try {
            support = api.queueSupport(choices = true)
        } catch (e: Exception) {
            // The form works without these. It only loses the suggestions and printer list.
            ensureActive()
        }
    }
    if (choosingModel) {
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
fun Bench.Prints() = Screen {
    Feed("prints") { run ->
        LinkRow({ open("Print details") { PrintEditor(run) } }) {
            Heading(run.optJSONObject("model").str("name", "Unknown model"))
            Bar {
                val status = run.str("status")
                Badge(
                    status,
                    when (status) {
                        "success" -> green
                        "failed" -> Color.Red
                        else -> bench
                    },
                )
                Spacer(Modifier.weight(1f))
                Caption(run.str("createdAt").take(10))
            }
            if (run.str("printerName").isNotBlank()) Text(run.str("printerName"), fontSize = 15.sp)
        }
    }
}

fun printData(
    status: String,
    printer: String,
    notes: String,
    minutes: String,
    modelId: String?,
    spoolId: String,
    grams: String,
): Row {
    val data =
        row(
            "status" to status,
            "printerName" to printer.optional(),
            "notes" to notes.optional(),
            "durationMinutes" to minutes.optional()?.toInt(),
        )
    if (modelId != null) {
        data.put("modelPublicId", modelId)
        if (spoolId.isNotEmpty()) {
            val weight = grams.toDouble()
            require(weight.isFinite() && weight > 0)
            data.put("filamentUsage", JSONArray().put(row("spoolId" to spoolId, "grams" to weight)))
        } else grams.optional()?.let { data.put("filamentUsed", it.toDouble()) }
    }
    return data
}

@Composable
fun Bench.PrintEditor(run: Row? = null, model: Row? = null): Unit = Screen {
    val edit = can("print:write")
    val linked = run?.optJSONObject("model")
    var status by state(run.str("status", "success"))
    var printer by state(run.str("printerName"))
    var minutes by state(run.str("durationMinutes"))
    var notes by state(run.str("notes"))
    var grams by state(run.str("filamentUsed"))
    var spool by state()
    var label by state()
    var choosing by remember { mutableStateOf(false) }
    var filament by remember { mutableStateOf<Row?>(null) }
    if (choosing) {
        BackHandler { if (filament == null) choosing = false else filament = null }
        Action("Cancel") {
            choosing = false
            filament = null
        }
        val material = filament
        if (material == null) Feed("filaments") { f -> Action(f.name) { filament = f } }
        else
            Feed("filaments/${material.id}/spools") { s ->
                Action("${s.spoolName} · ${s.str("remaining")} g") {
                    spool = s.id
                    label = s.spoolName
                    choosing = false
                    filament = null
                }
            }
        return@Screen
    }
    Form {
        if (linked != null && can("model:read")) Action(linked.name) { model(linked.id) }
        else Heading(model.str("name", linked.str("name")))
        Section("Print details") {
            Choice("Result", status, listOf("in_progress", "success", "partial", "failed"), edit) {
                status = it
            }
            Field("Printer", printer, edit) { printer = it }
            Field("Minutes", minutes, edit, number = true) { minutes = it }
            Field("Notes", notes, edit, multiline = true) { notes = it }
        }
        if (run == null)
            Section("Filament") {
                Field("Grams used", grams, number = true) { grams = it }
                if (can("filament:read")) {
                    Action(label.ifEmpty { "Deduct from a spool…" }) { choosing = true }
                    if (spool.isNotEmpty())
                        Action("Clear spool") {
                            spool = ""
                            label = ""
                        }
                }
            }
        else {
            if (grams.isNotEmpty()) Info("Filament", "$grams g")
            if (run.str("status") == "in_progress") Track("prints/${run.id}", linked.str("name"))
        }
        val valid =
            (minutes.isBlank() || (minutes.toIntOrNull() ?: -1) >= 0) &&
                (run != null ||
                    (grams.isBlank() && spool.isEmpty()) ||
                    grams.toDoubleOrNull()?.let {
                        it.isFinite() && (it > 0 || it == 0.0 && spool.isEmpty())
                    } == true)
        if (edit)
            Action("Save print", valid) {
                val data = printData(status, printer, notes, minutes, model?.id, spool, grams)
                if (run == null) save("prints", data) else save("prints/${run.id}", data, "PATCH")
            }
    }
}

private val Row.make
    get() = listOf(str("manufacturer"), str("model")).filter { it.isNotBlank() }.joinToString(" ")

@Composable
fun Bench.Printers() = Screen {
    Feed("printers") { p ->
        LinkRow({ open(p.name) { Printer(p) } }) {
            Bar {
                Icon(Icons.Outlined.Print, null, tint = bench)
                Column {
                    Text(p.name)
                    Caption(p.make)
                }
            }
        }
    }
}

@Composable
private fun Bench.Printer(p: Row) = Screen {
    val path = "printers/${p.id}/status"
    val accepted = p.words("acceptedExtensions")
    Form {
        if (p.make.isNotEmpty()) Section { Info("Model", p.make) }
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
                    Badge(it.probe(), if (it.optBoolean("online")) green else orange)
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
