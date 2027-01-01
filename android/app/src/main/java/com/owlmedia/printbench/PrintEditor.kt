package com.owlmedia.printbench

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToLong
import kotlinx.coroutines.ensureActive
import org.json.JSONArray

private val limits =
    mapOf(
        "durationMinutes" to 100000,
        "filamentUsed" to 100000,
        "layerHeightMm" to 10,
        "nozzleMm" to 10,
        "infillPercent" to 100,
        "wallCount" to 100,
        "nozzleTempC" to 600,
        "bedTempC" to 200,
    )
private val printKeys =
    listOf(
        "fileId",
        "printerName",
        "status",
        "rating",
        "notes",
        "startedAt",
        "finishedAt",
        "durationMinutes",
        "filamentUsed",
    )

private fun Row?.original(key: String) =
    when (key) {
        "fileId" -> this?.optJSONObject("file")?.id.orEmpty()
        "status" -> str(key, "success")
        in printKeys -> str(key)
        else -> this?.optJSONObject("settings").str(key)
    }

private fun String.amount(key: String): Double {
    val max = limits.getValue(key)
    val value = replace(',', '.').toDoubleOrNull()
    require(value != null && value in 0.0..max.toDouble()) {
        "Enter a number from 0 to $max for $key."
    }
    return value
}

// Only changed values go into PATCH. Sending a spool list replaces stock deductions.
internal fun printData(
    run: Row?,
    modelId: String?,
    changes: Map<String, String>,
    usage: List<Row>?,
): Row {
    val data = Row()
    if (modelId != null) data.put("modelPublicId", modelId).put("status", "success")
    val settings = Row()
    for ((key, raw) in changes) {
        if (raw == run.original(key) || (key == "filamentUsed" && !usage.isNullOrEmpty())) continue
        val value = raw.trim()
        val parsed: Any =
            when {
                value.isBlank() -> Row.NULL
                key in listOf("durationMinutes", "wallCount") -> {
                    val number = value.amount(key)
                    require(number % 1 == 0.0) { "Enter a whole number for $key." }
                    number.toInt()
                }
                key in limits -> value.amount(key)
                key == "rating" -> value.toInt()
                key == "colorHex" -> {
                    require(value.matches(Regex("#[0-9a-fA-F]{6}"))) {
                        "Enter a colour like #0088FF."
                    }
                    value
                }
                key == "supports" -> value.toBooleanStrict()
                else -> value
            }
        (if (key in printKeys) data else settings).put(key, parsed)
    }
    if (settings.length() > 0) data.put("settings", settings)
    fun field(key: String) = changes[key] ?: run.original(key)
    if (data.has("startedAt") || data.has("finishedAt") || data.has("durationMinutes")) {
        val start = field("startedAt").optional()?.let(Instant::parse)
        val finish = field("finishedAt").optional()?.let(Instant::parse)
        if (start != null && finish != null) {
            require(finish >= start) { "Finish time must follow start time." }
            if (field("durationMinutes").isBlank())
                data.put(
                    "durationMinutes",
                    (Duration.between(start, finish).seconds / 60.0).roundToLong(),
                )
        }
    }
    if (usage != null) {
        val rows = JSONArray()
        usage.forEach {
            val grams = it.str("grams").amount("filamentUsed")
            require(grams > 0) { "Enter positive grams for each spool." }
            rows.put(row("spoolId" to it.str("spoolId"), "grams" to grams))
        }
        data.put("filamentUsage", rows)
    }
    return data
}

@Composable
private fun PrintTime(label: String, raw: String, edit: Boolean, update: (String) -> Unit) {
    val context = LocalContext.current
    val time = raw.optional()?.let { Instant.parse(it).atZone(ZoneId.systemDefault()) }
    val display =
        time?.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
    Action("$label · ${display ?: "Not recorded"}", edit) {
        val date = time ?: ZonedDateTime.now()
        DatePickerDialog(
                context,
                { _, year, month, day ->
                    TimePickerDialog(
                            context,
                            { _, hour, minute ->
                                val chosen = LocalDateTime.of(year, month + 1, day, hour, minute)
                                update(chosen.atZone(date.zone).toInstant().toString())
                            },
                            date.hour,
                            date.minute,
                            android.text.format.DateFormat.is24HourFormat(context),
                        )
                        .show()
                },
                date.year,
                date.monthValue - 1,
                date.dayOfMonth,
            )
            .show()
    }
    if (time != null && edit) Action("Clear ${label.lowercase()}") { update("") }
}

// A repeat is a new record. Never carry over a result, stock deduction or elapsed time.
internal fun repeatSetup(template: Row): Map<String, String> = buildMap {
    val settings = template.optJSONObject("settings")
    settings?.keys()?.forEach { key ->
        if (!settings.isNull(key)) put(key, settings.str(key))
    }
    template.optJSONObject("file")?.let { put("fileId", it.id) }
    template.str("printerName").optional()?.let { put("printerName", it) }
}

@Composable
fun Bench.PrintEditor(run: Row? = null, model: Row? = null, template: Row? = null): Unit = Screen {
    val edit = can("print:write")
    val linked = (run ?: template)?.optJSONObject("model")
    var changes by rememberSaveable { mutableStateOf(template?.let(::repeatSetup).orEmpty()) }
    fun get(key: String) = changes[key] ?: run.original(key)
    fun set(key: String, value: String) {
        changes = changes + (key to value)
    }
    var spoolJson by state()
    val lines =
        remember(spoolJson) {
            if (spoolJson.isBlank()) run?.items("filamentUsage").orEmpty()
            else row("lines" to JSONArray(spoolJson)).items("lines")
        }
    fun replace(rows: List<Row>) {
        spoolJson = JSONArray(rows).toString()
    }
    var files by remember { mutableStateOf(model?.items("files").orEmpty()) }
    var fileError by remember { mutableStateOf(false) }
    LaunchedEffect(linked?.id) {
        if (linked != null && edit && can("model:read")) {
            try {
                files = api.call("models/${linked.id}").items("files")
            } catch (_: Exception) {
                coroutineContext.ensureActive()
                fileError = true
            }
        }
    }
    var choosing by remember { mutableStateOf(false) }
    var filament by remember { mutableStateOf<Row?>(null) }
    var scanning by remember { mutableStateOf(false) }
    fun close() {
        choosing = false
        scanning = false
        filament = null
    }
    fun use(material: Row, spool: Row) {
        // It may be scanned when it is already in the list.
        if (lines.none { it.str("spoolId") == spool.id }) {
            val grams = if (lines.isEmpty()) get("filamentUsed") else ""
            replace(
                lines +
                    row(
                        "spoolId" to spool.id,
                        "grams" to grams,
                        "label" to "${material.name} · ${spool.spoolName}",
                    )
            )
            for (key in listOf("material", "colorHex")) if (get(key).isBlank())
                set(key, material.str(key))
        }
        close()
    }
    if (choosing) {
        BackHandler {
            if (scanning) scanning = false else if (filament == null) choosing = false else filament = null
        }
        Action("Cancel") { close() }
        val material = filament
        if (scanning) ScanSpool(::use)
        else if (material == null) {
            Action("Scan a label") { scanning = true }
            Feed("filaments") { f -> Action(f.name) { filament = f } }
        } else
            Feed("filaments/${material.id}/spools") { s ->
                Action(
                    "${s.spoolName} · ${s.str("remaining")} g",
                    lines.none { it.str("spoolId") == s.id },
                ) {
                    use(material, s)
                }
            }
        return@Screen
    }
    @Composable
    fun input(label: String, key: String) {
        Field(label, get(key), edit, number = key in limits, multiline = key == "notes") {
            set(key, it)
        }
    }
    @Composable
    fun select(label: String, key: String, options: List<String>) {
        Choice(
            label,
            get(key),
            listOf("") + options,
            edit,
            {
                when (it) {
                    "" -> "Not recorded"
                    "true" -> "Yes"
                    "false" -> "No"
                    else -> it.pretty()
                }
            },
        ) {
            set(key, it)
        }
    }
    Form {
        if (linked != null && can("model:read")) Action(linked.name) { model(linked.id) }
        else Heading(model.str("name", linked.str("name")))
        if (template != null) Caption(
            "New log using the saved setup. Record fresh times and spool usage. Saving does not start a printer."
        )
        Section("Print details") {
            Choice(
                "Result",
                get("status"),
                printOutcomes,
                edit,
            ) {
                set("status", it)
            }
            input("Printer", "printerName")
            val choices = (files + listOfNotNull((run ?: template)?.optJSONObject("file"))).associateBy { it.id }
            Choice(
                "File printed",
                get("fileId"),
                listOf("") + choices.keys,
                edit,
                {
                    if (it.isBlank()) "Not recorded"
                    else choices[it].str("filename", "Recorded file")
                },
            ) {
                set("fileId", it)
            }
            if (fileError)
                Caption("Couldn’t load model files. The saved selection is still available.")
            Choice(
                "Rating",
                get("rating"),
                listOf("", "1", "2", "3", "4", "5"),
                edit,
                { if (it.isBlank()) "Not rated" else "★".repeat(it.toInt().coerceIn(1, 5)) },
            ) {
                set("rating", it)
            }
        }
        Section("Notes") { input("Print notes", "notes") }
        Section("Photos") {
            if (run == null) Caption("Save this print, then open it in Prints to add photos.")
            else Action("Print photos") { open("Print photos") { PrintPhotos(run) } }
        }
        Section("Timing") {
            PrintTime("Started", get("startedAt"), edit) { set("startedAt", it) }
            PrintTime("Finished", get("finishedAt"), edit) { set("finishedAt", it) }
            input("Duration (min)", "durationMinutes")
            Caption("Leave duration blank to calculate it from both times.")
        }
        Section("Spools used") {
            if (lines.isEmpty()) input("Filament used (g)", "filamentUsed")
            lines.forEachIndexed { index, line ->
                val snapshot = line.optJSONObject("filament")
                val name =
                    line.str(
                        "label",
                        snapshot.str(
                            "spoolLabel",
                            snapshot.str("name", "Spool " + line.str("spoolId").take(6)),
                        ),
                    )
                Field("$name (g)", line.str("grams"), edit, number = true) { weight ->
                    replace(
                        lines.toMutableList().apply {
                            this[index] = Row(line.toString()).put("grams", weight)
                        }
                    )
                }
                if (edit) Action("Remove spool") { replace(lines - line) }
            }
            if (edit && can("filament:read") && lines.size < 16)
                Action("Add spool") { choosing = true }
            if (lines.isNotEmpty())
                Caption("Finished prints deduct these grams from stock, including failed prints.")
        }
        Section("Print settings") {
            input("Material", "material")
            input("Colour (#RRGGBB)", "colorHex")
            input("Layer height (mm)", "layerHeightMm")
            input("Nozzle (mm)", "nozzleMm")
            select(
                "Nozzle type",
                "nozzleType",
                listOf("brass", "hardened_steel", "ruby", "tungsten_carbide", "other"),
            )
            var filamentDetails by rememberSaveable { mutableStateOf(false) }
            Action(if (filamentDetails) "Hide filament details" else "Filament details") {
                filamentDetails = !filamentDetails
            }
            if (filamentDetails) {
                input("Brand", "filamentBrand")
                input("Colour name", "colorName")
                input("Nozzle (°C)", "nozzleTempC")
                input("Bed (°C)", "bedTempC")
            }
            var slicer by rememberSaveable { mutableStateOf(false) }
            Action(if (slicer) "Hide slicer settings" else "Slicer settings") { slicer = !slicer }
            if (slicer) {
                input("Slicer", "slicerName")
                input("Version", "slicerVersion")
                input("Profile", "slicerProfile")
                input("Infill (%)", "infillPercent")
                input("Walls", "wallCount")
                select("Supports", "supports", listOf("true", "false"))
                select("Bed adhesion", "adhesion", listOf("none", "skirt", "brim", "raft"))
            }
        }
        if (run != null && linked != null && (edit || can("queue:write"))) {
            Section("Print again") {
                if (can("queue:write")) Action("Queue again") {
                    open("New request") { RequestEditor(model = linked, template = run) }
                }
                if (edit) Action("Log another print") {
                    open("Log print") { PrintEditor(template = run) }
                }
                Caption("Review a new draft. Nothing is sent to the printer.")
            }
        }
        if (run.str("status") == "in_progress") Track("prints/${run!!.id}", linked.str("name"))
        if (edit)
            Action("Save print", !busy) {
                launch {
                    val data =
                        printData(run, model?.id ?: template?.getJSONObject("model")?.id, changes, lines.takeIf { spoolJson.isNotEmpty() })
                    if (run == null) write("prints", data)
                    else if (data.length() > 0) write("prints/${run.id}", data, "PATCH")
                    back()
                }
            }
    }
}
