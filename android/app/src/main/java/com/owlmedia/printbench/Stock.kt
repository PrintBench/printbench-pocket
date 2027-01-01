package com.owlmedia.printbench

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt
import kotlinx.coroutines.*

val Row.spoolName
    get() = str("label", "Spool · " + id.take(6))
internal val Row.tint
    get() =
        runCatching { Color(android.graphics.Color.parseColor(str("colorHex"))) }
            .getOrDefault(Color(0xff007b94))

internal fun Row.grams(key: String = "remaining") = str(key, "0").removeSuffix(".0") + " g"

private val Row.productName
    get(): String {
        val brand = optJSONObject("brand").str("name")
        return if (name.startsWith(brand, ignoreCase = true)) name else "$brand $name"
    }

fun Row.suggestion(type: String): String {
    val low = str("min${type}TempC").toDoubleOrNull()
    val high = str("max${type}TempC").toDoubleOrNull()
    val first = low ?: high ?: return ""
    return (((first + (high ?: first)) / 10).roundToInt() * 5).toString()
}

@Composable
fun Bench.Filaments() {
    val edit = can("filament:write")
    var menu by remember { mutableStateOf(false) }
    Screen(actions = {
        if (edit) {
            Glyph(Icons.Outlined.QrCodeScanner, "Scan") { scan() }
            Box {
                if (LocalDensity.current.fontScale > 1.1f) {
                    Glyph(Icons.Outlined.Add, "Add filament") { menu = true }
                } else {
                    TextButton(
                        onClick = { menu = true },
                        Modifier.semantics { contentDescription = "Add filament" },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add", fontSize = 13.sp)
                    }
                }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        { Text("From catalogue") },
                        {
                            menu = false
                            open("Filament catalogue") { Catalogue() }
                        },
                    )
                    DropdownMenuItem(
                        { Text("Enter manually") },
                        {
                            menu = false
                            open("New filament") { FilamentEditor() }
                        },
                    )
                }
            }
        }
    }) {
        Feed("filaments") { f ->
            Swipe(edit, { remove("filaments/${f.id}", f.name, false) }) {
                LinkRow({ open(f.name) { Inventory(f) } }) {
                    Bar {
                        val centre = panel
                        Canvas(Modifier.size(42.dp)) {
                            drawCircle(f.tint)
                            val sheen = listOf(Color.White.copy(.20f), Color.Black.copy(.12f))
                            drawCircle(Brush.linearGradient(sheen))
                            repeat(6) { turn ->
                                drawCircle(
                                    Color.Black.copy(.12f),
                                    size.minDimension / 2 - (turn * 2).dp.toPx(),
                                    style = Stroke(.6.dp.toPx()),
                                )
                            }
                            drawCircle(centre, 7.dp.toPx())
                            drawCircle(Color.Black.copy(.2f), 6.dp.toPx(), style = Stroke(2.dp.toPx()))
                        }
                        val count = f.optInt("spoolCount")
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Heading(f.name)
                            Caption(
                                listOfNotNull(
                                        f.str("brand").optional(),
                                        f.str("material"),
                                        when (count) {
                                            0 -> "No spools"
                                            1 -> "1 spool"
                                            else -> "$count spools"
                                        },
                                    )
                                    .joinToString(" · ")
                            )
                        }
                        // "0 g" would read as an empty spool rather than none at all.
                        if (count > 0) Text(f.grams(), fontSize = 15.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Bench.Inventory(f: Row) {
    var menu by remember { mutableStateOf(false) }
    val path = "filaments/${f.id}/spools"
    Screen(
        actions = {
            if (can("filament:write")) {
                Box {
                    Glyph(Icons.Outlined.MoreHoriz, "Filament actions") { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(
                            { Text("Edit filament") },
                            {
                                menu = false
                                open("Edit filament") { FilamentEditor(f) }
                            },
                        )
                        DropdownMenuItem(
                            { Text("Delete filament") },
                            {
                                menu = false
                                remove("filaments/${f.id}", f.name, true)
                            },
                        )
                    }
                }
                Glyph(Icons.Outlined.Add, "Add spool") { open("New spool") { NewSpool(path) } }
            }
        }
    ) {
        Feed(path) { s ->
            LinkRow({ open(s.spoolName) { Spool(s) } }) {
                Bar {
                    Heading(s.spoolName)
                    if (s.optBoolean("lowStock")) Badge("Low stock", orange)
                }
                val fraction =
                    s.optDouble("remaining", 0.0) /
                        s.optDouble("nominalWeight", 1.0).coerceAtLeast(.01)
                LinearProgressIndicator(
                    { fraction.toFloat().coerceIn(0f, 1f) },
                    wide,
                    color = f.tint,
                )
                Text("${s.str("remaining")} of ${s.grams("nominalWeight")}")
                Caption(s.str("location"))
            }
        }
    }
}

private const val SPOOL_LIMIT = 20

private fun String.isWeight(min: Double = 0.0) =
    toDoubleOrNull()?.let { it.isFinite() && it >= min && it <= 100_000 } == true

/** A blank amount left means a full spool. */
private fun validStock(full: String, left: String) =
    full.isWeight(0.01) && (left.isBlank() || left.isWeight())

private fun spoolData(full: String, left: String, location: String) =
    row(
        "location" to location.optional(),
        "nominalWeight" to full.toDouble(),
        "remaining" to left.ifBlank { full }.toDouble(),
    )

private fun String.number() = trim().replace(',', '.').toDoubleOrNull()

/**
 * The rolls being added with a filament. The API saves the filament and each spool separately, so
 * this remembers what succeeded and a retry never adds anything twice.
 */
internal class Stock(
    /** From a scan. Nothing asks for these, and the server keeps them with each spool. */
    val scanned: Scanned? = null,
    val size: String = "",
    val low: String = "",
) {
    /** A scanned roll is in your hand, so there is at least one. A label goes on one only. */
    val limits = if (scanned == null) 0..SPOOL_LIMIT else 1..(if (scanned.label.isEmpty()) SPOOL_LIMIT else 1)
    /** What the server made of them, to offer each a label. */
    val added = mutableListOf<Row>()
    var created by mutableStateOf("")
    var saved by mutableIntStateOf(0)
    var count by mutableIntStateOf(1)
    var full by mutableStateOf("1000")
    var tare by mutableStateOf("")
    var cost by mutableStateOf("")
    var location by mutableStateOf("")
    val left = mutableStateListOf(*Array(SPOOL_LIMIT) { "" })

    val valid
        get() =
            (saved until count).all { validStock(full, left[it]) } &&
                (tare.isBlank() || tare.number()?.let { it in 0.0..100_000.0 } == true) &&
                (cost.isBlank() || cost.number()?.let { it in 0.0..1_000_000.0 } == true)

    /** Null values are left out, so a server too old to know a field is never sent it. */
    fun data(index: Int): Row =
        spoolData(full, left[index], location)
            .put("emptyWeight", tare.number())
            .put("purchaseCost", cost.number())
            .put("lowStockThreshold", low.toDoubleOrNull())
            .put("catalogSizeUuid", size.optional())
            .put("barcode", scanned?.barcode?.optional())
            .put("code", scanned?.label?.optional())

    companion object {
        val Saver =
            listSaver<Stock, String>(
                save = {
                    listOf(if (it.scanned == null) "" else "scanned", it.scanned?.barcode.orEmpty(),
                        it.scanned?.label.orEmpty(), it.size, it.low, it.created,
                        it.saved.toString(), it.count.toString(), it.full, it.tare, it.cost,
                        it.location) + it.left
                },
                restore = { old ->
                    val scanned = if (old[0].isEmpty()) null else Scanned(old[1], old[2])
                    Stock(scanned, old[3], old[4]).apply {
                        created = old[5]
                        saved = old[6].toInt()
                        count = old[7].toInt()
                        full = old[8]
                        tare = old[9]
                        cost = old[10]
                        location = old[11]
                        old.drop(12).forEachIndexed { i, value -> left[i] = value }
                    }
                },
            )
    }
}

internal suspend fun Bench.addSpools(stock: Stock) {
    while (stock.saved < stock.count) {
        try {
            stock.added += write("filaments/${stock.created}/spools", stock.data(stock.saved))
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            error(
                "The filament is saved, but spool ${stock.saved + 1} of ${stock.count} wasn’t added. Save again to add the rest. ${e.message.orEmpty()}"
            )
        }
        stock.saved++
    }
}

@Composable
internal fun StockFields(stock: Stock) =
    Section("Stock") {
        Bar {
            Text("Spools · ${stock.count}", Modifier.weight(1f))
            IconButton({ stock.count-- }, enabled = stock.count > maxOf(stock.saved, stock.limits.first)) {
                Icon(Icons.Outlined.Remove, "Fewer spools")
            }
            IconButton({ stock.count++ }, enabled = stock.count < stock.limits.last) {
                Icon(Icons.Outlined.Add, "More spools")
            }
        }
        if (stock.count > 0) {
            Field("Full spool weight in grams", stock.full, number = true) { stock.full = it }
            repeat(stock.count) { i ->
                Field(
                    "Grams left on spool ${i + 1}",
                    stock.left[i],
                    enabled = i >= stock.saved,
                    number = true,
                ) {
                    stock.left[i] = it
                }
            }
            Caption("Leave the amount left blank for a full spool.")
            Field("Empty spool in grams (optional)", stock.tare, number = true) { stock.tare = it }
            Field("Cost of each (optional)", stock.cost, number = true) { stock.cost = it }
            Field("Location", stock.location) { stock.location = it }
        }
    }

@Composable
private fun Bench.NewSpool(path: String) = Screen {
    var label by state()
    var location by state()
    var grams by state("1000")
    var left by state()
    Form {
        Field("Spool label", label) { label = it }
        Field("Location", location) { location = it }
        Field("Full spool weight in grams", grams, number = true) { grams = it }
        Field("Grams left on the spool", left, number = true) { left = it }
        Caption("Leave the amount left blank for a full spool.")
        Action("Add spool", validStock(grams, left)) {
            save(path, spoolData(grams, left, location).put("label", label.optional()))
        }
    }
}

internal fun spoolDetails(spool: Row, cost: String, tare: String, threshold: String): Row {
    val data = Row()
    fun update(key: String, label: String, raw: String, limit: Int) {
        if (raw.isBlank()) {
            if (spool.isNull(key)) return
            require(key != "lowStockThreshold") { "Enter a low stock threshold." }
            data.put(key, Row.NULL)
            return
        }
        val value = raw.trim().replace(',', '.').toDoubleOrNull()
        require(value != null && value in 0.0..limit.toDouble()) { "Enter a number from 0 to $limit for $label." }
        if (value != spool.optDouble(key)) data.put(key, value)
    }
    update("purchaseCost", "purchase cost", cost, 1_000_000)
    update("emptyWeight", "empty weight", tare, 100_000)
    update("lowStockThreshold", "low stock", threshold, 100_000)
    return data
}

@Composable
private fun Bench.EditSpool(spool: Row) = Screen {
    var label by state(spool.str("label"))
    var location by state(spool.str("location"))
    var notes by state(spool.str("notes"))
    var cost by state(spool.str("purchaseCost"))
    var tare by state(spool.str("emptyWeight"))
    var threshold by state(spool.str("lowStockThreshold"))
    Form {
        Field("Spool label", label) { label = it }
        Field("Location", location) { location = it }
        Field("Notes", notes, multiline = true) { notes = it }
        Field("Purchase cost", cost, number = true) { cost = it }
        Field("Empty weight (g)", tare, number = true) { tare = it }
        Field("Low stock at (g)", threshold, number = true) { threshold = it }
        Action("Save spool") {
            launch {
                val data = spoolDetails(spool, cost, tare, threshold)
                    .put("label", label.optional() ?: Row.NULL)
                    .put("location", location.optional() ?: Row.NULL)
                    .put("notes", notes.optional() ?: Row.NULL)
                write("spools/${spool.id}", data, "PATCH")
                repeat(2) { back() }
            }
        }
    }
}

@Composable
fun Bench.Spool(s: Row) = Screen {
    val path = "spools/${s.id}"
    var grams by state()
    var place by rememberSaveable { mutableStateOf<String?>(null) }
    Detail("$path/history") { history ->
        val spool = history.getJSONObject("spool")
        Section {
            Info("Remaining", spool.grams())
            if (!spool.isNull("purchaseCost")) Info("Purchase cost", spool.str("purchaseCost"))
            if (!spool.isNull("emptyWeight")) Info("Empty weight", spool.grams("emptyWeight"))
            if (!spool.isNull("lowStockThreshold")) Info("Low stock at", spool.grams("lowStockThreshold"))
            spool.str("location").optional()?.let { Info("Location", it) }
            spool.str("code").optional()?.let { Info("Spool code", it) }
            spool.str("notes").optional()?.let { Text(it) }
            if (can("filament:write")) Action("Edit spool") {
                open("Edit spool") { EditSpool(spool) }
            }
        }
        if (can("filament:write"))
            Section("Update stock") {
                val known = !spool.isNull("emptyWeight")
                if (known)
                    Row(
                        wide.toggleable(weighsSpool, role = Role.Switch) { weighsSpool = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Weight includes the spool", Modifier.weight(1f))
                        Switch(weighsSpool, null)
                    }
                val whole = known && weighsSpool
                val net =
                    grams.number()?.takeIf { it.isFinite() }
                        ?.let { if (whole) it - spool.getDouble("emptyWeight") else it }
                        // 693.3 less 193 would otherwise read as 500.29999999999995.
                        ?.let { Math.round(it * 100) / 100.0 }
                Field(
                    if (whole) "Scale reading (g)" else "Net filament weight (g)",
                    grams,
                    number = true,
                ) {
                    grams = it
                }
                if (whole && net != null)
                    Caption(
                        if (net < 0) "That is less than the empty spool."
                        else net.toString().removeSuffix(".0") + " g of filament"
                    )
                Action("Record measurement", net != null && net >= 0) {
                    launch {
                        write("$path/measurements", row("remaining" to net))
                        grams = ""
                    }
                }
            }
        // Offers the last place used, so that several rolls for one shelf are a scan and a tap each.
        if (can("filament:write"))
            Section("Move spool") {
                val suggested = lastPlace?.takeIf { it != spool.str("location") }.orEmpty()
                val target = place ?: suggested
                Field("New location", target) { place = it }
                Action("Move here", target.isNotBlank()) {
                    launch {
                        write(path, row("location" to target.trim()), "PATCH")
                        lastPlace = target.trim()
                        place = null
                    }
                }
            }
        if (history.has("prints")) Section("Print usage") {
            val prints = history.items("prints")
            if (prints.isEmpty()) Caption("No prints recorded")
            prints.forEach { use ->
                Info(use.getJSONObject("model").name, use.grams("grams"))
                val status = use.str("status")
                Caption(use.str("at").take(10) + " · " +
                    if (status == "in_progress") "In progress · Estimated" else status.pretty())
            }
        }
        Section("Stock changes") {
            history.items("changes").forEach { change ->
                Info(
                    change.str("reason") + "\n" + change.str("at").take(10),
                    change.grams("amount"),
                )
            }
        }
        if (can("filament:write")) Action("Archive spool", danger = true) {
            confirmation = Confirmation("Archive “${spool.spoolName}”?",
                "This spool will leave stock totals and spool pickers. Past prints and usage will be kept.",
                "Archive") {
                write(path, method = "DELETE")
                back()
            }
        }
    }
}

@Composable
internal fun Bench.Catalogue(scanned: Scanned? = null, done: ((List<Row>) -> Unit)? = null) = Screen {
    var query by state()
    val term = searchTerm(query, "Brand, material or colour") { query = it }
    Feed("filament-catalog", if (term.isBlank()) emptyMap() else mapOf("q" to term)) { product ->
        Section(product.productName) {
            val colors = product.items("colors")
            colors.forEach { swatch ->
                Row(
                    wide
                        .clickable {
                            open("New filament") {
                                FilamentEditor(null, product, swatch, scanned, done)
                            }
                        }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(26.dp)
                            .background(swatch.tint, CircleShape)
                            .border(1.dp, muted.copy(.24f), CircleShape)
                    )
                    Text(swatch.name, Modifier.weight(1f))
                    Badge(product.str("material"))
                }
            }
            val total = product.optInt("totalColors")
            if (total > colors.size)
                Caption(
                    "Showing ${colors.size} of $total colours. Search for a colour to narrow the results."
                )
        }
    }
}

@Composable
fun Bench.FilamentEditor(
    f: Row? = null,
    product: Row? = null,
    swatch: Row? = null,
    scanned: Scanned? = null,
    done: ((List<Row>) -> Unit)? = null,
) =
    Screen {
        var name by
            state(
                f.str(
                    "name",
                    if (product != null) product.productName + " " + swatch.str("name") else "",
                )
            )
        var material by state(f.str("material", product.str("material")))
        var brand by state(f.str("brand", product?.optJSONObject("brand").str("name")))
        var hex by state(f.str("colorHex", swatch.str("colorHex")))
        var nozzle by state(product?.suggestion("Print").orEmpty())
        var bed by state(product?.suggestion("Bed").orEmpty())
        val stock =
            rememberSaveable(saver = Stock.Saver) { Stock(scanned) }
        Form {
            Section("Filament") {
                Field("Name", name) { name = it }
                Field("Material (PLA, PETG…)", material) { material = it }
                Field("Brand", brand) { brand = it }
                Field("Colour hex (#1FA5C4)", hex) { hex = it }
            }
            if (swatch != null)
                Section("Catalogue suggestions") {
                    Info("Colour", swatch.name)
                    Field("Nozzle (°C)", nozzle, number = true) { nozzle = it }
                    Field("Bed (°C)", bed, number = true) { bed = it }
                }
            if (f == null) StockFields(stock)
            Action(
                "Save filament",
                name.isNotBlank() &&
                    material.isNotBlank() &&
                    listOf(nozzle, bed).all { it.isBlank() || it.toIntOrNull() != null } &&
                    (f != null || stock.valid),
            ) {
                val data =
                    row(
                        "name" to name.trim(),
                        "material" to material.trim(),
                        "brand" to brand.optional(),
                        "colorHex" to hex.optional(),
                    )
                if (swatch != null)
                    data
                        .put("catalogVariantUuid", swatch.id)
                        .put("colorName", swatch.name)
                        .put("nozzleTempC", nozzle.toIntOrNull())
                        .put("bedTempC", bed.toIntOrNull())
                if (f != null) save("filaments/${f.id}", data, "PATCH", 2)
                else
                    launch {
                        if (stock.created.isEmpty())
                            stock.created = write("filaments", data).getString("id")
                        else write("filaments/${stock.created}", data, "PATCH")
                        addSpools(stock)
                        if (done != null) done(stock.added)
                        else repeat(if (swatch == null) 1 else 2) { back() }
                    }
            }
        }
    }
