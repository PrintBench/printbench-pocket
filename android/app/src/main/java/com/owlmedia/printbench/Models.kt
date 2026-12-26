package com.owlmedia.printbench

import android.graphics.BitmapFactory
import android.text.format.Formatter
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.net.URI
import kotlinx.coroutines.*

@Composable
private fun Bench.Thumbnail(model: Row) {
    val id = model.str("thumbnailFileId")
    val bitmap by
        produceState<ImageBitmap?>(null, id) {
            if (id.isNotBlank())
                value =
                    withContext(Dispatchers.IO) {
                        runCatching {
                                api.image(id).let {
                                    BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap()
                                }
                            }
                            .getOrNull()
                    }
        }
    Box(
        wide.aspectRatio(1.25f).clip(RoundedCornerShape(12.dp)).background(muted.copy(.09f)),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            ?: Icon(
                Icons.Outlined.ViewInAr,
                null,
                Modifier.size(36.dp).testTag("thumbnail-placeholder"),
                tint = bench,
            )
    }
}

@Composable
private fun Row.sizeText(key: String = "totalSize") =
    if (isNull(key)) "Unknown"
    else Formatter.formatShortFileSize(LocalContext.current, optLong(key))

private val Row.files
    get() = "${optInt("fileCount")} " + if (optInt("fileCount") == 1) "file" else "files"

@Composable
private fun Meta(icon: ImageVector?, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(14.dp), tint = muted)
        Text(
            value,
            color = muted,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Bench.Models(group: Query = emptyMap()) {
    var query by state()
    var liked by rememberSaveable { mutableStateOf(false) }
    val grid: @Composable ColumnScope.() -> Unit = {
        val term =
            if (group.isEmpty()) searchTerm(query, "Search all models") { query = it } else ""
        val path =
            when {
                term.isNotEmpty() -> "search"
                liked -> "me/likes"
                else -> "models"
            }
        Feed(path, if (term.isEmpty()) group else mapOf("q" to term), grid = true) { m ->
            var menu by remember { mutableStateOf(false) }
            Column(
                wide
                    .clip(rounded)
                    .background(panel)
                    .combinedClickable(onLongClick = { menu = true }, onClick = { model(m.id) })
                    .padding(9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Thumbnail(m)
                Text(
                    m.name,
                    fontWeight = Bold,
                    fontSize = 15.sp,
                    lineHeight = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Meta(Icons.AutoMirrored.Outlined.LibraryBooks, m.str("libraryName"))
                    Meta(Icons.Outlined.Folder, m.str("path", "Root"))
                    Meta(
                        Icons.Outlined.Person,
                        m.optJSONObject("creator")
                            .str("name", if (m.isNull("creatorId")) "Unassigned" else "See details"),
                    )
                    Meta(
                        Icons.Outlined.Layers,
                        if (m.isNull("collections")) "See details"
                        else
                            m.items("collections")
                                .joinToString { it.name }
                                .ifEmpty { "No collection" },
                    )
                    Meta(null, "${m.sizeText()} · ${m.files}")
                }
                if (menu)
                    DropdownMenu(true, { menu = false }) {
                        modelActions(m, false).forEach { (title, run) ->
                            DropdownMenuItem(
                                { Text(title) },
                                {
                                    menu = false
                                    run()
                                },
                            )
                        }
                    }
            }
        }
    }
    if (group.isNotEmpty()) {
        Screen(content = grid)
        return
    }
    Column(Modifier.fillMaxSize()) {
        val compact = with(LocalDensity.current) {
            LocalWindowInfo.current.containerSize.width.toDp() < 360.dp || fontScale > 1.3f
        }
        CenterAlignedTopAppBar(
            title = {
                Text(
                    tabs[tab],
                    fontWeight = Bold,
                    fontSize = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = { ConnectionButton(compact = compact) },
            actions = {
                Glyph(Icons.Outlined.Layers, "Collections") {
                    open("Collections") { ModelCollections() }
                }
                Glyph(Icons.Outlined.Add, "Import from URL") {
                    open("Import from URL") { Transfer(null) }
                }
                IconButton({ liked = !liked }, enabled = query.isEmpty()) {
                    Icon(
                        if (liked) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                        if (liked) "Show all" else "Show liked",
                        tint = if (query.isEmpty()) bench else muted,
                    )
                }
            },
            expandedHeight = 52.dp,
            windowInsets = WindowInsets(0),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        )
        grid()
    }
}

@Composable
private fun Bench.ModelCollections() = Screen {
    Feed("collections") { collection ->
        LinkRow({ open(collection.name) { Models(mapOf("collectionId" to collection.id)) } }) {
            Heading(collection.name)
        }
    }
}

fun Bench.model(id: String): Unit = open("Model") { ModelDetail(id) }

private fun Bench.modelActions(m: Row, detail: Boolean) =
    buildMap<String, () -> Unit> {
        if (can("queue:write"))
            put("Add to queue") { open("New request") { RequestEditor(model = m) } }
        if (can("model:write")) {
            put("Add to collection") { open("Add to collection") { Collections(m) } }
            put("Move model") { open("Move model") { Transfer(m) } }
        }
        if (can("model:delete")) put("Delete model") { remove("models/${m.id}", m.name, detail) }
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Bench.ModelDetail(id: String) = Screen {
    val path = "models/$id"
    Detail(path) { m ->
        Section {
            Thumbnail(m)
            Text(m.name, fontSize = 22.sp, fontWeight = Bold)
            Caption("${m.files} · ${m.optInt("printCount")} prints")
            val tags = m.words("tags")
            if (tags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tags.forEach { tag ->
                        Text(
                            tag,
                            Modifier.background(bench.copy(alpha = .12f), CircleShape)
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            color = bench,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
            if (m.str("notes").isNotEmpty()) Text(m.str("notes"))
        }
        if (can("like:write")) {
            val liked = m.optBoolean("liked")
            Action(if (liked) "Unlike" else "Like") {
                save("$path/like", null, if (liked) "DELETE" else "PUT", 0)
            }
        }
        modelActions(m, true).forEach { (title, action) ->
            Action(title, danger = title == "Delete model", run = action)
        }
        if (can("print:write")) Action("Log print") { open("Log print") { PrintEditor(model = m) } }
        if (can("model:write"))
            Action("Edit model") {
                open("Edit model") {
                    var name by state(m.name)
                    var notes by state(m.str("notes"))
                    Screen {
                        Form {
                            Field("Name", name) { name = it }
                            Field("Notes", notes, multiline = true) { notes = it }
                            Action("Save", name.isNotBlank()) {
                                save(
                                    path,
                                    row("name" to name.trim(), "notes" to notes.optional()),
                                    "PATCH",
                                )
                            }
                        }
                    }
                }
            }
        Section("Details") {
            Info("Library", m.str("libraryName"))
            Info("Folder", m.str("path", "Root"))
            Info("Size", m.sizeText())
            m.optJSONObject("creator")?.let { GroupLink("Creator", it) }
                ?: Info("Creator", "Unassigned")
            if (m.items("collections").isEmpty()) Info("Collection", "None")
            m.items("collections").forEach { GroupLink("Collection", it) }
        }
        Section("Files") {
            m.items("files").forEach { file ->
                val send =
                    can("printer:read") &&
                        can("printer:send") &&
                        !file.optBoolean("missing") &&
                        file.str("extension").lowercase() in
                            listOf("gcode", "bgcode", "sl1", "sl1s", "ctb", "3mf")
                Column(
                    wide
                        .clickable(send) { open("Send file") { SendFile(file) } }
                        .padding(vertical = 6.dp)
                ) {
                    Text(
                        file.str("filename"),
                        color = if (send) bench else LocalContentColor.current,
                    )
                    Caption(if (file.optBoolean("missing")) "Missing" else file.sizeText("size"))
                }
            }
        }
    }
}

@Composable
private fun Bench.GroupLink(title: String, group: Row) {
    Row(
        wide
            .clickable { open(group.name) { Models(mapOf(title.lowercase() + "Id" to group.id)) } }
            .padding(vertical = 8.dp)
    ) {
        Text(title, Modifier.weight(1f))
        Text(group.name, Modifier.widthIn(max = 190.dp), color = bench)
        Icon(Icons.Outlined.ChevronRight, null, tint = muted)
    }
}

@Composable
private fun Bench.Collections(m: Row) = Screen {
    var members by remember { mutableStateOf<Set<String>?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(revision) {
        try {
            members = api.call("models/${m.id}").items("collections").map { it.id }.toSet()
        } catch (e: Exception) {
            failure = e.message
        }
    }
    if (members != null)
        Feed("collections") { collection ->
            val joined = collection.id in members.orEmpty()
            Action(collection.name + if (joined) "  ✓" else "  ＋", !joined) {
                save("models/${m.id}/collections/${collection.id}", null, "PUT")
            }
        }
    else failure?.let { Retry(it) { revision++ } } ?: CircularProgressIndicator()
}

fun validLink(value: String) =
    runCatching {
            val uri = URI(value.trim())
            uri.host != null &&
                uri.userInfo == null &&
                uri.scheme.lowercase() in listOf("http", "https")
        }
        .getOrDefault(false)

@Composable
private fun Bench.Transfer(m: Row?) = Screen {
    if (!can("library:read") || (m == null && !can("model:upload"))) {
        Form {
            Text(
                "Reconnect with library:read" +
                    if (m == null) " and model:upload access." else " access."
            )
        }
        return@Screen
    }
    var input by state()
    var destination by state()
    var library by state()
    var result by state()
    var imported by state()
    var job by state()
    var pending by remember { mutableStateOf(false) }
    var failure by state()
    var choosing by remember { mutableStateOf(false) }
    if (choosing) {
        androidx.activity.compose.BackHandler { choosing = false }
        Action("Cancel") { choosing = false }
        Feed("libraries", mapOf("acceptsUploads" to "true")) { l ->
            Action(
                l.name + if (l.id == m?.str("libraryId")) " · Current" else "",
                l.id != m?.str("libraryId"),
            ) {
                destination = l.id
                library = l.name
                choosing = false
            }
        }
        return@Screen
    }
    LaunchedEffect(pending) {
        if (!pending) return@LaunchedEffect
        failure = ""
        try {
            for (i in 1..30) {
                if (m != null) {
                    if (api.call("models/${m.id}").str("libraryId") == destination) {
                        result = "Moved to $library"
                        break
                    }
                } else {
                    val check = api.call("imports/$job")
                    when (check.str("state")) {
                        "complete" -> {
                            imported = check.str("modelPublicId")
                            result = "Model imported"
                            break
                        }
                        "failed" -> {
                            job = ""
                            error(check.str("error", "Import failed"))
                        }
                    }
                }
                delay(2000)
            }
            if (result.isEmpty()) {
                if (m != null)
                    result = "Move queued. Refresh the model later to confirm its location."
                else failure = "Still waiting for the server. Check again in a moment."
            }
            revision++
        } catch (e: Exception) {
            ensureActive()
            if (m == null) failure = e.message.orEmpty()
            else result = "Move queued. Refresh the model to check its location."
        } finally {
            pending = false
        }
    }
    Form {
        if (result.isNotEmpty()) {
            Section { Heading(result) }
            if (imported.isNotEmpty()) Action("View imported model") { model(imported) }
            Action("Done") { back() }
        } else {
            val editable = job.isEmpty() && !pending
            if (m != null)
                Section("Move from " + m.str("libraryName")) {
                    Heading(m.name)
                    Caption(m.str("path"))
                }
            Field(
                if (m == null) "Paste a model URL" else "New relative path (optional)",
                input,
                editable,
            ) {
                input = it
            }
            Caption(
                if (m == null)
                    "Use a MakerWorld or Thingiverse model page. Printables only allows downloads in a browser, so upload those files in PrintBench instead."
                else
                    "Leave blank to keep the current folder. Notes, collections and share links stay with the model."
            )
            Action(library.ifEmpty { "Choose library" }, editable) { choosing = true }
            if (failure.isNotEmpty()) Text(failure, color = MaterialTheme.colorScheme.error)
            if (pending) {
                CircularProgressIndicator()
                Caption("Accepted jobs continue on the server if you leave.")
            } else if (destination.isNotBlank())
                Action(
                    when {
                        job.isNotEmpty() -> "Check import status"
                        m == null -> "Import model"
                        else -> "Move to $library"
                    },
                    m != null || validLink(input),
                ) {
                    launch {
                        if (m != null) {
                            val data = row("destinationLibraryId" to destination)
                            input.optional()?.let { data.put("destinationPath", it) }
                            write("models/${m.id}/move", data)
                        } else if (job.isEmpty()) {
                            val response =
                                api.call(
                                    "imports",
                                    method = "POST",
                                    body = row("url" to input.trim(), "libraryId" to destination),
                                )
                            job = response.getString("id")
                        }
                        pending = true
                    }
                }
        }
    }
}
