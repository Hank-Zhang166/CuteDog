package com.cutedog.app.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.cutedog.app.data.Reminder
import com.cutedog.app.data.ReminderRepository

/** AlarmManager owns reminders independently of the UI and overlay service. */
class ReminderScheduler(context: Context) {
    private val context = context.applicationContext
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val repository = ReminderRepository(context)

    fun canScheduleExact(): Boolean = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    fun schedule(item: Reminder) = synchronized(lock) {
        require(item.id > 0) { "Save the reminder before scheduling it" }
        // The UI or a restore may have been reading an old snapshot during an edit.
        try { scheduleCurrent(item.id) } finally { updateSafetyAlarm() }
    }

    private fun scheduleCurrent(id: Long) {
        val item = repository.get(id)
        if (item == null || item.completed) {
            dogReminders.remove(id)
            cancelAlarms(id)
            dismissNotification(id)
            return
        }
        // Setting an alarm with the same identity replaces it atomically. Never clear
        // occurrence extras on a PendingIntent that may already be in flight.
        if (!repository.wasDelivered(id, normalToken(item.dueAt))) {
            scheduleAlarm(ReminderTime.alarmAt(item), operation(id, ACTION_FIRE, item.dueAt))
            traceDelivery("scheduled", id, item.dueAt)
        } else cancelAlarm(id, ACTION_FIRE)
        if (item.snoozedUntil > 0) {
            scheduleAlarm(item.snoozedUntil, operation(id, ACTION_SNOOZE_FIRE, item.snoozedUntil))
        } else cancelAlarm(id, ACTION_SNOOZE_FIRE)
    }

    fun cancel(id: Long) = synchronized(lock) {
        dogReminders.remove(id)
        cancelAlarms(id)
        dismissNotification(id)
        updateSafetyAlarm()
    }

    private fun cancelAlarms(id: Long) {
        cancelAlarm(id, ACTION_FIRE)
        cancelAlarm(id, ACTION_SNOOZE_FIRE)
    }

    private fun cancelAlarm(id: Long, action: String) {
        cancelExisting(intent(context, id, action))
    }

    private fun cancelExisting(intent: Intent) {
        val operation = PendingIntent.getBroadcast(context, 0, intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) ?: return
        alarms.cancel(operation)
        operation.cancel()
    }

    private fun updateSafetyAlarm() {
        val retry = repository.retryTimers().mapNotNull { (status, attempts, time) ->
            ReminderRetry.retryAt(status, attempts, time)
        }.minOrNull()
        val trigger = ReminderRetry.nextCheck(System.currentTimeMillis(), repository.nextOutstandingAlarm(), retry)
        val recovery = Intent(context, ReminderReceiver::class.java).setAction(ACTION_RECONCILE)
        try {
            if (trigger == null) cancelExisting(recovery)
            else {
                val operation = PendingIntent.getBroadcast(context, 0, recovery, PendingIntent.FLAG_IMMUTABLE)
                // Independent of the exact alarm grant. Normally cancelled as soon as
                // the primary path succeeds. Never use a repeating or polling alarm.
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, operation)
            }
        } catch (error: RuntimeException) {
            Log.w("CuteDogReminders", "Recovery alarm unavailable: ${error.javaClass.simpleName}")
        }
    }

    internal fun dismissNotification(id: Long, token: String? = null) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val tag = id.toString()
        if (token != null) {
            val card = manager.activeNotifications.firstOrNull { it.tag == tag && it.id == ReminderReceiver.NOTIFICATION_ID }
            val activeToken = card?.notification?.extras?.getString(EXTRA_TOKEN)
            if (activeToken != null && activeToken != token) return
        }
        manager.cancel(tag, ReminderReceiver.NOTIFICATION_ID)
    }

    fun restoreAll() = reconcile(restore = true)

    /** One wake can serve multiple overdue reminders even when Android throttles
     * the other idle alarms. Never trust an old broadcast's date as proof of eligibility. */
    internal fun reconcile(restore: Boolean = false, fromSafety: Boolean = false, firedId: Long = 0) = synchronized(lock) {
        val now = System.currentTimeMillis()
        val due = repository.dueIds(now)
        for (id in due) captureDue(id, now, fromSafety)
        // Deliver before the potentially much longer task of rebuilding all future timers.
        // Both boot and the fallback must recover from a crash after capturing an occurrence.
        try {
            ReminderOutbox(context).retryPending(automatic = true)
        } finally {
            updateSafetyAlarm()
            val changed = if (restore) repository.list().map { it.id }
                else (due + listOfNotNull(firedId.takeIf { it > 0 })).distinct()
            for (id in changed) {
                try { scheduleCurrent(id) }
                catch (error: RuntimeException) {
                    Log.w("CuteDogReminders", "Could not restore an alarm: ${error.javaClass.simpleName}")
                }
            }
        }
    }

    private fun captureDue(id: Long, now: Long, fromSafety: Boolean) {
        val db = repository.database
        db.beginTransaction()
        try {
            val item = repository.get(id)
            if (item != null && !item.completed) {
                if (ReminderTime.alarmAt(item) <= now) {
                    if (repository.claimDelivery(id, normalToken(item.dueAt), expectedDue = item.dueAt)) {
                        if (fromSafety) traceDelivery("reconciled", id, item.dueAt)
                        traceDelivery("claimed", id, item.dueAt)
                    }
                    ReminderTime.nextOccurrence(item, now)?.let { repository.advance(id, item.dueAt, it) }
                }
                if (item.snoozedUntil in 1..now) {
                    repository.claimDelivery(id, "snooze:${item.snoozedUntil}", expectedSnooze = item.snoozedUntil)
                    repository.setSnooze(id, 0)
                }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun retryPending(): Int = synchronized(lock) {
        try { ReminderOutbox(context).retryPending() }
        finally { updateSafetyAlarm() }
    }

    fun completeOccurrence(id: Long, occurrenceAt: Long? = null, deliveryToken: String? = null) {
        val db = repository.database
        db.beginTransaction()
        try {
            val item = repository.get(id)
            if (item != null) {
                val occurrence = occurrenceAt ?: item.dueAt
                if (item.repeat == "none") {
                    if (item.dueAt == occurrence) repository.setCompleted(id, true)
                } else if (item.dueAt == occurrence) {
                    repository.claimDelivery(id, normalToken(occurrence), expectedDue = occurrence)
                    ReminderTime.nextOccurrence(item, System.currentTimeMillis())?.let { repository.advance(id, occurrence, it) }
                }
                // Capture and acknowledge atomically: a concurrent retry cannot see a future occurrence as pending.
                repository.acknowledgeDelivery(id, normalToken(occurrence))
                if (item.dueAt == occurrence) repository.setSnooze(id, 0)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        dogReminders.remove(id, occurrenceAt)
        repository.get(id)?.let(::schedule)
        dismissNotification(id, deliveryToken)
    }

    private fun scheduleAlarm(timestamp: Long, operation: PendingIntent) {
        val trigger = timestamp.coerceAtLeast(System.currentTimeMillis() + 1000)
        if (canScheduleExact()) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, operation)
                return
            } catch (_: SecurityException) {
                // Exact-alarm access can be revoked after canScheduleExactAlarms().
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, operation)
    }

    private fun operation(id: Long, action: String, occurrence: Long): PendingIntent =
        PendingIntent.getBroadcast(context, 0, intent(context, id, action).addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra(EXTRA_OCCURRENCE, occurrence),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    companion object {
        private val lock = Any()
        internal const val ACTION_RECONCILE = "com.cutedog.app.reminder.RECONCILE"
        const val ACTION_FIRE = "com.cutedog.app.reminder.FIRE"
        const val ACTION_SNOOZE_FIRE = "com.cutedog.app.reminder.SNOOZE_FIRE"
        const val ACTION_COMPLETE = "com.cutedog.app.reminder.COMPLETE"
        const val ACTION_SNOOZE = "com.cutedog.app.reminder.SNOOZE"
        const val ACTION_DISMISS = "com.cutedog.app.reminder.DISMISS"
        const val EXTRA_ID = "reminder_id"
        const val EXTRA_OCCURRENCE = "occurrence_at"
        const val EXTRA_TOKEN = "delivery_token"
        internal fun normalToken(due: Long) = "due:$due"
        internal fun intent(context: Context, id: Long, action: String) = Intent(context, ReminderReceiver::class.java)
            .setAction(action).setData(Uri.parse("cutedog://reminder/$id/${action.substringAfterLast('.')}"))
            .putExtra(EXTRA_ID, id)
    }
}
