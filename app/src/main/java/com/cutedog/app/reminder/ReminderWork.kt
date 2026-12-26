package com.cutedog.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.os.PowerManager
import android.util.Log
import com.cutedog.app.BuildConfig
import java.util.concurrent.Executors

private const val TAG = "CuteDogReminders"
private const val MAX_HOLD_MS = 8_000L
private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "cutedog-reminders") }

/** The system can stop keeping the CPU awake as soon as onReceive returns.
 * Acquire before dispatch, including queue time in the limit. No screen wake-up. */
internal fun BroadcastReceiver.runReminderWork(context: Context, block: () -> Unit) {
    val pending = goAsync()
    val lock = try {
        context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CuteDog:reminder").apply {
                setReferenceCounted(false)
                acquire(MAX_HOLD_MS)
            }
    } catch (error: RuntimeException) {
        Log.w(TAG, "No CPU lease: ${error.javaClass.simpleName}")
        null
    }
    fun finish() {
        try { if (lock?.isHeld == true) lock.release() }
        finally { pending.finish() }
    }
    try {
        worker.execute {
            try { block() }
            catch (error: Exception) { Log.w(TAG, "Reminder processing failed: ${error.javaClass.simpleName}") }
            finally { finish() }
        }
    } catch (error: RuntimeException) {
        finish()
        throw error
    }
}

// Only timing and stage identifiers, never the reminder content or recording.
internal fun traceDelivery(phase: String, id: Long, due: Long) {
    if (BuildConfig.DEBUG) Log.i(TAG, "phase=$phase id=$id due=$due")
}
