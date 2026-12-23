package com.owlmedia.printbench

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*

val tabs = listOf("Models", "Queue", "Filaments", "Prints", "Printers")
val areas = listOf("model", "queue", "filament", "print", "printer")
private val icons =
    with(Icons.Outlined) {
        listOf(GridView, Icons.AutoMirrored.Outlined.ListAlt, Grain, History, Print)
    }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Pocket() }
    }
}

@Composable
fun Pocket() {
    val context = LocalContext.current.applicationContext
    val vault = remember { Vault(context) }
    var session by remember { mutableStateOf<Pair<Api, Row>?>(demoSession(context)) }
    val colors =
        if (isSystemInDarkTheme())
            darkColorScheme(
                primary = bench,
                background = Color.Black,
                surface = Color(0xff1c1c1e),
                onSurfaceVariant = Color(0xffacacb1),
            )
        else
            lightColorScheme(
                primary = bench,
                background = Color(0xfff2f2f7),
                surface = Color.White,
                onSurfaceVariant = Color(0xff67676d),
            )
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = if (session == null) panel else colors.background) {
            Box(
                Modifier.safeDrawingPadding().imePadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                val active = session
                if (active == null) Connect(vault) { session = it }
                else {
                    val scope = rememberCoroutineScope()
                    val b =
                        remember(active) {
                            Bench(
                                active.first,
                                active.second,
                                scope,
                                Tracker(context, active.first),
                            ) {
                                session = null
                            }
                        }
                    b.Dashboard()
                }
            }
        }
    }
}

@Composable
fun Bench.Dashboard() {
    val holder = rememberSaveableStateHolder()
    val page = stack.lastOrNull()
    val activePages = stacks.flatMap { it.toList() }.toSet()
    var previousPages by remember { mutableStateOf(emptySet<Page>()) }
    LaunchedEffect(activePages) {
        (previousPages - activePages).forEach { holder.removeState(it.hashCode()) }
        previousPages = activePages
    }
    BackHandler(page != null || busy) { if (!busy) back() }
    LifecycleResumeEffect(tracker.target, revision) {
        val job = scope.launch { tracker.monitor() }
        onPauseOrDispose { job.cancel() }
    }
    LifecycleResumeEffect(revision) {
        val job = scope.launch { loadMaintenance() }
        onPauseOrDispose { job.cancel() }
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            holder.SaveableStateProvider(page?.hashCode() ?: "tab-$tab") {
                val permission = areas[tab] + ":read"
                when {
                    page != null -> page.body(this@Dashboard)
                    !can(permission) ->
                        Screen {
                            Form {
                                Heading("Permission needed")
                                Text("Reconnect with $permission access.")
                            }
                        }
                    tab == 0 -> Models()
                    tab == 1 -> Queue()
                    tab == 2 -> Filaments()
                    tab == 3 -> Prints()
                    else -> Printers()
                }
            }
        }
        Row(
            wide.background(panel).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { i, title ->
                val color = if (tab == i) bench else muted
                Column(
                    Modifier.weight(1f)
                        .semantics { selected = tab == i }
                        .clickable { if (tab == i) stack.clear() else tab = i }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BadgedBox({ if (i == tabs.lastIndex) MaintenanceCount() }) {
                        Icon(icons[i], null, Modifier.size(25.dp), tint = color)
                    }
                    Text(title, color = color, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1)
                }
            }
        }
    }
    if (busy)
        androidx.compose.ui.window.Dialog({}) {
            Surface(shape = rounded) { CircularProgressIndicator(Modifier.padding(24.dp)) }
        }
    message?.let {
        AlertDialog(
            { message = null },
            text = { Text(it) },
            confirmButton = { TextButton({ message = null }) { Text("OK") } },
        )
    }
    confirmation?.let { prompt ->
        AlertDialog(
            { confirmation = null },
            title = { Text(prompt.title) },
            text = { Text(prompt.message) },
            confirmButton = {
                TextButton({
                    confirmation = null
                    launch(prompt.run)
                }) {
                    Text(prompt.button)
                }
            },
            dismissButton = { TextButton({ confirmation = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun Bench.Account() {
    val context = LocalContext.current
    Screen {
        Form {
            Section {
                Brand()
                Text(user)
                Caption(
                    if (api.demo)
                        "Demo workshop · Changes reset when you relaunch. No server or printer is connected."
                    else api.server
                )
            }
            tracker.target?.let {
                Section("Live notification") {
                    Text(it.name)
                    Action("Stop tracking") { tracker.stop() }
                }
            }
            Section("Token access") {
                scopes.forEach {
                    Text(it, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
            }
            Action(if (api.demo) "Set up my server" else "Disconnect", danger = !api.demo) {
                launch {
                    if (!api.demo) withContext(Dispatchers.IO) { Vault(context).clear() }
                    tracker.stop()
                    disconnect()
                }
            }
        }
    }
}

@Composable
private fun Connect(vault: Vault, connected: (Pair<Api, Row>) -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    var address by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var verified by remember { mutableStateOf<Pair<Remote, Row>?>(null) }
    val context = LocalContext.current
    var saved by remember { mutableStateOf<Remote?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(true) }
    var help by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    fun move(to: Int) {
        error = null
        if (to < 2) {
            token = ""
            verified = null
        }
        step = to
    }
    suspend fun verify(api: Remote, restore: Boolean) {
        val me = api.call("me")
        me.getJSONObject("user").getString("name")
        me.getJSONObject("token").getJSONArray("scopes")
        verified = api to me
        if (restore) connected(api to me) else move(3)
    }
    fun attempt(run: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            try {
                run()
            } catch (e: Exception) {
                ensureActive()
                error = e.message ?: "Connection failed"
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(Unit) {
        attempt {
            saved = withContext(Dispatchers.IO) { vault.load() }
            saved?.let {
                address = it.server
                move(1)
                verify(it, true)
            }
        }
    }
    BackHandler(step > 0 || busy) { if (!busy) move(step - 1) }
    Column(Modifier.widthIn(max = 550.dp).fillMaxSize().padding(horizontal = 24.dp)) {
        Row(
            wide.padding(top = 10.dp).heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (step == 0) Brand()
            else {
                Glyph(Icons.Outlined.ChevronLeft, "Back") { if (!busy) move(step - 1) }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    repeat(3) {
                        Box(
                            Modifier.size(28.dp, 5.dp)
                                .background(if (it < step) bench else muted.copy(.2f), CircleShape)
                        )
                    }
                }
                Mark(36)
            }
        }
        key(step) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (step == 0) Plate()
                if (step == 1 || step == 3)
                    Icon(
                        if (step == 1) Icons.Outlined.Dns else Icons.Outlined.CheckCircle,
                        null,
                        Modifier.size(64.dp),
                        tint = bench,
                    )
                Text(
                    listOf(
                        "Your workshop,\nin your pocket.",
                        "Find your server",
                        "Connect your account",
                        "You’re connected",
                    )[step],
                    fontSize = 34.sp,
                    lineHeight = 39.sp,
                    letterSpacing = (-.8).sp,
                    fontWeight = Bold,
                )
                Text(
                    listOf(
                        "Browse models, queue the next job and follow a print from your Lock Screen.",
                        "Enter the address you use to open PrintBench. Include the full path if it’s hosted in a subfolder.",
                        "Create a personal token in PrintBench under Account settings → API tokens, then paste it below.",
                        "Signed in as ${verified?.second?.optJSONObject("user").str("name")} on $address.",
                    )[step],
                    color = muted,
                    fontSize = 17.sp,
                )
                when (step) {
                    0 -> {
                        Heading("What you’ll need")
                        Bar {
                            Icon(Icons.Outlined.Dns, null, tint = bench)
                            Text("Your PrintBench server address")
                        }
                        Bar {
                            Icon(Icons.Outlined.Key, null, tint = bench)
                            Text("A personal API token")
                        }
                    }
                    1 -> {
                        Field("Server address", address, !busy) { address = it }
                        Caption("Use HTTPS. Connect to the same Wi-Fi or VPN as your server.")
                        saved?.let {
                            Action("Retry saved server", !busy) { attempt { verify(it, true) } }
                            Action("Forget saved connection", !busy, true) {
                                attempt {
                                    withContext(Dispatchers.IO) { vault.clear() }
                                    Tracker(context, it).stop()
                                    saved = null
                                    address = ""
                                }
                            }
                        }
                    }
                    2 -> {
                        Text(address)
                        Field("Personal API token", token, !busy, password = true) { token = it }
                        Action("How to create a token") { help = true }
                        Action("Open token settings") {
                            attempt {
                                uri.openUri(
                                    endpoint(address).toString().removeSuffix("/api/v1") +
                                        "/settings#api-tokens"
                                )
                            }
                        }
                    }
                    3 -> {
                        Heading("Available in Pocket")
                        val scopes = verified!!.second.getJSONObject("token").words("scopes")
                        areas.forEachIndexed { i, area ->
                            Info(
                                tabs[i],
                                when {
                                    "$area:read" !in scopes -> "No access"
                                    area == "printer" && "printer:send" in scopes -> "View & send"
                                    "$area:write" in scopes -> "View & edit"
                                    else -> "View only"
                                },
                            )
                        }
                        Caption(
                            "Your PrintBench role also applies. Go back to use a different token."
                        )
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        Box(
            wide
                .padding(vertical = 12.dp)
                .heightIn(min = 55.dp)
                .clip(rounded)
                .background(Brush.horizontalGradient(listOf(Color(0xff0563c2), Color(0xff007d87))))
                .clickable(!busy) {
                    attempt {
                        when (step) {
                            0 -> move(1)
                            1 -> {
                                endpoint(address)
                                move(2)
                            }
                            2 -> verify(Remote(endpoint(address).toString(), token.trim()), false)
                            3 -> {
                                saved?.let { Tracker(context, it).stop() }
                                withContext(Dispatchers.IO) { vault.save(verified!!.first) }
                                connected(verified!!)
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (busy) "Connecting…"
                else
                    listOf("Get started", "Continue", "Verify connection", "Open PrintBench")[
                        step] + "  →",
                color = Color.White,
                fontWeight = Bold,
            )
        }
        Box(wide.padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
            Caption("Token protected by Android Keystore")
        }
    }
    if (help)
        AlertDialog(
            { help = false },
            title = { Text("Create a token") },
            text = {
                Text(
                    "Open Account settings → API tokens. Choose model:read, queue:read, filament:read, print:read and printer:read as needed. Add write scopes for editing, like:write for favourites and printer:send for status and jobs. Printer maintenance uses printer:read, and print:write to record it as done. Imports need library:read and model:upload. Select Create token and copy it while visible."
                )
            },
            confirmButton = { TextButton({ help = false }) { Text("Done") } },
        )
}

@Composable
private fun Plate() {
    Box(wide.aspectRatio(1.41f).clip(RoundedCornerShape(24.dp))) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                Brush.radialGradient(
                    listOf(Color(0xff0a4a5e), Color(0xff09121d)),
                    radius = 200.dp.toPx(),
                )
            )
            fun point(x: Float, y: Float) =
                Offset(
                    size.width * (.5f + (x - y) * .215f),
                    size.height * (.745f + (x + y) * .107f),
                )
            for (i in -16..16) {
                val t = i / 8f
                drawLine(Color.Cyan.copy(.2f), point(t, -2f), point(t, 2f), .6.dp.toPx())
                drawLine(Color.Cyan.copy(.2f), point(-2f, t), point(2f, t), .6.dp.toPx())
            }
            val plate =
                Path().apply {
                    listOf(point(-1f, -1f), point(1f, -1f), point(1f, 1f), point(-1f, 1f))
                        .forEachIndexed { i, p ->
                            if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                        }
                    close()
                }
            drawPath(plate, Color.Cyan.copy(.08f))
            drawPath(
                plate,
                Color.Cyan.copy(.6f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
            )
        }
        Image(
            painterResource(R.drawable.vase),
            null,
            Modifier.align(Alignment.TopCenter).fillMaxHeight(.87f),
        )
    }
}
