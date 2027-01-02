package com.owlmedia.printbench

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.*

/** A photo on its way to the server. */
class PhotoUpload(val read: suspend () -> ByteArray) {
    /** Also the idempotency key, so trying again cannot add the photo twice. */
    val id: UUID = UUID.randomUUID()
    var jpeg: ByteArray? = null
    var preview by mutableStateOf<ImageBitmap?>(null)
    var failure by mutableStateOf<String?>(null)
}

/**
 * One copy of each print's photos, so history, print details and the photo screens agree. Uploads
 * live here too. They carry on when the screen that started them closes.
 */
class PhotoStore(private val api: Api, private val scope: CoroutineScope) {
    val photos = mutableStateMapOf<String, List<Row>>()
    val uploads = mutableStateMapOf<String, List<PhotoUpload>>()
    val failures = mutableStateMapOf<String, String>()

    /** Null until a server answers. Earlier servers can add photos but not remove them. */
    var removable by mutableStateOf<Boolean?>(null)
        private set

    private val thumbnails = LruCache<String, ImageBitmap>(200)

    /** Counts local changes, so a list requested before one cannot undo it. */
    private val changes = mutableMapOf<String, Int>()

    private fun changed(run: String) {
        changes[run] = (changes[run] ?: 0) + 1
    }

    suspend fun load(run: String) {
        val change = changes[run]
        try {
            val list = api.every("prints/$run/photos")
            if (changes[run] != change) return
            photos[run] = list
            failures.remove(run)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            failures[run] = e.message ?: "Couldn’t load photos."
        }
    }

    fun thumbnail(photo: String): ImageBitmap? = thumbnails[photo]

    suspend fun image(run: String, photo: String, thumbnail: Boolean): ImageBitmap {
        if (thumbnail) thumbnails[photo]?.let { return it }
        val image = decode(api.printPhoto(run, photo, thumbnail), if (thumbnail) 480 else 3072)
        if (thumbnail) thumbnails.put(photo, image)
        return image
    }

    fun add(run: String, photos: List<suspend () -> ByteArray>) {
        val added = photos.map { PhotoUpload(it) }
        uploads[run] = uploads[run].orEmpty() + added
        scope.launch { added.forEach { send(run, it) } }
    }

    fun retry(run: String, upload: PhotoUpload) {
        scope.launch { send(run, upload) }
    }

    fun discard(run: String, upload: PhotoUpload) {
        uploads[run] = uploads[run].orEmpty() - upload
    }

    private suspend fun send(run: String, upload: PhotoUpload) {
        if (upload !in uploads[run].orEmpty()) return
        upload.failure = null
        try {
            val jpeg = upload.jpeg ?: upload.read().also { upload.jpeg = it }
            val preview = upload.preview ?: decode(jpeg, 480).also { upload.preview = it }
            val id = api.uploadPhoto(run, jpeg, upload.id)
            changed(run)
            thumbnails.put(id, preview)
            discard(run, upload)
            val known = photos[run]
            if (known == null) load(run)
            else if (known.none { it.id == id }) photos[run] = listOf(row("id" to id)) + known
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            upload.failure = e.message ?: "Couldn’t add this photo."
        }
    }

    suspend fun remove(run: String, photo: String) {
        api.call("prints/$run/photos/$photo", method = "DELETE")
        changed(run)
        photos[run] = photos[run].orEmpty().filterNot { it.id == photo }
    }

    /** Ask once. A failed check leaves the answer unknown, so the next visit asks again. */
    suspend fun checkRemoval(run: String, photo: String) {
        if (removable != null) return
        try {
            removable = api.allows("DELETE", "prints/$run/photos/$photo")
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
        }
    }

    private suspend fun decode(bytes: ByteArray, size: Int): ImageBitmap =
        withContext(Dispatchers.Default) {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            options.inJustDecodeBounds = false
            options.inSampleSize = 1
            while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > size)
                options.inSampleSize *= 2
            checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)) {
                "Couldn’t read this photo."
            }.asImageBitmap()
        }
}

/** The chosen picture as a JPEG no larger than 3072 pixels, without its metadata. */
private suspend fun readPhoto(resolver: ContentResolver, uri: Uri): ByteArray =
    withContext(Dispatchers.IO) {
        val image =
            if (Build.VERSION.SDK_INT >= 28) {
                // ImageDecoder respects the camera orientation before stripping metadata.
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _
                    ->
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
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                check(bounds.outWidth > 0 && bounds.outHeight > 0) { "Choose a readable image." }
                bounds.inJustDecodeBounds = false
                while (maxOf(bounds.outWidth, bounds.outHeight) / bounds.inSampleSize > 3072)
                    bounds.inSampleSize *= 2
                checkNotNull(
                    resolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                ) {
                    "Couldn’t read this photo."
                }
            }
        ByteArrayOutputStream().use {
            check(image.compress(Bitmap.CompressFormat.JPEG, 90, it))
            it.toByteArray()
        }
    }

/** Opens the system photo picker for a print. Keep this on the screen, not in a list row. */
@Composable
fun Bench.photoPicker(): (String) -> Unit {
    val resolver = LocalContext.current.contentResolver
    var target by rememberSaveable { mutableStateOf("") }
    val picker =
        rememberLauncherForActivityResult(PickMultipleVisualMedia(10)) { chosen ->
            if (chosen.isNotEmpty())
                photos.add(target, chosen.map { uri -> suspend { readPhoto(resolver, uri) } })
        }
    return { run ->
        target = run
        picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    }
}

@Composable
private fun Bench.PhotoThumbnail(run: String, photo: Row, label: String, modifier: Modifier) {
    val image by
        produceState(photos.thumbnail(photo.id), photo.id) {
            if (value == null)
                value =
                    try {
                        photos.image(run, photo.id, thumbnail = true)
                    } catch (_: Exception) {
                        ensureActive()
                        null
                    }
        }
    Box(
        modifier.background(MaterialTheme.colorScheme.surfaceVariant).semantics {
            contentDescription = label
        },
        contentAlignment = Alignment.Center,
    ) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Icon(
                Icons.Outlined.Image,
                null,
                Modifier.testTag("thumbnail-placeholder"),
                tint = muted,
            )
    }
}

@Composable
private fun Bench.UploadTile(run: String, upload: PhotoUpload, modifier: Modifier) {
    val failure = upload.failure
    var menu by remember { mutableStateOf(false) }
    Box(
        modifier
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(failure != null) { menu = true }
            .semantics {
                contentDescription =
                    if (failure == null) "Adding photo" else "Photo not added. $failure"
            },
        contentAlignment = Alignment.Center,
    ) {
        upload.preview?.let {
            Image(it, null, Modifier.fillMaxSize().alpha(.5f), contentScale = ContentScale.Crop)
        }
        if (failure == null) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        else Icon(Icons.Outlined.ErrorOutline, null, tint = critical)
        DropdownMenu(menu, { menu = false }) {
            Box(Modifier.widthIn(max = 260.dp).padding(12.dp, 6.dp)) { Caption(failure.orEmpty()) }
            DropdownMenuItem(
                { Text("Try again") },
                {
                    menu = false
                    photos.retry(run, upload)
                },
            )
            DropdownMenuItem(
                { Text("Discard") },
                {
                    menu = false
                    photos.discard(run, upload)
                },
            )
        }
    }
}

/**
 * A print's newest photos with a tile for adding more. Print details explain a failure. A history
 * card leaves the strip out instead.
 */
@Composable
fun Bench.PhotoStrip(run: Row, detailed: Boolean = false, add: (String) -> Unit) {
    val model = run.optJSONObject("model").str("name", "this print")
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(run.id, revision, attempt) { photos.load(run.id) }
    val known = photos.photos[run.id]
    val uploads = photos.uploads[run.id].orEmpty()
    val failure = photos.failures[run.id]
    val edit = can("print:write")
    if (known == null && uploads.isEmpty() && failure != null) {
        if (detailed) {
            Caption(failure)
            Action("Retry") { attempt++ }
        }
        return
    }
    if (!edit && known.isNullOrEmpty() && uploads.isEmpty()) {
        if (detailed) Caption(if (known == null) "Loading photos…" else "No photos yet")
        return
    }
    val limit = 3
    val tile =
        Modifier.size((56 * LocalDensity.current.fontScale.coerceIn(1f, 1.3f)).dp)
            .clip(RoundedCornerShape(8.dp))
    Row(
        Modifier.padding(top = if (detailed) 0.dp else 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        uploads.take(limit).forEach { key(it.id) { UploadTile(run.id, it, tile) } }
        val all = known.orEmpty()
        val shown = all.take((limit - uploads.size).coerceAtLeast(0))
        val hidden = all.size - shown.size + (uploads.size - limit).coerceAtLeast(0)
        shown.forEachIndexed { index, photo ->
            key(photo.id) {
                Box(tile.clickable { open("Print photos") { PrintPhotos(run) } }) {
                    PhotoThumbnail(
                        run.id,
                        photo,
                        "Photo ${index + 1} of ${all.size}, $model",
                        Modifier.fillMaxSize(),
                    )
                    if (hidden > 0 && index == shown.lastIndex)
                        Box(
                            Modifier.fillMaxSize().background(Color.Black.copy(.5f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("+$hidden", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                }
            }
        }
        if (edit)
            Box(
                tile.background(highlight).clickable(known != null, role = Role.Button) {
                    add(run.id)
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Add, "Add photos to $model", tint = bench)
            }
    }
}

@Composable
fun Bench.PrintPhotos(run: Row) {
    val add = photoPicker()
    val edit = can("print:write")
    val known = photos.photos[run.id]
    val uploads = photos.uploads[run.id].orEmpty()
    var loading by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(run.id, attempt) {
        loading = true
        photos.load(run.id)
        loading = false
    }
    val first = known?.firstOrNull()?.id
    LaunchedEffect(first) { if (edit && first != null) photos.checkRemoval(run.id, first) }
    Screen({
        if (edit && known != null) Glyph(Icons.Outlined.Add, "Add photos") { add(run.id) }
    }) {
        PullToRefreshBox(loading && known != null, { attempt++ }, Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                GridCells.Adaptive(110.dp),
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(uploads, key = { it.id.toString() }) {
                    UploadTile(run.id, it, Modifier.aspectRatio(1f))
                }
                itemsIndexed(known.orEmpty(), key = { _, photo -> photo.id }) { index, photo ->
                    PhotoCell(run, photo, "Photo ${index + 1} of ${known?.size}", edit)
                }
                if (known.isNullOrEmpty() && uploads.isEmpty())
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        val failure = photos.failures[run.id]
                        Box(wide.padding(16.dp, 90.dp), contentAlignment = Alignment.Center) {
                            when {
                                known != null -> Heading("No photos yet")
                                failure != null -> Column { Retry(failure) { attempt++ } }
                                else -> CircularProgressIndicator()
                            }
                        }
                    }
            }
        }
    }
}

@Composable
private fun Bench.PhotoCell(run: Row, photo: Row, label: String, edit: Boolean) {
    var menu by remember { mutableStateOf(false) }
    val removable = photos.removable
    Box(
        Modifier.aspectRatio(1f)
            .combinedClickable(
                onLongClickLabel = "Photo actions".takeIf { edit && removable != null },
                onLongClick = { menu = edit && removable != null },
                onClick = { open("Photo") { PhotoViewer(run, photo.id) } },
            )
    ) {
        PhotoThumbnail(run.id, photo, photo.str("caption", label), Modifier.fillMaxSize())
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(
                {
                    Column {
                        Text("Remove photo")
                        if (removable == false)
                            Caption("This PrintBench server can’t remove photos yet")
                    }
                },
                {
                    menu = false
                    confirmRemoval(run.id, photo.id)
                },
                leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                enabled = removable == true,
            )
        }
    }
}

private fun Bench.confirmRemoval(run: String, photo: String) {
    confirmation =
        Confirmation(
            "Remove this photo?",
            "This permanently removes the photo from this print and its model.",
            "Remove",
        ) {
            photos.remove(run, photo)
        }
}

@Composable
private fun Bench.PhotoViewer(run: Row, start: String) {
    val all = photos.photos[run.id].orEmpty()
    val pager = rememberPagerState(all.indexOfFirst { it.id == start }.coerceAtLeast(0)) { all.size }
    LaunchedEffect(all.isEmpty()) { if (all.isEmpty()) back() }
    Screen({
        if (can("print:write") && photos.removable == true)
            Glyph(Icons.Outlined.Delete, "Remove photo") {
                all.getOrNull(pager.currentPage)?.let { confirmRemoval(run.id, it.id) }
            }
    }) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { all.getOrNull(it)?.id ?: it }) { page ->
            all.getOrNull(page)?.let {
                PhotoPage(run.id, it, "Photo ${page + 1} of ${all.size}")
            }
        }
    }
}

@Composable
private fun Bench.PhotoPage(run: String, photo: Row, label: String) {
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        failure = null
        try {
            image = photos.image(run, photo.id, thumbnail = false)
        } catch (e: Exception) {
            ensureActive()
            failure = e.message ?: "Couldn’t load this photo."
        }
    }
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val shown = image
        val problem = failure
        when {
            shown != null -> {
                ZoomablePhoto(shown, photo.str("caption", label), Modifier.weight(1f))
                photo.str("caption").optional()?.let {
                    Box(Modifier.padding(16.dp)) { Caption(it) }
                }
            }
            problem != null -> Column(Modifier.padding(16.dp)) { Retry(problem) { attempt++ } }
            else -> CircularProgressIndicator()
        }
    }
}

/** Pinch or double-tap to zoom. At normal size, drags go to the pager. */
@Composable
private fun ZoomablePhoto(image: ImageBitmap, label: String, modifier: Modifier) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun move(zoom: Float, pan: Offset) {
        scale = (scale * zoom).coerceIn(1f, 5f)
        val x = size.width * (scale - 1) / 2
        val y = size.height * (scale - 1) / 2
        offset = Offset((offset.x + pan.x).coerceIn(-x, x), (offset.y + pan.y).coerceIn(-y, y))
    }
    Image(
        image,
        label,
        modifier
            .fillMaxWidth()
            .clipToBounds()
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { move(if (scale > 1f) 1 / scale else 2.5f, Offset.Zero) })
            }
            .transformable(
                rememberTransformableState { zoom, pan, _ -> move(zoom, pan) },
                canPan = { scale > 1f },
            )
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        contentScale = ContentScale.Fit,
    )
}
