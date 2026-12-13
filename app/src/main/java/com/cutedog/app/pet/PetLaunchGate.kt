package com.cutedog.app.pet

import android.content.Intent

/** Accept one new launcher tap, never a replay of the task's old launcher intent. */
internal class PetLaunchGate {
    private var pending = false

    fun onIntent(action: String?, categories: Set<String>?, flags: Int) {
        pending = action == Intent.ACTION_MAIN &&
            categories?.contains(Intent.CATEGORY_LAUNCHER) == true &&
            flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
    }

    fun takeLaunch(): Boolean = pending.also { pending = false }
}
