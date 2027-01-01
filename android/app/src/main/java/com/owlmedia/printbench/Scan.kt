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

/** Lives with the page, because a page's own state is put away while another one covers it. */
class ScanSession {
    /** Off once something is read. A box left in view would otherwise be read again straight away. */
    var watching by mutableStateOf(true)
    var saved by mutableStateOf(false)
    var typed by mutableStateOf("")
    var asked = false
}

fun Bench.scanRolls() {
    val session = ScanSession()
    open("Scan barcode") { ScanRolls(session) }
}

@Composable
private fun Bench.ScanRolls(session: ScanSession) = Screen {
    val pages = stack
    val depth = remember { pages.size }
    fun look(code: String) {
        session.watching = false
        session.saved = false
        launch {
            val found = api.call("filament-lookup", mapOf("code" to code.trim()))
            showScan(found) {
                while (pages.size > depth) pages.removeAt(pages.lastIndex)
                session.typed = ""
                session.saved = true
            }
        }
    }
    Form {
        if (session.saved) Text("Saved to your filaments", color = green)
        when {
            session.watching -> CodeCamera(session, ::look)
            busy -> Caption("Looking it up…")
            else ->
                Action(if (session.saved) "Scan the next roll" else "Scan again") {
                    session.saved = false
                    session.watching = true
                }
        }
        Section("Or type it") {
            Field("Number under the barcode", session.typed) { session.typed = it }
        }
        Action("Look up", session.typed.isNotBlank() && !busy) { look(session.typed) }
    }
}

private fun Bench.showScan(found: Row, done: () -> Unit) {
    val spool = found.optJSONObject("spool")
    val filament = found.optJSONObject("filament")
    val kind = found.str("kind")
    if (kind == "spool" && spool != null) return open(spool.spoolName) { Spool(spool) }
    check(kind != "unused_label") {
        "That label isn’t on a spool. Scan the barcode on the box to add a roll."
    }
    val barcode =
        checkNotNull(found.str("barcode").optional()) {
            "PrintBench can’t save that code. Use the barcode with a number under it."
        }
    val matches = found.items("matches")
    val archived = filament?.optBoolean("archived") == true
    when {
        filament != null && spool != null && !archived ->
            open("Add rolls") {
                AddRolls(
                    barcode,
                    done,
                    filament = filament,
                    last = spool,
                    others = matches.filter { it.str("filamentId") != filament.id },
                )
            }
        matches.size == 1 -> open("Add rolls") { AddRolls(barcode, done, match = matches[0]) }
        matches.isNotEmpty() -> chooseMatch(matches, barcode, done)
        else ->
            open("New barcode") {
                UnknownBarcode(barcode, filament?.name.takeIf { archived }, done)
            }
    }
}

private fun Bench.chooseMatch(matches: List<Row>, barcode: String, done: () -> Unit): Unit =
    open("Which roll is it?") {
        Screen {
            Form {
                Caption("This barcode is used for more than one roll. Choose yours.")
                matches.forEach { match ->
                    Section {
                        FilamentLabel(match) {
                            open("Add rolls") { AddRolls(barcode, done, match = match) }
                        }
                    }
                }
            }
        }
    }

@Composable
private fun Bench.UnknownBarcode(barcode: String, archived: String?, done: () -> Unit) = Screen {
    Form {
        Section { Info("Barcode", barcode) }
        if (archived != null)
            Caption("Your last roll was $archived, which is archived. Restore it on the web to use it again.")
        Caption("Tell PrintBench what this is once and it will know the barcode next time.")
        Action("Choose a filament I have") {
            open("Choose a filament") {
                Screen {
                    Feed("filaments") { item ->
                        Box(Modifier.padding(16.dp, 14.dp)) {
                            FilamentLabel(item) {
                                open("Add rolls") { AddRolls(barcode, done, filament = item) }
                            }
                        }
                    }
                }
            }
        }
        Action("Find it in the catalogue") {
            open("Filament catalogue") { Catalogue(barcode, done) }
        }
        Action("Enter it manually") {
            open("New filament") { FilamentEditor(barcode = barcode, done = done) }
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
    barcode: String,
    done: () -> Unit,
    filament: Row? = null,
    last: Row? = null,
    match: Row? = null,
    others: List<Row> = emptyList(),
) = Screen {
    val stock =
        rememberSaveable(saver = Stock.Saver) {
            fun known(key: String) = match.str(key, last.str(key)).removeSuffix(".0")
            Stock(1, barcode, match.str("catalogSizeUuid", last.str("catalogSizeUuid")), known("lowStockThreshold"))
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
            Action("It’s a different colour") { chooseMatch(others, barcode, done) }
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
                done()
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
private fun CodeCamera(session: ScanSession, found: (String) -> Unit) {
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
        allowed -> CodePreview(found)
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
private fun CodePreview(found: (String) -> Unit) {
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
                if (read != null && read == previous) code.complete(read)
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
                contentDescription = "Camera. Point it at the barcode on the box."
            },
        )
}
