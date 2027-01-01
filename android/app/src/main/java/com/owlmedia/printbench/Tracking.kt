package com.owlmedia.printbench

import android.app.*
import android.content.*
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

data class Target(val path: String, val name: String)

// Servers send states such as "idle" in lower case, and a notification shows this text as it is.
fun Row.probe() = if (optBoolean("online")) str("state", "Online").pretty() else "Offline"

fun finished(path: String, status: String) =
    when (path.substringBefore('/')) {
        "queue" -> status in listOf("done", "cancelled")
        "prints" -> status != "in_progress"
        else -> false
    }

class Tracker(private val context: Context, private val api: Api) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val id = if (api.demo) 2 else 1
    private val channel = "print_status"

    private fun active() =
        manager.activeNotifications
            .firstOrNull { it.id == id }
            ?.notification
            ?.extras
            ?.let {
                Target(
                    it.getString("path") ?: return@let null,
                    it.getString(Notification.EXTRA_TITLE).orEmpty(),
                )
            }

    var target by mutableStateOf(active())
        private set

    fun stop() {
        api.device?.widget("Tracking", null)
        target = null
        manager.cancel(id)
    }

    suspend fun refresh(item: Target, starting: Boolean = false) {
        check(manager.areNotificationsEnabled()) {
            "Enable notifications in Settings to track prints."
        }
        val result = api.call(item.path)
        if (!starting && (item != target || active() != item)) return
        val status = result.str("status")
        if (finished(item.path, status)) {
            if (starting) error("This print is already closed.")
            stop()
            return
        }
        val label =
            when {
                item.path.endsWith("/status") -> result.probe()
                item.path.startsWith("queue/") -> requestStatus(status)
                else -> status.pretty()
            }
        manager.createNotificationChannel(
            NotificationChannel(channel, "Print status", NotificationManager.IMPORTANCE_LOW)
        )
        val launch =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val refresh =
            PendingIntent.getBroadcast(
                context,
                id,
                Intent(context, RefreshReceiver::class.java).putExtra("demo", api.demo),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val notification =
            Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.notification)
                .setContentTitle(item.name)
                .setContentText(label)
                .setSubText(if (api.demo) "Demo" else "PrintBench")
                .setShowWhen(true)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setContentIntent(launch)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .addExtras(android.os.Bundle().apply { putString("path", item.path) })
                .addAction(Notification.Action.Builder(null, "Refresh", refresh).build())
                .build()
        manager.notify(id, notification)
        api.device?.widget("Tracking", label)
        target = item
    }

    suspend fun monitor() {
        while (true) {
            val item = target ?: return
            try {
                refresh(item)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
            }
            delay(20_000)
        }
    }
}

@Composable
fun Bench.Track(path: String, name: String) {
    val item = Target(path, name)
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            if (it) launch { tracker.refresh(item, true) }
            else message = "Enable notifications to track prints."
        }
    if (tracker.target == item) Action("Stop tracking") { tracker.stop() }
    else
        Action(if (tracker.target == null) "Start tracking" else "Replace tracked item") {
            if (Build.VERSION.SDK_INT >= 33)
                permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            else launch { tracker.refresh(item, true) }
        }
    Caption(
        "Shows status in a notification. Updates every 20 seconds while Pocket is open. Tap Refresh for a new reading in the background."
    )
}

// The intent carries no credentials or API route. Re-read the current notification
// and the device-bound connection, and leave the last reading intact on failure.
class RefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.Main).launch {
            try {
                withTimeout(8000) {
                    val api =
                        if (intent.getBooleanExtra("demo", false)) demoSession(app)?.first
                        else withContext(Dispatchers.IO) { Vault(app).load() }
                    if (api != null) {
                        val tracker = Tracker(app, api)
                        tracker.target?.let { tracker.refresh(it) }
                    }
                }
            } catch (_: Exception) {
                // The foreground monitor retries when Pocket resumes.
            } finally {
                pending.finish()
            }
        }
    }
}
