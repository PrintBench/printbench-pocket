@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.owlmedia.printbench

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

val bench = Color(0xff1fa5c4)
val green = Color(0xff269e59)
val orange = Color(0xffdf8911)
val muted
    @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val panel
    @Composable get() = MaterialTheme.colorScheme.surface
val rounded = RoundedCornerShape(16.dp)
val wide = Modifier.fillMaxWidth()

fun String.pretty() = replace('_', ' ').replaceFirstChar { it.uppercase() }

@Composable fun state(initial: String = "") = rememberSaveable { mutableStateOf(initial) }

@Composable
fun Mark(size: Int = 32) =
    Image(
        painterResource(R.drawable.icon),
        null,
        Modifier.size(size.dp).clip(RoundedCornerShape(24)),
    )

@Composable
fun Brand() =
    Row(verticalAlignment = Alignment.CenterVertically) {
        Mark(38)
        Spacer(Modifier.width(8.dp))
        Text("Print", fontSize = 22.sp, fontWeight = Bold)
        Text("Bench", color = bench, fontSize = 22.sp, fontWeight = Bold)
        Text("  Pocket", color = muted, fontSize = 15.sp)
    }

@Composable
fun Glyph(icon: ImageVector, label: String, click: () -> Unit) {
    IconButton(click) { Icon(icon, label, tint = bench) }
}

@Composable
fun Badge(label: String, tint: Color = bench) {
    Text(
        label.pretty(),
        Modifier.background(tint.copy(alpha = .12f), CircleShape).padding(9.dp, 4.dp),
        color = tint,
        fontSize = 12.sp,
        lineHeight = 15.sp,
        fontWeight = Bold,
    )
}

@Composable
fun Caption(label: String) {
    if (label.isNotBlank()) Text(label, color = muted, fontSize = 13.sp, lineHeight = 17.sp)
}

@Composable fun Heading(label: String) = Text(label, fontSize = 17.sp, fontWeight = Bold)

@Composable
fun Bar(content: @Composable RowScope.() -> Unit) =
    Row(
        wide,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )

@Composable
fun Info(label: String, value: String) = Bar {
    Text(label, Modifier.weight(1f))
    Text(value, Modifier.widthIn(max = 210.dp), color = muted)
}

@Composable
fun Section(label: String = "", content: @Composable ColumnScope.() -> Unit) {
    if (label.isNotEmpty())
        Text(
            label.uppercase(),
            Modifier.padding(start = 14.dp, top = 8.dp),
            color = muted,
            fontSize = 13.sp,
        )
    Column(
        wide.background(panel, rounded).padding(16.dp, 12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        content = content,
    )
}

/** Rows that fill their panel, with a rule between them. */
@Composable
fun Group(label: String = "", vararg rows: @Composable () -> Unit, first: @Composable () -> Unit) {
    if (label.isNotEmpty())
        Text(
            label.uppercase(),
            Modifier.padding(start = 14.dp, top = 8.dp),
            color = muted,
            fontSize = 13.sp,
        )
    Column(wide.clip(rounded).background(panel)) {
        first()
        rows.forEach {
            HorizontalDivider(
                Modifier.padding(start = 16.dp),
                thickness = .5.dp,
                color = muted.copy(.23f),
            )
            it()
        }
    }
}

@Composable
fun Action(label: String, enabled: Boolean = true, danger: Boolean = false, run: () -> Unit) {
    Text(
        label,
        wide
            .clip(rounded)
            .background(panel)
            .clickable(enabled = enabled, onClick = run)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        color =
            when {
                !enabled -> muted.copy(alpha = .55f)
                danger -> MaterialTheme.colorScheme.error
                else -> bench
            },
    )
}

@Composable
fun Field(
    label: String,
    value: String,
    enabled: Boolean = true,
    number: Boolean = false,
    password: Boolean = false,
    multiline: Boolean = false,
    change: (String) -> Unit,
) {
    OutlinedTextField(
        value,
        change,
        wide,
        enabled = enabled,
        label = { Text(label) },
        shape = RoundedCornerShape(12.dp),
        singleLine = !multiline,
        visualTransformation =
            if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions =
            KeyboardOptions(
                keyboardType =
                    when {
                        password -> KeyboardType.Password
                        number -> KeyboardType.Decimal
                        else -> KeyboardType.Text
                    }
            ),
    )
}

@Composable
fun Choice(
    label: String,
    value: String,
    options: List<String>,
    enabled: Boolean,
    text: (String) -> String = String::pretty,
    select: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(wide.clickable(enabled) { open = true }.padding(vertical = 10.dp)) {
            Text(label, Modifier.weight(1f))
            Text(text(value), color = muted)
            Icon(Icons.Outlined.UnfoldMore, null, tint = muted)
        }
        DropdownMenu(open, { open = false }) {
            options.forEach {
                DropdownMenuItem(
                    { Text(text(it)) },
                    {
                        select(it)
                        open = false
                    },
                )
            }
        }
    }
}

@Composable
fun searchTerm(value: String, prompt: String, change: (String) -> Unit): String {
    var term by state(value.trim())
    LaunchedEffect(value) {
        delay(300)
        term = value.trim()
    }
    androidx.compose.foundation.text.BasicTextField(
        value,
        change,
        wide
            .padding(16.dp, 8.dp)
            .background(muted.copy(alpha = .11f), RoundedCornerShape(12.dp))
            .padding(10.dp),
        textStyle = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onSurface),
        singleLine = true,
        decorationBox = { inner ->
            Bar {
                Icon(Icons.Outlined.Search, null, tint = muted)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(prompt, color = muted)
                    inner()
                }
                if (value.isNotEmpty())
                    Icon(
                        Icons.Outlined.Cancel,
                        "Clear",
                        Modifier.clickable { change("") },
                        tint = muted,
                    )
            }
        },
    )
    return term
}

@Composable
fun Form(content: @Composable ColumnScope.() -> Unit) =
    Column(
        wide.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )

class Page(val title: String, val body: @Composable Bench.() -> Unit)

class Confirmation(
    val title: String,
    val message: String,
    val button: String,
    val run: suspend () -> Unit,
)

class Bench(
    val api: Api,
    account: Row,
    val scope: CoroutineScope,
    val tracker: Tracker,
    val disconnect: () -> Unit,
) {
    val demoPhotos = mutableStateMapOf<String, List<ByteArray>>()
    val user = account.getJSONObject("user").getString("name")
    val scopes = account.getJSONObject("token").words("scopes")

    fun can(scope: String) = scope in scopes

    var revision by mutableIntStateOf(0)
    var deletedPath by mutableStateOf<String?>(null)
        private set

    /** Null until it is read, and for good where the server or this account has no maintenance. */
    var maintenance by mutableStateOf<List<Row>?>(null)
    var maintenanceFailure by mutableStateOf<String?>(null)
    var maintenanceRequest = 0

    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var confirmation by mutableStateOf<Confirmation?>(null)
    var tab by mutableIntStateOf(0)
    val stacks = List(5) { mutableStateListOf<Page>() }
    val stack
        get() = stacks[tab]

    fun open(title: String, body: @Composable Bench.() -> Unit) {
        stack.add(Page(title, body))
    }

    fun back() {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    }

    fun launch(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: Exception) {
                ensureActive()
                message = e.message ?: "Couldn’t complete action"
            } finally {
                busy = false
            }
        }
    }

    suspend fun write(path: String, body: Row? = null, method: String = "POST"): Row {
        val result = api.call(path, method = method, body = body)
        deletedPath = path.takeIf { method == "DELETE" }
        revision++
        if (method == "DELETE" && tracker.target?.path == path) tracker.stop()
        return result
    }

    fun save(path: String, body: Row?, method: String = "POST", levels: Int = 1) = launch {
        write(path, body, method)
        repeat(levels) { back() }
    }

    fun remove(path: String, name: String, close: Boolean) {
        val warning =
            when (path.substringBefore('/')) {
                "queue" ->
                    "This permanently removes the request. Change its status to Cancelled to keep a record."
                "filaments" ->
                    "Archive this filament and remove its spools from stock totals? Print history will be kept."
                else -> "Files will stay in storage and future scans will skip this model."
            }
        confirmation =
            Confirmation("Delete “$name”?", warning, "Delete") {
                write(path, method = "DELETE")
                if (close) back()
            }
    }
}

@Composable
fun Bench.ConnectionButton(modifier: Modifier = Modifier, compact: Boolean = false) {
    Row(
        modifier
            .heightIn(min = 48.dp)
            .semantics { contentDescription = "Connection" }
            .clickable(onClickLabel = "Connection") { open("Connection") { Account() } }
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (!compact || !api.demo) Mark()
        if (api.demo) Badge("Demo")
    }
}

@Composable
fun Bench.Screen(
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Box(wide.heightIn(min = 52.dp), contentAlignment = Alignment.Center) {
            if (stack.isEmpty()) {
                ConnectionButton(Modifier.align(Alignment.CenterStart))
            } else
                Box(Modifier.align(Alignment.CenterStart)) {
                    Glyph(Icons.Outlined.ChevronLeft, "Back") { back() }
                }
            Text(
                stack.lastOrNull()?.title ?: tabs[tab],
                Modifier.fillMaxWidth(.46f),
                fontWeight = Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                fontSize = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.align(Alignment.CenterEnd), content = actions)
        }
        content()
    }
}

@Composable
fun Retry(reason: String, retry: () -> Unit) = Section {
    Caption(reason)
    Action("Retry", run = retry)
}

@Composable
fun Bench.Detail(path: String, content: @Composable (Row) -> Unit) {
    var value by remember(path) { mutableStateOf<Row?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(path, revision) {
        loading = true
        failure = null
        try {
            value = api.call(path)
        } catch (e: Exception) {
            ensureActive()
            failure = e.message ?: "Couldn’t load"
        } finally {
            loading = false
        }
    }
    PullToRefreshBox(loading, { revision++ }) {
        Form {
            failure?.let { Retry(it) { revision++ } }
            value?.let { content(it) }
        }
    }
}

@Composable
fun Bench.Feed(
    path: String,
    query: Query = emptyMap(),
    grid: Boolean = false,
    empty: String = "Nothing here yet",
    keep: (Row) -> Boolean = { true },
    item: @Composable (Row) -> Unit,
) {
    key(path, query) {
        var rows by remember { mutableStateOf(listOf<Row>()) }
        var cursor by remember { mutableStateOf<String?>(null) }
        var loading by remember { mutableStateOf(true) }
        var failure by remember { mutableStateOf<String?>(null) }
        var more by remember { mutableIntStateOf(0) }
        var loaded by remember { mutableIntStateOf(-1) }
        LaunchedEffect(revision, more) {
            val next = cursor.takeIf { loaded == revision }
            failure = null
            loading = true
            try {
                val page = api.call(path, if (next == null) query else query + ("cursor" to next))
                require(page.has("data")) { "Unexpected response. Check your server version." }
                rows =
                    ((if (next == null) emptyList() else rows) + page.items("data").filter(keep))
                        .distinctBy { it.id }
                cursor = page.str("nextCursor").optional()
                loaded = revision
            } catch (e: Exception) {
                ensureActive()
                failure = e.message ?: "Unable to load"
            } finally {
                loading = false
            }
        }
        PullToRefreshBox(loading && rows.isNotEmpty(), { revision++ }) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val count = if (grid) ((maxWidth.value - 18) / 159).toInt().coerceAtLeast(1) else 1
                val visible =
                    if (loaded != revision && deletedPath != null) {
                        rows.filterNot { "$path/${it.id}" == deletedPath }
                    } else rows
                val groups = visible.chunked(count)
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp, 10.dp),
                    verticalArrangement = Arrangement.spacedBy(if (grid) 16.dp else 0.dp),
                ) {
                    items(groups.size, key = { groups[it].first().id }) { index ->
                        val grouped =
                            path in listOf("queue", "filaments", "prints", "printers") ||
                                path.endsWith("/spools")
                        val top = if (index == 0) 16.dp else 0.dp
                        val bottom = if (index == groups.lastIndex) 16.dp else 0.dp
                        val shape = RoundedCornerShape(top, top, bottom, bottom)
                        Column(if (grouped) wide.clip(shape).background(panel) else wide) {
                            if (grouped && index > 0)
                                HorizontalDivider(
                                    Modifier.padding(start = 16.dp),
                                    thickness = .5.dp,
                                    color = muted.copy(.23f),
                                )
                            Row(wide, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                repeat(count) { i ->
                                    Box(Modifier.weight(1f)) {
                                        groups[index].getOrNull(i)?.let { key(it.id) { item(it) } }
                                    }
                                }
                            }
                        }
                    }
                    item {
                        when {
                            failure != null -> Retry(failure.orEmpty()) { more++ }
                            loading ->
                                Box(wide.padding(24.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            rows.isEmpty() && cursor == null ->
                                Box(
                                    wide.padding(vertical = 90.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Heading(empty)
                                }
                            cursor != null -> Action("Load more") { more++ }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Swipe(enabled: Boolean, remove: () -> Unit, content: @Composable () -> Unit) {
    if (!enabled) {
        content()
        return
    }
    val dismiss = rememberSwipeToDismissBoxState()
    LaunchedEffect(dismiss.settledValue) {
        if (dismiss.settledValue == SwipeToDismissBoxValue.EndToStart) {
            remove()
            dismiss.snapTo(SwipeToDismissBoxValue.Settled)
        }
    }
    SwipeToDismissBox(
        dismiss,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            if (dismiss.dismissDirection != SwipeToDismissBoxValue.Settled)
                Box(
                    Modifier.fillMaxSize().background(Color.Red).padding(20.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Icon(Icons.Outlined.Delete, "Delete", tint = Color.White)
                }
        },
    ) {
        content()
    }
}
