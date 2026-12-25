package com.cutedog.app.pet

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageEventsQuery
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.net.toUri
import kotlinx.coroutines.*

/**
 * Overlay windows cannot be placed between HOME and other activities. Keep the window
 * gone unless the system launcher is resumed. We only need the launcher's own lifecycle,
 * never a list of app usage durations or a persisted history of the foreground app.
 */
internal class DesktopVisibility(
    private val context: Context,
    private val scope: CoroutineScope,
    private val changed: () -> Unit,
) {
    private var watcher: Job? = null
    var allowed = false
        private set

    /** Called on the main thread. Cancelling also discards any outstanding binder result. */
    fun configure(active: Boolean, aboveApps: Boolean, reset: Boolean) {
        if (!active || aboveApps || reset) {
            watcher?.cancel()
            watcher = null
            allowed = active && aboveApps
        }
        if (!active || aboveApps || watcher?.isActive == true) return
        watcher = scope.launch {
            val reader = HomeEvents(context)
            while (isActive) {
                // Some devices don't dispatch an app-op callback when access is restored.
                // Keep a slow permission-only check until then. Never query events when denied.
                val home = withContext(Dispatchers.IO) { reader.read() }
                ensureActive()
                if (home != allowed) {
                    allowed = home
                    changed()
                }
                // Never poll with the screen off, when hidden, or with always-on-top enabled.
                delay(when { !reader.granted -> 1500L; home -> 180L; else -> 380L })
            }
        }
    }

    private class HomeEvents(private val context: Context) {
        private val manager = context.getSystemService(UsageStatsManager::class.java)
        private var launcher: String? = null
        private var nextResolution = 0L
        private var lastRead = 0L
        private var resumed = false
        var granted = false
            private set

        @Suppress("DEPRECATION")
        fun read(): Boolean {
            val now = System.currentTimeMillis()
            return try {
                granted = hasAccess(context)
                if (!granted) return forget()
                if (now >= nextResolution || now < lastRead) {
                    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    val resolved = context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
                        ?.activityInfo?.packageName?.takeUnless { it == "android" }
                    if (launcher != resolved || now < lastRead) forget()
                    launcher = resolved
                    nextResolution = now + if (resolved == null) 2000L else 15000L
                }
                val pkg = launcher ?: return forget()
                // Re-read a small overlapping interval to accept delayed lifecycle reports.
                val start = if (lastRead == 0L) now - 120_000L else lastRead - 2500L
                val events = if (Build.VERSION.SDK_INT >= 35) {
                    manager.queryEvents(UsageEventsQuery.Builder(start, now + 1)
                        .setPackageNames(pkg)
                        .setEventTypes(UsageEvents.Event.ACTIVITY_RESUMED, UsageEvents.Event.ACTIVITY_PAUSED)
                        .build())
                } else manager.queryEvents(start, now + 1)
                if (events == null || !hasAccess(context)) return forget()
                val event = UsageEvents.Event()
                while (events.hasNextEvent()) {
                    if (!events.getNextEvent(event)) break
                    if (event.packageName != pkg) continue
                    when (event.eventType) {
                        UsageEvents.Event.MOVE_TO_FOREGROUND -> resumed = true
                        UsageEvents.Event.MOVE_TO_BACKGROUND -> resumed = false
                    }
                }
                lastRead = now
                resumed
            } catch (_: RuntimeException) {
                // A revoked app-op, a locked user or an unavailable service is never permission to cover an app.
                forget()
            }
        }

        private fun forget(): Boolean {
            lastRead = 0L
            resumed = false
            return false
        }
    }

    companion object {
        @Suppress("DEPRECATION")
        fun hasAccess(context: Context): Boolean = try {
            val ops = context.getSystemService(AppOpsManager::class.java)
            val op = AppOpsManager.OPSTR_GET_USAGE_STATS
            val mode = if (Build.VERSION.SDK_INT >= 29)
                ops.unsafeCheckOpNoThrow(op, Process.myUid(), context.packageName)
            else ops.checkOpNoThrow(op, Process.myUid(), context.packageName)
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: RuntimeException) { false }

        fun openSettings(context: Context): Boolean {
            val generic = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            val target = Intent(generic).setData("package:${context.packageName}".toUri())
            for (intent in listOf(target, generic)) {
                try {
                    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return true
                } catch (_: android.content.ActivityNotFoundException) {
                    // Some system settings apps only support the full list.
                } catch (_: SecurityException) { /* Try the list. */ }
            }
            return false
        }
    }
}
