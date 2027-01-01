package com.owlmedia.printbench

import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.io.File
import kotlinx.coroutines.*

@Composable
fun Bench.Download(path: String, name: String, label: String) {
    val context = LocalContext.current
    var saved by remember(path) { mutableStateOf<android.net.Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) launch {
            try {
                withContext(Dispatchers.IO) {
                    val tmp = File.createTempFile("export", null, context.cacheDir)
                    try {
                        (api as Remote).download(path, tmp)
                        requireNotNull(context.contentResolver.openOutputStream(uri)).use { out ->
                            tmp.inputStream().use { it.copyTo(out) }
                        }
                    } finally { tmp.delete() }
                }
                saved = uri
                message = "File saved."
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                message = "Couldn’t save this file. Check your connection, permissions and free space."
            }
        }
    }
    saved?.let { uri ->
        Action("Share " + name) {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = context.contentResolver.getType(uri) ?: "application/octet-stream"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, "Share file"))
        }
    }
    Action(label, !busy) { picker.launch(name.replace('/', '_').replace('\\', '_')) }
}

@Composable
fun Bench.UploadFile() = Screen {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<android.net.Uri?>(null) }
    var filename by state()
    var library by remember { mutableStateOf<Row?>(null) }
    var selecting by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(-1f) }
    var status by state()
    var ticket by state()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            source = uri
            filename = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
        }
    }
    if (selecting) {
        androidx.activity.compose.BackHandler { selecting = false }
        Feed("libraries", mapOf("acceptsUploads" to "true")) { item ->
            Action(item.name) { library = item; selecting = false }
        }
        return@Screen
    }
    Form {
        val ready = progress < 0 && ticket.isEmpty()
        Action("Choose file", ready) { picker.launch(arrayOf("*/*")) }
        Field("Filename", filename, ready) { filename = it }
        Action(library?.name ?: "Choose library", ready) { selecting = true }
        if (ready) Action("Upload", source != null && library != null && filename.isNotBlank()) {
            val uri = source ?: return@Action
            val destination = library!!.id
            val name = filename.trim()
            progress = 0f
            scope.launch {
                try {
                    status = "Preparing file…"
                    ticket = withContext(Dispatchers.IO) {
                        val tmp = File.createTempFile("upload", null, context.cacheDir)
                        try {
                            requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                                tmp.outputStream().use { output ->
                                    val buffer = ByteArray(128 * 1024)
                                    var length = 0L
                                    while (true) {
                                        ensureActive()
                                        val n = input.read(buffer)
                                        if (n == -1) break
                                        length += n
                                        require(length <= 8589934592L)
                                        output.write(buffer, 0, n)
                                    }
                                }
                            }
                            (api as Remote).upload(destination, name, tmp) { progress = it }
                        } finally { tmp.delete() }
                    }
                    status = "Uploaded. Waiting for indexing."
                    revision++
                } catch (_: Exception) {
                    ensureActive()
                    status = "Upload interrupted. Check the library before trying again."
                } finally { progress = -1f }
            }
        }
        if (progress >= 0) LinearProgressIndicator(progress = { progress }, modifier = wide)
        if (status.isNotEmpty()) Caption(status)
        if (ticket.isNotEmpty()) Action("Check upload") {
            launch {
                val result = api.call("uploads/$ticket")
                status = result.str("error", result.str("state").pretty())
                revision++
                if (can("model:read")) result.str("modelPublicId").optional()?.let { model(it) }
            }
        }
    }
}
