package com.cutedog.app

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cutedog.app.pet.OverlayService
import com.cutedog.app.life.VoiceReview
import com.cutedog.app.pet.PetLaunchGate
import com.cutedog.app.ui.CuteDogApp
import com.cutedog.app.ui.CuteDogTheme
import com.cutedog.app.ui.summonPet

class MainActivity : ComponentActivity() {
    private data class LaunchRequest(
        val reminderId: Long = 0L, val openDaily: Boolean = false, val sequence: Int = 0,
        val openChat: Boolean = false, val showMissed: Boolean = false, val lifePage: String? = null,
        val review: VoiceReview? = null
    )
    private var request by mutableStateOf(LaunchRequest())
    private val petLaunch = PetLaunchGate()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) consumeIntent(intent)
        setContent {
            CuteDogTheme {
                CuteDogApp(request.reminderId, request.openDaily, request.sequence, request.openChat,
                    request.showMissed, request.lifePage, request.review)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        VoiceReview.take(intent)?.let { showVoiceReview(it); return }
        setIntent(intent)
        consumeIntent(intent)
    }

    internal fun showVoiceReview(review: VoiceReview) {
        OverlayService.dismissMenuForReview()
        request = LaunchRequest(sequence = request.sequence + 1, review = review)
    }

    override fun onResume() {
        super.onResume()
        OverlayService.setAppVisible(true)
        // Wait until the activity is in the foreground. A plain resume must respect Hide/Stop.
        if (petLaunch.takeLaunch() && Settings.canDrawOverlays(this)) summonPet()
    }

    override fun onPause() {
        OverlayService.setAppVisible(false)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !isFinishing) OverlayService.prepareVoiceIfRunning(this)
    }

    private fun consumeIntent(intent: Intent) {
        petLaunch.onIntent(intent.action, intent.categories, intent.flags)
        val review = VoiceReview.take(intent)
        if (review != null) OverlayService.dismissMenuForReview()
        request = LaunchRequest(
            intent.getLongExtra("reminder_id", 0L), intent.getBooleanExtra("open_daily", false),
            request.sequence + 1, intent.getBooleanExtra("open_chat", false),
            intent.getBooleanExtra("show_missed_reminders", false), intent.getStringExtra("life_page"), review
        )
    }
    override fun dump(prefix: String, fd: java.io.FileDescriptor?, writer: java.io.PrintWriter, args: Array<out String>?) {
        super.dump(prefix, fd, writer, args)
        writer.println("${prefix}CUTEDOG_VIEW_METRICS_JSON:${com.cutedog.app.pet.PetView.diagnosticSnapshots()}")
    }
}
