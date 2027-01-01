package com.owlmedia.printbench

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.graphics.BitmapFactory
import android.widget.RemoteViews
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.*
import org.json.JSONArray

private fun Context.snapshot() = getSharedPreferences("workshop", Context.MODE_PRIVATE)
private fun Context.hidden() = getSharedPreferences("app_lock", Context.MODE_PRIVATE).getBoolean("enabled", false)
private fun timestamp(time: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(time))

class WorkshopWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val provider = ComponentName(context, WorkshopWidget::class.java)
            if (manager.getAppWidgetIds(provider).isEmpty()) return
            val views = RemoteViews(context.packageName, R.layout.workshop)
            val data = if (context.hidden()) emptyMap() else context.snapshot().all
            val counts = listOf("Open", "Low stock", "Maintenance due", "Tracking").mapNotNull { key ->
                data[key]?.let { "$key   $it" }
            }
            views.setTextViewText(R.id.counts, counts.joinToString("\n").ifEmpty { "Open Pocket to view your workshop." })
            views.setTextViewText(R.id.checked, data["checked"]?.toString().orEmpty())
            views.setOnClickPendingIntent(R.id.workshop, PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            manager.updateAppWidget(provider, views)
        }

        fun hide(context: Context) {
            context.snapshot().edit().clear().apply()
            refresh(context)
        }
    }
}

class DeviceData(private val context: Context) {
    private val owner = generation
    private val folder = File(context.noBackupFilesDir, "workshop")
    private val prefs = context.getSharedPreferences("offline", Context.MODE_PRIVATE)
    val enabled get() = owner == generation && prefs.getBoolean("enabled", false)

    companion object {
        @Volatile private var generation = 0L
        @Synchronized fun reset(context: Context) {
            DeviceData(context).enable(false)
            generation++
            WorkshopWidget.hide(context)
        }
    }

    fun widget(key: String, value: String?) = synchronized(Companion) {
        if (owner != generation || context.hidden()) return@synchronized
        context.snapshot().edit().putString(key, value).putString("checked", timestamp(System.currentTimeMillis())).apply()
        WorkshopWidget.refresh(context)
    }

    fun enable(value: Boolean) = synchronized(Companion) {
        if (owner == generation) {
            prefs.edit().putBoolean("enabled", value).apply()
            if (!value) folder.deleteRecursively()
        }
    }

    private fun entries(prefix: String) = folder.listFiles().orEmpty().filter { it.name.startsWith(prefix) }
        .sortedByDescending { it.lastModified() }

    private fun read(file: File) = runCatching { Row(file.readText()) }.getOrNull()

    fun save(key: String, bytes: ByteArray) = synchronized(Companion) {
        if (!enabled || '/' in key) return@synchronized
        require(bytes.size <= 8388608) { "This snapshot is too large to save." }
        folder.mkdirs()
        val temp = File.createTempFile("pending", null, folder)
        try {
            temp.writeBytes(bytes)
            check(temp.renameTo(File(folder, key)))
        } finally { temp.delete() }
        for (prefix in listOf("model-", "image-")) {
            if (key.startsWith(prefix)) entries(prefix).drop(20).forEach { it.delete() }
        }
    }

    fun capture(path: String, bytes: ByteArray) {
        if (!enabled) return
        runCatching {
            val parts = path.split('/')
            if (parts.size == 2 && parts.first() == "models") {
                val model = Row(bytes.decodeToString())
                if (model.id.isNotEmpty()) {
                    val fields = listOf("publicId", "name", "libraryName", "thumbnailFileId", "path", "notes", "files")
                    val saved = Row()
                    fields.forEach { saved.put(it, model.opt(it)) }
                    save("model-" + model.id, saved.toString().encodeToByteArray())
                }
            } else if (parts.size == 3 && parts.first() == "files" && parts.last() == "thumbnail" &&
                entries("model-").any { read(it).str("thumbnailFileId") == parts[1] }) {
                save("image-" + parts[1], bytes)
            }
        }
    }

    fun models() = if (enabled) entries("model-").mapNotNull(::read) else emptyList()
    fun image(id: String) = if (!enabled || '/' in id) null else
        BitmapFactory.decodeFile(File(folder, "image-$id").path)?.asImageBitmap()
    fun lists() = listOf("Queue", "Stock").mapNotNull { name ->
        val file = File(folder, name)
        if (!enabled) return@mapNotNull null
        read(file)?.let { "$name · " + timestamp(file.lastModified()) to it.items("data") }
    }
}

val Api.device get() = (this as? Remote)?.storage

suspend fun Bench.saveOffline() = withContext(Dispatchers.IO) {
    val storage = api.device ?: return@withContext
    if (!storage.enabled) return@withContext
    var failed = false
    for ((scope, path, name) in listOf(Triple("queue:read", "queue", "Queue"), Triple("filament:read", "filaments", "Stock"))) {
        if (!can(scope)) continue
        try {
            val data = api.every(path).map { item ->
                if (path == "queue") row("name" to item.str("title"), "detail" to listOf(
                    requestStatus(item.str("status")), "×" + item.str("quantity"), item.str("dueAt").take(10), item.str("notes")
                ).filter { it.isNotEmpty() }.joinToString(" · "))
                else row("name" to item.name, "detail" to
                    "${item.str("material")} · ${item.str("remaining")} g · ${item.str("spoolCount")} spools")
            }
            storage.save(name, row("data" to JSONArray(data)).toString().encodeToByteArray())
        } catch (_: Exception) { ensureActive(); failed = true }
    }
    check(!failed) { "Couldn’t update all saved data." }
}

@Composable
fun Bench.OfflineSettings(storage: DeviceData) {
    var enabled by remember { mutableStateOf(storage.enabled) }
    Section {
        Row(wide) {
            Text("Save offline", Modifier.weight(1f))
            Switch(enabled, { value ->
                storage.enable(value)
                enabled = value
                if (value) launch { saveOffline() }
            }, enabled = !busy)
        }
        Caption("Keep up to 20 recent models and thumbnails, queue and stock on this device. Turning this off or disconnecting clears saved data.")
        if (enabled) {
            Action("Browse saved data") { open("Saved offline") { Screen { SavedWorkshop(storage) } } }
            Action("Refresh saved data", !busy) { launch { saveOffline(); message = "Saved data updated." } }
        }
    }
}

@Composable
fun SavedWorkshop(storage: DeviceData) {
    val models = remember { storage.models() }
    val lists = remember { storage.lists() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Caption("Read only · Saved data may be out of date."); Heading("Recent models") }
        if (models.isEmpty()) item { Caption("No saved models") }
        items(models) { model ->
            Section {
                var expanded by remember { mutableStateOf(false) }
                Action(model.name) { expanded = !expanded }
                if (expanded) {
                    val bitmap = remember(model) { storage.image(model.str("thumbnailFileId")) }
                    if (bitmap != null) Image(bitmap, null, Modifier.heightIn(max = 200.dp))
                    Caption(model.str("libraryName") + " · " + model.str("path"))
                    Text(model.str("notes"))
                    model.items("files").forEach { Text(it.str("filename")) }
                }
            }
        }
        lists.forEach { (name, rows) ->
            item { Heading(name) }
            if (rows.isEmpty()) item { Caption("No entries") }
            items(rows) { row -> Section { Heading(row.name); Caption(row.str("detail")) } }
        }
    }
}
