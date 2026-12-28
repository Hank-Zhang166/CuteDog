package com.cutedog.app.life

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** An overlay commit does not pause/resume the activity beneath it. */
internal object DesktopUpdates {
    private val changes = MutableStateFlow(0L)
    val revision = changes.asStateFlow()
    fun notifySaved() = changes.update { it + 1 }
}
