package com.cutedog.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.cutedog.app.data.ReminderRepository

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(ReminderScheduler.EXTRA_ID, 0)
        if (id <= 0 && intent.action != ReminderScheduler.ACTION_RECONCILE) return
        val app = context.applicationContext
        runReminderWork(context) {
            when (intent.action) {
                ReminderScheduler.ACTION_FIRE, ReminderScheduler.ACTION_SNOOZE_FIRE,
                ReminderScheduler.ACTION_RECONCILE -> {
                    if (intent.action == ReminderScheduler.ACTION_FIRE) {
                        traceDelivery("received", id, intent.getLongExtra(ReminderScheduler.EXTRA_OCCURRENCE, 0))
                    }
                    ReminderScheduler(app).reconcile(
                        fromSafety = intent.action == ReminderScheduler.ACTION_RECONCILE, firedId = id)
                }
                else -> handle(app, intent, id)
            }
            app.sendBroadcast(Intent("com.cutedog.app.REMINDERS_CHANGED").setPackage(app.packageName))
        }
    }

    private fun handle(context: Context, intent: Intent, id: Long) {
        val repository = ReminderRepository(context)
        val scheduler = ReminderScheduler(context)
        val item = repository.get(id) ?: return
        val occurrence = intent.getLongExtra(ReminderScheduler.EXTRA_OCCURRENCE, item.dueAt)
        val token = intent.getStringExtra(ReminderScheduler.EXTRA_TOKEN) ?: ReminderScheduler.normalToken(occurrence)
        if (item.repeat == "none" && item.dueAt != occurrence) return
        when (intent.action) {
            ReminderScheduler.ACTION_COMPLETE -> {
                // A recurring task was already advanced on its original alarm. A snooze
                // acknowledgement must never consume the next scheduled occurrence.
                if (item.repeat != "none" && token.startsWith("snooze:")) {
                    scheduler.dismissNotification(id, token)
                } else scheduler.completeOccurrence(id, occurrence, token)
                repository.acknowledgeDelivery(id, token)
            }
            ReminderScheduler.ACTION_SNOOZE -> {
                if (!item.completed) {
                    repository.setSnooze(id, System.currentTimeMillis() + 10 * 60_000L)
                    repository.acknowledgeDelivery(id, token)
                    repository.get(id)?.let(scheduler::schedule)
                }
                scheduler.dismissNotification(id, token)
            }
            ReminderScheduler.ACTION_DISMISS -> {
                repository.acknowledgeDelivery(id, token)
                scheduler.dismissNotification(id, token)
            }
        }
        if (intent.action in setOf(ReminderScheduler.ACTION_COMPLETE, ReminderScheduler.ACTION_SNOOZE, ReminderScheduler.ACTION_DISMISS)) {
            dogReminders.removeToken(id, token)
        }
    }

    companion object {
        const val CHANNEL_ID = "reminders"
        internal const val NOTIFICATION_ID = 1
    }
}
