package com.owlmedia.printbench

import android.graphics.BitmapFactory
import android.text.format.Formatter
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.net.URI
import kotlinx.coroutines.*

@Composable
private fun Bench.Thumbnail(model: Row, detail: Boolean = false) {
    val dark = LocalDarkTheme.current
    val palette = remember(dark) {
        if (dark)
            listOf(0xff17393d, 0xff283328, 0xff3f302e, 0xff363428, 0xff302c44, 0xff393328, 0xff233447)
        else
            listOf(0xffd6e9e6, 0xffe4e9d9, 0xffefdfd6, 0xffe6e3d5, 0xffe4dfef, 0xffebe4d5, 0xffd9e5f1)
    }
    val tint = Color(palette[model.id.toByteArray().sumOf { it.toInt() and 255 } % palette.size])
    val id = model.str("thumbnailFileId")
    val bitmap by
        produceState<ImageBitmap?>(null, id) {
            value = null
            if (id.isNotBlank())
                value =
                    withContext(Dispatchers.IO) {
                        runCatching {
                                api.image(id).let {
                                    if (detail) api.device?.capture("files/$id/thumbnail", it)
                                    BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap()
                                }
                            }
                            .getOrNull()
                    }
        }
    Box(
        wide.aspectRatio(if (detail) 1.45f else 4f / 3)
            .background(tint)
            .background(Brush.linearGradient(listOf(Color.White.copy(.18f), Color.Transparent))),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let {
            Image(
                it, null, Modifier.fillMaxSize().padding(if (detail) 16.dp else 9.dp),
                contentScale = ContentScale.Fit,
            )
        }
            ?: Icon(
                Icons.Outlined.ViewInAr,
                null,
                Modifier.size(36.dp).testTag("thumbnail-placeholder"),
                tint = muted,
            )
        val format = model.optJSONArray("files")?.optJSONObject(0).str("extension")
        if (format.isNotBlank())
            Text(
                format.uppercase(),
                Modifier.align(Alignment.BottomEnd).padding(8.dp)
                    .background(Color.Black.copy(.50f), RoundedCornerShape(4.dp)).padding(6.dp, 3.dp),
                color = Color.White,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontFamily = FontFamily.Monospace,
            )
        if (!detail && model.optBoolean("liked"))
            Icon(Icons.Outlined.Favorite, "Liked",
                Modifier.align(Alignment.TopStart).padding(8.dp).background(panel, CircleShape)
                    .padding(6.dp).size(14.dp), tint = critical)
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
            maxLines = if (LocalDensity.current.fontScale > 1.3f) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val quickFilters = mapOf("creator" to "creatorId", "collection" to "collectionId", "tag" to "tagId")

@Composable
private fun Bench.QuickResults(hits: List<Row>, showAll: () -> Unit) {
    Form {
        hits.forEach { hit ->
            val kind = hit.str("kind")
            val name = hit.str("label")
            LinkRow({
                if (kind == "model") model(hit.str("publicId"))
                else open(name) { Models(mapOf(quickFilters.getValue(kind) to hit.id)) }
            }) {
                Heading(name)
                Caption(listOfNotNull(kind.pretty(), hit.str("detail").optional()).joinToString(" · "))
            }
        }
        Action("Search all models", run = showAll)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Bench.Models(group: Query = emptyMap()) {
    var query by state()
    var liked by rememberSaveable { mutableStateOf(false) }
    val grid: @Composable ColumnScope.() -> Unit = grid@{
        val term =
            if (group.isEmpty()) searchTerm(query, "Search all models") { query = it } else ""
        var submitted by rememberSaveable(query) { mutableStateOf(false) }
        if (query.isNotBlank() && term != query.trim()) return@grid
        if (!submitted && term.length in 1..200) {
            var hits by remember(term) { mutableStateOf<List<Row>?>(null) }
            LaunchedEffect(term, revision) {
                hits = try {
                    api.call("search/quick", mapOf("q" to term)).items("data").filter {
                        it.str("kind") in quickFilters ||
                            (it.str("kind") == "model" && it.str("publicId").isNotBlank())
                    }
                } catch (_: Exception) {
                    ensureActive()
                    emptyList() // Fall back to the full search on older servers.
                }
            }
            val results = hits
            if (results == null) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                return@grid
            }
            if (results.isNotEmpty()) {
                QuickResults(results) { submitted = true }
                return@grid
            }
        }
        val path =
            when {
                term.isNotEmpty() -> "search"
                liked -> "me/likes"
                else -> "models"
            }
        Feed(path, if (term.isEmpty()) group else mapOf("q" to term), grid = true) { m ->
            var menu by remember { mutableStateOf(false) }
            Column(
                wide.benchPanel()
                    .combinedClickable(onLongClick = { menu = true }, onClick = { model(m.id) }),
            ) {
                Thumbnail(m)
                Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        m.name,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        lineHeight = 19.sp,
                        maxLines = if (LocalDensity.current.fontScale > 1.3f) Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val folder = m.str("path", "Root").removeSuffix("/${m.name}")
                    Meta(null, "${m.str("libraryName")} · $folder")
                    Meta(
                        Icons.Outlined.Person,
                        m.optJSONObject("creator")
                            .str("name", if (m.isNull("creatorId")) "Unassigned" else "See details"),
                    )
                    Meta(
                        Icons.Outlined.Layers,
                        if (m.isNull("collections")) "See details"
                        else m.items("collections").joinToString { it.name }.ifEmpty { "No collection" },
                    )
                    Meta(Icons.Outlined.FileCopy, "${m.files} · ${m.sizeText()}")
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
    if (group.isNotEmpty() || stack.isNotEmpty()) {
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
                    "Models",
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
                Glyph(Icons.Outlined.Add, "Import model") {
                    open("Import model") { Transfer(null) }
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
    Row(wide, horizontalArrangement = Arrangement.SpaceEvenly) {
        TextButton({ open("Creators") { Screen { Directory("creators", "creatorId") } } }) {
            Text("Creators")
        }
        TextButton({ open("Tags") { Screen { Directory("tags", "tagId") } } }) {
            Text("Tags")
        }
    }
    Directory("collections", "collectionId")
}

@Composable
private fun Bench.Directory(path: String, filter: String) {
    Feed(path) { entry ->
        LinkRow({ open(entry.name) { Models(mapOf(filter to entry.id)) } }) {
            Heading(entry.name)
        }
    }
}

fun Bench.model(id: String): Unit = open("Model") { ModelDetail(id) }

private fun Bench.modelActions(m: Row, detail: Boolean) =
    buildMap<String, () -> Unit> {
        if (!detail && can("queue:write"))
            put("Add to queue") { open("New request") { RequestEditor(model = m) } }
        if (can("model:write")) {
            if (detail) put("Edit model") { open("Edit model") { EditModel(m) } }
            put("Manage collections") { open("Manage collections") { Collections(m) } }
            put("Move model") { open("Move model") { Transfer(m) } }
        }
        if (can("model:delete")) put("Delete model") { remove("models/${m.id}", m.name, detail) }
    }

@Composable
private fun Bench.EditModel(model: Row) = Screen {
    var name by state(model.name)
    var notes by state(model.str("notes"))
    Form {
        Field("Name", name) { name = it }
        Field("Notes", notes, multiline = true) { notes = it }
        Action("Save", name.isNotBlank()) {
            save(
                "models/${model.id}",
                row("name" to name.trim(), "notes" to notes.optional()),
                "PATCH",
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Bench.ModelDetail(id: String) = Screen {
    val path = "models/$id"
    Detail(path) { m ->
        Column(wide.benchPanel()) {
            Box {
                Thumbnail(m, detail = true)
                if (can("like:write")) {
                    val liked = m.optBoolean("liked")
                    IconButton(
                        { save("$path/like", null, if (liked) "DELETE" else "PUT", 0) },
                        Modifier.align(Alignment.TopEnd).padding(8.dp).background(panel, CircleShape),
                    ) {
                        Icon(
                            if (liked) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                            if (liked) "Unlike" else "Like",
                            tint = if (liked) critical else LocalContentColor.current,
                        )
                    }
                }
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(m.name, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                val prints = m.optInt("printCount")
                val count = if (prints == 1) "1 print" else "$prints prints"
                Caption("${m.files} · ${m.sizeText()} · $count")
                if (m.words("tags").isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        m.words("tags").forEach { tag ->
                            Text(
                                tag,
                                Modifier.background(muted.copy(.10f), CircleShape).padding(8.dp, 3.dp),
                                color = muted,
                                fontSize = 12.sp,
                                lineHeight = 15.sp,
                            )
                        }
                    }
                }
                if (m.str("notes").isNotEmpty()) Text(m.str("notes"), fontSize = 15.sp, lineHeight = 21.sp)
            }
        }
        val more = modelActions(m, true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (can("queue:write"))
                Button({ open("New request") { RequestEditor(model = m) } }, shape = rounded,
                    contentPadding = PaddingValues(horizontal = 14.dp)) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add to queue")
                }
            if (can("print:write"))
                OutlinedButton({ open("Log print") { PrintEditor(model = m) } }, shape = rounded,
                    contentPadding = PaddingValues(horizontal = 14.dp)) {
                    Icon(Icons.Outlined.Print, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Log print")
                }
            if (more.isNotEmpty()) {
                var expanded by remember { mutableStateOf(false) }
                Box {
                    Glyph(Icons.Outlined.MoreHoriz, "More actions") { expanded = true }
                    DropdownMenu(expanded, { expanded = false }) {
                        more.forEach { (title, action) ->
                            val tint = if (title == "Delete model") critical else Color.Unspecified
                            DropdownMenuItem(
                                { Text(title, color = tint) },
                                {
                                    expanded = false
                                    action()
                                },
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
            if (can("print:read")) Action("Print history") { open(m.name) { Prints(m.id) } }
            m.optJSONObject("creator")?.let { GroupLink("Creator", it) }
                ?: Info("Creator", "Unassigned")
            if (m.items("collections").isEmpty()) Info("Collection", "None")
            m.items("collections").forEach { GroupLink("Collection", it) }
        }
        Section("Files") {
            if (!api.demo) Download("models/${m.id}/archive", m.name + ".zip", "Download ZIP")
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
                    if (!api.demo && !file.optBoolean("missing"))
                        Download("files/${file.id}/content", file.str("filename"), "Download file")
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
            val path = "models/${m.id}/collections/${collection.id}"
            Action(collection.name + if (joined) "  ✓" else "  ＋") {
                if (joined) {
                    confirmation = Confirmation(
                        "Remove from collection?",
                        "Remove “${m.name}” from “${collection.name}”? Its files and other collections will stay unchanged.",
                        "Remove",
                    ) {
                        write(path, method = "DELETE")
                        back()
                    }
                } else save(path, null, "PUT")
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
fun Bench.Transfer(m: Row?, shared: String = "") = Screen {
    if (!can("library:read") || (m == null && !can("model:upload"))) {
        Form {
            Text(
                "Reconnect with library:read" +
                    if (m == null) " and model:upload access." else " access."
            )
        }
        return@Screen
    }
    var input by state(shared)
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
            if (m == null && editable && !api.demo) Action("Upload a file") {
                open("Upload a file") { UploadFile() }
            }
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
                    "Use a MakerWorld or Thingiverse model page. Printables only allows downloads in a browser, so download those files first."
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
