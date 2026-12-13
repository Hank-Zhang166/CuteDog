package com.cutedog.app.pet

import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PetLaunchGateTest {
    private val gate = PetLaunchGate()
    private val launcher = setOf(Intent.CATEGORY_LAUNCHER)

    @Test fun coldAndWarmLauncherTapsEachStartOnce() {
        repeat(2) {
            gate.onIntent(Intent.ACTION_MAIN, launcher, Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            assertTrue(gate.takeLaunch())
            assertFalse(gate.takeLaunch())
        }
    }

    @Test fun restoreHistoryAndNotificationsDoNotStartTheDog() {
        assertFalse(gate.takeLaunch())
        gate.onIntent(Intent.ACTION_MAIN, launcher, Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        assertFalse(gate.takeLaunch())
        gate.onIntent(Intent.ACTION_MAIN, null, 0)
        assertFalse(gate.takeLaunch())
        gate.onIntent(null, null, 0)
        assertFalse(gate.takeLaunch())
        gate.onIntent(Intent.ACTION_MAIN, launcher, 0)
        gate.onIntent(Intent.ACTION_VIEW, null, Intent.FLAG_ACTIVITY_SINGLE_TOP)
        assertFalse(gate.takeLaunch())
    }
}
