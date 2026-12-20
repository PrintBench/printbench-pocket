package com.owlmedia.printbench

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
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.text.DateFormat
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

@Composable
fun Bench.Queue() {
    val edit = can("queue:write")
    var closed by rememberSaveable { mutableStateOf(false) }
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
            listOf("Open", "Closed").forEachIndexed { i, title ->
                val selected = closed == (i == 1)
                Box(
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) panel else Color.Transparent)
                        .clickable { closed = i == 1 }
                        .padding(6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(title, fontWeight = if (selected) Bold else null, fontSize = 14.sp)
                }
            }
        }
        Feed("queue", mapOf("status" to if (closed) "done,cancelled" else "requested,printing")) { q
            ->
            Swipe(edit, { remove("queue/${q.id}", q.str("title"), false) }) {
                LinkRow({ open("Request") { RequestEditor(q) } }) {
                    Heading(q.str("title"))
                    Bar {
                        Badge(q.str("status"), if (q.str("status") == "done") green else bench)
                        if (q.str("priority") != "normal")
                            Badge(
                                q.str("priority"),
                                if (q.str("priority") == "high") orange else muted,
                            )
                        Spacer(Modifier.weight(1f))
                        Text("×${q.optInt("quantity")}")
                    }
                    Caption(q.str("material"))
                }
            }
        }
    }
}

@Composable
fun Bench.RequestEditor(q: Row? = null, model: Row? = null) = Screen {
    val edit = can("queue:write")
    var title by state(q.str("title", model.str("name")))
    var person by state(q.str("requestedBy"))
    var quantity by rememberSaveable { mutableIntStateOf(q?.optInt("quantity", 1) ?: 1) }
    var priority by state(q.str("priority", "normal"))
    var material by state(q.str("material"))
    var notes by state(q.str("notes"))
    var status by state(q.str("status", "requested"))
    val linked = q?.optJSONObject("model")
    var modelId by state(model?.id.orEmpty())
    var modelName by state(model?.name.orEmpty())
    var choosingModel by rememberSaveable { mutableStateOf(false) }
    if (choosingModel) {
        QueueModelPicker(cancel = { choosingModel = false }) { selected ->
            if (title.isBlank() || title == modelName) title = selected.name
            modelId = selected.id
            modelName = selected.name
            choosingModel = false
        }
    }
    Form {
        if (linked != null && can("model:read")) Action(linked.name) { model(linked.id) }
        if (q == null && edit && can("model:read")) {
            Section("Model") {
                if (modelName.isNotEmpty()) Info("Selected model", modelName)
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
            q.str("dueAt").optional()?.let { Info("Due", it.take(10)) }
        }
        if (q != null) {
            Section {
                Choice(
                    "Status",
                    status,
                    listOf("requested", "printing", "done", "cancelled"),
                    edit,
                ) {
                    status = it
                }
                if (linked != null && status == "done" && status != q.str("status"))
                    Caption("Saving will also log a print for this model.")
            }
            if (!finished("queue", q.str("status"))) Track("queue/${q.id}", q.str("title"))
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
                if (q != null) {
                    if (status != q.str("status")) data.put("status", status)
                    save("queue/${q.id}", data, "PATCH")
                } else save("queue", data.put("modelPublicId", modelId.optional()))
            }
            if (q != null)
                Action("Delete request", danger = true) {
                    remove("queue/${q.id}", q.str("title"), true)
                }
        }
    }
}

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

@Composable
fun Bench.Printers() = Screen {
    Feed("printers") { p ->
        LinkRow({ open(p.name) { Printer(p) } }) {
            Bar {
                Icon(Icons.Outlined.Print, null, tint = bench)
                Text(p.name)
            }
        }
    }
}

@Composable
private fun Bench.Printer(p: Row) = Screen {
    val path = "printers/${p.id}/status"
    Form {
        if (can("printer:send")) {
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
        Section("Accepted files") {
            Text(p.words("acceptedExtensions").joinToString(" · ").uppercase())
        }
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
    Feed("printers") { p ->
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
