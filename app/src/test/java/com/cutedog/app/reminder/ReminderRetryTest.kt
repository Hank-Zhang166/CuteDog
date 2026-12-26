package com.cutedog.app.reminder

import org.junit.Assert.*
import org.junit.Test

class ReminderRetryTest {
    private val now = 1_800_000_000_000L

    @Test fun temporaryFailuresBackOffThenStop() {
        assertEquals(now + 60_000L, ReminderRetry.retryAt("failed", 1, now))
        assertEquals(now + 300_000L, ReminderRetry.retryAt("failed", 2, now))
        assertEquals(now + 900_000L, ReminderRetry.retryAt("failed", 3, now))
        assertNull(ReminderRetry.retryAt("failed", 4, now))
    }

    @Test fun permissionAndFinalStatesNeverPoll() {
        listOf("blocked", "sent", "summarized", "acknowledged", "legacy").forEach {
            assertNull(ReminderRetry.retryAt(it, 1, now))
        }
        assertNull(ReminderRetry.nextCheck(now, null, null))
    }

    @Test fun interruptedSendAndMissingAlarmUseEarliestCheck() {
        val interrupted = ReminderRetry.retryAt("pending", 0, now)
        assertEquals(now + 60_000L, ReminderRetry.nextCheck(now, now, interrupted))
        assertEquals(now + 150_000L, ReminderRetry.nextCheck(now, now + 30_000L, now + 300_000L))
        assertEquals(now + 120_000L, ReminderRetry.nextCheck(now, now, null))
    }

    @Test fun expiredRetryDoesNotCreateABusyLoop() {
        assertEquals(now + 60_000L, ReminderRetry.nextCheck(now, null, now - 1))
        assertEquals(now + 60_000L, ReminderRetry.nextCheck(now, now - 600_000L, null))
    }
}
