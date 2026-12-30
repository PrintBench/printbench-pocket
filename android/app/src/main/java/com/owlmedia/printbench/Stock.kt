package com.owlmedia.printbench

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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt
import kotlinx.coroutines.*

val Row.spoolName
    get() = str("label", "Spool · " + id.take(6))
private val Row.tint
    get() =
        runCatching { Color(android.graphics.Color.parseColor(str("colorHex"))) }
            .getOrDefault(Color(0xff007b94))

private fun Row.grams(key: String = "remaining") = str(key, "0").removeSuffix(".0") + " g"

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
            Box {
                if (LocalDensity.current.fontScale > 1.1f) {
                    Glyph(Icons.Outlined.Add, "Add filament") { menu = true }
                } else {
                    TextButton(
                        onClick = { menu = true },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add filament", fontSize = 13.sp)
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

@Composable
private fun Bench.Spool(s: Row) = Screen {
    val path = "spools/${s.id}"
    var grams by state()
    Detail("$path/history") { history ->
        Section { Info("Remaining", history.getJSONObject("spool").grams()) }
        if (can("filament:write"))
            Section("Update stock") {
                Field("Net filament weight (g)", grams, number = true) { grams = it }
                Action(
                    "Record measurement",
                    grams.toDoubleOrNull()?.let { it.isFinite() && it >= 0 } == true,
                ) {
                    launch {
                        write("$path/measurements", row("remaining" to grams.toDouble()))
                        grams = ""
                    }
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
    }
}

@Composable
private fun Bench.Catalogue() = Screen {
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
                                FilamentEditor(product = product, swatch = swatch)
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
private fun Bench.FilamentEditor(f: Row? = null, product: Row? = null, swatch: Row? = null) =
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
        var count by rememberSaveable { mutableIntStateOf(if (f == null) 1 else 0) }
        var full by state("1000")
        var left by rememberSaveable { mutableStateOf(List(SPOOL_LIMIT) { "" }) }
        var location by state()
        // The API saves the filament and each spool separately. Remember what
        // succeeded so that a retry never adds anything twice.
        var created by state()
        var saved by rememberSaveable { mutableIntStateOf(0) }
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
            if (f == null)
                Section("Stock") {
                    Bar {
                        Text("Spools · $count", Modifier.weight(1f))
                        IconButton({ count-- }, enabled = count > saved) {
                            Icon(Icons.Outlined.Remove, "Fewer spools")
                        }
                        IconButton({ count++ }, enabled = count < SPOOL_LIMIT) {
                            Icon(Icons.Outlined.Add, "More spools")
                        }
                    }
                    if (count > 0) {
                        Field("Full spool weight in grams", full, number = true) { full = it }
                        repeat(count) { i ->
                            Field(
                                "Grams left on spool ${i + 1}",
                                left[i],
                                enabled = i >= saved,
                                number = true,
                            ) { value ->
                                left = left.mapIndexed { at, old -> if (at == i) value else old }
                            }
                        }
                        Caption("Leave the amount left blank for a full spool.")
                        Field("Location", location) { location = it }
                    }
                }
            Action(
                "Save filament",
                name.isNotBlank() &&
                    material.isNotBlank() &&
                    listOf(nozzle, bed).all { it.isBlank() || it.toIntOrNull() != null } &&
                    (saved until count).all { validStock(full, left[it]) },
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
                        if (created.isEmpty()) created = write("filaments", data).getString("id")
                        else write("filaments/$created", data, "PATCH")
                        while (saved < count) {
                            try {
                                write(
                                    "filaments/$created/spools",
                                    spoolData(full, left[saved], location),
                                )
                            } catch (e: Exception) {
                                currentCoroutineContext().ensureActive()
                                error(
                                    "The filament is saved, but spool ${saved + 1} of $count wasn’t added. Save again to add the rest. ${e.message.orEmpty()}"
                                )
                            }
                            saved++
                        }
                        repeat(if (swatch == null) 1 else 2) { back() }
                    }
            }
        }
    }
