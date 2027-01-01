package com.owlmedia.printbench

import android.content.Context
import java.net.URI
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import org.json.JSONArray

private var workshop: Workshop? = null

// Keep the same workshop during activity recreation, but isolate separate test sessions.
internal fun resetDemoWorkshop() {
    workshop = null
}

fun demoSession(context: Context): Pair<Api, Row> {
    val api = workshop ?: Workshop(context).also { workshop = it }
    return api to
        row(
            "user" to row("name" to "Alex Morgan"),
            "token" to
                row(
                    "scopes" to
                        JSONArray(
                            listOf(
                                "library:read",
                                "model:upload",
                                "model:delete",
                                "model:read",
                                "model:write",
                                "like:write",
                                "queue:read",
                                "queue:write",
                                "filament:read",
                                "filament:write",
                                "print:read",
                                "print:write",
                                "printer:read",
                                "printer:send",
                            )
                        )
                ),
        )
}

// Debug-only in-memory transport. No request can fall through to the network.
class Workshop(private val context: Context) : Api {
    override val demo = true
    override val server = "Demo workshop"

    private fun date(offset: Int = 0): String {
        System.getProperty("pocket.demoDate")?.let { fixed -> today = { LocalDate.parse(fixed) } }
        return today().plusDays(offset.toLong()).toString()
    }

    private fun reference(number: Int) = "PB-" + "$number".padStart(3, '0')

    private var nextRequest = 7

    private fun assigned(id: String) =
        printers.find { it.id == id }?.let { row("id" to it.id, "name" to it.name) }

    private fun due(request: Row): String? {
        val day = request.dueDate()
        return when {
            day == null || finished("queue", request.str("status")) -> null
            day < today() -> "overdue"
            day <= today().plusDays(3) -> "soon"
            else -> null
        }
    }

    private fun queueStats() =
        row(
            "open" to queue.count { !finished("queue", it.str("status")) },
            "printing" to queue.count { it.str("status") == "printing" },
            "overdue" to queue.count { due(it) == "overdue" },
            "dueSoon" to queue.count { due(it) == "soon" },
        )

    private fun named(names: List<String>) = names.map { row("id" to it, "name" to it) }

    private val libraries = named(listOf("Home", "Workshop", "Sculpture", "Accessories"))
    private val groups = named(listOf("Weekend projects", "Desk essentials", "Gift ideas"))
    private val models = mutableListOf<Row>()
    private val queue = mutableListOf<Row>()
    private val prints = mutableListOf<Row>()
    private val filaments = mutableListOf<Row>()
    private val spools = mutableListOf<Row>()
    private val changes = mutableMapOf<String, MutableList<Row>>()
    private val imports = mutableMapOf<String, Row>()
    private val printers =
        listOf(
                Triple("Studio MK4S", "Prusa", "MK4S"),
                Triple("Voron 2.4", "Voron", "2.4 350"),
                Triple("Mini+", "Prusa", "MINI+"),
                Triple("Garage Ender", "Creality", "Ender 3 V3"),
                Triple("Bench P1S", "Bambu Lab", "P1S"),
                Triple("Travel A1 Mini", "Bambu Lab", "A1 Mini"),
            )
            .mapIndexed { i, (name, manufacturer, model) ->
                val connected = i < 3
                row(
                    "id" to "p$i",
                    "name" to name,
                    "manufacturer" to manufacturer,
                    "model" to model,
                    "kind" to if (connected) "network" else if (i == 4) "bambu" else "reference",
                    "acceptedExtensions" to
                        JSONArray(if (connected) listOf("gcode", "bgcode", "3mf") else emptyList<String>()),
                )
            }
    private val states = mutableMapOf("p0" to "Printing", "p1" to "Ready", "p2" to "Offline", "p4" to "Ready")

    /** By printer, from the file both apps share, with its days turned into dates. */
    private val upkeep by lazy {
        val file = context.assets.open("maintenance.json").use { it.readBytes().decodeToString() }
        Row(file).items("printers").associateBy { it.id }.onEach { (_, printer) ->
            printer.put("since", date(-printer.getInt("since")))
            printer.items("tasks").forEach { task ->
                if (task.has("dueIn")) task.put("reason", dueReason(task.getInt("dueIn")))
                task.optJSONObject("lastDone")?.let { it.put("at", date(-it.getInt("at"))) }
            }
        }
    }
    /** Unlike a server, the demo keeps what a record replaced so that it can go back. */
    private val replaced = mutableMapOf<String, Pair<String, Row>>()

    private fun dueReason(days: Int): String {
        val day = LocalDate.parse(date(days))
        return (if (days < 0) "Due since " else "Due ") +
            day.format(DateTimeFormatter.ofPattern("d MMM", Locale.UK))
    }

    private fun maintenance() =
        printers.map { printer ->
            val row =
                upkeep[printer.id]
                    ?: row("since" to date(), "usageUnknown" to false, "tasks" to JSONArray())
            listOf("id", "name", "manufacturer", "model").forEach { row.put(it, printer.get(it)) }
            val wanted = row.items("tasks").filterNot { it.optBoolean("skipped") }
            listOf("due", "soon").forEach { status ->
                row.put(status, wanted.count { it.str("status") == status })
            }
            row
        }

    private fun changeTask(printer: String, id: String, change: (Row) -> Row) {
        val tasks = upkeep.getValue(printer).getJSONArray("tasks")
        val i = (0 until tasks.length()).first { tasks.getJSONObject(it).id == id }
        tasks.put(i, change(tasks.getJSONObject(i)))
    }

    private fun recordMaintenance(body: Row): Row {
        val printer = body.str("printerId")
        body.words("taskIds").forEach { id ->
            val record = UUID.randomUUID().toString()
            changeTask(printer, id) { before ->
                replaced[record] = printer to before
                val task = Row(before.toString())
                if (task.str("status") != "as-needed") task.put("status", "ok")
                task.put(
                    "reason",
                    if (task.has("every")) dueReason(task.getInt("every"))
                    else task.opt("reset") ?: Row.NULL,
                )
                task.put(
                    "lastDone",
                    row(
                        "id" to record,
                        "at" to date(),
                        "userName" to "Alex Morgan",
                        "canUndo" to true,
                    ),
                )
            }
        }
        return maintenance().first { it.id == printer }
    }

    private fun undoMaintenance(record: String) {
        val (printer, before) =
            checkNotNull(replaced.remove(record)) { "That record is not there to remove." }
        changeTask(printer, before.id) { before }
    }
    private val catalogue =
        listOf(
            row(
                "uuid" to "pla",
                "name" to "Galaxy PLA",
                "material" to "PLA",
                "brand" to row("name" to "Prusament"),
                "totalColors" to 2,
                "minPrintTempC" to 205,
                "maxPrintTempC" to 225,
                "minBedTempC" to 50,
                "maxBedTempC" to 60,
                "colors" to
                    JSONArray()
                        .put(
                            row(
                                "uuid" to "black",
                                "name" to "Galaxy Black",
                                "colorHex" to "#323340",
                            )
                        )
                        .put(row("uuid" to "silver", "name" to "Silver", "colorHex" to "#BBBEC3")),
            ),
            row(
                "uuid" to "petg",
                "name" to "PolyLite PETG",
                "material" to "PETG",
                "brand" to row("name" to "Polymaker"),
                "totalColors" to 2,
                "minPrintTempC" to 230,
                "maxPrintTempC" to 250,
                "colors" to
                    JSONArray()
                        .put(row("uuid" to "blue", "name" to "Ocean Blue", "colorHex" to "#17749E"))
                        .put(row("uuid" to "orange", "name" to "Orange", "colorHex" to "#F36F21")),
            ),
        )

    init {
        listOf(
                listOf(
                    "Vase",
                    "Helix vase",
                    "Home",
                    "Use spiral vase mode and a 0.6 mm line width for a smooth finish.",
                ),
                listOf(
                    "Gear",
                    "Planetary gear",
                    "Workshop",
                    "Print flat with no supports. Allow 0.2 mm clearance.",
                ),
                listOf("Planter", "Ribbed planter", "Home", "Designed for a 90 mm nursery pot."),
                listOf(
                    "Knot",
                    "Trefoil knot",
                    "Sculpture",
                    "Use organic supports under the lower loops.",
                ),
                listOf(
                    "Shade",
                    "Pleated shade",
                    "Home",
                    "Use translucent filament with an LED light.",
                ),
                listOf("Tower", "Hex pencil cup", "Workshop", "Three walls for extra stiffness."),
                listOf("Pendant", "Wave bracelet", "Accessories", "Print with flexible TPU."),
                listOf("Bowl", "Scalloped bowl", "Home", "A shallow tray for keys and spare parts."),
            )
            .forEachIndexed { i, (id, name, library, notes) ->
                val sizes = (i + 1) * 385104
                val files =
                    (if (i % 3 == 1) listOf("stl") else listOf("stl", "gcode")).map { ext ->
                        row(
                            "id" to "$id-$ext",
                            "filename" to "${id.lowercase()}.$ext",
                            "extension" to ext,
                            "missing" to false,
                            "size" to sizes,
                        )
                    }
                models +=
                    row(
                        "publicId" to id,
                        "name" to name,
                        "libraryName" to library,
                        "libraryId" to library,
                        "path" to "Projects/$name",
                        "notes" to notes,
                        "files" to JSONArray(files),
                        "fileCount" to files.size,
                        "totalSize" to files.size * sizes,
                        "thumbnailFileId" to id,
                        "liked" to (i % 3 == 0),
                        "creator" to
                            row(
                                "id" to "maker${i%3}",
                                "name" to listOf("Rowan Lee", "Alex Morgan", "Robin Chen")[i % 3],
                            ),
                        "collections" to
                            if (i % 2 == 0) JSONArray().put(groups[i % 3]) else JSONArray(),
                        "tags" to JSONArray().put(library).put(if (i % 2 == 0) "PLA" else "PETG"),
                    )
            }
        listOf("Lagoon", "Marigold", "Sage", "Iris", "Graphite").forEachIndexed { i, name ->
            val grams = listOf(624, 96, 870, 420, 750)[i]
            filaments +=
                row(
                    "id" to "f$i",
                    "name" to name,
                    "material" to listOf("PLA", "PETG", "PLA", "TPU", "ABS")[i],
                    "brand" to if (i % 2 == 0) "Prusament" else "Polymaker",
                    "colorHex" to listOf("#16B7B0", "#FAAC36", "#91BA83", "#9576DA", "#4C5561")[i],
                )
            spools +=
                row(
                    "id" to "s$i",
                    "filamentId" to "f$i",
                    "nominalWeight" to 1000,
                    "remaining" to grams,
                    "lowStockThreshold" to 150, "lowStock" to (grams <= 150),
                    "location" to "Dry box ${i+1}",
                    "label" to "$name · 01",
                )
            spools.last().put("code", listOf("P0CKT1V", "P0CKT2S", "P0CKT3Q", "P0CKT4N", "P0CKT5K")[i])
            if (i == 0)
                spools.last().put("barcode", "5901234123457").put("purchaseCost", 24.5).put("emptyWeight", 193)
            changes["s$i"] =
                mutableListOf(
                    row(
                        "id" to "initial",
                        "amount" to grams - 1000,
                        "reason" to "Stock check",
                        "at" to date(-2),
                    )
                )
        }
        listOf("printing", "requested", "requested", "reprint", "done", "cancelled")
            .forEachIndexed { i, status ->
                queue +=
                    row(
                        "id" to "q$i",
                        "reference" to reference(i + 1),
                        "title" to models[i].name,
                        "modelPublicId" to models[i].id,
                        "quantity" to if (i == 1) 4 else 1,
                        "priority" to if (i == 1) "high" else "normal",
                        "status" to status,
                        "requestedBy" to if (i == 2) "Sam" else "Alex",
                        "material" to if (i % 2 == 0) "PLA" else "PETG",
                        "dueAt" to date(if (i == 3) -1 else i + 1),
                        "printer" to if (i == 0 || i == 3) assigned(if (i == 0) "p0" else "p1") else null,
                    )
            }
        listOf("in_progress", "success", "partial", "failed", "success").forEachIndexed { i, status
            ->
            prints +=
                row(
                    "id" to "r$i",
                    "modelPublicId" to models[i].id,
                    "status" to status,
                    "createdAt" to date(-i),
                    "printerId" to printers[i % 2].id,
                    "printerName" to printers[i % 2].name,
                    "durationMinutes" to 35 + i * 26,
                    "filamentUsed" to 24 + i * 13,
                    "filamentUsage" to JSONArray().put(row("spoolId" to "s$i", "grams" to 24 + i * 13)),
                    "settings" to row("material" to filaments[i].str("material"), "layerHeightMm" to 0.2),
                )
        }
    }

    override suspend fun image(id: String) = context.assets.open("$id.png").use { it.readBytes() }

    override suspend fun call(path: String, query: Query, method: String, body: Row?): Row {
        val parts = path.split("/")
        val area = parts.first()
        val id = parts.getOrNull(1).orEmpty()
        val route = parts.last()
        fun one(rows: List<Row>) = rows.first { it.id == id }
        fun page(rows: List<Row>) = row("data" to JSONArray(rows))
        fun stock(filament: String) = spools.filter {
            it.str("filamentId") == filament && !it.optBoolean("archived")
        }
        val result =
            if (method == "GET")
                when (area) {
                    "libraries" -> page(libraries)
                    "maintenance" -> page(maintenance())
                    "collections" -> page(groups)
                    "creators" -> page(models.mapNotNull { it.optJSONObject("creator") }
                        .distinctBy { it.id }.sortedBy { it.name })
                    "tags" -> page(named(models.flatMap { it.words("tags") }.distinct().sorted()))
                    "imports" -> imports.getValue(id)
                    "models" ->
                        if (id.isEmpty())
                            page(
                                models.filter { m ->
                                    (query["creatorId"] == null ||
                                        m.optJSONObject("creator")?.id == query["creatorId"]) &&
                                        (query["tagId"] == null || query["tagId"] in m.words("tags")) &&
                                        (query["collectionId"] == null ||
                                            m.items("collections").any {
                                                it.id == query["collectionId"]
                                            })
                                }.sortedWith(compareBy({ it.name }, { it.id }))
                            )
                        else
                            one(models)
                                .put("printCount", prints.count { it.str("modelPublicId") == id })
                    "me" -> page(models.filter { it.optBoolean("liked") })
                    "search" -> if (id == "quick") {
                        val hits = mutableListOf<Row>()
                        fun add(kind: String, entries: List<Row>) {
                            entries.filter { it.name.contains(query["q"].orEmpty(), true) }.forEach {
                                hits += row("kind" to kind, "id" to it.id, "label" to it.name,
                                    "publicId" to it.id.takeIf { kind == "model" })
                            }
                        }
                        add("model", models)
                        add("creator", models.mapNotNull { it.optJSONObject("creator") }.distinctBy { it.id })
                        add("collection", groups)
                        add("tag", named(models.flatMap { it.words("tags") }.distinct()))
                        page(hits.take(12))
                    } else
                        page(
                            models.filter {
                                (it.name +
                                        " " +
                                        it.str("libraryName") +
                                        " " +
                                        it.words("tags").joinToString(" "))
                                    .contains(query["q"].orEmpty(), true)
                            }
                        )
                    "queue",
                    "prints" -> {
                        if (area == "queue")
                            when (id) {
                                "stats" -> return queueStats()
                                "requesters" ->
                                    return page(
                                        named(
                                            queue
                                                .map { it.str("requestedBy") }
                                                .filter { it.isNotBlank() }
                                                .distinct()
                                                .sorted()
                                        )
                                    )
                                "printers" -> return page(printers)
                            }
                        val source = if (area == "queue") queue else prints.filter {
                            (query["modelPublicId"] == null || it.str("modelPublicId") == query["modelPublicId"]) &&
                                (query["printerId"] == null || it.str("printerId") == query["printerId"])
                        }
                        if (area == "prints" && id == "stats") {
                            val successes = source.count { it.str("status") == "success" }
                            val failures = source.count { it.str("status") == "failed" }
                            val settled = successes + failures
                            return row(
                                "total" to source.size, "successes" to successes, "failures" to failures,
                                "successRate" to if (settled > 0) successes.toDouble() / settled else null,
                                "totalFilament" to source.sumOf { it.optDouble("filamentUsed", 0.0) },
                                "totalDurationMinutes" to source.sumOf { it.optInt("durationMinutes") },
                            )
                        }
                        val statuses = query["status"]?.split(",")
                        val rows =
                            source
                                .filter { statuses == null || it.str("status") in statuses }
                                .filter { query["due"] == null || due(it) == query["due"] }
                                .map { entry ->
                                    entry.put(
                                        "model",
                                        models.find { it.id == entry.str("modelPublicId") },
                                    )
                                }
                        if (id.isEmpty()) page(rows) else one(rows)
                    }
                    "filament-lookup" -> lookup(query["code"].orEmpty())
                    "filament-catalog" ->
                        page(
                            catalogue.filter { product ->
                                query["q"].orEmpty().split(" ").all {
                                    product.toString().contains(it, true)
                                }
                            }
                        )
                    "filaments" ->
                        if (route == "spools") page(stock(id))
                        else
                            page(
                                filaments.map { f ->
                                    val reels = stock(f.id)
                                    f.put("spoolCount", reels.size)
                                        .put("remaining", reels.sumOf { it.getDouble("remaining") })
                                }
                            )
                    "spools" -> {
                        val uses = prints.mapNotNull { run ->
                            val line = run.items("filamentUsage").find { it.str("spoolId") == id }
                                ?: return@mapNotNull null
                            val model = models.find { it.id == run.str("modelPublicId") }
                                ?: return@mapNotNull null
                            row("id" to run.id, "model" to model, "grams" to line.getDouble("grams"),
                                "at" to run.str("startedAt", run.str("createdAt")), "status" to run.str("status"))
                        }
                        row("spool" to one(spools), "changes" to JSONArray(changes[id].orEmpty()),
                            "prints" to JSONArray(uses))
                    }
                    "printers" ->
                        if (route == "status")
                            row(
                                "state" to states[id],
                                "online" to (states[id] != "Offline"),
                                "version" to "Demo firmware",
                            )
                        else page(printers)
                    else -> error("Unavailable in demo")
                }
            else mutate(area, id, route, method, body ?: Row())
        return Row(result.toString())
    }

    /** One barcode for each way a scan can go. Any other is unknown until a spool is saved with it. */
    private fun lookup(code: String): Row {
        val label = code.substringAfterLast('/').uppercase()
        if (label.length == 7) {
            val spool = spools.find { it.str("code") == label }
            return row(
                "kind" to if (spool == null) "unused_label" else "spool",
                "code" to label,
                "spool" to spool,
                "filament" to filaments.find { it.id == spool.str("filamentId") },
                "matches" to JSONArray(),
            )
        }
        val barcode = if (code.length == 13) code.removePrefix("0") else code
        fun match(id: String, name: String, hex: String, brand: String, material: String) =
            row(
                "filamentId" to filaments.find { it.str("catalogVariantUuid") == id }?.id,
                "catalogVariantUuid" to id, "catalogSizeUuid" to "$id-1000",
                "name" to "$brand $name", "brand" to brand, "material" to material,
                "colorName" to name, "colorHex" to hex, "diameterMm" to 1.75, "nozzleTempC" to 215,
                "bedTempC" to 60, "nominalWeight" to 1000, "emptyWeight" to 193, "discontinued" to false,
            )
        val matches =
            when (barcode) {
                "198973776067" -> listOf(match("black", "Galaxy Black", "#323340", "Prusament", "PLA"))
                "4006381333931" ->
                    listOf(
                        match("blue", "Ocean Blue", "#17749E", "Polymaker", "PETG"),
                        match("orange", "Orange", "#F36F21", "Polymaker", "PETG"),
                    )
                else -> emptyList()
            }
        // New rows go in front, so the first is the newest.
        val spool = spools.find { it.str("barcode") == barcode }
        return row(
            "kind" to if (spool == null && matches.isEmpty()) "unknown" else "product",
            "barcode" to barcode,
            "spool" to spool,
            "filament" to filaments.find { it.id == spool.str("filamentId") },
            "matches" to JSONArray(matches),
        )
    }

    private fun record(id: String, grams: Double, reason: String) {
        val spool = spools.first { it.id == id }
        val delta = grams - spool.getDouble("remaining")
        spool.put("remaining", grams).put("lowStock", grams <= spool.optDouble("lowStockThreshold", 150.0))
        changes
            .getOrPut(id) { mutableListOf() }
            .add(
                0,
                row(
                    "id" to UUID.randomUUID().toString(),
                    "at" to date(),
                    "amount" to delta,
                    "reason" to reason,
                ),
            )
    }

    private fun mutate(area: String, id: String, route: String, method: String, body: Row): Row {
        val key = UUID.randomUUID().toString()
        fun merge(entry: Row) {
            body.keys().forEach { entry.put(it, body.get(it)) }
        }
        fun save(rows: MutableList<Row>, defaults: Row = Row()) {
            when (method) {
                "POST" -> {
                    merge(defaults)
                    rows.add(0, defaults.put("id", key))
                }
                "DELETE" -> rows.removeAll { it.id == id }
                else -> merge(rows.first { it.id == id })
            }
        }
        when (area) {
            "maintenance" ->
                if (method == "POST") return recordMaintenance(body) else undoMaintenance(route)
            "imports" -> {
                val uri = URI(body.str("url"))
                require(
                    listOf("makerworld.com", "thingiverse.com").any {
                        uri.host == it || uri.host.endsWith(".$it")
                    }
                ) {
                    "Use a MakerWorld or Thingiverse model page."
                }
                val title =
                    uri.path.trimEnd('/').substringAfterLast('/').replace('-', ' ').ifBlank {
                        "Imported model"
                    }
                val lib = body.str("libraryId")
                models.add(
                    0,
                    row(
                        "publicId" to key,
                        "name" to title,
                        "libraryId" to lib,
                        "libraryName" to lib,
                        "path" to "Imports/$title",
                        "thumbnailFileId" to "Knot",
                        "fileCount" to 1,
                        "totalSize" to 1120000,
                        "collections" to JSONArray(),
                        "files" to
                            JSONArray()
                                .put(
                                    row(
                                        "id" to key,
                                        "filename" to "import.stl",
                                        "extension" to "stl",
                                        "size" to 1120000,
                                    )
                                ),
                    ),
                )
                imports[key] = row("id" to key, "state" to "complete", "modelPublicId" to key)
                return row("id" to key, "state" to "queued")
            }
            "models" -> {
                val m = models.first { it.id == id }
                when {
                    route == "like" -> m.put("liked", method == "PUT")
                    route == "move" -> {
                        m.put("libraryId", body.str("destinationLibraryId"))
                            .put("libraryName", body.str("destinationLibraryId"))
                        if (body.has("destinationPath")) m.put("path", body.str("destinationPath"))
                    }
                    route != id -> {
                        val group = groups.first { it.id == route }
                        val memberships = m.items("collections").filterNot { it.id == route }
                        m.put("collections", JSONArray(if (method == "PUT") memberships + group else memberships))
                    }
                    method == "DELETE" -> {
                        models.remove(m)
                        prints.removeAll { it.str("modelPublicId") == id }
                        queue
                            .filter { it.str("modelPublicId") == id }
                            .forEach { it.remove("modelPublicId") }
                    }
                    else -> merge(m)
                }
            }
            "queue" -> {
                val old = queue.find { it.id == id }
                val status = body.str("status")
                val result = mapOf("done" to "success", "failed" to "failed")[status]
                if (
                    result != null &&
                        old.str("status") != status &&
                        old.str("modelPublicId").isNotBlank()
                ) {
                    prints.add(
                        0,
                        row(
                            "id" to key,
                            "status" to result,
                            "createdAt" to date(),
                            "modelPublicId" to old.str("modelPublicId"),
                        ),
                    )
                }
                if (body.has("printerId"))
                    body.put("printer", assigned(body.str("printerId")) ?: Row.NULL)
                val number = if (method == "POST") nextRequest++ else 0
                save(queue, row("status" to "requested", "reference" to reference(number)))
            }
            "prints" -> {
                val data = row("createdAt" to date())
                if (body.has("printerName")) {
                    val printer = printers.find { it.name == body.str("printerName") }
                    body.put("printerId", printer?.id ?: Row.NULL)
                }
                val old = prints.find { it.id == id } ?: Row()
                body.optJSONObject("settings")?.let { patch ->
                    val settings = Row(old.str("settings", "{}"))
                    patch.keys().forEach { settings.put(it, patch.get(it)) }
                    body.put("settings", settings)
                }
                if (body.has("fileId")) {
                    val model = models.find { it.id == body.str("modelPublicId", old.str("modelPublicId")) }
                    val file = model?.items("files")?.find { it.id == body.str("fileId") }
                    body.put("file", file ?: Row.NULL)
                }
                val usage = if (body.has("filamentUsage")) body.items("filamentUsage") else old.items("filamentUsage")
                if (usage.isNotEmpty()) body.put("filamentUsed", usage.sumOf { it.getDouble("grams") })
                fun amounts(status: String, rows: List<Row>) =
                    if (status == "in_progress") emptyMap()
                    else rows.associate { it.str("spoolId") to it.getDouble("grams") }
                val before = amounts(old.str("status"), old.items("filamentUsage"))
                val after = amounts(body.str("status", old.str("status")), usage)
                for (sid in before.keys + after.keys) {
                    val delta = (before[sid] ?: 0.0) - (after[sid] ?: 0.0)
                    if (delta == 0.0) continue
                    val spool = spools.first { it.id == sid }
                    record(sid, (spool.getDouble("remaining") + delta).coerceAtLeast(0.0), "Print logged")
                }
                save(prints, data)
            }
            "filaments" ->
                if (route == "spools") {
                    val grams = body.optDouble("remaining", body.getDouble("nominalWeight"))
                    save(
                        spools,
                        row("filamentId" to id, "remaining" to grams, "lowStockThreshold" to 150,
                            "lowStock" to (grams <= body.optDouble("lowStockThreshold", 150.0))),
                    )
                    if (method == "POST") return spools.first()
                } else {
                    save(filaments)
                    if (method == "POST") return filaments.first()
                }
            "spools" -> {
                val spool = spools.first { it.id == id }
                when (method) {
                    "DELETE" -> spool.put("archived", true)
                    "PATCH" -> {
                        merge(spool)
                        spool.put("lowStock", spool.getDouble("remaining") <= spool.getDouble("lowStockThreshold"))
                    }
                    else -> record(id, body.getDouble("remaining"), "Measured")
                }
            }
            "printers" -> {
                check(states[id] != "Offline") { "This demo printer is offline." }
                if (body.optBoolean("startPrint")) states[id] = "Printing"
            }
            else -> error("Unavailable in demo")
        }
        return Row()
    }
}
