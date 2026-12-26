package com.cutedog.app.reminder

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cutedog.app.data.Reminder
import com.cutedog.app.data.ReminderRepository
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Exercise the installed receiver and actual Android notification service on the granted test device. */
@RunWith(AndroidJUnit4::class)
class ReminderRecoveryTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val repository by lazy { ReminderRepository(context) }
    private val scheduler by lazy { ReminderScheduler(context) }
    private val manager by lazy { context.getSystemService(NotificationManager::class.java) }
    private val created = mutableSetOf<Long>()

    @Before fun requireIsolatedDevice() {
        assertEquals("true", InstrumentationRegistry.getArguments().getString("cuteDogDisposable"))
        assertEquals("1", shell("getprop ro.kernel.qemu").trim())
        assertTrue("Reconciliation must never process unrelated reminders", repository.list().isEmpty())
        assertTrue("Requires the host-granted alarm phase", scheduler.canScheduleExact())
        assertTrue("Requires the host-granted notification phase", manager.areNotificationsEnabled())
    }

    @After fun cleanFixtures() {
        if (created.isEmpty()) return
        created.forEach { id -> repository.delete(id); scheduler.cancel(id) }
        val tags = created.map(Long::toString).toSet()
        await("Fixture cards remained after cancellation") {
            manager.activeNotifications.none { it.id == ReminderReceiver.NOTIFICATION_ID && it.tag in tags }
        }
    }

    @Test fun reconciliationRecoversMissingAlarmAndLateBroadcastsDoNotResend() {
        // Simulate process death between the durable save and AlarmManager registration.
        val item = save(System.currentTimeMillis() - 60_000)
        dispatch(reconcile())
        val token = ReminderScheduler.normalToken(item.dueAt)
        awaitCard(item.id, token)
        dispatch(fire(item))
        dispatch(reconcile())
        assertSentOnce(item.id, token)
        assertFalse(repository.get(item.id)!!.completed)
    }

    @Test fun staleSnapshotCannotReplaceTheUsersEditedAlarm() {
        val stale = save(System.currentTimeMillis() + 3_600_000)
        val edited = stale.copy(dueAt = System.currentTimeMillis() + 3_000)
        repository.save(edited)
        scheduler.schedule(edited)
        // Simulate a restore task that captured its list before the edit and resumed afterwards.
        scheduler.schedule(stale)
        val token = ReminderScheduler.normalToken(edited.dueAt)
        awaitCard(edited.id, token)
        assertSentOnce(edited.id, token)
    }

    @Test fun changingLeadOrCompletingTheTaskInvalidatesInFlightAlarms() {
        val old = save(System.currentTimeMillis() + 3_600_000, leadMinutes = 90)
        assertEquals(listOf(old.id), repository.dueIds(System.currentTimeMillis()))
        repository.save(old.copy(leadMinutes = 0))
        // The occurrence time is unchanged. The original early alert is no longer due.
        assertTrue("A future alert was included in the due query", repository.dueIds(System.currentTimeMillis()).isEmpty())
        dispatch(fire(old))
        val completed = save(System.currentTimeMillis() - 10_000)
        repository.setCompleted(completed.id, true)
        dispatch(fire(completed))
        dispatch(reconcile())
        assertTrue(repository.deliveryHistory().isEmpty())
        assertTrue(manager.activeNotifications.none { it.tag == old.id.toString() || it.tag == completed.id.toString() })
    }

    @Test fun oneWakeupRecoversAnOverdueSnoozeWithoutAdvancingTheNextRepeat() {
        val now = System.currentTimeMillis()
        val item = save(now - 60_000)
        val recurring = save(now + 3_600_000, repeat = "daily")
        val snooze = now - 30_000
        repository.setSnooze(recurring.id, snooze)
        // A second alarm may be deferred by the system's allow-while-idle quota.
        dispatch(fire(item))
        val normalToken = ReminderScheduler.normalToken(item.dueAt)
        val snoozeToken = "snooze:$snooze"
        awaitCard(item.id, normalToken)
        awaitCard(recurring.id, snoozeToken)
        dispatch(ReminderScheduler.intent(context, recurring.id, ReminderScheduler.ACTION_SNOOZE_FIRE)
            .putExtra(ReminderScheduler.EXTRA_OCCURRENCE, snooze))
        dispatch(reconcile())
        assertSentOnce(item.id, normalToken)
        assertSentOnce(recurring.id, snoozeToken)
        val next = repository.get(recurring.id)!!
        assertEquals(0L, next.snoozedUntil)
        assertEquals(recurring.dueAt, next.dueAt)
    }

    @Test fun oneSharedReconciliationAlarmIsReleasedAfterTheLastCancellation() {
        val now = System.currentTimeMillis()
        val first = save(now + 3_600_000)
        val second = save(now + 7_200_000)
        scheduler.schedule(first)
        scheduler.schedule(second)
        assertNotNull(sharedIntent())
        assertEquals(1, sharedAlarmCount())
        repository.delete(first.id)
        scheduler.cancel(first.id)
        assertEquals(1, sharedAlarmCount())
        repository.delete(second.id)
        scheduler.cancel(second.id)
        assertNull(sharedIntent())
        assertEquals(0, sharedAlarmCount())
    }

    @Test fun twoBlockedDaysOfOneReminderRemainVisibleWhenPermissionReturns() {
        val day = 86_400_000L
        val item = save(System.currentTimeMillis() - day - 60_000L, repeat = "daily")
        val occurrences = listOf(item.dueAt, item.dueAt + day)
        for (due in occurrences) {
            val token = ReminderScheduler.normalToken(due)
            assertTrue(repository.claimDelivery(item.id, token, expectedDue = due))
            repository.updateDelivery(item.id, token, "blocked", "Fixture: notification permission was off")
            assertTrue(repository.advance(item.id, due, due + day))
        }
        try {
            dispatch(reconcile())
            await("Missing combined notification for two occurrences of one task") {
                manager.activeNotifications.any {
                    it.tag == "missed-summary" && it.id == ReminderReceiver.NOTIFICATION_ID &&
                        it.notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.lines()
                            ?.count { line -> line.contains(item.title) } == 2
                }
            }
            dispatch(reconcile())
            val rows = repository.pendingDeliveries()
            assertEquals(occurrences, rows.map { it.dueAt }.sorted())
            assertTrue(rows.all { it.status == "summarized" && it.attempts == 1 })
            assertTrue(manager.activeNotifications.none { it.tag == item.id.toString() })
        } finally {
            manager.cancel("missed-summary", ReminderReceiver.NOTIFICATION_ID)
        }
    }

    @Test fun temporaryFailureBacksOffThenReplaysExactlyOnce() {
        val item = save(System.currentTimeMillis() - 180_000)
        val token = ReminderScheduler.normalToken(item.dueAt)
        assertTrue(repository.claimDelivery(item.id, token, expectedDue = item.dueAt))
        repository.beginDeliveryAttempt(repository.pendingDeliveries().single())
        repository.updateDelivery(item.id, token, "failed", "Fixture: transient notification failure")
        dispatch(reconcile())
        val waiting = repository.deliveryHistory().single()
        assertEquals("failed", waiting.status)
        assertEquals(1, waiting.attempts)
        assertNotNull(sharedIntent())
        assertTrue(manager.activeNotifications.none { it.tag == item.id.toString() })

        // Advance just this receipt past its first backoff. Leave the device clock untouched.
        val earlier = System.currentTimeMillis() - 120_000
        repository.database.execSQL(
            "UPDATE deliveries SET created_at=?, last_attempt_at=? WHERE reminder_id=? AND token=?",
            arrayOf(earlier, earlier, item.id, token)
        )
        dispatch(reconcile())
        awaitCard(item.id, token)
        assertNull(sharedIntent())
        dispatch(reconcile())
        val sent = repository.deliveryHistory().single()
        assertEquals(token, sent.token)
        assertEquals("sent", sent.status)
        assertEquals("One failed attempt followed by one successful retry", 2, sent.attempts)
    }

    private fun save(dueAt: Long, leadMinutes: Int = 0, repeat: String = "none"): Reminder {
        val id = repository.save(Reminder(title = "Recovery ${UUID.randomUUID()}", dueAt = dueAt,
            leadMinutes = leadMinutes, repeat = repeat))
        created.add(id)
        return requireNotNull(repository.get(id))
    }

    private fun reconcile() = Intent(context, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_RECONCILE)

    private fun fire(item: Reminder) = ReminderScheduler.intent(context, item.id, ReminderScheduler.ACTION_FIRE)
        .putExtra(ReminderScheduler.EXTRA_OCCURRENCE, item.dueAt)

    private fun dispatch(intent: Intent) {
        // Wait for goAsync().finish() so negative assertions cannot race the receiver.
        val completed = CountDownLatch(1)
        context.sendOrderedBroadcast(intent, null, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { completed.countDown() }
        }, Handler(Looper.getMainLooper()), 0, null, null)
        assertTrue("Receiver did not finish ${intent.action}", completed.await(12, TimeUnit.SECONDS))
    }

    private fun awaitCard(id: Long, token: String) = await("Missing notification for $id / $token") {
        manager.activeNotifications.any { card ->
            card.tag == id.toString() && card.id == ReminderReceiver.NOTIFICATION_ID &&
                card.notification.extras.getString(ReminderScheduler.EXTRA_TOKEN) == token
        } && repository.deliveryHistory().any { it.reminderId == id && it.token == token && it.status == "sent" }
    }

    private fun assertSentOnce(id: Long, token: String) {
        val receipt = repository.deliveryHistory().single { it.reminderId == id }
        assertEquals(token, receipt.token)
        assertEquals("sent", receipt.status)
        assertEquals(1, receipt.attempts)
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 20_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(100)
        }
        assertTrue(message, condition())
    }

    private fun sharedIntent() = PendingIntent.getBroadcast(context, 0, reconcile(),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)

    private fun sharedAlarmCount(): Int {
        // Only count active AlarmManager entries. Dumpsys also contains delivery history.
        val lines = shell("dumpsys alarm").lines()
        val header = Regex("""\s+(?:RTC|ELAPSED(?:_REALTIME)?)(?:_WAKEUP)? #\d+: Alarm\{.* ${Regex.escape(context.packageName)}\}""")
        val tag = Regex("""tag=\*w?alarm\*:${Regex.escape(ReminderScheduler.ACTION_RECONCILE)}""")
        return lines.zipWithNext().count { (line, next) -> header.matches(line) && tag.matches(next.trim()) }
    }

    private fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
    ).bufferedReader().use { it.readText() }
}
