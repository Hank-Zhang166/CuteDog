package com.cutedog.app.life

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.cutedog.app.MainActivity
import com.cutedog.app.R
import java.time.LocalDate
import java.time.ZonedDateTime

class DateReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            DateReminders.CHECK_DAY -> DateReminders.schedule(context)
        }
    }
}

internal object DateReminders {
    const val CHECK_DAY = "com.cutedog.app.life.CHECK_DAY"
    private const val CHANNEL = "private_date_notes"
    private const val CYCLE = "cycle"
    private const val ANNIVERSARY = "anniversary"
    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    fun allowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            return false
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    // One local, inexact alarm for both kinds. Re-evaluate the calendar day on delivery,
    // including after clock changes or sleep. Do not deliver stale messages at night.
    @Synchronized fun schedule(context: Context) {
        val app = context.applicationContext
        val book = DateBook(app)
        val now = ZonedDateTime.now()
        val today = now.toLocalDate()
        val plan = datePlan(now.toLocalDateTime(), if (book.gentleReminder) book.cycles else emptyList(), book.marks)
        val manager = app.getSystemService(NotificationManager::class.java)
        if (!plan.cycle) manager.cancel(CHANNEL, 1)
        if (!plan.anniversary) manager.cancel(CHANNEL, 2)
        if (!plan.quiet && (plan.cycle || plan.anniversary) && allowed(app)) {
            if (plan.cycle) deliver(app, book, today, CYCLE, 1, "今天记得照顾好自己")
            if (plan.anniversary) deliver(app, book, today, ANNIVERSARY, 2, "今天是特别的日子，点开看看吧")
        }
        val alarms = app.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(app, 85710,
            Intent(app, DateReminderReceiver::class.java).setAction(CHECK_DAY), FLAGS)
        if (plan.next == null) alarms.cancel(pending)
        else alarms.set(AlarmManager.RTC, plan.next.atTime(9, 0).atZone(now.zone).toInstant().toEpochMilli(), pending)
    }

    private fun deliver(app: Context, book: DateBook, today: LocalDate, page: String, id: Int, text: String) {
        if (book.lastSent(page) == today.toString()) return
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "糯米的日常问候",
            NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) })
        val open = PendingIntent.getActivity(app, 85710 + id,
            Intent(app, MainActivity::class.java).putExtra("life_page", page)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), FLAGS)
        val notification = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("糯米的问候").setContentText(text)
            .setContentIntent(open).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true).setOnlyAlertOnce(true).setTimeoutAfter(
                today.plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() -
                    System.currentTimeMillis())
            .build()
        try {
            manager.notify(CHANNEL, id, notification)
            book.markSent(page, today)
        } catch (_: SecurityException) {
            // User revoked notification permission between checking and posting.
        }
    }
}
