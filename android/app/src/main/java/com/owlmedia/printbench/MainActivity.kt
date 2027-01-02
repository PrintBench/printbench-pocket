package com.owlmedia.printbench

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.os.Bundle
import androidx.activity.SystemBarStyle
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*

enum class WorkspaceTab(val title: String, val icon: ImageVector, val area: String? = null) {
    Workshop("Workshop", Icons.Outlined.Dashboard),
    Models("Models", Icons.Outlined.ViewInAr, "model"),
    Queue("Queue", Icons.AutoMirrored.Outlined.ListAlt, "queue"),
    Filaments("Filaments", Icons.Outlined.Album, "filament"),
    Prints("Prints", Icons.Outlined.History, "print"),
    Printers("Printers", Icons.Outlined.Print, "printer"),
}

internal val LocalAppLocked = compositionLocalOf { false }
private val LocalAppLock = staticCompositionLocalOf<AppLock> { error("Missing app lock") }

private enum class Appearance { System, Light, Dark }

private class AppearanceSettings(context: Context) {
    private val prefs = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    var mode by mutableStateOf(
        Appearance.entries.find { it.name == prefs.getString("mode", null) } ?: Appearance.System
    )
        private set

    fun select(value: Appearance) {
        mode = value
        prefs.edit().putString("mode", value.name).apply()
    }
}

private val LocalAppearance = staticCompositionLocalOf<AppearanceSettings> { error("Missing appearance") }
internal val LocalDarkTheme = compositionLocalOf { false }

class MainActivity : ComponentActivity() {
    private lateinit var lock: AppLock
    private var pending by mutableStateOf<String?>(null)

    private fun receive(value: Intent) {
        pending = when (value.action) {
            Intent.ACTION_SEND -> modelLink(value.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()) ?: "invalid"
            "queue", "filament", "import", "search" -> value.action
            else -> null
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun shortcuts() {
        val manager = getSystemService(ShortcutManager::class.java) ?: return
        val options = listOf("search" to "Search or log print", "queue" to "New request",
            "filament" to "Add filament", "import" to "Import model")
        if (manager.dynamicShortcuts.map { it.id }.toSet() ==
            options.take(manager.maxShortcutCountPerActivity).map { it.first }.toSet()) return
        manager.dynamicShortcuts = options.take(manager.maxShortcutCountPerActivity).mapIndexed { rank, (key, label) ->
            ShortcutInfo.Builder(this, key).setShortLabel(label).setRank(rank)
                .setIntent(Intent(this, MainActivity::class.java).setAction(key)).build()
        }
    }

    override fun onStop() {
        lock.background()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receive(intent)
        try { shortcuts() } catch (_: IllegalStateException) { /* Launcher unavailable before unlock. */ }
        val appearance = AppearanceSettings(this)
        lock = AppLock(this)
        setContent {
            val dark = when (appearance.mode) {
                Appearance.System -> isSystemInDarkTheme()
                Appearance.Light -> false
                Appearance.Dark -> true
            }
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(0, 0) { dark },
                    navigationBarStyle = SystemBarStyle.auto(0xe6ffffff.toInt(), 0x801b1b1b.toInt()) { dark },
                )
            }
            CompositionLocalProvider(
                LocalAppLock provides lock,
                LocalAppLocked provides lock.locked,
                LocalAppearance provides appearance,
                LocalDarkTheme provides dark,
            ) {
                Pocket(pending) { pending = null }
            }
        }
    }
}

@Composable
fun Pocket(action: String? = null, consumed: () -> Unit = {}) {
    val context = LocalContext.current.applicationContext
    val vault = remember { Vault(context) }
    var session by remember { mutableStateOf<Pair<Api, Row>?>(demoSession(context)) }
    val colors =
        if (LocalDarkTheme.current)
            darkColorScheme(
                primary = Color(0xff33d4ec),
                primaryContainer = Color(0xff0c333c),
                onPrimary = Color(0xff0c1118),
                background = Color(0xff0c1118),
                surface = Color(0xff141a22),
                surfaceVariant = Color(0xff202833),
                onSurface = Color(0xfff0f3f7),
                onBackground = Color(0xfff0f3f7),
                onSurfaceVariant = Color(0xffa4acb6),
                outlineVariant = Color(0xff29303a),
                error = Color(0xffff8892),
            )
        else
            lightColorScheme(
                primary = Color(0xff007b94),
                primaryContainer = Color(0xffdbf4fc),
                background = Color(0xfff8f9fa),
                surface = Color.White,
                surfaceVariant = Color(0xfff2f4f6),
                onSurface = Color(0xff1b2026),
                onBackground = Color(0xff1b2026),
                onSurfaceVariant = Color(0xff626c78),
                outlineVariant = Color(0xffdce1e6),
                error = Color(0xffbe3041),
            )
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Box(
                Modifier.safeDrawingPadding().imePadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                val lock = LocalAppLock.current
                if (!lock.hasOpened) {
                    LockedScreen(lock)
                    return@Box
                }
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
                    LaunchedEffect(action, lock.locked, b) {
                        if (action != null && !lock.locked) {
                            b.launchDestination(action)
                            consumed()
                        }
                    }
                }
                // Keep editors and photo picker callbacks alive behind a modal window.
                if (lock.locked) {
                    androidx.compose.ui.window.Dialog(
                        onDismissRequest = {},
                        properties = androidx.compose.ui.window.DialogProperties(
                            usePlatformDefaultWidth = false,
                            dismissOnBackPress = false,
                            dismissOnClickOutside = false,
                        ),
                    ) {
                        Surface(Modifier.fillMaxSize(), color = colors.background) { LockedScreen(lock) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LockedScreen(lock: AppLock) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        Brand()
        Icon(Icons.Outlined.Lock, null, Modifier.size(40.dp), tint = bench)
        Text("Pocket is locked", style = MaterialTheme.typography.titleLarge)
        lock.message?.let { Text(it) }
        Button(onClick = lock::unlock, enabled = !lock.checking) { Text("Unlock") }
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
        val job = scope.launch {
            loadMaintenance()
            try { saveOffline() } catch (_: Exception) { ensureActive() }
        }
        onPauseOrDispose { job.cancel() }
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            holder.SaveableStateProvider(page?.hashCode() ?: "tab-$tab") {
                val permission = tab.area?.let { "$it:read" }
                when {
                    page != null -> page.body(this@Dashboard)
                    permission != null && !can(permission) ->
                        Screen {
                            Form {
                                Heading("Permission needed")
                                Text("Reconnect with $permission access.")
                            }
                        }
                    else -> when (tab) {
                        WorkspaceTab.Workshop -> WorkshopOverview()
                        WorkspaceTab.Models -> Models()
                        WorkspaceTab.Queue -> Queue()
                        WorkspaceTab.Filaments -> Filaments()
                        WorkspaceTab.Prints -> Prints()
                        WorkspaceTab.Printers -> Printers()
                    }
                }
            }
        }
        HorizontalDivider(color = rule)
        Row(
            wide.background(panel).padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WorkspaceTab.entries.forEach { item ->
                val selectedTab = tab == item
                val color = if (selectedTab) bench else muted
                Column(
                    Modifier.weight(1f)
                        .padding(horizontal = 2.dp)
                        .clip(rounded)
                        .background(if (selectedTab) highlight else Color.Transparent)
                        .semantics { selected = selectedTab }
                        .clickable(role = Role.Tab) { selectTab(item) }
                        .heightIn(min = 48.dp)
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    BadgedBox({ if (item == WorkspaceTab.Printers) MaintenanceCount() }) {
                        Icon(item.icon, null, Modifier.size(23.dp), tint = color)
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        item.title,
                        color = color,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    if (LocalAppLocked.current) return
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
private fun AppLockSettings(setup: Boolean = false) {
    Section {
        if (setup) Heading("Protect Pocket on this device?")
        val lock = LocalAppLock.current
        Row(wide, verticalAlignment = Alignment.CenterVertically) {
            Text("App lock", Modifier.weight(1f))
            Switch(
                checked = lock.enabled,
                onCheckedChange = lock::change,
                enabled = !lock.checking,
                modifier = Modifier.semantics { contentDescription = "App lock" },
            )
        }
        Caption("Require biometrics or your screen lock when you open or return to Pocket. Print notifications stay visible.")
        lock.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
fun Bench.Account() {
    val context = LocalContext.current
    Screen {
        Form {
            Section {
                Brand()
                Bar {
                    Icon(Icons.Outlined.AccountCircle, null, tint = muted)
                    Text(user)
                }
                Caption(
                    if (api.demo)
                        "Demo workshop · Changes reset when you relaunch. No server or printer is connected."
                    else api.server
                )
            }
            if (tab != WorkspaceTab.Workshop) Action("Workshop dashboard") {
                back()
                selectTab(WorkspaceTab.Workshop)
            }
            api.device?.let { OfflineSettings(it) }
            Section("Appearance") {
                val appearance = LocalAppearance.current
                SingleChoiceSegmentedButtonRow(wide) {
                    Appearance.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = appearance.mode == mode,
                            onClick = { appearance.select(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index, Appearance.entries.size),
                            icon = {},
                        ) { Text(mode.name) }
                    }
                }
            }
            AppLockSettings()
            tracker.target?.let {
                Section("Live notification") {
                    Text(it.name)
                    Action("Stop tracking") { tracker.stop() }
                }
            }
            Section("Token access") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    scopes.forEach {
                        Text(it, Modifier.background(muted.copy(.1f), CircleShape).padding(8.dp, 3.dp),
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            fontSize = 12.sp, lineHeight = 16.sp, color = muted)
                    }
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
    var browsing by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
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
        unavailable = false
        val me = try { api.call("me") } catch (e: java.io.IOException) {
            unavailable = restore
            throw e
        }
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
    if (browsing) {
        BackHandler { browsing = false }
        Column {
            TextButton({ browsing = false }) { Text("Back to connection") }
            saved?.storage?.let { SavedWorkshop(it) }
        }
        return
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
                    fontSize = 32.sp,
                    lineHeight = 37.sp,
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
                        Section {
                            Heading("What you’ll need")
                            Bar {
                                WorkshopIcon(Icons.Outlined.Dns, bench)
                                Text("Your PrintBench server address", fontSize = 15.sp)
                            }
                            Bar {
                                WorkshopIcon(Icons.Outlined.Key, bench)
                                Text("A personal API token", fontSize = 15.sp)
                            }
                        }
                    }
                    1 -> {
                        Field("Server address", address, !busy) { address = it }
                        Caption("Use HTTPS. Connect to the same Wi-Fi or VPN as your server.")
                        saved?.let {
                            if (unavailable && it.storage?.enabled == true)
                                Action("Browse saved data", !busy) { browsing = true }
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
                        AppLockSettings(setup = true)
                        Heading("Available in Pocket")
                        val scopes = verified!!.second.getJSONObject("token").words("scopes")
                        WorkspaceTab.entries.forEach { item ->
                            val area = item.area ?: return@forEach
                            Info(
                                item.title,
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
                .background(bench)
                .clickable(!busy && !LocalAppLock.current.checking) {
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
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = Bold,
            )
        }
        Box(wide.padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
            Caption("Token protected by Android Keystore")
        }
    }
    if (help && !LocalAppLocked.current)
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
    val colors = if (LocalDarkTheme.current) listOf(Color(0xff192733), Color(0xff112028))
        else listOf(Color(0xfff2f6f7), Color(0xffd7e7e9))
    val grid = muted.copy(.38f)
    val plateFill = panel.copy(.42f)
    val edge = bench.copy(.7f)
    Box(wide.aspectRatio(1.65f).benchPanel()) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(colors))
            fun point(x: Float, y: Float) =
                Offset(
                    size.width * (.5f + (x - y) * .215f),
                    size.height * (.745f + (x + y) * .107f),
                )
            for (i in -16..16) {
                val t = i / 8f
                drawLine(grid, point(t, -2f), point(t, 2f), .6.dp.toPx())
                drawLine(grid, point(-2f, t), point(2f, t), .6.dp.toPx())
            }
            val plate =
                Path().apply {
                    listOf(point(-1f, -1f), point(1f, -1f), point(1f, 1f), point(-1f, 1f))
                        .forEachIndexed { i, p ->
                            if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                        }
                    close()
                }
            drawPath(plate, plateFill)
            drawPath(
                plate,
                edge,
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
            )
        }
        Image(
            painterResource(R.drawable.vase),
            null,
            Modifier.align(Alignment.Center).fillMaxHeight(.81f).offset(y = (-6).dp),
        )
    }
}

internal fun modelLink(text: String): String? =
    Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE).findAll(text.take(8192))
        .mapNotNull { runCatching { java.net.URI(it.value.trimEnd('.', ',', ')')) }.getOrNull() }
        .firstOrNull { uri ->
            val host = uri.host?.lowercase() ?: return@firstOrNull false
            uri.userInfo == null && listOf("makerworld.com", "thingiverse.com").any {
                host == it || host.endsWith(".$it")
            }
        }?.toString()

internal fun Bench.launchDestination(action: String) {
    when {
        action == "invalid" -> message = "Share a MakerWorld or Thingiverse model link."
        action == "queue" && can("queue:write") -> open("New request") { RequestEditor() }
        action == "filament" && can("filament:write") -> open("Add filament") { FilamentEditor() }
        action == "search" && can("model:read") -> open("Search or log print") { Models() }
        action == "import" || action.startsWith("http", true) ->
            open("Import model") { Transfer(null, if (action == "import") "" else action) }
        else -> message = "Your token doesn’t have access to this action."
    }
}
