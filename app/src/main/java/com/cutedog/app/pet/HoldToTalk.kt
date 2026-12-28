package com.cutedog.app.pet

import android.os.SystemClock
import android.view.View
import kotlin.math.hypot

/** Both the small head and the full body use one set of deadlines and cancellation rules. */
internal class HoldToTalk(private val host: View) {
    enum class Action { START, SUBMIT, CANCEL }
    var listener: ((Action) -> Unit)? = null
    private var pending: PetPress? = null
    private val trigger = Runnable {
        val touch = pending ?: return@Runnable
        if (host.isShown && touch.claimVoice(SystemClock.uptimeMillis())) {
            listener?.invoke(Action.START)
        }
    }

    fun arm(touch: PetPress) {
        finish(false)
        if (listener == null) return
        pending = touch
        host.postDelayed(trigger, (touch.voiceAt - SystemClock.uptimeMillis()).coerceAtLeast(0L))
    }

    fun moved(touch: PetPress) {
        if (touch.voiceClaimed && hypot(touch.dx, touch.dy) > 48 * host.resources.displayMetrics.density)
            finish(false)
    }

    fun finish(submit: Boolean) {
        host.removeCallbacks(trigger)
        val touch = pending ?: return
        pending = null
        if (touch.voiceClaimed) listener?.invoke(if (submit) Action.SUBMIT else Action.CANCEL)
    }
}
