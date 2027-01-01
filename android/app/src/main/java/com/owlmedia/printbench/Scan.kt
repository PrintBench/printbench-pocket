package com.owlmedia.printbench

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import kotlinx.coroutines.*

/** What was scanned on the way to adding a roll, to save with it. */
class Scanned(val barcode: String = "", /** A blank label that is going on the roll. */ val label: String = "")

/** Lives with the page, because a page's own state is put away while another one covers it. */
class ScanSession {
    /** Off once something is read. A box left in view would otherwise be read again straight away. */
    var watching by mutableStateOf(true)
    var typed by mutableStateOf("")
    var asked = false
    /** What was just done, until the next scan. */
    var notice by mutableStateOf<String?>(null)
    /** A blank label waiting for its roll's box to be scanned. */
    var label by mutableStateOf<String?>(null)
    /** Rolls just added, which can each have a label scanned onto them. */
    var added by mutableStateOf(listOf<Row>())
    var labelling by mutableStateOf(false)
    /** The label just used is still in view when the next one is wanted. */
    var lastLabel: String? = null

    fun stopLabelling() {
        labelling = false
        added = emptyList()
        lastLabel = null
        watching = false
    }
}

fun Bench.scan() {
    val session = ScanSession()
    open("Scan") { ScanScreen(session) }
}

/** The camera, and a box to type in for when it can't be used. */
@Composable
internal fun Bench.ScanPane(
    session: ScanSession,
    again: String = "Scan again",
    ignoring: String? = null,
    look: (String) -> Unit,
) {
    when {
        session.watching -> CodeCamera(session, ignoring, look)
        busy -> Caption("Looking it up…")
        else -> Action(again) { session.watching = true }
    }
    Section("Or type it") {
        Field("Number or label code", session.typed) { session.typed = it }
    }
    Action("Look up", session.typed.isNotBlank() && !busy) { look(session.typed) }
}

private suspend fun Bench.lookUp(code: String) =
    api.call("filament-lookup", mapOf("code" to code.trim()))

@Composable
private fun Bench.ScanScreen(session: ScanSession) = Screen {
    val pages = stack
    val depth = remember { pages.size }
    fun close(notice: String?) {
        while (pages.size > depth) pages.removeAt(pages.lastIndex)
        session.notice = notice
        session.label = null
    }
    fun look(code: String) {
        session.watching = false
        session.notice = null
        launch {
            val found = lookUp(code)
            session.typed = ""
            if (session.labelling) putLabel(session, found, code)
            else {
                val label = session.label
                showScan(
                    found,
                    label,
                    useNext = {
                        close(null)
                        session.label = it
                        session.watching = true
                    },
                    attached = { close(it) },
                ) { scanned, spools ->
                    close("Saved to your filaments")
                    // A roll whose label was scanned first has it already.
                    session.added = if (scanned.label.isEmpty()) spools else emptyList()
                }
                session.added = emptyList()
            }
        }
    }
    Form {
        session.notice?.let { Text(it, color = green) }
        val roll = session.added.firstOrNull()
        when {
            session.labelling && roll != null ->
                Section {
                    Heading("Scan a blank label for ${roll.spoolName}")
                    val left = session.added.size
                    Caption(if (left == 1) "Last one" else "$left rolls to go")
                    Action("Stop") { session.stopLabelling() }
                }
            session.label != null ->
                Section {
                    Heading("Label ${session.label} goes on the next roll")
                    Caption("Scan the barcode on its box.")
                    Action("Don’t use this label") { session.label = null }
                }
            roll != null ->
                Action(if (session.added.size == 1) "Put a label on it" else "Put labels on them") {
                    session.notice = null
                    session.labelling = true
                    session.watching = true
                }
        }
        ScanPane(
            session,
            if (session.added.isEmpty()) "Scan again" else "Scan the next roll",
            session.lastLabel.takeIf { session.labelling },
            ::look,
        )
    }
}

private suspend fun Bench.putLabel(session: ScanSession, found: Row, scanned: String) {
    val roll = session.added.first()
    found.optJSONObject("spool")?.takeIf { found.str("kind") == "spool" }?.let {
        error("That label is already on ${it.spoolName}. Scan one that hasn’t been used.")
    }
    check(found.str("kind") == "unused_label") {
        "That isn’t a PrintBench label. Scan one you have printed."
    }
    val code = found.str("code")
    write("spools/${roll.id}", row("code" to code), "PATCH")
    session.lastLabel = scanned
    session.added = session.added.drop(1)
    session.notice = "Label $code is on ${roll.spoolName}"
    if (session.added.isEmpty()) session.stopLabelling() else session.watching = true
}

private typealias Added = (Scanned, List<Row>) -> Unit

/** `label` is a blank one scanned just before, which goes on whatever this is. */
private fun Bench.showScan(
    found: Row,
    label: String?,
    useNext: (String) -> Unit,
    attached: (String) -> Unit,
    done: Added,
) {
    val spool = found.optJSONObject("spool")
    val filament = found.optJSONObject("filament")
    val kind = found.str("kind")
    if (kind == "spool" && spool != null) {
        check(label == null) {
            "That is the label of a roll you have. Scan the barcode on the new roll’s box."
        }
        return open(spool.spoolName) { Spool(spool) }
    }
    if (kind == "unused_label")
        return open("New label") { NewLabel(found.str("code"), useNext, attached, done) }
    val barcode =
        checkNotNull(found.str("barcode").optional()) {
            "PrintBench can’t save that code. Use the barcode with a number under it."
        }
    val scanned = Scanned(barcode, label.orEmpty())
    val matches = found.items("matches")
    val archived = filament?.optBoolean("archived") == true
    when {
        filament != null && spool != null && !archived ->
            open("Add rolls") {
                AddRolls(
                    scanned,
                    done,
                    filament = filament,
                    last = spool,
                    others = matches.filter { it.str("filamentId") != filament.id },
                )
            }
        matches.size == 1 -> open("Add rolls") { AddRolls(scanned, done, match = matches[0]) }
        matches.isNotEmpty() -> chooseMatch(matches, scanned, done)
        else ->
            open("New barcode") {
                UnknownBarcode(scanned, filament?.name.takeIf { archived }, done)
            }
    }
}

private fun Bench.chooseMatch(matches: List<Row>, scanned: Scanned, done: Added): Unit =
    open("Which roll is it?") {
        Screen {
            Form {
                Caption("This barcode is used for more than one roll. Choose yours.")
                matches.forEach { match ->
                    Section {
                        FilamentLabel(match) {
                            open("Add rolls") { AddRolls(scanned, done, match = match) }
                        }
                    }
                }
            }
        }
    }

@Composable
private fun Bench.UnknownBarcode(scanned: Scanned, archived: String?, done: Added) = Screen {
    Form {
        Section { Info("Barcode", scanned.barcode) }
        if (archived != null)
            Caption("Your last roll was $archived, which is archived. Restore it on the web to use it again.")
        Caption("Tell PrintBench what this is once and it will know the barcode next time.")
        Choices(scanned, done)
    }
}

@Composable
private fun Bench.NewLabel(
    code: String,
    useNext: (String) -> Unit,
    attached: (String) -> Unit,
    done: Added,
) = Screen {
    Form {
        Section { Info("Label", code) }
        Caption("This label isn’t on a roll yet.")
        if (can("filament:write")) {
            Heading("Add a new roll")
            Action("Scan its box") { useNext(code) }
            Choices(Scanned(label = code), done)
            Heading("Or use it on a roll you have")
            Action("Put it on a spool I have") {
                chooseFilament("Choose a spool") { item ->
                    open(item.name) { AttachLabel(item, code, attached) }
                }
            }
        }
    }
}

@Composable
private fun Bench.AttachLabel(item: Row, code: String, attached: (String) -> Unit) = Screen {
    Feed("filaments/${item.id}/spools") { spool ->
        LinkRow({
            confirmation =
                Confirmation(
                    "Put label $code on “${spool.spoolName}”?",
                    "If you have already put a label on this spool, the old one will stop working.",
                    "Use this label",
                ) {
                    write("spools/${spool.id}", row("code" to code), "PATCH")
                    attached("Label $code is on ${spool.spoolName}")
                }
        }) {
            Heading(spool.spoolName)
            Caption(listOfNotNull(spool.grams(), spool.str("location").optional()).joinToString(" · "))
        }
    }
}

private fun Bench.chooseFilament(title: String, chosen: (Row) -> Unit) =
    open(title) {
        Screen {
            Feed("filaments") { item ->
                Box(Modifier.padding(16.dp, 14.dp)) { FilamentLabel(item) { chosen(item) } }
            }
        }
    }

@Composable
private fun Bench.Choices(scanned: Scanned, done: Added) {
    Action("Choose a filament I have") {
        chooseFilament("Choose a filament") { item ->
            open("Add rolls") { AddRolls(scanned, done, filament = item) }
        }
    }
    Action("Find it in the catalogue") {
        open("Filament catalogue") { Catalogue(scanned) { done(scanned, it) } }
    }
    Action("Enter it manually") {
        open("New filament") { FilamentEditor(scanned = scanned) { done(scanned, it) } }
    }
}

/** Finds one spool by its label, for a print log. */
@Composable
internal fun Bench.ScanSpool(found: (Row, Row) -> Unit) {
    val session = remember { ScanSession() }
    Form {
        ScanPane(session) { code ->
            session.watching = false
            launch {
                val result = lookUp(code)
                val spool = result.optJSONObject("spool")
                val filament = result.optJSONObject("filament")
                check(result.str("kind") == "spool" && spool != null && filament != null) {
                    "That isn’t the label of a spool. Scan the PrintBench label on the roll."
                }
                check(!spool.optBoolean("archived")) { "${spool.spoolName} is archived." }
                found(filament, spool)
            }
        }
    }
}

@Composable
private fun FilamentLabel(item: Row, open: (() -> Unit)? = null) =
    Row(
        (if (open == null) wide else wide.clickable(onClick = open)).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(30.dp)
                .background(item.tint, CircleShape)
                .border(1.dp, muted.copy(.24f), CircleShape)
        )
        Column(Modifier.weight(1f)) {
            Heading(item.name)
            Caption(
                listOfNotNull(
                        item.str("brand").optional(),
                        item.str("material"),
                        item.grams("nominalWeight").takeUnless { item.isNull("nominalWeight") },
                    )
                    .joinToString(" · ")
            )
        }
    }

@Composable
private fun Bench.AddRolls(
    scanned: Scanned,
    done: Added,
    filament: Row? = null,
    last: Row? = null,
    match: Row? = null,
    others: List<Row> = emptyList(),
) = Screen {
    val stock =
        rememberSaveable(saver = Stock.Saver) {
            fun known(key: String) = match.str(key, last.str(key)).removeSuffix(".0")
            Stock(scanned, match.str("catalogSizeUuid", last.str("catalogSizeUuid")), known("lowStockThreshold"))
                .apply {
                    created = filament?.id ?: match.str("filamentId")
                    full = known("nominalWeight").ifEmpty { "1000" }
                    tare = known("emptyWeight")
                    cost = known("purchaseCost")
                    location = last.str("location")
                }
        }
    Form {
        Section {
            FilamentLabel(filament ?: match ?: Row())
            Caption(
                if (match != null && match.isNull("filamentId"))
                    "From the catalogue. It will be added to your filaments."
                else "You have this filament. The rolls will be added to it."
            )
        }
        if (others.isNotEmpty())
            Action("It’s a different colour") { chooseMatch(others, scanned, done) }
        if (scanned.label.isNotEmpty()) Section { Info("Label", scanned.label) }
        StockFields(stock)
        Action(if (stock.count == 1) "Add 1 roll" else "Add ${stock.count} rolls", stock.valid && !busy) {
            launch {
                if (stock.created.isEmpty() && match != null)
                    stock.created =
                        write(
                                "filaments",
                                row(
                                        "name" to match.name,
                                        "brand" to match.str("brand"),
                                        "material" to match.str("material"),
                                        "colorName" to match.str("colorName"),
                                        "colorHex" to match.str("colorHex").optional(),
                                        "diameterMm" to match.getDouble("diameterMm"),
                                        "catalogVariantUuid" to match.str("catalogVariantUuid"),
                                    )
                                    .put("nozzleTempC", match.str("nozzleTempC").toDoubleOrNull()?.toInt())
                                    .put("bedTempC", match.str("bedTempC").toDoubleOrNull()?.toInt()),
                            )
                            .getString("id")
                addSpools(stock)
                done(scanned, stock.added)
            }
        }
    }
}

private val reader =
    mapOf(
        DecodeHintType.POSSIBLE_FORMATS to
            listOf(BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
    )

/**
 * Boxes also carry serial numbers, shipping labels and links to a shop. Only a retail barcode or a
 * PrintBench label is worth stopping for.
 */
internal fun scannable(code: String) =
    if ("://" in code) "/s/" in code else code.length in listOf(8, 12, 13) && code.all { it in '0'..'9' }

/**
 * Reads a code from the brightness of each pixel. ZXing looks for bars across the picture in either
 * direction, so trying it again with rows and columns swapped covers every way of holding the phone.
 */
internal fun readCode(luma: ByteArray, stride: Int, width: Int, height: Int): String? {
    fun decode(source: LuminanceSource) =
        try {
            MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)), reader).text
        } catch (_: ReaderException) {
            null
        }
    decode(PlanarYUVLuminanceSource(luma, stride, height, 0, 0, width, height, false))
        ?.takeIf(::scannable)
        ?.let { return it }
    val turned = ByteArray(width * height)
    for (y in 0 until height) for (x in 0 until width) turned[x * height + y] = luma[y * stride + x]
    return decode(PlanarYUVLuminanceSource(turned, height, width, 0, 0, height, width, false))
        ?.takeIf(::scannable)
}

private fun Context.cameraAllowed() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

@Composable
private fun CodeCamera(session: ScanSession, ignoring: String?, found: (String) -> Unit) {
    val context = LocalContext.current
    val exists = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    var allowed by remember { mutableStateOf(context.cameraAllowed()) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    // It may have been allowed in Settings since.
    LifecycleResumeEffect(Unit) {
        allowed = context.cameraAllowed()
        onPauseOrDispose {}
    }
    LaunchedEffect(Unit) {
        if (exists && !allowed && !session.asked) {
            session.asked = true
            permission.launch(Manifest.permission.CAMERA)
        }
    }
    when {
        !exists -> Caption("This device can’t scan barcodes. Type the number instead.")
        allowed -> CodePreview(ignoring, found)
        else -> {
            Caption("Allow camera access to scan barcodes, or type the number.")
            Action("Open Settings") {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    )
                )
            }
        }
    }
}

@Composable
private fun CodePreview(ignoring: String?, found: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(owner) {
        val worker = Executors.newSingleThreadExecutor()
        val code = CompletableDeferred<String>()
        val preview = Preview.Builder().build().apply { surfaceProvider = view.surfaceProvider }
        // The default of 640 by 480 is too coarse for a small barcode.
        val size =
            ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(1280, 720),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                    )
                )
                .build()
        val analysis = ImageAnalysis.Builder().setResolutionSelector(size).build()
        var previous: String? = null
        analysis.setAnalyzer(worker) { image ->
            image.use {
                val plane = it.planes[0]
                // The last row can stop short of a full stride.
                val luma = ByteArray(plane.rowStride * it.height)
                plane.buffer.get(luma, 0, minOf(luma.size, plane.buffer.remaining()))
                val read = readCode(luma, plane.rowStride, it.width, it.height)
                // A blurred frame can pass the check digit by luck, but not twice the same way.
                if (read != null && read == previous && read != ignoring) code.complete(read)
                if (read != null) previous = read
            }
        }
        var provider: ProcessCameraProvider? = null
        try {
            provider = ProcessCameraProvider.awaitInstance(context)
            val camera =
                if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
                    CameraSelector.DEFAULT_BACK_CAMERA
                else CameraSelector.DEFAULT_FRONT_CAMERA
            provider.bindToLifecycle(owner, camera, preview, analysis)
            found(code.await())
        } catch (e: Exception) {
            ensureActive()
            failed = true
        } finally {
            provider?.unbind(preview, analysis)
            worker.shutdown()
        }
    }
    if (failed) Caption("The camera couldn’t start. Type the number instead.")
    else
        AndroidView(
            { view },
            wide.height(300.dp).clip(rounded).semantics {
                contentDescription = "Camera. Point it at the barcode on a box or at a label."
            },
        )
}
