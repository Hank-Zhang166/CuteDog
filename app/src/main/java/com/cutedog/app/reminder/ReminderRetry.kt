package com.cutedog.app.reminder

/** A single inexact safety alarm covers missing primary broadcasts and interrupted
 * or temporarily failed sends. Permission denials wait for an explicit restore. */
internal object ReminderRetry {
    const val MISSED_GRACE_MS = 120_000L
    private val delays = longArrayOf(60_000L, 300_000L, 900_000L)

    fun retryAt(status: String, attempts: Int, lastAttempt: Long): Long? {
        val delay = when (status) {
            "pending" -> delays.first()
            "failed" -> delays.getOrNull(attempts - 1) ?: return null
            else -> return null
        }
        return lastAttempt + delay
    }

    fun nextCheck(now: Long, nextAlarm: Long?, retryAt: Long?): Long? {
        val missed = nextAlarm?.let { it.coerceAtMost(Long.MAX_VALUE - MISSED_GRACE_MS) + MISSED_GRACE_MS }
        val target = listOfNotNull(missed, retryAt).minOrNull() ?: return null
        // An expired check is handled by the current wake. Avoid a busy loop on a broken record.
        return if (target <= now) now + 60_000L else target
    }
}
