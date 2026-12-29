package com.owlmedia.printbench

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.*

@Composable
fun Bench.PrintPhotos(run: Row) = Screen {
    val model = run.getJSONObject("model")
    val context = LocalContext.current
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var uploadKey by remember { mutableStateOf(UUID.randomUUID()) }
    var photos by remember { mutableStateOf<List<Row>?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(refresh) {
        if (!api.demo) {
            failure = null
            try {
                photos = api.every("prints/${run.id}/photos")
            } catch (e: Exception) {
                coroutineContext.ensureActive()
                failure = e.message ?: "Couldn’t load photos."
            }
        }
    }
    val picker =
        rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
            if (uri != null)
                launch {
                    photo =
                        withContext(Dispatchers.IO) {
                            val resolver = context.contentResolver
                            val image =
                                if (Build.VERSION.SDK_INT >= 28) {
                                    // ImageDecoder respects the camera orientation before stripping
                                    // metadata.
                                    ImageDecoder.decodeBitmap(
                                        ImageDecoder.createSource(resolver, uri)
                                    ) { decoder, info, _ ->
                                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                                        val size = info.size
                                        val scale = maxOf(size.width, size.height) / 3072.0
                                        if (scale > 1)
                                            decoder.setTargetSize(
                                                (size.width / scale).toInt().coerceAtLeast(1),
                                                (size.height / scale).toInt().coerceAtLeast(1),
                                            )
                                    }
                                } else {
                                    val bounds =
                                        BitmapFactory.Options().apply {
                                            inJustDecodeBounds = true
                                            inSampleSize = 1
                                        }
                                    resolver.openInputStream(uri)?.use {
                                        BitmapFactory.decodeStream(it, null, bounds)
                                    }
                                    check(bounds.outWidth > 0 && bounds.outHeight > 0) {
                                        "Choose a readable image."
                                    }
                                    bounds.inJustDecodeBounds = false
                                    while (
                                        maxOf(bounds.outWidth, bounds.outHeight) /
                                            bounds.inSampleSize > 3072
                                    ) bounds.inSampleSize *= 2
                                    checkNotNull(
                                        resolver.openInputStream(uri)?.use {
                                            BitmapFactory.decodeStream(it, null, bounds)
                                        }
                                    ) {
                                        "Couldn’t read this photo."
                                    }
                                }
                            ByteArrayOutputStream().use {
                                check(
                                    image.compress(
                                        android.graphics.Bitmap.CompressFormat.JPEG,
                                        90,
                                        it,
                                    )
                                )
                                it.toByteArray()
                            }
                        }
                    uploadKey = UUID.randomUUID()
                }
        }
    Column(
        Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Heading(model.name)
        if (can("print:write") && (api.demo || photos != null)) {
            Action("Choose photo", !busy) {
                picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            }
            photo?.let { bytes ->
                PreviewPhoto(bytes, Modifier.height(80.dp))
                Action(if (api.demo) "Add to demo" else "Upload to this print", !busy) {
                    launch {
                        if (api.demo)
                            demoPhotos[run.id] = demoPhotos[run.id].orEmpty() + listOf(bytes)
                        else {
                            api.uploadPhoto(run.id, bytes, uploadKey)
                            refresh++
                        }
                        photo = null
                        message = "Photo added to this print."
                    }
                }
            }
        }
        if (api.demo)
            Column(Modifier.verticalScroll(rememberScrollState())) {
                demoPhotos[run.id].orEmpty().forEach { PreviewPhoto(it, Modifier.fillMaxWidth()) }
            }
        else {
            failure?.let { Retry(it) { refresh++ } }
            val records = photos
            if (records == null && failure == null) Caption("Loading photos…")
            if (records?.isEmpty() == true) Caption("No photos yet")
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(records.orEmpty(), key = { it.id }) { item ->
                    var bitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
                    var retry by remember { mutableIntStateOf(0) }
                    var failed by remember { mutableStateOf(false) }
                    LaunchedEffect(retry) {
                        failed = false
                        try {
                            val bytes = api.printPhoto(run.id, item.id)
                            bitmap =
                                withContext(Dispatchers.Default) {
                                    checkNotNull(
                                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                    )
                                }
                        } catch (_: Exception) {
                            coroutineContext.ensureActive()
                            failed = true
                        }
                    }
                    val image = bitmap
                    when {
                        failed -> Action("Retry photo") { retry++ }
                        image == null -> Spacer(Modifier.height(180.dp))
                        else -> {
                            Image(
                                image.asImageBitmap(),
                                item.str("caption", "Print photo"),
                                Modifier.fillMaxWidth(),
                            )
                            item.str("caption").optional()?.let { Caption(it) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewPhoto(bytes: ByteArray, modifier: Modifier) {
    val image =
        remember(bytes) {
            BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply { inSampleSize = 4 },
            )
        }
    if (image != null) Image(image.asImageBitmap(), "Print photo", modifier)
}
